# RT-USB.dll proxy shim (FTDI D2XX traffic logger)

A 32-bit drop-in `RT-USB.dll` that sits between VCDS.exe and the real
FTDI D2XX library and logs **every** `FT_*` call (handles, sizes, full
payload hex, ms timestamps) to a file. Purpose: capture the cable wire on
Windows ARM64, where USBPcap (a kernel filter driver) does not load.

The real `RT-USB.dll` is a rebranded stock FTDI D2XX v2.10 (internal name
`FTD2XX.dll`, 87 named `FT_*` exports, no protocol logic — see
`research/new-cars/rod-mask-direct.md` §5b). This proxy mirrors the whole
export surface: `FT_Read` returns the real bytes unchanged; all arguments
are forwarded verbatim. It is a mirror, not a filter.

## Files

| file | what |
| --- | --- |
| `proxy.c` | the shim (handle table, logger, all 87 exports) |
| `rtusb.def` | export list: same names + ordinals as the real DLL |
| `build.sh` | reproducible build (no network) |

## Wiring on Windows

1. Rename the real library:
   `C:\Ross-Tech\VCDS-RUS\RT-USB.dll` -> `RT-USB-real.dll`
2. Copy the built `RT-USB.dll` (this directory) into `C:\Ross-Tech\VCDS-RUS\`.
3. Run VCDS as usual. The proxy loads `RT-USB-real.dll` from its own folder
   and writes `rtusb-proxy.log` next to itself.
4. Inspect the log: every call appears as a `>>` line (arguments, flushed
   before the call, so it survives an app crash) and a `<<` line (status,
   returned bytes; `FT_Read`/`FT_Write`/`FT_IoCtl` payloads as hex).

Environment variables (both optional):

| variable | effect |
| --- | --- |
| `VCDS_PROXY_REAL` | absolute path to the real library (skips the search) |
| `VCDS_PROXY_LOG` | log file path (default: `rtusb-proxy.log` next to the proxy) |

Real-library resolution order: `VCDS_PROXY_REAL` -> `RT-USB-real.dll` next
to the proxy -> `RT-USB-real.dll` on the DLL search path. If none loads,
every call logs a warning and returns `FT_INVALID_HANDLE` (the app does not
crash).

## Rebuild

```sh
./build.sh        # i686-w64-mingw32-gcc, -Wall -Wextra, clean
```

Requires `brew install mingw-w64`. The `.def` was generated from the real
DLL's export table; regenerate with:

```sh
i686-w64-mingw32-objdump -p RT-USB-real.dll   # [Ordinal/Name Pointer] Table
```

## Caveats

- **Cracked builds:** `vcds_hook.dll` (the VCDS-RUS crack shim,
  `research/.archive/clone-crypto.md` §3.4) may sit above this proxy in the
  chain: `VCDS.exe -> vcds_hook.dll -> RT-USB.dll (proxy) -> RT-USB-real.dll`.
  That is fine and expected — the hook forwards `FT_*` downward, so the log
  still sees the full wire.
- The real DLL exports one extra **unnamed** ordinal (74, between
  `FT_SetDeadmanTimeout` 73 and `FT_W32_GetCommMask` 77). It has no name,
  is unreachable via `GetProcAddress` by name, and is therefore not
  forwarded; the proxy exports exactly the 87 named `FT_*` functions with
  identical names and ordinals.
- Handles: `FT_Open`/`FT_OpenEx`/`FT_GetDeviceInfoDetail`/`FT_W32_CloseHandle`
  go through a defensive proxy-handle table (cookie `0x5052xxxx`). Unknown
  handles are passed through unchanged, so nothing can break on a handle the
  table does not know.
- Logging is append-only and flushed per call; a failing logger never
  crashes the app.
