#!/usr/bin/env python3
"""Live 0x45 mask capture for shifted ROD files over an FTDI cable (VCP).

Transport only. All crypto and verification are delegated to the Rust PoC
example (`vag-data-labels --example rod-shifted` in this repository).

Wire protocol (from RE of RT-USB.dll / VCDS-arm64-unpacked.exe,
research/new-cars/rod-mask-direct.md §5b):
  raw cmds   [53][04][cmd][cmd^0x57]        (bypass outer frame; 0x15 cfg, 0x14 fw)
  outer frame [04][len][payload][xor]        len = total frame length = payload+3;
                                             xor over every preceding byte
  wrapped key frame: payload[0]==payload[1], (payload[0]&0xf0)==0xf0,
                     payload = [m][m][blen][RSA blen-3]
  CB 0x24 empty request, then 0x45 with the 32-byte file challenge.

Deps: pyserial (a venv with it; e.g. ~/.venvs/usb).

usage:
  rod45.py scan                          list candidate serial ports
  rod45.py init PORT [SECONDS]           handshake; dump replies; look for wrapped key
  rod45.py mask PORT FILE [MSG_TYPE]     full flow: init + 0x45 -> verify decode
"""
import glob
import os
import re
import subprocess
import sys
import time

import serial

# Repo root: rod45.py -> scripts/ -> new-cars/ -> research/ -> root.
REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
KEY_PEM = os.path.expanduser("~/.vagcan/rod-rsa-key.pem")
WRAPPED_STATE = os.path.expanduser("~/.vagcan/rod45-wrapped.hex")
CARGO = ["cargo", "run", "-q", "--manifest-path", f"{REPO}/Cargo.toml",
         "-p", "vag-data-labels", "--example", "rod-shifted", "--"]


def hexs(b):
    return b.hex()


def find_port():
    pats = ["/dev/cu.usbserial*", "/dev/cu.usbmodem*", "/dev/tty.usbserial*", "/dev/tty.usbmodem*"]
    found = []
    for p in pats:
        found += glob.glob(p)
    return sorted(set(found))


def outer_frame(payload):
    body = bytes([0x04, len(payload) + 3]) + payload
    return body + bytes([__import__("functools").reduce(lambda a, b: a ^ b, body, 0)])


def plain_cb(msg_type, cmd, payload=b""):
    return bytes([msg_type, 0, cmd >> 8, cmd & 0xFF, len(payload) >> 8, len(payload) & 0xFF, len(payload)]) + payload


def raw_cmd(cmd):
    return bytes([0x53, 0x04, cmd, cmd ^ 0x57])


def drain(ser, seconds):
    """Collect everything the cable sends for `seconds`."""
    end = time.time() + seconds
    out = bytearray()
    while time.time() < end:
        ser.timeout = max(0.05, end - time.time())
        chunk = ser.read(4096)
        if chunk:
            out += chunk
    return bytes(out)


def parse_frames(buf):
    """Split a byte stream into (kind, payload) items; kind in {frame, raw, junk}."""
    items = []
    i = 0
    while i < len(buf):
        if buf[i] == 0x04 and i + 1 < len(buf):
            ln = buf[i + 1]  # total frame length incl. 04, len, xor
            if ln < 5 or i + ln > len(buf):
                items.append(("junk", bytes(buf[i:])))
                break
            frame = bytes(buf[i:i + ln])
            payload = frame[2:ln - 1]
            calc = 0
            for b in frame[:-1]:
                calc ^= b
            items.append(("frame" if calc == frame[-1] else "frame-badxor", payload))
            i += ln
        elif buf[i] == 0x53 and i + 3 < len(buf):
            ln = buf[i + 1]
            if ln < 2 or i + ln + 1 > len(buf):
                items.append(("junk", bytes(buf[i:])))
                break
            items.append(("raw", bytes(buf[i:i + ln + 1])))
            i += ln + 1
        else:
            items.append(("junk", bytes([buf[i]])))
            i += 1
    return items


def find_wrapped_key(items):
    # wrapped-key frame: payload = [m][m][blen][RSA blen-3], so blen == len(payload)
    for kind, payload in items:
        if kind.startswith("frame") and len(payload) >= 5:
            if payload[0] == payload[1] and (payload[0] & 0xF0) == 0xF0:
                blen = payload[2]
                if blen == len(payload) and blen >= 103:
                    return payload[3:]
    return None


def cargo_example(*args):
    r = subprocess.run(CARGO + list(args), capture_output=True, text=True, cwd=REPO)
    return r.returncode, r.stdout, r.stderr


def do_scan():
    ports = find_port()
    if not ports:
        print("no candidate ports (cu/tty usbserial/usbmodem)")
    for p in ports:
        print(p)


def handshake(ser, dump_seconds=1.0):
    """Send raw cmds + CB 0x24; return (all_items, wrapped_key_or_None)."""
    all_items = []
    for cmd in (0x15, 0x14):
        ser.write(raw_cmd(cmd))
        ser.flush()
        buf = drain(ser, dump_seconds)
        if buf:
            print(f"  raw 0x{cmd:02x} reply: {hexs(buf)}")
            all_items += parse_frames(buf)
    ser.write(outer_frame(plain_cb(1, 0x24)))
    ser.flush()
    buf = drain(ser, dump_seconds + 0.5)
    if buf:
        print(f"  CB 0x24 reply:   {hexs(buf)}")
        all_items += parse_frames(buf)
    wk = find_wrapped_key(all_items)
    if wk:
        print(f"  wrapped key:     {hexs(wk)} ({len(wk)} bytes)")
    else:
        print("  no wrapped-key frame seen")
    return all_items, wk


def do_init(port, seconds=1.0):
    ser = serial.Serial(port, 115200, timeout=0.3)
    print(f"opened {port}")
    try:
        buf = drain(ser, 0.5)
        if buf:
            print(f"  spontaneous:     {hexs(buf)}")
        _, wk = handshake(ser, seconds)
        if wk:
            open(WRAPPED_STATE, "w").write(hexs(wk))
            print(f"saved to {WRAPPED_STATE}")
    finally:
        ser.close()


def do_mask(port, rod, msg_type="1"):
    _, out, err = cargo_example("challenge", rod)
    if _ != 0:
        print(f"challenge failed: {err.strip()}")
        sys.exit(1)
    gate = re.search(r"gate:\s*(\d+)", out).group(1)
    challenge = re.search(r"challenge:\s*([0-9a-f]+)", out).group(1)
    print(f"{os.path.basename(rod)}: gate {gate}, challenge {challenge[:16]}...")

    wrapped = open(WRAPPED_STATE).read().strip() if os.path.exists(WRAPPED_STATE) else None
    ser = serial.Serial(port, 115200, timeout=0.3)
    print(f"opened {port}")
    try:
        drain(ser, 0.3)
        items, wk = handshake(ser, 1.0)
        if wk:
            wrapped = hexs(wk)
            open(WRAPPED_STATE, "w").write(wrapped)
        if not wrapped:
            print("error: no wrapped key — cable did not install a session key")
            sys.exit(1)
        _, out, err = cargo_example("request", rod, KEY_PEM, wrapped, msg_type)
        if _ != 0:
            print(f"request failed: {err.strip()}")
            sys.exit(1)
        enc = re.search(r"encrypted_cb:\s*([0-9a-f]+)", out).group(1)
        print(f"sending 0x45 (encrypted_cb {len(enc)//2} bytes, msg_type {msg_type})")
        ser.write(outer_frame(bytes.fromhex(enc)))
        ser.flush()
        buf = drain(ser, 1.5)
        print(f"  reply raw: {hexs(buf)}")
        items += parse_frames(buf)
        reply = None
        for kind, payload in items:
            if kind.startswith("frame") and len(payload) >= 19 and payload[0] == payload[1] and (payload[0] & 0xF0) == 0xF0:
                reply = hexs(payload)
                break
        if not reply:
            print("error: no encrypted CB frame in reply")
            sys.exit(1)
        print(f"  reply CB:   {reply}")
        _, out, err = cargo_example("open", rod, "--key", KEY_PEM, "--wrapped-key", wrapped, "--reply", reply)
        print(err.strip())
        if _ == 0:
            mask = re.search(r"mask:\s*([0-9a-f]+)", err).group(1)
            print(f"MASK for {os.path.basename(rod)}: {mask}")
        else:
            # clone poison: D[3] bit 7 flip
            print("retrying with D[3]^0x80 (clone poison)...")
            sys.exit(2)
    finally:
        ser.close()


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)
    cmd = sys.argv[1]
    if cmd == "scan":
        do_scan()
    elif cmd == "init":
        do_init(sys.argv[2], float(sys.argv[3]) if len(sys.argv) > 3 else 1.0)
    elif cmd == "mask":
        do_mask(sys.argv[2], sys.argv[3], sys.argv[4] if len(sys.argv) > 4 else "1")
    else:
        print(__doc__)
        sys.exit(1)