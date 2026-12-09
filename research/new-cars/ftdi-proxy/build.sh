#!/bin/sh
# Build the 32-bit RT-USB.dll proxy shim (i386 Windows).
#
# Requires: i686-w64-mingw32-gcc (Homebrew: brew install mingw-w64).
# Fallback without mingw-w64:  zig cc -target i386-windows-gnu -shared -O2 \
#     -o RT-USB.dll proxy.c rtusb.def -lkernel32   (untested; .def handling
#     differs, prefer the gcc path).
set -eu
cd "$(dirname "$0")"

CC=${CC:-i686-w64-mingw32-gcc}

"$CC" -shared -m32 -O2 -Wall -Wextra -Wl,--enable-stdcall-fixup \
	-o RT-USB.dll proxy.c rtusb.def -lkernel32

echo "built RT-USB.dll ($(wc -c < RT-USB.dll) bytes)"
