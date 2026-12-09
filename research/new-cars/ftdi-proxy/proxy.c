/*
 * RT-USB.dll proxy shim — mirrors every FTDI D2XX call between VCDS.exe and
 * the real RT-USB.dll (a rebranded stock FTDI D2XX v2.10, internal name
 * FTD2XX.dll) and logs all traffic to a file.
 *
 * Purpose: capture the cable wire on Windows ARM64, where USBPcap (a kernel
 * filter) does not load, by logging FT_Read/FT_Write payloads in userspace.
 *
 * Build: see build.sh (i686-w64-mingw32-gcc + rtusb.def).
 *
 * Wiring on Windows:
 *   rename C:\Ross-Tech\VCDS-RUS\RT-USB.dll      -> RT-USB-real.dll
 *   copy the built RT-USB.dll here (same folder) -> RT-USB.dll
 *   optional env VCDS_PROXY_REAL (path to real dll), VCDS_PROXY_LOG (log path)
 *
 * The proxy is a transparent mirror: FT_Read returns the real bytes
 * unchanged; every export forwards its arguments verbatim.
 *
 * Handle model: stock D2XX v2 FT_HANDLE is an opaque pointer. The proxy keeps
 * a defensive table mapping proxy handle (cookie 0x5052xxxx) -> real handle.
 * Handles the table does not know are passed through unchanged, so a handle
 * obtained elsewhere still works even if slot mapping were bypassed.
 */

#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0602
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* ------------------------------------------------------------------ */
/* D2XX types (ftd2xx.h v2.10, ANSI)                                   */
/* ------------------------------------------------------------------ */

typedef unsigned long FT_STATUS; /* FT_OK == 0 */
typedef void *FT_HANDLE;
typedef char *LPCHAR;

#define FT_OK 0UL
#define FT_INVALID_HANDLE 1UL

#define PROXY_COOKIE 0x50520000u /* "PR" — proxy handle cookie base */

#define MAX_HANDLES 64
#define LOG_HEX_CAP 65536 /* max payload bytes rendered as hex */

/* ------------------------------------------------------------------ */
/* Globals                                                             */
/* ------------------------------------------------------------------ */

static CRITICAL_SECTION g_cs;      /* guards handle table + log file */
static CRITICAL_SECTION g_init_cs; /* one-shot library resolution    */
static HINSTANCE g_self;           /* proxy module handle            */
static HMODULE g_real;             /* real RT-USB library            */
static int g_ready;                /* real library resolved          */
static int g_log_tried;            /* log open attempted             */
static HANDLE g_log;               /* log file handle (append)       */
static char g_log_path[MAX_PATH];

static struct {
	int used;
	FT_HANDLE real;
	FT_HANDLE proxy;
} g_h[MAX_HANDLES];

/* ------------------------------------------------------------------ */
/* Logging                                                             */
/* ------------------------------------------------------------------ */

static char g_logbuf[LOG_HEX_CAP * 3 + 1024]; /* guarded by g_cs */

static void hex_append(char *dst, size_t cap, size_t *off, const void *buf,
		       DWORD len)
{
	static const char hx[] = "0123456789abcdef";
	const unsigned char *p = (const unsigned char *)buf;
	DWORD i;

	if (!buf || len > LOG_HEX_CAP)
		len = buf ? LOG_HEX_CAP : 0;
	for (i = 0; i < len; i++) {
		if (*off + 3 >= cap)
			break;
		dst[(*off)++] = hx[p[i] >> 4];
		dst[(*off)++] = hx[p[i] & 0xf];
		if (i + 1 < len)
			dst[(*off)++] = ' ';
	}
	if (len == LOG_HEX_CAP && *off + 3 < cap) {
		dst[(*off)++] = '.';
		dst[(*off)++] = '.';
		dst[(*off)++] = '.';
	}
}

static void log_flush_buf(void)
{
	DWORD written;

	if (!g_log || g_log == INVALID_HANDLE_VALUE)
		return;
	WriteFile(g_log, g_logbuf, (DWORD)strlen(g_logbuf), &written, NULL);
	FlushFileBuffers(g_log); /* survive an app crash */
}

static size_t log_prefix(void)
{
	SYSTEMTIME st;
	FILETIME ft;

	GetSystemTimePreciseAsFileTime(&ft);
	FileTimeToLocalFileTime(&ft, &ft);
	FileTimeToSystemTime(&ft, &st);
	return (size_t)snprintf(g_logbuf, sizeof(g_logbuf),
				"%04u-%02u-%02u %02u:%02u:%02u.%03u ",
				(unsigned)st.wYear, (unsigned)st.wMonth,
				(unsigned)st.wDay, (unsigned)st.wHour,
				(unsigned)st.wMinute, (unsigned)st.wSecond,
				(unsigned)st.wMilliseconds);
}

/* Log one line; optional hex payload appended as " | hex[N]: ...".
 * Both helpers hold g_cs across formatting + write, so the shared
 * g_logbuf and the hex rendering are race-free. */
static void log_line(const char *fmt, ...)
{
	va_list ap;
	size_t off;

	EnterCriticalSection(&g_cs);
	off = log_prefix();
	va_start(ap, fmt);
	off += (size_t)vsnprintf(g_logbuf + off, sizeof(g_logbuf) - off, fmt,
				 ap);
	va_end(ap);
	g_logbuf[off < sizeof(g_logbuf) - 1 ? off : sizeof(g_logbuf) - 1] =
	    '\n';
	g_logbuf[sizeof(g_logbuf) - 1] = '\0';
	log_flush_buf();
	LeaveCriticalSection(&g_cs);
}

static void log_hex_line(const void *buf, DWORD len, const char *fmt, ...)
{
	va_list ap;
	size_t off, hoff = 0;

	EnterCriticalSection(&g_cs);
	off = log_prefix();
	va_start(ap, fmt);
	off += (size_t)vsnprintf(g_logbuf + off, sizeof(g_logbuf) - off, fmt,
				 ap);
	va_end(ap);
	if (off >= sizeof(g_logbuf) - 8) {
		g_logbuf[sizeof(g_logbuf) - 2] = '\n';
		g_logbuf[sizeof(g_logbuf) - 1] = '\0';
		log_flush_buf();
		LeaveCriticalSection(&g_cs);
		return;
	}
	memcpy(g_logbuf + off, " | hex[", 6);
	off += 6;
	off += (size_t)snprintf(g_logbuf + off, sizeof(g_logbuf) - off,
				"%lu]: ", (unsigned long)len);
	hex_append(g_logbuf + off, sizeof(g_logbuf) - off, &hoff, buf, len);
	off += hoff;
	if (off + 1 < sizeof(g_logbuf)) {
		g_logbuf[off] = '\n';
		g_logbuf[off + 1] = '\0';
	} else {
		g_logbuf[sizeof(g_logbuf) - 2] = '\n';
		g_logbuf[sizeof(g_logbuf) - 1] = '\0';
	}
	log_flush_buf();
	LeaveCriticalSection(&g_cs);
}

static void open_log(void)
{
	const char *env = getenv("VCDS_PROXY_LOG");
	char path[MAX_PATH];
	char dir[MAX_PATH];

	g_log_tried = 1;
	if (env && env[0]) {
		strncpy(g_log_path, env, MAX_PATH - 1);
		g_log_path[MAX_PATH - 1] = '\0';
	} else if (GetModuleFileNameA(g_self, path, MAX_PATH)) {
		const char *s1 = strrchr(path, '\\');
		const char *s2 = strrchr(path, '/');
		const char *best = s1 > s2 ? s1 : s2;

		dir[0] = '\0';
		if (best) {
			size_t n = (size_t)(best - path);

			if (n >= sizeof(dir))
				n = sizeof(dir) - 1;
			memcpy(dir, path, n);
			dir[n] = '\0';
		}
		if (dir[0])
			_snprintf(g_log_path, sizeof(g_log_path),
				  "%s\\rtusb-proxy.log", dir);
		else
			strncpy(g_log_path, "rtusb-proxy.log",
				sizeof(g_log_path) - 1);
	} else {
		strncpy(g_log_path, "rtusb-proxy.log",
			sizeof(g_log_path) - 1);
	}

	g_log = CreateFileA(g_log_path, GENERIC_WRITE, FILE_SHARE_READ, NULL,
			    OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
	if (g_log == INVALID_HANDLE_VALUE)
		g_log = NULL; /* logging disabled; never fatal */
}

/* ------------------------------------------------------------------ */
/* Real library resolution                                             */
/* ------------------------------------------------------------------ */

static int try_load(const char *path)
{
	HMODULE m = LoadLibraryA(path);

	if (m) {
		g_real = m;
		return 1;
	}
	return 0;
}

static void resolve_exports(void);

static void ensure_init(void)
{
	char self[MAX_PATH];
	char dir[MAX_PATH];
	char cand[MAX_PATH];
	const char *env;

	if (g_ready)
		return;

	EnterCriticalSection(&g_init_cs);
	if (g_ready) {
		LeaveCriticalSection(&g_init_cs);
		return;
	}

	if (!g_log_tried)
		open_log();

	g_real = NULL;

	/* 1) VCDS_PROXY_REAL env var */
	env = getenv("VCDS_PROXY_REAL");
	if (env && env[0] && try_load(env))
		goto done;

	/* 2) RT-USB-real.dll next to the proxy */
	if (GetModuleFileNameA(g_self, self, MAX_PATH)) {
		const char *s1 = strrchr(self, '\\');
		const char *s2 = strrchr(self, '/');
		const char *best = s1 > s2 ? s1 : s2;

		dir[0] = '\0';
		if (best) {
			size_t n = (size_t)(best - self);

			if (n >= sizeof(dir))
				n = sizeof(dir) - 1;
			memcpy(dir, self, n);
			dir[n] = '\0';
		}
		if (dir[0]) {
			_snprintf(cand, sizeof(cand), "%s\\RT-USB-real.dll",
				  dir);
			if (try_load(cand))
				goto done;
		}
	}

	/* 3) RT-USB-real.dll on the DLL search path */
	try_load("RT-USB-real.dll");

done:
	if (!g_real) {
		log_line("FATAL: cannot load real library (tried VCDS_PROXY_REAL, "
			 ".\\RT-USB-real.dll, search path); calls will fail");
	} else {
		char realpath[MAX_PATH];

		if (GetModuleFileNameA(g_real, realpath, MAX_PATH))
			log_line("init: real library loaded: %s", realpath);
		else
			log_line("init: real library loaded");
		resolve_exports();
	}
	g_ready = 1;
	LeaveCriticalSection(&g_init_cs);
}

/* ------------------------------------------------------------------ */
/* Handle table                                                        */
/* ------------------------------------------------------------------ */

static FT_HANDLE h_map(FT_HANDLE real)
{
	int i;
	FT_HANDLE proxy;

	for (i = 0; i < MAX_HANDLES; i++) {
		if (!g_h[i].used) {
			g_h[i].used = 1;
			g_h[i].real = real;
			proxy = (FT_HANDLE)(size_t)(PROXY_COOKIE + (unsigned)i);
			g_h[i].proxy = proxy;
			return proxy;
		}
	}
	log_line("WARN: handle table full; passing real handle through");
	return real;
}

static FT_HANDLE h_resolve(FT_HANDLE proxy)
{
	int i;

	for (i = 0; i < MAX_HANDLES; i++)
		if (g_h[i].used && g_h[i].proxy == proxy)
			return g_h[i].real;
	return proxy; /* unknown: pass through (defensive) */
}

static void h_unmap(FT_HANDLE proxy)
{
	int i;

	for (i = 0; i < MAX_HANDLES; i++) {
		if (g_h[i].used && g_h[i].proxy == proxy) {
			g_h[i].used = 0;
			return;
		}
	}
}

/* Log a missing-export warning at most once per name. */
static void warn_missing(const char *name)
{
	static unsigned char seen[256];
	unsigned h = ((unsigned char)name[0] * 31u +
		      (unsigned char)(name[1] ? name[1] : 0)) & 0xffu;

	if (seen[h])
		return;
	seen[h] = 1;
	warn_missing(name);
}

/* ------------------------------------------------------------------ */
/* Real export function pointers                                       */
/* ------------------------------------------------------------------ */

enum {
	FP_Open,
	FP_OpenEx,
	FP_Close,
	FP_Read,
	FP_Write,
	FP_IoCtl,
	FP_Purge,
	FP_ResetDevice,
	FP_ResetPort,
	FP_CyclePort,
	FP_SetBitMode,
	FP_SetBaudRate,
	FP_SetDataCharacteristics,
	FP_SetFlowControl,
	FP_SetDtr,
	FP_ClrDtr,
	FP_SetRts,
	FP_ClrRts,
	FP_GetModemStatus,
	FP_SetBreakOn,
	FP_SetBreakOff,
	FP_GetQueueStatus,
	FP_GetQueueStatusEx,
	FP_GetStatus,
	FP_ListDevices,
	FP_CreateDeviceInfoList,
	FP_GetDeviceInfoList,
	FP_GetDeviceInfoDetail,
	FP_GetDeviceInfo,
	FP_GetComPortNumber,
	FP_GetDriverVersion,
	FP_GetLibraryVersion,
	FP_GetBitMode,
	FP_GetLatencyTimer,
	FP_SetLatencyTimer,
	FP_GetEventStatus,
	FP_SetEventNotification,
	FP_SetChars,
	FP_SetTimeouts,
	FP_SetUSBParameters,
	FP_SetDivisor,
	FP_SetDeadmanTimeout,
	FP_SetWaitMask,
	FP_WaitOnMask,
	FP_SetResetPipeRetryCount,
	FP_EEPROM_Read,
	FP_EEPROM_Program,
	FP_EE_Read,
	FP_EE_ReadEx,
	FP_EE_Program,
	FP_EE_ProgramEx,
	FP_EE_UARead,
	FP_EE_UASize,
	FP_EE_UAWrite,
	FP_EE_ReadConfig,
	FP_EE_WriteConfig,
	FP_EE_ReadECC,
	FP_ReadEE,
	FP_WriteEE,
	FP_EraseEE,
	FP_Reload,
	FP_Rescan,
	FP_StopInTask,
	FP_RestartInTask,
	FP_ComPortIdle,
	FP_ComPortCancelIdle,
	FP_W32_CreateFile,
	FP_W32_CloseHandle,
	FP_W32_ReadFile,
	FP_W32_WriteFile,
	FP_W32_GetOverlappedResult,
	FP_W32_CancelIo,
	FP_W32_ClearCommBreak,
	FP_W32_ClearCommError,
	FP_W32_EscapeCommFunction,
	FP_W32_GetCommMask,
	FP_W32_GetCommModemStatus,
	FP_W32_GetCommState,
	FP_W32_GetCommTimeouts,
	FP_W32_GetLastError,
	FP_W32_PurgeComm,
	FP_W32_SetCommBreak,
	FP_W32_SetCommMask,
	FP_W32_SetCommState,
	FP_W32_SetCommTimeouts,
	FP_W32_SetupComm,
	FP_W32_WaitCommEvent,
	FP_COUNT
};

static void *g_fp[FP_COUNT];

static const char *const g_fp_name[FP_COUNT] = {
	[FP_Open] = "FT_Open",
	[FP_OpenEx] = "FT_OpenEx",
	[FP_Close] = "FT_Close",
	[FP_Read] = "FT_Read",
	[FP_Write] = "FT_Write",
	[FP_IoCtl] = "FT_IoCtl",
	[FP_Purge] = "FT_Purge",
	[FP_ResetDevice] = "FT_ResetDevice",
	[FP_ResetPort] = "FT_ResetPort",
	[FP_CyclePort] = "FT_CyclePort",
	[FP_SetBitMode] = "FT_SetBitMode",
	[FP_SetBaudRate] = "FT_SetBaudRate",
	[FP_SetDataCharacteristics] = "FT_SetDataCharacteristics",
	[FP_SetFlowControl] = "FT_SetFlowControl",
	[FP_SetDtr] = "FT_SetDtr",
	[FP_ClrDtr] = "FT_ClrDtr",
	[FP_SetRts] = "FT_SetRts",
	[FP_ClrRts] = "FT_ClrRts",
	[FP_GetModemStatus] = "FT_GetModemStatus",
	[FP_SetBreakOn] = "FT_SetBreakOn",
	[FP_SetBreakOff] = "FT_SetBreakOff",
	[FP_GetQueueStatus] = "FT_GetQueueStatus",
	[FP_GetQueueStatusEx] = "FT_GetQueueStatusEx",
	[FP_GetStatus] = "FT_GetStatus",
	[FP_ListDevices] = "FT_ListDevices",
	[FP_CreateDeviceInfoList] = "FT_CreateDeviceInfoList",
	[FP_GetDeviceInfoList] = "FT_GetDeviceInfoList",
	[FP_GetDeviceInfoDetail] = "FT_GetDeviceInfoDetail",
	[FP_GetDeviceInfo] = "FT_GetDeviceInfo",
	[FP_GetComPortNumber] = "FT_GetComPortNumber",
	[FP_GetDriverVersion] = "FT_GetDriverVersion",
	[FP_GetLibraryVersion] = "FT_GetLibraryVersion",
	[FP_GetBitMode] = "FT_GetBitMode",
	[FP_GetLatencyTimer] = "FT_GetLatencyTimer",
	[FP_SetLatencyTimer] = "FT_SetLatencyTimer",
	[FP_GetEventStatus] = "FT_GetEventStatus",
	[FP_SetEventNotification] = "FT_SetEventNotification",
	[FP_SetChars] = "FT_SetChars",
	[FP_SetTimeouts] = "FT_SetTimeouts",
	[FP_SetUSBParameters] = "FT_SetUSBParameters",
	[FP_SetDivisor] = "FT_SetDivisor",
	[FP_SetDeadmanTimeout] = "FT_SetDeadmanTimeout",
	[FP_SetWaitMask] = "FT_SetWaitMask",
	[FP_WaitOnMask] = "FT_WaitOnMask",
	[FP_SetResetPipeRetryCount] = "FT_SetResetPipeRetryCount",
	[FP_EEPROM_Read] = "FT_EEPROM_Read",
	[FP_EEPROM_Program] = "FT_EEPROM_Program",
	[FP_EE_Read] = "FT_EE_Read",
	[FP_EE_ReadEx] = "FT_EE_ReadEx",
	[FP_EE_Program] = "FT_EE_Program",
	[FP_EE_ProgramEx] = "FT_EE_ProgramEx",
	[FP_EE_UARead] = "FT_EE_UARead",
	[FP_EE_UASize] = "FT_EE_UASize",
	[FP_EE_UAWrite] = "FT_EE_UAWrite",
	[FP_EE_ReadConfig] = "FT_EE_ReadConfig",
	[FP_EE_WriteConfig] = "FT_EE_WriteConfig",
	[FP_EE_ReadECC] = "FT_EE_ReadECC",
	[FP_ReadEE] = "FT_ReadEE",
	[FP_WriteEE] = "FT_WriteEE",
	[FP_EraseEE] = "FT_EraseEE",
	[FP_Reload] = "FT_Reload",
	[FP_Rescan] = "FT_Rescan",
	[FP_StopInTask] = "FT_StopInTask",
	[FP_RestartInTask] = "FT_RestartInTask",
	[FP_ComPortIdle] = "FT_ComPortIdle",
	[FP_ComPortCancelIdle] = "FT_ComPortCancelIdle",
	[FP_W32_CreateFile] = "FT_W32_CreateFile",
	[FP_W32_CloseHandle] = "FT_W32_CloseHandle",
	[FP_W32_ReadFile] = "FT_W32_ReadFile",
	[FP_W32_WriteFile] = "FT_W32_WriteFile",
	[FP_W32_GetOverlappedResult] = "FT_W32_GetOverlappedResult",
	[FP_W32_CancelIo] = "FT_W32_CancelIo",
	[FP_W32_ClearCommBreak] = "FT_W32_ClearCommBreak",
	[FP_W32_ClearCommError] = "FT_W32_ClearCommError",
	[FP_W32_EscapeCommFunction] = "FT_W32_EscapeCommFunction",
	[FP_W32_GetCommMask] = "FT_W32_GetCommMask",
	[FP_W32_GetCommModemStatus] = "FT_W32_GetCommModemStatus",
	[FP_W32_GetCommState] = "FT_W32_GetCommState",
	[FP_W32_GetCommTimeouts] = "FT_W32_GetCommTimeouts",
	[FP_W32_GetLastError] = "FT_W32_GetLastError",
	[FP_W32_PurgeComm] = "FT_W32_PurgeComm",
	[FP_W32_SetCommBreak] = "FT_W32_SetCommBreak",
	[FP_W32_SetCommMask] = "FT_W32_SetCommMask",
	[FP_W32_SetCommState] = "FT_W32_SetCommState",
	[FP_W32_SetCommTimeouts] = "FT_W32_SetCommTimeouts",
	[FP_W32_SetupComm] = "FT_W32_SetupComm",
	[FP_W32_WaitCommEvent] = "FT_W32_WaitCommEvent",
};

static void resolve_exports(void)
{
	int i;

	for (i = 0; i < FP_COUNT; i++)
		g_fp[i] = (void *)GetProcAddress(g_real, g_fp_name[i]);
}

/* ------------------------------------------------------------------ */
/* Generic forwarder                                                   */
/* ------------------------------------------------------------------ */

#define F_H0 0x01u   /* arg0 is an FT_HANDLE: map before call */
#define F_H0CL 0x02u /* arg0 is an FT_HANDLE: map, unmap on success */

typedef FT_STATUS(WINAPI *fn0_t)(void);
typedef FT_STATUS(WINAPI *fn1_t)(DWORD);
typedef FT_STATUS(WINAPI *fn2_t)(DWORD, DWORD);
typedef FT_STATUS(WINAPI *fn3_t)(DWORD, DWORD, DWORD);
typedef FT_STATUS(WINAPI *fn4_t)(DWORD, DWORD, DWORD, DWORD);
typedef FT_STATUS(WINAPI *fn5_t)(DWORD, DWORD, DWORD, DWORD, DWORD);
typedef FT_STATUS(WINAPI *fn6_t)(DWORD, DWORD, DWORD, DWORD, DWORD, DWORD);
typedef FT_STATUS(WINAPI *fn7_t)(DWORD, DWORD, DWORD, DWORD, DWORD, DWORD,
				 DWORD);
typedef FT_STATUS(WINAPI *fn8_t)(DWORD, DWORD, DWORD, DWORD, DWORD, DWORD,
				 DWORD, DWORD);

static FT_STATUS fwd(const char *name, int fpidx, unsigned nargs,
		     unsigned flags, ...)
{
	va_list ap;
	DWORD a[8];
	FT_STATUS st;
	void *fp;
	unsigned i;

	ensure_init();
	fp = g_fp[fpidx];
	if (!fp) {
		warn_missing(name);
		return FT_INVALID_HANDLE;
	}

	va_start(ap, flags);
	for (i = 0; i < 8; i++)
		a[i] = i < nargs ? va_arg(ap, DWORD) : 0;
	va_end(ap);

	if (flags & F_H0)
		a[0] = (DWORD)(size_t)h_resolve((FT_HANDLE)(size_t)a[0]);

	log_line(">> %s a0=%08lx a1=%08lx a2=%08lx a3=%08lx a4=%08lx a5=%08lx "
		 "a6=%08lx a7=%08lx",
		 name, a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7]);

	switch (nargs) {
	case 0:
		st = ((fn0_t)fp)();
		break;
	case 1:
		st = ((fn1_t)fp)(a[0]);
		break;
	case 2:
		st = ((fn2_t)fp)(a[0], a[1]);
		break;
	case 3:
		st = ((fn3_t)fp)(a[0], a[1], a[2]);
		break;
	case 4:
		st = ((fn4_t)fp)(a[0], a[1], a[2], a[3]);
		break;
	case 5:
		st = ((fn5_t)fp)(a[0], a[1], a[2], a[3], a[4]);
		break;
	case 6:
		st = ((fn6_t)fp)(a[0], a[1], a[2], a[3], a[4], a[5]);
		break;
	case 7:
		st = ((fn7_t)fp)(a[0], a[1], a[2], a[3], a[4], a[5], a[6]);
		break;
	case 8:
		st = ((fn8_t)fp)(a[0], a[1], a[2], a[3], a[4], a[5], a[6],
				  a[7]);
		break;
	default:
		st = FT_INVALID_HANDLE;
		break;
	}

	log_line("<< %s status=%lu", name, st);

	if ((flags & F_H0CL) && st == FT_OK && a[0])
		h_unmap((FT_HANDLE)(size_t)a[0]);

	return st;
}

/* ------------------------------------------------------------------ */
/* Typed wrappers for the hot path                                     */
/* ------------------------------------------------------------------ */

typedef FT_STATUS(WINAPI *fn_open_t)(int, FT_HANDLE *);
typedef FT_STATUS(WINAPI *fn_close_t)(FT_HANDLE);
typedef FT_STATUS(WINAPI *fn_read_t)(FT_HANDLE, LPVOID, DWORD, LPDWORD);
typedef FT_STATUS(WINAPI *fn_write_t)(FT_HANDLE, LPVOID, DWORD, LPDWORD);
typedef FT_STATUS(WINAPI *fn_ioclt_t)(FT_HANDLE, ULONG, LPVOID, DWORD, LPVOID,
				      DWORD, LPDWORD);
typedef FT_STATUS(WINAPI *fn_purge_t)(FT_HANDLE, ULONG);
typedef FT_STATUS(WINAPI *fn_h1_t)(FT_HANDLE);
typedef FT_STATUS(WINAPI *fn_bitmode_t)(FT_HANDLE, unsigned char,
					unsigned char);
typedef FT_STATUS(WINAPI *fn_baud_t)(FT_HANDLE, ULONG);
typedef FT_STATUS(WINAPI *fn_dchars_t)(FT_HANDLE, unsigned char,
				       unsigned char, unsigned char);
typedef FT_STATUS(WINAPI *fn_flow_t)(FT_HANDLE, unsigned short,
				     unsigned char, unsigned char);
typedef FT_STATUS(WINAPI *fn_modem_t)(FT_HANDLE, unsigned char *);
typedef FT_STATUS(WINAPI *fn_qstatus_t)(FT_HANDLE, DWORD *);
typedef FT_STATUS(WINAPI *fn_status_t)(FT_HANDLE, DWORD *, DWORD *, DWORD *);
typedef FT_STATUS(WINAPI *fn_list_t)(PVOID, PVOID, DWORD);
typedef FT_STATUS(WINAPI *fn_cdil_t)(LPDWORD);
typedef FT_STATUS(WINAPI *fn_openex_t)(PVOID, DWORD, FT_HANDLE *);
typedef FT_STATUS(WINAPI *fn_did_t)(DWORD, LPDWORD, LPDWORD, LPDWORD, LPDWORD,
				    LPCHAR, LPCHAR, FT_HANDLE *);

#define HLOG(h) (unsigned long)(size_t)(h)

FT_STATUS WINAPI FT_Open(int deviceNumber, FT_HANDLE *pHandle)
{
	FT_STATUS st;
	FT_HANDLE real = NULL;

	ensure_init();
	if (!g_fp[FP_Open]) {
		warn_missing("FT_Open");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_Open dev=%d", deviceNumber);
	st = ((fn_open_t)g_fp[FP_Open])(deviceNumber, &real);
	if (st == FT_OK && real) {
		FT_HANDLE proxy = h_map(real);

		if (pHandle)
			*pHandle = proxy;
		log_line("<< FT_Open status=%lu h=%08lx real=%08lx", st,
			 HLOG(proxy), HLOG(real));
	} else {
		log_line("<< FT_Open status=%lu real=%08lx", st, HLOG(real));
	}
	return st;
}

FT_STATUS WINAPI FT_OpenEx(PVOID pvArg1, DWORD dwFlags, FT_HANDLE *pHandle)
{
	FT_STATUS st;
	FT_HANDLE real = NULL;

	ensure_init();
	if (!g_fp[FP_OpenEx]) {
		warn_missing("FT_OpenEx");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_OpenEx arg1=%08lx flags=%08lx", HLOG(pvArg1), dwFlags);
	st = ((fn_openex_t)g_fp[FP_OpenEx])(pvArg1, dwFlags, &real);
	if (st == FT_OK && real) {
		FT_HANDLE proxy = h_map(real);

		if (pHandle)
			*pHandle = proxy;
		log_line("<< FT_OpenEx status=%lu h=%08lx real=%08lx", st,
			 HLOG(proxy), HLOG(real));
	} else {
		log_line("<< FT_OpenEx status=%lu", st);
	}
	return st;
}

FT_STATUS WINAPI FT_Close(FT_HANDLE ftHandle)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);

	ensure_init();
	if (!g_fp[FP_Close]) {
		warn_missing("FT_Close");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_Close h=%08lx real=%08lx", HLOG(ftHandle), HLOG(real));
	st = ((fn_close_t)g_fp[FP_Close])(real);
	if (st == FT_OK)
		h_unmap(ftHandle);
	log_line("<< FT_Close status=%lu", st);
	return st;
}

FT_STATUS WINAPI FT_Read(FT_HANDLE ftHandle, LPVOID lpBuffer,
			 DWORD nBytesToRead, LPDWORD lpBytesReturned)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	DWORD got = 0;
	LPDWORD out = lpBytesReturned ? lpBytesReturned : &got;

	ensure_init();
	if (!g_fp[FP_Read]) {
		warn_missing("FT_Read");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_Read h=%08lx real=%08lx req=%lu", HLOG(ftHandle),
		 HLOG(real), (unsigned long)nBytesToRead);
	st = ((fn_read_t)g_fp[FP_Read])(real, lpBuffer, nBytesToRead, out);
	if (st == FT_OK && *out)
		log_hex_line(lpBuffer, *out, "<< FT_Read status=%lu got=%lu",
			     st, (unsigned long)*out);
	else
		log_line("<< FT_Read status=%lu got=%lu", st,
			 (unsigned long)*out);
	return st;
}

FT_STATUS WINAPI FT_Write(FT_HANDLE ftHandle, LPVOID lpBuffer,
			  DWORD nBytesToWrite, LPDWORD lpBytesReturned)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	DWORD done = 0;
	LPDWORD out = lpBytesReturned ? lpBytesReturned : &done;

	ensure_init();
	if (!g_fp[FP_Write]) {
		warn_missing("FT_Write");
		return FT_INVALID_HANDLE;
	}
	if (nBytesToWrite)
		log_hex_line(lpBuffer, nBytesToWrite,
			     ">> FT_Write h=%08lx real=%08lx size=%lu",
			     HLOG(ftHandle), HLOG(real),
			     (unsigned long)nBytesToWrite);
	else
		log_line(">> FT_Write h=%08lx real=%08lx size=%lu",
			 HLOG(ftHandle), HLOG(real),
			 (unsigned long)nBytesToWrite);
	st = ((fn_write_t)g_fp[FP_Write])(real, lpBuffer, nBytesToWrite, out);
	log_line("<< FT_Write status=%lu wrote=%lu", st,
		 (unsigned long)*out);
	return st;
}

FT_STATUS WINAPI FT_IoCtl(FT_HANDLE ftHandle, ULONG IoControlCode,
			  LPVOID lpInBuffer, DWORD nInBufferSize,
			  LPVOID lpOutBuffer, DWORD nOutBufferSize,
			  LPDWORD lpBytesReturned)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	DWORD ret = 0;
	LPDWORD out = lpBytesReturned ? lpBytesReturned : &ret;

	ensure_init();
	if (!g_fp[FP_IoCtl]) {
		warn_missing("FT_IoCtl");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_IoCtl h=%08lx real=%08lx ctl=%08lx in=%lu out_req=%lu",
		 HLOG(ftHandle), HLOG(real), (unsigned long)IoControlCode,
		 (unsigned long)nInBufferSize, (unsigned long)nOutBufferSize);
	if (nInBufferSize)
		log_hex_line(lpInBuffer, nInBufferSize, "   FT_IoCtl in");
	st = ((fn_ioclt_t)g_fp[FP_IoCtl])(real, IoControlCode, lpInBuffer,
					  nInBufferSize, lpOutBuffer,
					  nOutBufferSize, out);
	if (st == FT_OK && lpOutBuffer && *out)
		log_hex_line(lpOutBuffer, *out, "<< FT_IoCtl status=%lu ret=%lu out",
			     st, (unsigned long)*out);
	else
		log_line("<< FT_IoCtl status=%lu ret=%lu", st,
			 (unsigned long)*out);
	return st;
}

FT_STATUS WINAPI FT_Purge(FT_HANDLE ftHandle, ULONG mask)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);

	ensure_init();
	if (!g_fp[FP_Purge]) {
		warn_missing("FT_Purge");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_Purge h=%08lx real=%08lx mask=%08lx", HLOG(ftHandle),
		 HLOG(real), (unsigned long)mask);
	st = ((fn_purge_t)g_fp[FP_Purge])(real, mask);
	log_line("<< FT_Purge status=%lu", st);
	return st;
}

#define H1_WRAPPER(fname, fpidx)                                           \
	FT_STATUS WINAPI fname(FT_HANDLE ftHandle)                         \
	{                                                                  \
		FT_STATUS st;                                             \
		FT_HANDLE real = h_resolve(ftHandle);                      \
		ensure_init();                                             \
		if (!g_fp[fpidx]) {                                       \
			warn_missing(#fname); \
			return FT_INVALID_HANDLE;                          \
		}                                                          \
		log_line(">> " #fname " h=%08lx real=%08lx", HLOG(ftHandle), \
			 HLOG(real));                                      \
		st = ((fn_h1_t)g_fp[fpidx])(real);                         \
		log_line("<< " #fname " status=%lu", st);                 \
		return st;                                                 \
	}

H1_WRAPPER(FT_ResetDevice, FP_ResetDevice)
H1_WRAPPER(FT_ResetPort, FP_ResetPort)
H1_WRAPPER(FT_CyclePort, FP_CyclePort)
H1_WRAPPER(FT_SetDtr, FP_SetDtr)
H1_WRAPPER(FT_ClrDtr, FP_ClrDtr)
H1_WRAPPER(FT_SetRts, FP_SetRts)
H1_WRAPPER(FT_ClrRts, FP_ClrRts)
H1_WRAPPER(FT_SetBreakOn, FP_SetBreakOn)
H1_WRAPPER(FT_SetBreakOff, FP_SetBreakOff)

FT_STATUS WINAPI FT_SetBitMode(FT_HANDLE ftHandle, unsigned char mask,
			       unsigned char mode)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);

	ensure_init();
	if (!g_fp[FP_SetBitMode]) {
		warn_missing("FT_SetBitMode");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_SetBitMode h=%08lx real=%08lx mask=%02x mode=%02x",
		 HLOG(ftHandle), HLOG(real), mask, mode);
	st = ((fn_bitmode_t)g_fp[FP_SetBitMode])(real, mask, mode);
	log_line("<< FT_SetBitMode status=%lu", st);
	return st;
}

FT_STATUS WINAPI FT_SetBaudRate(FT_HANDLE ftHandle, ULONG baudRate)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);

	ensure_init();
	if (!g_fp[FP_SetBaudRate]) {
		warn_missing("FT_SetBaudRate");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_SetBaudRate h=%08lx real=%08lx baud=%lu",
		 HLOG(ftHandle), HLOG(real), (unsigned long)baudRate);
	st = ((fn_baud_t)g_fp[FP_SetBaudRate])(real, baudRate);
	log_line("<< FT_SetBaudRate status=%lu", st);
	return st;
}

FT_STATUS WINAPI FT_SetDataCharacteristics(FT_HANDLE ftHandle,
					   unsigned char dataBits,
					   unsigned char stopBits,
					   unsigned char parity)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);

	ensure_init();
	if (!g_fp[FP_SetDataCharacteristics]) {
		warn_missing("FT_SetDataCharacteristics");
		return FT_INVALID_HANDLE;
	}
	log_line(
	    ">> FT_SetDataCharacteristics h=%08lx real=%08lx bits=%02x stop=%02x "
	    "parity=%02x",
	    HLOG(ftHandle), HLOG(real), dataBits, stopBits, parity);
	st = ((fn_dchars_t)g_fp[FP_SetDataCharacteristics])(real, dataBits,
							    stopBits, parity);
	log_line("<< FT_SetDataCharacteristics status=%lu", st);
	return st;
}

FT_STATUS WINAPI FT_SetFlowControl(FT_HANDLE ftHandle, unsigned short
				   flowControl, unsigned char xOn,
				   unsigned char xOff)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);

	ensure_init();
	if (!g_fp[FP_SetFlowControl]) {
		warn_missing("FT_SetFlowControl");
		return FT_INVALID_HANDLE;
	}
	log_line(
	    ">> FT_SetFlowControl h=%08lx real=%08lx fc=%04x xon=%02x xoff=%02x",
	    HLOG(ftHandle), HLOG(real), flowControl, xOn, xOff);
	st = ((fn_flow_t)g_fp[FP_SetFlowControl])(real, flowControl, xOn,
						  xOff);
	log_line("<< FT_SetFlowControl status=%lu", st);
	return st;
}

FT_STATUS WINAPI FT_GetModemStatus(FT_HANDLE ftHandle,
				   unsigned char *pModemStatus)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	unsigned char ms = 0;
	unsigned char *out = pModemStatus ? pModemStatus : &ms;

	ensure_init();
	if (!g_fp[FP_GetModemStatus]) {
		warn_missing("FT_GetModemStatus");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_GetModemStatus h=%08lx real=%08lx", HLOG(ftHandle),
		 HLOG(real));
	st = ((fn_modem_t)g_fp[FP_GetModemStatus])(real, out);
	log_line("<< FT_GetModemStatus status=%lu modem=%02x", st, *out);
	return st;
}

FT_STATUS WINAPI FT_GetQueueStatus(FT_HANDLE ftHandle, DWORD *rxAmount)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	DWORD rx = 0;
	DWORD *out = rxAmount ? rxAmount : &rx;

	ensure_init();
	if (!g_fp[FP_GetQueueStatus]) {
		warn_missing("FT_GetQueueStatus");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_GetQueueStatus h=%08lx real=%08lx", HLOG(ftHandle),
		 HLOG(real));
	st = ((fn_qstatus_t)g_fp[FP_GetQueueStatus])(real, out);
	log_line("<< FT_GetQueueStatus status=%lu rx=%lu", st,
		 (unsigned long)*out);
	return st;
}

FT_STATUS WINAPI FT_GetQueueStatusEx(FT_HANDLE ftHandle, DWORD *rxAmount)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	DWORD rx = 0;
	DWORD *out = rxAmount ? rxAmount : &rx;

	ensure_init();
	if (!g_fp[FP_GetQueueStatusEx]) {
		warn_missing("FT_GetQueueStatusEx");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_GetQueueStatusEx h=%08lx real=%08lx", HLOG(ftHandle),
		 HLOG(real));
	st = ((fn_qstatus_t)g_fp[FP_GetQueueStatusEx])(real, out);
	log_line("<< FT_GetQueueStatusEx status=%lu rx=%lu", st,
		 (unsigned long)*out);
	return st;
}

FT_STATUS WINAPI FT_GetStatus(FT_HANDLE ftHandle, DWORD *rxAmount,
			      DWORD *txAmount, DWORD *eventStatus)
{
	FT_STATUS st;
	FT_HANDLE real = h_resolve(ftHandle);
	DWORD rx = 0, tx = 0, ev = 0;
	DWORD *orx = rxAmount ? rxAmount : &rx;
	DWORD *otx = txAmount ? txAmount : &tx;
	DWORD *oev = eventStatus ? eventStatus : &ev;

	ensure_init();
	if (!g_fp[FP_GetStatus]) {
		warn_missing("FT_GetStatus");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_GetStatus h=%08lx real=%08lx", HLOG(ftHandle),
		 HLOG(real));
	st = ((fn_status_t)g_fp[FP_GetStatus])(real, orx, otx, oev);
	log_line("<< FT_GetStatus status=%lu rx=%lu tx=%lu ev=%08lx", st,
		 (unsigned long)*orx, (unsigned long)*otx,
		 (unsigned long)*oev);
	return st;
}

#define FT_LIST_NUMBER_ONLY 0x80000000u

FT_STATUS WINAPI FT_ListDevices(PVOID pvArg1, PVOID pvArg2, DWORD flags)
{
	FT_STATUS st;

	ensure_init();
	if (!g_fp[FP_ListDevices]) {
		warn_missing("FT_ListDevices");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_ListDevices arg1=%08lx arg2=%08lx flags=%08lx",
		 HLOG(pvArg1), HLOG(pvArg2), flags);
	st = ((fn_list_t)g_fp[FP_ListDevices])(pvArg1, pvArg2, flags);
	if (st == FT_OK && (flags & FT_LIST_NUMBER_ONLY) && pvArg1)
		log_line("<< FT_ListDevices status=%lu count=%lu", st,
			 (unsigned long)*(DWORD *)pvArg1);
	else
		log_line("<< FT_ListDevices status=%lu", st);
	return st;
}

FT_STATUS WINAPI FT_CreateDeviceInfoList(LPDWORD lpdwNumDevs)
{
	FT_STATUS st;
	DWORD n = 0;
	DWORD *out = lpdwNumDevs ? lpdwNumDevs : &n;

	ensure_init();
	if (!g_fp[FP_CreateDeviceInfoList]) {
		warn_missing("FT_CreateDeviceInfoList");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_CreateDeviceInfoList");
	st = ((fn_cdil_t)g_fp[FP_CreateDeviceInfoList])(out);
	log_line("<< FT_CreateDeviceInfoList status=%lu numDevs=%lu", st,
		 (unsigned long)*out);
	return st;
}

FT_STATUS WINAPI FT_GetDeviceInfoDetail(DWORD dwIndex, LPDWORD lpdwFlags,
					LPDWORD lpdwType, LPDWORD lpdwID,
					LPDWORD lpdwLocId, LPCHAR lpSerialNumber,
					LPCHAR lpDescription,
					FT_HANDLE *pHandle)
{
	FT_STATUS st;
	FT_HANDLE real = NULL;

	ensure_init();
	if (!g_fp[FP_GetDeviceInfoDetail]) {
		warn_missing("FT_GetDeviceInfoDetail");
		return FT_INVALID_HANDLE;
	}
	log_line(">> FT_GetDeviceInfoDetail index=%lu", (unsigned long)dwIndex);
	st = ((fn_did_t)g_fp[FP_GetDeviceInfoDetail])(
	    dwIndex, lpdwFlags, lpdwType, lpdwID, lpdwLocId, lpSerialNumber,
	    lpDescription, &real);
	if (st == FT_OK && real && pHandle) {
		FT_HANDLE proxy = h_map(real);

		*pHandle = proxy;
		log_line("<< FT_GetDeviceInfoDetail status=%lu h=%08lx real=%08lx",
			 st, HLOG(proxy), HLOG(real));
	} else {
		log_line("<< FT_GetDeviceInfoDetail status=%lu", st);
	}
	return st;
}

/* ------------------------------------------------------------------ */
/* Generic (table-driven) exports                                      */
/* ------------------------------------------------------------------ */

/* On i386 __stdcall every D2XX argument is a 4-byte value (pointer,
 * integer, or promoted char/short), so a DWORD-parameter wrapper is
 * ABI-faithful for the whole export surface. The typed wrappers above
 * cover the hot path with meaningful names; these forward the rest
 * verbatim (arg0 handle-mapped where flagged). */

#define GEN0(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(void) { return fwd(#name, fpidx, 0, flags); }
#define GEN1(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0)                             \
	{                                                            \
		return fwd(#name, fpidx, 1, flags, a0);            \
	}
#define GEN2(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0, DWORD a1)                   \
	{                                                            \
		return fwd(#name, fpidx, 2, flags, a0, a1);        \
	}
#define GEN3(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0, DWORD a1, DWORD a2)         \
	{                                                            \
		return fwd(#name, fpidx, 3, flags, a0, a1, a2);    \
	}
#define GEN4(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0, DWORD a1, DWORD a2,         \
			      DWORD a3)                             \
	{                                                            \
		return fwd(#name, fpidx, 4, flags, a0, a1, a2, a3);\
	}
#define GEN5(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0, DWORD a1, DWORD a2,         \
			      DWORD a3, DWORD a4)                   \
	{                                                            \
		return fwd(#name, fpidx, 5, flags, a0, a1, a2, a3, a4);\
	}
#define GEN7(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0, DWORD a1, DWORD a2,         \
			      DWORD a3, DWORD a4, DWORD a5,         \
			      DWORD a6)                             \
	{                                                            \
		return fwd(#name, fpidx, 7, flags, a0, a1, a2, a3, a4, a5,\
			   a6);                                     \
	}
#define GEN8(name, fpidx, flags)                                    \
	FT_STATUS WINAPI name(DWORD a0, DWORD a1, DWORD a2,         \
			      DWORD a3, DWORD a4, DWORD a5,         \
			      DWORD a6, DWORD a7)                   \
	{                                                            \
		return fwd(#name, fpidx, 8, flags, a0, a1, a2, a3, a4, a5,\
			   a6, a7);                                 \
	}

/* no-handle functions */
GEN0(FT_Rescan, FP_Rescan, 0)
GEN0(FT_StopInTask, FP_StopInTask, 0)
GEN0(FT_RestartInTask, FP_RestartInTask, 0)
GEN1(FT_GetLibraryVersion, FP_GetLibraryVersion, 0)
GEN2(FT_Reload, FP_Reload, 0)

/* handle-taking, arg0 = FT_HANDLE */
GEN2(FT_GetBitMode, FP_GetBitMode, F_H0)
GEN2(FT_GetLatencyTimer, FP_GetLatencyTimer, F_H0)
GEN2(FT_SetLatencyTimer, FP_SetLatencyTimer, F_H0)
GEN2(FT_GetEventStatus, FP_GetEventStatus, F_H0)
GEN3(FT_SetEventNotification, FP_SetEventNotification, F_H0)
GEN5(FT_SetChars, FP_SetChars, F_H0)
GEN3(FT_SetTimeouts, FP_SetTimeouts, F_H0)
GEN3(FT_SetUSBParameters, FP_SetUSBParameters, F_H0)
GEN2(FT_SetDivisor, FP_SetDivisor, F_H0)
GEN2(FT_SetDeadmanTimeout, FP_SetDeadmanTimeout, F_H0)
GEN2(FT_SetWaitMask, FP_SetWaitMask, F_H0)
GEN3(FT_WaitOnMask, FP_WaitOnMask, F_H0)
GEN2(FT_SetResetPipeRetryCount, FP_SetResetPipeRetryCount, F_H0)
GEN1(FT_ComPortIdle, FP_ComPortIdle, F_H0)
GEN1(FT_ComPortCancelIdle, FP_ComPortCancelIdle, F_H0)
GEN3(FT_EEPROM_Read, FP_EEPROM_Read, F_H0)
GEN3(FT_EEPROM_Program, FP_EEPROM_Program, F_H0)
GEN2(FT_EE_Read, FP_EE_Read, F_H0)
GEN4(FT_EE_ReadEx, FP_EE_ReadEx, F_H0)
GEN2(FT_EE_Program, FP_EE_Program, F_H0)
GEN4(FT_EE_ProgramEx, FP_EE_ProgramEx, F_H0)
GEN4(FT_EE_UARead, FP_EE_UARead, F_H0)
GEN2(FT_EE_UASize, FP_EE_UASize, F_H0)
GEN3(FT_EE_UAWrite, FP_EE_UAWrite, F_H0)
GEN3(FT_EE_ReadConfig, FP_EE_ReadConfig, F_H0)
GEN3(FT_EE_WriteConfig, FP_EE_WriteConfig, F_H0)
GEN3(FT_EE_ReadECC, FP_EE_ReadECC, F_H0)
GEN4(FT_ReadEE, FP_ReadEE, F_H0)
GEN4(FT_WriteEE, FP_WriteEE, F_H0)
GEN1(FT_EraseEE, FP_EraseEE, F_H0)

/* enumeration / info */
GEN2(FT_GetDeviceInfoList, FP_GetDeviceInfoList, 0)
GEN7(FT_GetDeviceInfo, FP_GetDeviceInfo, F_H0)
GEN2(FT_GetComPortNumber, FP_GetComPortNumber, F_H0)
GEN2(FT_GetDriverVersion, FP_GetDriverVersion, F_H0)

/* W32 family */
GEN8(FT_W32_CreateFile, FP_W32_CreateFile, 0)
GEN1(FT_W32_CloseHandle, FP_W32_CloseHandle, F_H0CL)
GEN5(FT_W32_ReadFile, FP_W32_ReadFile, F_H0)
GEN5(FT_W32_WriteFile, FP_W32_WriteFile, F_H0)
GEN4(FT_W32_GetOverlappedResult, FP_W32_GetOverlappedResult, F_H0)
GEN2(FT_W32_CancelIo, FP_W32_CancelIo, F_H0)
GEN1(FT_W32_ClearCommBreak, FP_W32_ClearCommBreak, F_H0)
GEN3(FT_W32_ClearCommError, FP_W32_ClearCommError, F_H0)
GEN2(FT_W32_EscapeCommFunction, FP_W32_EscapeCommFunction, F_H0)
GEN2(FT_W32_GetCommMask, FP_W32_GetCommMask, F_H0)
GEN2(FT_W32_GetCommModemStatus, FP_W32_GetCommModemStatus, F_H0)
GEN2(FT_W32_GetCommState, FP_W32_GetCommState, F_H0)
GEN2(FT_W32_GetCommTimeouts, FP_W32_GetCommTimeouts, F_H0)
GEN1(FT_W32_GetLastError, FP_W32_GetLastError, F_H0)
GEN2(FT_W32_PurgeComm, FP_W32_PurgeComm, F_H0)
GEN1(FT_W32_SetCommBreak, FP_W32_SetCommBreak, F_H0)
GEN2(FT_W32_SetCommMask, FP_W32_SetCommMask, F_H0)
GEN2(FT_W32_SetCommState, FP_W32_SetCommState, F_H0)
GEN2(FT_W32_SetCommTimeouts, FP_W32_SetCommTimeouts, F_H0)
GEN3(FT_W32_SetupComm, FP_W32_SetupComm, F_H0)
GEN3(FT_W32_WaitCommEvent, FP_W32_WaitCommEvent, F_H0)

/* ------------------------------------------------------------------ */
/* DllMain                                                             */
/* ------------------------------------------------------------------ */

BOOL WINAPI DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved)
{
	(void)lpvReserved;

	switch (fdwReason) {
	case DLL_PROCESS_ATTACH:
		g_self = hinstDLL;
		InitializeCriticalSection(&g_cs);
		InitializeCriticalSection(&g_init_cs);
		DisableThreadLibraryCalls(hinstDLL);
		break;
	case DLL_PROCESS_DETACH:
		if (g_log && g_log != INVALID_HANDLE_VALUE) {
			FlushFileBuffers(g_log);
			CloseHandle(g_log);
			g_log = NULL;
		}
		DeleteCriticalSection(&g_cs);
		DeleteCriticalSection(&g_init_cs);
		break;
	default:
		break;
	}
	return TRUE;
}
