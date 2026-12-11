# The shifted-`.rod` mask over a genuine interface — direct-path PoC

**2026-10-25; crypto corrections and PoC 2026-10-26; cable transport RE 2026-12-07; live clone
bring-up 2026-12-09.** Target:
`research/.archive/clb-crack/bin/VCDS-arm64-unpacked.exe` (PE ARM64, ImageBase
`0x140000000`, sha256 `db94f060…07eab57`), static reference notes.
Companion to `labels.md` §1.3 and `research/.archive/labels/tttext2.md` §3.3b.

No genuine interface or car was used. The evidence below is static observation of the shipped
binary, synthetic protocol tests and offline decoding of a real ROD. It is not a live-link claim.

---

## 0. Verdict up front

| question | answer | confidence |
|---|---|---|
| Is per-file mask `D` derivable from the ROD alone? | **No.** It is the interface's keyed reply to a `0x45` challenge. | certain |
| Is the direct path blocked by an unreversed custom re-key? | **No.** This build installs the session key through RSA-1024 **OAEP-SHA256**, and the encrypted CB body uses **AES-256-CBC**. | high (static) |
| Is there a second old-scheme key-install branch? | **No.** The sole AES-256 set-key routine `FUN_14007b140` has one caller, the RSA install path. | high (xref) |
| Is the PoC implemented? | **Yes.** The existing ROD parser accepts a mask directly; an example builds/decrypts CB blocks and unwraps a local RSA key. | measured |
| What remains unknown? | The genuine cable's live init (wrapped-key trigger, initial `msg_type`) and whether the clone answers `0x45` at all. The outer USB framing is resolved statically (§5b); the connected clone is identified but silent on the bench, pending an OBD-power experiment (§5c). The empty OAEP label also remains to be confirmed against a live vector. | — |

| Why does the official VCDS-en 25.12 reject the clone? | **Beta policy:** the beta supports only HEX-NET/HEX-V2 and names "Ross-Tech HEX-USB" legacy; release versions restore legacy. Not crypto, not identity, not the crack. | certain (Port Test text) |
| Why is the clone invisible to VCDS Release 26.9? | **The ARM64 native build is HID-only** (imports HID.DLL+SETUPAPI, no ftd2xx/RT-USB in the package); the clone has no HID interface. Not a driver or Prism gap. | certain (imports + release notes) |

This does not change the project answer in `labels.md` §1.3: ODIS remains the practical route for
shifted units. It removes the earlier, incorrect claim that the direct route is blocked by an
unreversed cipher.

---

## 1. Mask and `0x45` challenge

From `tttext2.md` §3.3b, confirmed against this binary:

- An eight-digit first field in `[CMP]` is the shifted-file gate `G`. Every section except `[CMP]`
  carries one eight-byte XOR value `D` on its first-block IV.
- The file's uppercase stem (last path component, cut at the first dot) gives a name hash `h`:
  start with `h = stem[0]`, then for every character `h = (T[0] + (c ^ h)) & 0xff`, where `T` is
  the existing `rod_ks.bin` table.
- For `i = 0..31`, the challenge is:

  ```text
  c[i] = low8(G >> (T[1+i] >> 3))
  if c[i] == 0:
      c[i] = T[(i + (h >> 1 if i is even else h)) & 0xff]
  ```

  The ARM64 instruction is a 32-bit arithmetic shift. It equals a logical shift for the positive
  eight-digit gates accepted here.
- The challenge is CB command `0x45` with a 32-byte payload. The reply must have the same command
  and payload length. `D[j] = reply[31-j]` for `j = 0..7`: the last eight payload bytes, reversed.

Addresses (absolute VMAs; runtime offset = VMA − `0x140000000`):

| what | VMA | note |
|---|---|---|
| `0x45` challenge/reply routine | `0x140073df8` | all 32 challenge bytes, send, reply and mask extraction |
| gate `G` | `0x15148f6e0` | `G > 999999` selects the shifted path |
| mask `D` | `0x15148f724` | eight cleartext bytes after the reply |
| challenge table `T` | `0x140171730` | the bytes in `rod_ks.bin` |
| CB message builder | `0x14006b640` | header and payload chunks |

The clone-poison from `tttext2.md` §3.3b is also present: interface type
`DAT_1405e8108 == 0x1236` can flip bit 7 of `D[3]` (`DAT_15148f727`). The PoC does not reproduce
that clone-specific corruption.

The runtime-capture alternative is unchanged: read the eight bytes at runtime offset `0x1148f724`
after VCDS opens the file. That is the recurring capture campaign described in `labels.md` §1.3(c).

---

## 2. CB framing and AES-256-CBC

A plaintext single-chunk CB message is:

```text
[msg_type][00][command:be16][total_payload_len:be16][chunk_len:u8][payload]
```

The builder at `0x14006b640` permits at most `0xdb = 219` payload bytes in a chunk. A `0x45`
request or reply needs only one chunk.

Sender `FUN_14006cef0` branches on the cipher-active flag at `cable+0x5cd0`. With encryption on,
`FUN_140073160` produces an encrypted CB block:

```text
body       = zero_pad_to_16(plain_cb[2..])
cid        = (msg_type + 1) & 0x0f
ciphertext = AES-256-CBC-ENC(K, IV_TABLE[cid], body)
wire_cb    = [msg_type|0xf0][msg_type|0xf0] || ciphertext || xor_all_previous_bytes
```

The IV is reset for every call. This is CBC over the original CB bytes from offset 2, **not** the
`AES256_ECB(K, IV) XOR plaintext` keystream described in the first version of this note. Decryption
at `0x1400730d0` is ordinary CBC decryption.

| what | VMA |
|---|---|
| encrypted sender | `0x14006cef0` |
| channel selection | `0x140073150` |
| AES-CBC encrypt wrapper / implementation | `0x140073160` → `0x14007afd0` |
| AES-CBC decrypt wrapper / implementation | `0x1400730d0` → `0x14007aeb0` |
| 16 × 16-byte IV table | `0x140171d30` |

The PoC consumes and produces exactly these encrypted CB blocks, including their final XOR byte.
It deliberately does **not** add an outer `[04][len]…[xor]` transport frame: the outer
length/copy logic is ambiguous, and this project has no verified genuine-interface USB transport.

---

## 3. Session-key install: RSA-OAEP-SHA256

Received blocks are dispatched by `FUN_14006d6c8`. A `0xf0`-marked block received while the cipher
is off goes to `FUN_140072ec0`; once encryption is active, the equivalent block goes to the normal
decrypt path. Thus the wrapped key arrives before the session cipher turns on.

`FUN_140072ec0` passes `block+3` to `FUN_14007ce68`, then installs the recovered 32-byte `K` through
`FUN_14007b140` and sets `cable+0x5cd0`. The wrapped RSA block is 128 bytes. The PoC takes those
128 bytes separately, not a guessed outer packet containing them.

`FUN_14007c858` performs OAEP decoding: masked seed and masked DB, two MGF1 operations, `lHash`,
the zero run and the `01` separator. It is **not PKCS#1 v1.5**. The hash selector at `0x14007b270`
resolves `"sha256"`, so the PoC uses:

```text
K = RSA1024-OAEP-decrypt(private_key, wrapped_key)
OAEP hash = SHA-256
MGF1 hash = SHA-256
OAEP label = empty (pending confirmation against a genuine capture)
```

If a genuine exchange fails while RSA and AES known-answer tests pass, the OAEP label arguments
are the first protocol parameter to revisit.

### 3.1 Local private key, not a committed secret

The binary carries a 609-byte DER `RSAPrivateKey` at **`0x140171a30`**, loaded by `FUN_140073248`.
Its modulus begins `d32e7bbc…`; the existing extractor is
`research/.archive/clb-crack/extract_rsa_key.py` (not a `scripts/` subdirectory).

The PoC accepts a local PKCS#1 or PKCS#8 PEM and requires RSA-1024. It does not embed that key,
print the unwrapped session key, or write keys/masks into the checkout. Tests generate their own
synthetic RSA key.

---

## 4. Implemented PoC

**Not on `master`.** The code below lives on the branch `feat/rod-shifted-poc` (`d44360cd`,
`779ac404`), with its e2e case `tests/e2e/vcds-only/rod-mask.md`. Only this note and `labels.md`
were brought to `master` (2026-11-07); the paths and commands in §4–§5 work on that branch.

The implementation is in the existing parser, not a parallel ROD implementation:

- `crates/data/vag-data-labels/src/rod/mod.rs` — `decode_rod_with_mask(data, file, mask)`, reusing
  the existing framing, name-derived IV, TEA-CBC and zlib paths. No key search or cache is needed.
- `crates/data/vag-data-labels/src/rod/shifted.rs` — eight-digit gate parsing, filename hash,
  challenge construction and reply-mask extraction.
- `crates/data/vag-data-labels/examples/rod-shifted.rs` — RSA/AES/CB offline driver. Crypto crates
  are dev-dependencies only; the product CLI is unchanged.

With `ROD` set to the file path:

```bash
cargo run -p vag-data-labels --example rod-shifted -- challenge "$ROD"
cargo run -p vag-data-labels --example rod-shifted -- request "$ROD" KEY.pem WRAPPED_KEY_HEX 3
cargo run -p vag-data-labels --example rod-shifted -- open "$ROD" --mask MASK_HEX
cargo run -p vag-data-labels --example rod-shifted -- open "$ROD" \
  --key KEY.pem --wrapped-key WRAPPED_KEY_HEX --reply ENCRYPTED_CB_HEX
```

`request` prints the gate, challenge, cid and encrypted CB request. `open --reply` validates the
checksum, lengths, command and zero padding before applying the recovered mask. Section status and
lengths go to stderr; decoded text goes to stdout. `MSG_TYPE` is restricted to `0..=15`, and the
reply parser intentionally supports only a single 32-byte `0x45` chunk.

---

## 5. Verification performed

Synthetic checks:

- known-answer 32-byte challenge, gate rejection and mask reversal in the parser tests;
- direct decoding of a synthetic shifted ROD by mask, with `[CMP]` unmasked and no cache/search;
- wrong-mask refusal for compressed sections;
- AES-256-CBC against NIST SP 800-38A (`f58c4c04…` first-block vector);
- synthetic RSA-OAEP-SHA256 roundtrip, tamper refusal, PKCS#1/PKCS#8 PEM parsing;
- encrypted CB roundtrip, emulated `0x45` reply, checksum and nonzero-padding refusal;
- `cargo clippy -p vag-data-labels --all-targets -- -D warnings` passes.

Real-file check without another brute-force run: `tttext2.md` §4.1 had already recovered
`iv[3..8] = b1 a4 81 5c a3` for `EV_HCP4Contr2OBDAU41X_BY64.rod [FFMUX]`, with anchor `0x4d`.
Combining that saved result with the name-derived IV gives the file's full mask locally.

Both `open --mask` and the complete `request` / emulated `open --reply` path were run against the
real local file. An independent Python/LibreSSL oracle generated the challenge, synthetic RSA-OAEP
input and AES-CBC reply; its challenge and encrypted request matched the Rust output byte for byte.
All sections opened at their declared lengths:

| section | decoded | bytes |
|---|---|---:|
| `CMP` | TEA | 54 |
| `ADP` | zlib | 968 |
| `INC` | TEA | 84 |
| `DTC` | zlib | 20,966 |
| `FFMUX` | zlib | 55,121 |
| `MWB` | zlib | 16,115 |
| `SLV` | TEA | 13 |
| `XPL` | TEA | 22 |

A one-byte change to the mask leaves every compressed section `Undecodable`, as intended.

These are offline protocol checks, not evidence that a physical cable was contacted.

---

## 5a. Live capture plan — debugger first (not yet performed)

The first hardware experiment needs neither USB decryption nor RSA. With the interface connected to
the computer, let VCDS make the `0x45` request and read the resulting eight-byte `D` from its process.
This validates one file, not a whole platform or corpus. For a 2021+ test, choose an `SK38`/`SK38P`
ROD; SK37X is Octavia III and is not evidence for the newer platform. No car is needed if VCDS opens
the ROD offline. If the UI loads it only while connecting to a unit, that step needs a stationary car,
not an identifier sweep.

These offsets apply only to the ARM64 26.3 build identified above. Another build or architecture first
needs its offsets re-derived. The commands below run in the PoC branch/worktree named in §4,
not on `master`.

1. **Choose and fingerprint one target.** Pick a shifted `SK38`/`SK38P` file with a compressed `MWB`
   or `DTC` section from the same VCDS installation that will be debugged. Use a local copy with an
   unchanged basename, retain its SHA-256 and compute its expected gate and challenge:

   ```bash
   cd .worktrees/rod-shifted
   ROD=/path/to/target_SK38.rod
   shasum -a 256 "$ROD"
   cargo run -p vag-data-labels --example rod-shifted -- challenge "$ROD"
   ```

   The command must print an eight-digit `gate` and a 32-byte `challenge`. A six-digit gate identifies
   a classic file, not a shifted target.

2. **Attach to VCDS and resolve ASLR.** Attach the debugger in the environment running VCDS and find
   the loaded module's base `B`. The relevant addresses are:

   | what | runtime address |
   |---|---|
   | gate `G`, little-endian `uint32` | `B + 0x1148f6e0` |
   | mask `D`, eight bytes | `B + 0x1148f724` |
   | `0x45` challenge/reply routine | `B + 0x73df8` |

   In WinDbg, for example, replace `B` with its numeric value and set a write watchpoint on `D`; the
   second breakpoint confirms entry into the `0x45` exchange:

   ```text
   ba w8 B+0x1148f724
   bp B+0x73df8
   ```

3. **Open the selected ROD once in VCDS.** Opening a file first clears `G` and `D`, so the initial
   zeroing is not the capture. Continue through the `0x45` exchange and stop on the write after the
   interface's reply. Read the values with:

   ```text
   dd B+0x1148f6e0 L1
   db B+0x1148f724 L8
   ```

   Check that `G` equals the target's gate (the debugger displays hex; the PoC prints decimal) and that
   the capture belongs to the selected file. Copy the eight `D` bytes in memory order, **without
   reversing them**. Reversal applies to the last eight bytes of the raw `0x45` reply, not to the
   already extracted global `D`. Record the VCDS build, interface type, filename, file SHA-256, gate
   and mask locally. Reopen the same file and require the mask to reproduce.

4. **Validate the capture offline.** Pass the captured bytes directly to the existing decoder:

   ```bash
   cargo run -p vag-data-labels --example rod-shifted -- \
     open "$ROD" --mask MASK_HEX
   ```

   Success means a zero exit status, every section reports `Tea` or `Zlib`, and every compressed section
   inflates to its declared length. If that fails, check the VCDS build, exact filename and file hash,
   gate, and capture timing. Interface type `0x1236` also needs the clone-poison caveat from §1: VCDS
   can flip bit 7 of `D[3]`, so such a capture is not automatically the clean mask.

5. **Scale only after a modern-file success.** Automate capture for the required files, keyed by VCDS
   release, filename and file hash, and keep the resulting mask cache under `~/.vagcan`. A mask is not
   universal: it belongs to one file and data release. Capturing the genuine interface's USB init and
   `0x45` traffic for a VCDS-independent transport remains a separate stage (§6).

---

## 5b. The cable transport — resolved from `RT-USB.dll` (static RE, 2026-12-07)

`RT-USB.dll` (`research/.archive/clb-crack/bin/`) is a rebranded FTDI D2XX v2.10 library: its export
table is named `FTD2XX.dll`, its PDB is `d2xxdll\Release\FTD2XX.pdb`, and its versioninfo reads
"RT-USB library" 3.02.08 / "RossTech USB Drivers" 2.10.00.1. It exports 88 `FT_*` functions and
contains **no VCDS protocol code** — no framing, no init, no crypto. The cable behind it is an FTDI
FT232B (`USB\VID_0403&PID_6001` is a decisive string), so on macOS it appears as a native VCP
(`/dev/cu.usbserial-*`) with no driver. The arm64 26.3 build dropped D2XX and talks HID directly
(VID `0403`, PID `A00F`, fallback `A0CB`) — which is why the clone works only with VCDS-RUS 24.7:
26.3 looks for an HID interface the FT232B does not present.

**Correction (2026-12-09).** The cable physically connected for this project is not an FT232B
`6001`: it is an `0403:FA24` "Ross-Tech HEX-USB" clone (FT232R) with no macOS VCP, speaking the
old S/M framing seen in the Windows captures (§5c). The `04`-frame transport below was read from
the 26.3 arm64 build and belongs to the new genuine interface; driving this clone with it requires
the capture-based framing instead.

The protocol the app layer speaks over that serial link (offsets are in the arm64 26.3 build):

- **Raw commands** bypass the outer frame: `[53][04][cmd][cmd^0x57]` — `0x15` cfg byte, `0x14`
  firmware/version, `0xE2` serial+IP; the reply is `[len][cmd-echo][payload…]`.
- **Outer frame:** `[04][len][payload][xor]`, where `len` is the total frame length (`payload+3`)
  and `xor` covers every preceding byte including `04` and `len`. RX verifies XOR(whole frame)==0.
- **CB layer:** `[msg_type][00][cmd:be16][total:be16][chunk_len≤219][payload]`; `msg_type` is a
  counter at `cable+0x1a8`, +1 per chunk, wrapping 0→1. The encrypted wire form
  `[mt|0xf0][mt|0xf0][AES-256-CBC(pad16(CB[2..]))][ix]` with IV `IV_TABLE[(mt+1)&0xf]` matches §2.
- **Init sequence:** raw `0x15`, `0x14` → empty CB `0x24` (reply cmd `0x0007`; `payload[0]==0`
  ⇒ "Interface busy") → wrapped-key frame `[04][len][m][m][blen][RSA blen−3][xor]` with
  `m&0xf0==0xf0`, `blen==len(payload)` and a 128-byte RSA block → OAEP-SHA256 unwrap (§3) →
  session K (32 B) → cipher on. Whether the wrapped key arrives spontaneously or as the reply to
  CB `0x24` is not statically decidable — a live item.
- **`0x45` reply:** `D[j] = payload[31−j]` for `j = 0..7` (the last eight bytes reversed), stored
  at `DAT_15148f724` — matches §1.
- **Clone quirks:** the interface-version constant is `0x1236`; a counter at `cable+0x5cc8`
  poisons every third exchange after the fourth → `D[3] ^= 0x80`; a second poison path flags when
  the cmd-`0x15` byte differs from the cmd-`0x12` CB version; and a version below `0x11c9` expects
  the encrypted frame length +1 byte.

**Verdict: reproducible from macOS.** pyserial on the FTDI VCP (or libusb bulk) suffices; the first
bytes are raw `53 04 15 42` and `53 04 14 43`, then CB `0x24` as `04 0A 01 00 00 24 00 00 00 2B`
(mt=1). The encrypted `0x45` request is `04 36 <m> <m> <48-B ct> <ix> <ox>`; a cleartext-only cable
would instead take `04 2A <mt> 00 00 45 00 20 20 ‖ chal32 ‖ xor`.

Client: `research/new-cars/scripts/rod45.py` (scan / init / mask — Python is transport only, all
crypto through the §4 example); `scripts/probe-usb.py` enumerates the device (VID/PID, class,
endpoints) to identify what the cable emulates.

Remaining unknowns, all live items: the initial `msg_type` (assumed 1), the wrapped-key trigger,
whether intermediate init CBs (`0x21`/`0x12`/`0x17`/`0x20`) are required first, and the D2XX
baud/UART configuration (the x86 app is packed; the DLL is generic). On the §5c clone cable the
first blocker is simpler still: the device does not answer at all on the bench.

---

## 5c. Live bring-up of the clone cable — macOS and Windows VM (2026-12-09)

First physical attempt. The device on the bench is a Ross-Tech HEX-USB clone, not the genuine
interface of §5b. Everything below is measured.

### Cable identity

| what | value |
|---|---|
| USB IDs | `0x0403:0xFA24`, "Ross-Tech HEX-USB", serial `RT000001` |
| Chip | FTDI **FT232R** (bcdDevice `0x600`), not the FT232B `6001` of §5b |
| Configuration | one, interface 0, class FF/FF/FF; bulk IN `0x81`, OUT `0x02`, maxpkt 64 |
| macOS | enumerates; **no VCP driver** — no `/dev/cu.usbserial-*`; libusb/pyusb only |
| Idle | continuous 2-byte status `01 60` about every 11 ms on bulk-IN — normal, identical to the Windows captures |

### The silence matrix

The probe `53 04 02 55` (S-frame, §5b raw-command shape) never draws a reply. Tried, all negative:

- Access stacks: pyusb/libusb, pyftdi, and real D2XX through a vendored `libftd2xx.dylib` with the
  exact old open sequence (SIO reset+purge, 8N1, 1 ms latency, baud ramp, DTR/RTS low, `a5` wake).
  D2XX reports `FT_Write` success with `tx=0` while `rx=0`: bytes leave the chip, nobody answers.
- Baud 9600…2 000 000; DTR/RTS low/high/toggle; `a5` ×1/×5 at every baud; break `0x00`×8;
  `0x55` bursts; byte-by-byte writes (0/0.2/1 ms) versus one 4-byte write (the captures write
  byte-by-byte); flow control none/RTS-CTS/DTR-DSR; SIO and USB-bus reset; halt clears;
  concurrent reader thread; 10× probe over 5 s; 5 s continuous read; boot delays up to 3 s;
  physical re-plug.
- FTDI control requests `0x00`, `0x09`, `0x06` (0x0100, 0x0200), `0x01` (0x0008): all ACK without
  STALL, none changes the silence. EEPROM matches the capture's unit exactly (w00 `0x4000`,
  `0403:fa24`, "Ross-Tech HEX-USB", `RT000001`, w3f `0x37fe`); read-only.
- The cable also dropped off the USB bus once and needed a physical re-plug; re-plug restores
  enumeration but not the answer.

### Windows VM (Windows 11 ARM64, Parallels)

The device enumerates as `USB\VID_0403&PID_FA24\RT000001` but carries
`ConfigManagerErrorCode 28` (no driver), so VCDS-RUS 24.7.1 reports "Ross-Tech USB interface not
found" (USB library 03.02.07). The store's ARM64 ftdibus/ftdiport packages (2024) contain no FA24
entry; the amd64-only `rt-usb64.inf` (2010) does but does not load on ARM64, and re-adding it fails
on digital signature. Patching the ARM64 INF inside DriverStore and `pnputil /scan-devices` did not
clear code 28 — PnP matches published `oem*.inf` plus the PNF cache. `setupapi.dev.log` shows the
device was once a child of `FTDIBUS\VID_0403+PID_FA24+RT000001A`, so a matching driver existed at
some point. Unresolved, and moot until the cable answers anywhere.

### What the Windows captures contain

Re-parsed `research/captures/{init-only,reading-ecus}.pcapng` with a direct `usbpcap.py` pass:

- `init-only.pcapng`: 562 transfers (IN `fe` 182, IN `b7` 99, OUT `b8` 60, OUT `b4` 48, …).
- `reading-ecus.pcapng`: 2846 transfers (IN `fe` 1076, OUT `b8` 763, IN `b7` 457, …).
- The old **b6/b7 challenge-response is present**: OUT `b6` payload 26 bytes (`b6` + sub `02` + 24
  bytes), IN `b7` 17 bytes; consecutive `b7` blocks show counter-like byte changes.
- **No `0x45` anywhere** — this cable predates the §5b scheme; the committed `rod45.py` (written
  against the `04` frame) needs S/M-framing rework before it can drive it.
- The init burst (`b0`…`b5` + `a0`) and the `a5` wake are captured verbatim and replayable.

### Hypotheses and the decisive experiment

Ranked (external consultation; consistent with all evidence):

1. The MCU/UART half is powered from OBD pin 16 and is dead on the bench; the FTDI half lives off
   USB. Most likely: explains silence with live enumeration and the idle stream.
2. Hardware fault — the only top-ranked reading that also explains the bus drops.
3. USB VBUS sag.
4. A missed undocumented pre-probe command.
5. Driver/OS difference — excluded (identical failure on macOS and in the VM).

Decisive test: +12 V on OBD pin 16, GND on pins 4/5, current limit 200 mA, then probe. A 20–80 mA
draw plus a `4d 07 02 01 60 44 6d`-style reply ⇒ hypothesis 1. 0 mA, a current-limit clamp, or
normal draw with continued silence ⇒ hypothesis 2. No +12 V supply at home yet; the owner will run
it from the car later.

### Tooling and scratch

Experiments live in a scratch dir outside the checkout (`hex-bringup/`: `hexlib.py`, `exp1`…`exp14`
including the D2XX pair, capture inspectors, `patch-ftdibus.ps1`). `scripts/probe-usb.py` in the
repo enumerates the device. External consultation recipe: clean technical-English prompt, facts as
a list, role instruction; `agy -p "$(cat prompt.txt)" --print-timeout 240s` (the timeout requires
a unit).

## 5d. Capture mining — external RE consultation (2026-12-09)

Two analysis rounds over `research/captures/*.pcapng` by an external agent, cross-checked against
the existing corpus. Scratch scripts: `hex-bringup/mine_captures.py`, `mine_followup.py`, dump
`hex-bringup/b6_b7_09_dump.txt`.

- **b6/b7 structure.** init-only: 8 b6 epochs; reading-ecus: 40. The init `b7` response exists
  only for epoch #1 in both captures; epochs #2+ transition straight to `b8`. So
  `K_epoch[N>1]` derives from the cable's advancing state, not a fresh challenge-response
  (sharpens `clone-crypto.md` §2.1).
- **0x09 reconciliation (settles `clone-crypto.md` §2.2).** True counts: 16 frames (8 pairs) in
  init-only, 40 frames (20 pairs) in reading-ecus. The odd raw counts came from an IN reply
  swallowed by the `0x63` copyright-banner length over-read (reading-ecus `xfer=6568`,
  init-only `xfer=6672`). Pattern confirmed: 8-frame bursts (lone `idx=01` + triplet
  `05,02,03`) only at epochs #1, #8, #16, #23; the IN byte[3] tag is constant per triplet and
  changes per burst.
- **KDF search: 0 of 4055.** Sliding 32-byte windows, single/double/HMAC SHA-256 over
  `(b6, b7, IV_TABLE, TABLE128)`, AES-based KDFs — none reproduces the `KS_F3` oracle
  (`02 a9 99 f6 da 7c 9c 3a`). Offline KDF guessing is closed.
- **Keystream relations.** Cross-session: 9 × 43 recovered channel pairs — no exact match, no
  constant XOR, no rotation. Consecutive epochs within a session (45 pairs): likewise, every
  `b6` installs an independent `K_epoch`. Within an epoch `KS_cid` is strictly static (epoch #15:
  116 `b8` frames share `raw[6..13] = 01 8b ed ae da 7c 9c 3a` while `off14` steps).
- **0x0b reads** occur only in the same 4 epochs as the 0x09 bursts; no overlap with adjacent
  `b6` payloads or recovered `KS[10..13]`.
- **State-machine model (best current).** Epoch 1 is deterministic from power-on (replay-proven);
  epoch N>1: `K_epoch[N] = KDF(state_{N-1}, static_secret, b6[N])`, host and cable ratcheting in
  lockstep. Unobservable from the captures: the ratchet function, the initial secret, and whether
  `b6[N]` is a nonce or an encrypted key blob.
- **Consequence for the mask.** No 8-byte mask-like value exists in either capture; the shifted
  ROD mask `D` cannot be mined offline. It comes from a live `0x45` exchange (§5b, §6) or the
  debugger capture (§5a) — nothing else.
- **Next step once the cable answers:** dynamic trace on x86 Windows — break on `FT_Write` when
  the buffer starts with `53 1c b6` at epoch #2, hardware read breakpoints on `IV_TABLE`
  (`0x5384d0`) and `TABLE128` (`0x5744b8`), capturing `K_epoch[2]` and the ratchet state before
  the AES key schedule.

## 5e. The VCDS-RUS crack — what `vcds_hook.dll` actually detours (2026-12-09)

RE of the unpacked in-memory hook image (carved from `VCDS-2.exe.dmp`, VA `0x1a730000`, size
`0x123000`; entry `0x121dd0` = VMProtect byte-copy unpack stub). Answers "why does the cracked
24.7 accept the clone while the official app may not".

- **7 detours (DDetours/DBK), install fn `0x1a80b590`:**

| target | detour | effect |
|---|---|---|
| `RT-USB.dll!FT_ReadEE` | `0x1a815730` | serves a spoofed cable EEPROM carrying UTF-16 "Ross-Tech" — the identity spoof |
| `RT-USB.dll!FT_SetRts` / `FT_SetDtr` | `0x1a815798` / `0x1a8157ac` | always `FT_OK` (no-op) |
| `kernel32!FindResourceA` | `0x1a817284` | forwards original, then one-shot "FirstPass" init |
| `wininet!HttpSendRequestA` | `0x1a81739c` | always FALSE — blocks all HTTP phone-home |
| `iphlpapi!GetAdaptersInfo` | `0x1a8173b0` | returns `0xE8` without calling the original — blocks MAC enumeration |
| `VCDS.exe!sub_4D329D` (CAN interface/msg-filter setup) | `0x1a815c9c` | replaces the 3rd arg with `0x20` — a force-accept flag; callee unproven (VMProtect-virtualized) |

- **All 87 `FT_*` exports of the hook are bare `ret` stubs** — placeholders; the real `FT_*` lives
  in RT-USB.dll. `FT_Read`/`FT_Write` are NOT detoured: the data path (link key, `K_epoch`) passes
  unmodified. The hook contains no crypto — the 6-byte signature literal, `0x1236`, the reject
  string, cmd-`0x45`/TABLE128/SHA-256: 0 hits in the whole image.
- **Verdict: app-side identity spoof, not response rewriting.** The cable's protocol side is real
  (b6/b7 replies, epoch keys); the crack fakes the cable's *identity* (`FT_ReadEE` → "Ross-Tech"),
  silences DTR/RTS signaling, blocks the license phone-home and the MAC fingerprint, and
  force-accepts the CAN interface setup.
- **Contrast with the arm64 26.3 build:** there the genuine check is an in-VCDS 6-byte signature
  compare (`0x140073380` vs literal `0x140073568`), patched inside VCDS; the x86 crack instead
  passes the same check externally via the identity spoof.
- **Implication for the official-app question:** if a genuine (uncracked) app rejects the clone,
  the prime suspect is an identity/EEPROM check that the hook spoofs under 24.7 — not the crypto.
  The discovery-level "Interface Not Found" of VCDS-en 25.12, however, was the broken driver
  binding (code 28), now cleared in the VM: `Service=FTDIBUS`, D2XX `FT_CreateDeviceInfoList` and
  `FT_Open` return `FT_OK`. A Port Test of 25.12 against the re-plugged cable is the pending
  decisive check.

## 5f. The official-app rejection — resolved: the 25.12 beta drops legacy interfaces (2026-12-09)

With the VM driver binding fixed (§5c), Port Test on the re-plugged cable:

- **VCDS-RUS 24.7.1:** Port Status OK, USB library 03.02.07, driver 02.12.36,
  "Interface: Found! Type: Ross-Tech HEX-USB", "Not connected to the car" (bench, MCU unpowered).
- **VCDS Beta 25.12.0:** Port Status OK, then: "LEGACY INTERFACES SUCH AS YOUR
  "Ross-Tech HEX-USB" ARE NOT SUPPORTED BY THIS BETA BUILD; HEX-NET OR HEX-V2 REQUIRED.
  Legacy interfaces will be supported again in Release versions."

Verdict: the 25.12 rejection is a **beta product policy**, not crypto, not the genuine identity
check, not the crack: the beta supports only HEX-NET/HEX-V2 and names our cable class
("Ross-Tech HEX-USB") as legacy; support returns in the release build. The earlier
"Interface Not Found" of the same build was the broken driver binding (code 28), cleared by the
signed oem23 package (§5c/VM). The working configuration for the clone remains the 24.7
generation; the mask campaign (§6) therefore runs against 24.7, with `ftdi-proxy` as the wire
mirror once the cable is powered in a car.

## 5g. VCDS Release 26.9 (ARM64 native) — HID-only; the clone is invisible over USB; the VCP/COM3 path opened (2026-12-09)

- The 26.9 install (`C:\Ross-Tech\VCDS-26.9.0`; `VCDS.EXE` = ARM64 native, 26.9.0.4) imports
  HID.DLL+SETUPAPI only; the package ships no ftd2xx and no RT-USB (24.7/25.12 ship `RT-USB.dll`
  = renamed ftd2xx64.dll; the 26.9 ARM build dropped it). Ross-Tech release notes: ARM native
  builds are "with HEX-NET or HEX-V2 interfaces only". An external trace of VCDS-ARM 26.9.0
  (citi94/diagbridge#7) confirms Port Test enumerates only `GUID_DEVINTERFACE_HID`.
- Therefore the clone (FTDI, D2XX-only, no HID interface) is invisible to 26.9-ARM **whatever the
  driver** — not a Prism or driver gap. The 25.12 beta's promise ("legacy returns in release
  versions") applies to the x86 release builds; the ARM64 native release stays HID-only.
- VCP path: the FTDI child `FTDIBUS\VID_0403+PID_FA24+RT000001A\0000` was unbound (the ftdiport
  INFs carry no FA24 entry and `ftser2k.sys` was absent). Fixed with a custom signed INF
  (`oem24.inf`, service FTSER2K, ARM64 `ftser2k.sys` from the ftdiport FileRepository, catalog via
  the CryptCATCDFOpen recipe): the child now runs Service=FTSER2K and **COM3 is started**.
- The grayed-out parameter in 26.9's Options screen is the **Comm Port selection**; it was gray
  because HID-only enumeration found nothing and no COM existed. With COM3 present the picker
  should enable. A Port Test on COM3 is the remaining unknown: if 26.9 accepts a COM interface,
  the clone may work in 26.9 over the serial path.
- **Closed by the owner's UI check:** the 26.9-ARM Options screen offers only **USB** and **NET**
  as connection types; the Comm Port picker is not exposed at all, so the COM3 path cannot be
  selected from the UI. The clone is definitively unusable in 26.9-ARM (USB = HID-only, NET =
  WiFi/HEX-NET). The working app for the clone remains the 24.7 generation (x86 under Prism,
  D2XX); an x86 release build, if one can be forced, is the only other candidate for official
  legacy support.
- The install is archived as `vendor/vcds-en-26.9.0.zip` (LFS); the unpacked copy
  (`vendor/vcds-en-26.9.0/`, 21 282 files) stays local per `vendor/.gitignore`.

## 5h. Corpus census and capture scale (2026-12-09, external RE study)

- **Census.** vcds-ru (DS356.3): 15 465 ROD files, 5 172 shifted, 10 287 classic, 6 without
  `[CMP]`. 26.9 (DS378.1, `LabelVer 20261117`): 18 002 ROD, 6 909 shifted, 11 089 classic, 4
  without `[CMP]`. `[CMP]` is TEA-CBC with the filename-derived IV (no per-file mask on `[CMP]`);
  `TTText2-RUS.rod`'s localized stem breaks the stem-IV convention (base `TTTEXT`/`TTTEXT2`).
- **Overlap.** 11 386 common basenames; of the 3 121 shifted-in-both, **zero gate matches** —
  gates are regenerated per data release (plus 24 classic→shifted and 11 shifted→classic
  transitions). A mask captured under one release is not reusable under another, and the
  challenge input (gate) is per-release too; the cache key must stay `(file, release)`.
- **Marginals.** 3 764 shifted files new in 26.9; 2 040 shifted only in vcds-ru → 12 081 distinct
  shifted `(file, release)` pairs across the two installs.
- **No offline mask table in 26.9.** `VCDS.EXE` embeds the same 256-byte `rod_ks.bin` table
  (file offset `0x214640`) and an RSA PEM (`0x1f4958`); no per-file D table anywhere in the tree.
  Live `0x45` capture therefore stays mandatory.
- **Architecture.** The installed 26.9 tree carries only the ARM64 `VCDS.EXE`; the Ross-Tech
  installer is a unified NSIS that auto-detects the host architecture, with no documented flag to
  force x86 on ARM64. The x86 payload can be unpacked offline from the setup `.exe` (7-Zip) if an
  instrumentable x86 image is ever needed.
- **Capture-scale consequence.** Full 26.9 coverage = 6 909 live captures, plus 2 040 for DS356.3
  backward coverage. Two branches: **(A)** if the cable answers `0x45`, our own client batches the
  pairs directly (challenge from the per-release gate + name hash, reply → `D`, cache write);
  **(B)** otherwise masks arrive only through VCDS file opens (proxy mirror or debugger) or ODIS.
  The in-car live test decides the branch.

---

## 6. What remains for a live direct path

1. Capture a genuine interface's init exchange: locate the cleartext 128-byte wrapped-key block,
   confirm RSA negotiation and confirm the empty OAEP label.
2. Observe the real `msg_type` / cid values on the wire and whether the clone answers `0x45` at
   all — the framing itself is resolved statically (§5b). `scripts/rod45.py mask` is the
   acceptance test: send the encrypted request, decrypt the reply, verify with `open --reply`.
   On the §5c clone this first needs the bench bring-up: the device is silent pending the
   OBD-power experiment, and `rod45.py` targets the `04` frame while the captures show S/M
   framing with b6/b7 opcodes and no `0x45`.
3. Keep any extracted private key and future `{file, release → D}` cache under `~/.vagcan`. The PoC
   currently has no mask-cache writer.
4. Treat a live capture as the acceptance test for transport integration. Do not infer it from the
   synthetic and offline checks above.

Offline derivation of `D` from label data is still impossible. This work supplies the standard
crypto and parser path for an owner who already has the genuine interface or a mask; it does not
open the shifted corpus without either. ODIS remains the project's actual answer for shifted units.

---

## 5i. Live session in the car — replay is deterministic; cleartext `0x45` ignored (2026-12-11)

With the cable in the OBD (MCU powered) and a fresh MCU power-on (OBD unplug/replug), the D2XX
path with the full old open sequence (SIO reset+purge, 8N1, baud ramp 9600/19200/115200, DTR/RTS
low, 1 ms latency) reproduces the capture opening **byte-for-byte**: probe reply `4d 07 02 01 60
44 6d`, identify "ROSS-TECH"+version, `82`/`0d`, the whole `b0..b5` burst with `fe` acks, and the
`b6` challenge answered with the capture's `b7` blocks including their counter-like trailing bytes.
Probe 1 (exact 1:1 replay from fresh power-on) is therefore confirmed empirically; the cable is
not faulty, and the earlier bench silence was (a) a missing FTDI configuration on the pyusb path
and (b) a desynchronised mid-session state left by a previous VCDS run.

In the pre-`b8` window (after the `b6/b7` auth, before the first encrypted unit) a cleartext
`0x45` was tried in three forms — raw S-frame opcode `0x45`+challenge, CB-in-S-frame, and a
cleartext 16-byte unit in `b8`. None drew a dedicated reply: the cable only continues its
`b7` poll stream. The old-scheme `0x45`, if present, therefore rides encrypted inside `b8`
(needs `K_epoch` or a full known-plaintext channel of epoch 1), or the old scheme sources `D`
some other way. The masked-campaign pivot is the section 5a debugger capture on VCDS 24.7.
