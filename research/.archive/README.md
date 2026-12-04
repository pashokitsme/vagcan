# `research/.archive/` — retired research kept as evidence

This directory is the project's morgue-with-a-purpose. Nothing here is live code or
current documentation; everything is research the project **finished with** but chose to
keep as evidence — format and protocol notes whose findings are now implemented and shipped, or that
ended as a recorded dead end. Superseded specs and finished task files were retired to
git history when the old root archive directory was eliminated. The governing rule is that things are
**moved, never rewritten** — a `git mv` preserves the document as it was written, so a
claim keeps the date and the context that make it evidence. If a fact here contradicts
the live tree, the live tree wins; this is a record of how the code got to be the way it
is, not a description of how it is now. The authoritative live map is
[`../../AGENTS.md`](../../AGENTS.md) ("Project structure") and
[`.planning/ROADMAP.md`](../../.planning/ROADMAP.md) (with owner decisions in
[`.planning/DECISIONS.md`](../../.planning/DECISIONS.md) and open backlog items in
[`.planning/BACKLOG.md`](../../.planning/BACKLOG.md)).

Do not edit the substance of anything under here. The only maintenance this directory
takes is the kind that keeps it navigable: repairing a link a move broke, deleting build
junk (`.DS_Store`, `__pycache__/*.pyc`, `target/`, `.venv/`), and this README.

## Format and protocol notes whose results shipped, plus three dead-end notes

The three top-level `.md` notes are the **HEX-clone cable** story. That cable is dead
(crate and driver deleted); these are kept as negative results. The sub-directories
below were `git mv`d here from `research/` because their findings or prototypes are
implemented in the live crates (or answered their bring-up questions) and no longer
need to sit beside active work.

### Top-level notes (the dead HEX-clone cable)

| File | Question it answered | Verdict / where it lives now |
|------|----------------------|------------------------------|
| [`vag-hex-framing.md`](vag-hex-framing.md) | What is the clone cable's USB wire format? | Recovered in full: the plaintext `S/M` outer frame, the opcode vocabulary, and — later — the `b8`/`b7` diagnostic **link cipher** (a static position-dependent XOR keystream, *not* a block cipher). Authoritative as a negative result: the framing is known, but it only gets you to the ciphertext boundary. |
| [`clone-crypto.md`](clone-crypto.md) | Can the per-epoch AES session key `K_epoch` that encrypts the diagnostic channel be recovered? | **No** by any offline route — the key is derived app-side inside VMProtect-packed `VCDS.exe`; static analysis, replay-shortcut, memory-dump and crack-DLL routes are all exhausted. The recommendation there is the route the project actually took: **bypass the clone with a generic USB-CAN dongle.** |
| [`vcds-rus-crack.md`](vcds-rus-crack.md) | What did the cracked VCDS-RUS build + its Auto-Scan give us? | The Auto-Scan ground truth (VIN, ECU part numbers) that became the **validation oracle** for `vagcan info`, plus the (since-deleted) minidumps that were the dynamic-attack material for `K_epoch`. |

### `labels/` — VW's label-file formats (findings shipped in `vag-data-labels`)

How the compiled VCDS label/measurement corpus is decoded, and the fault-naming chain.
Everything here is implemented in [`../../crates/data/vag-data-labels`](../../crates/data/vag-data-labels)
and cached by [`../../crates/data/vag-data-db`](../../crates/data/vag-data-db).

> **CORRECTED 2026-09-28.** The "scaling is live-only" conclusion below (and in `rod-labels.md`
> §4.0c, `scaling-audit.md`, `label-linkage.md` §3) is **wrong**. The `(DID → layout, scaling)`
> join is in the global registry `RM.rod`, which none of these passes opened; a unit's `MWB` row
> numbers index it. `TTTEXT`'s cipher key is `srand(record id)`, so the numeric class
> `tttext-codec.md` §6 calls unbroken reads too. Not-the-registry verdicts for `MUX.rod` and
> `TTTEXT2.ROD` stand — `RM.rod` is the registry. See
> [`../vcds-registry/README.md`](../vcds-registry/README.md); each file below
> carries the correction at its top.

| File | Question it answered |
|------|----------------------|
| [`labels/rod-labels.md`](labels/rod-labels.md) | The `.rod`/`.clb`/`.lbl` crack (TEA-CBC + zlib), and why measurement **scaling is live-only** (the STRUC refutation). Start here. |
| [`labels/tttext-codec.md`](labels/tttext-codec.md) | The `TTTEXT.ROD [TXT]` per-record substitution cipher → the recovered English name catalog (`names.json`). |
| [`labels/tttext2.md`](labels/tttext2.md) | `TTTEXT2.ROD` — does it hold a global measurement registry? **No: it refuses to open, blocked by a second IV regime.** A dead end. |
| [`labels/mux.md`](labels/mux.md) | `MUX.rod` — is *it* the registry? **No** — its grammar has no read identifier. A dead end. |
| [`labels/label-linkage.md`](labels/label-linkage.md) | Attacking the `.rod` corpus from the proven-measurement end to recover names and stored scaling. |
| [`labels/scaling-audit.md`](labels/scaling-audit.md) | Re-confirms the negative: `(DID → factor/offset/unit)` cannot be read out of the label corpus; scaling stays proven-on-car. |
| [`labels/codes-dat.md`](labels/codes-dat.md) | `Codes.dat`, the fault-text store — what it can and cannot name. |
| [`labels/fault-naming-hop.md`](labels/fault-naming-hop.md) | The last hop from a control unit's 24-bit fault number to words; powers `vagcan faults --labels`. |
| [`labels/odis-format.md`](labels/odis-format.md) | VW's ODIS-Service project on disk — three file formats; implemented in `crates/data/vag-data-labels/src/odis/`. |
| [`labels/odis-crib.md`](labels/odis-crib.md) | ODIS runtime data as a known-plaintext crib against the label ciphers. |
| `labels/odis-project-mapping.md` | VW's `S42` project-name → vehicle table. Moved to [`../../docs/odis-project-mapping.md`](../../docs/odis-project-mapping.md) on 2026-09-13: it is reference for users, not research. |

Alongside the notes are the analysis scripts that produced them: `odis_crib.py`, and the
sub-directories `rd-rod/` (the Python `.rod` reader — alphabet/codes/tables/solve/sweep),
`scaling-audit/` (`audit.py`, `glyphs.py`), and `tttext2-sweep/` (a Rust IV sweep plus
`rodread.py`/`textinspect.py`). These are analysis scripts, not shipped code.

### `car/` — what the reference car answers

Findings about the one reference car (Škoda Octavia III, 1.8 TFSI, DQ200, VIN
`XW8AD4NE9JH008917`). Per [`../../AGENTS.md`](../../AGENTS.md), such facts are **evidence for a
decoder, not a table to ship**; the proven rows live under `~/.vagcan/`, outside the
checkout.

| File | Question it answered |
|------|----------------------|
| [`car/identifier-map.md`](car/identifier-map.md) | What each UDS `ReadDataByIdentifier` returns on the engine and gearbox, from two exhaustive sweeps plus driving recordings. |
| [`car/other-ecus.md`](car/other-ecus.md) | The rest of the car from two passive CAN captures. |
| [`car/whole-car-survey.md`](car/whole-car-survey.md) | Every control unit's answer to `vagcan survey` / `vagcan faults`, read live. |
| [`car/gearbox-state.md`](car/gearbox-state.md) | Which raw identifiers carry engaged gear and selector position on the DQ200. |

### `clb-crack/` — `.clb`/`.rod` format analysis scripts

The format analysis workbench that characterized the modern (MQB) label cipher — **TEA
(CBC, two hardcoded keys, per-record IV)** — recovered from an unpacked AArch64 VCDS
build. The result is implemented in `vag-data-labels`. Read
[`clb-crack/FINDINGS.md`](clb-crack/FINDINGS.md) (status) and
[`clb-crack/INTEL.md`](clb-crack/INTEL.md) /
[`clb-crack/INTEL-2-unpacked.md`](clb-crack/INTEL-2-unpacked.md) (historical
notes); [`clb-crack/NOTES-modern.txt`](clb-crack/NOTES-modern.txt)
is the algorithm writeup. The many `.py` scripts, `rod_crack/` (Rust), and the binary
fixtures (`crack_input.bin`, `rod_KS.bin`, `fixture_synthetic.*`) are the tooling and
its inputs. This directory carries an untracked `.venv/` and `rod_crack/target/` when
the scripts have been run; those are build junk, gitignored, not part of the archive.

### `layout-editor/` — browser layout editor prototype (shipped as `vagcan dev dash edit`)

Design notes from the browser layout editor prototype (`index.html`, WASM renderer, and
channel catalog), now shipped in the workspace as `vagcan dev dash edit`
([`../../crates/dash/vag-dash-wasm`](../../crates/dash/vag-dash-wasm) and
`crates/cli/vag-cli-diag/src/dash/`). See [`layout-editor/README.md`](layout-editor/README.md).

### `dash-probes/` — ESP32-C3 Wi-Fi/BLE bring-up probes

Completed standalone ESP32-C3 bring-up probe binaries (`ble-scan`, `wifi-ap`, `wifi-scan`,
`wifi-sta`) moved from `research/dash/probes/` and kept excluded from the Cargo workspace in
root `Cargo.toml`. See [`dash-probes/Cargo.toml`](dash-probes/Cargo.toml).

## Do not retry

These are recorded here precisely so no one spends the week again. Each is a conclusion
from the note cited, not a guess:

- **Do not try to recover the clone cable's AES session key `K_epoch` offline.** Every
  offline route (static analysis, replay-shortcut, memory-dump, crack-DLL) is exhausted; the
  key is derived inside VMProtect-packed `VCDS.exe`
  ([`clone-crypto.md`](clone-crypto.md) §5). The `vag-hex` crate and vendored FTDI D2XX
  driver are deleted; the project's answer is the generic USB-CAN dongle, not the clone. The
  clone capture decoder ([`clb-crack/extract_uds.py`](clb-crack/extract_uds.py)) remains
  useful as an offline crib source.
- **Do not re-attempt the clone link as a block cipher.** The `b8`/`b7` diagnostic
  channel is a static position-dependent XOR keystream; that is already decoded
  ([`vag-hex-framing.md`](vag-hex-framing.md)). Knowing it still does not get past the
  sealed session key above.
- **Measurement names from a masked (`shifted`) text table (2026-08-06, corrected 2026-10-20).**
  Shifted `.rod` files XOR an 8-byte mask over the finished IV (`IV[3..8]`), costing both the
  free deflate anchor and the multiplicative reduction of candidate sets (60 legal anchors
  against the full 2⁴⁰ space, ~960× the work). **The Russian build's `TTText-RUS.rod` is
  masked**, so that build gives fault text and labels but no measurement names, and
  `vagcan setup` reports this up front instead of spinning
  ([`labels/tttext2.md`](labels/tttext2.md) §3.3a, §3.5).
  **Corrected 2026-10-20 (PR #40), re-checked 2026-10-21:** the offline conclusion stands,
  while the classic-file cost is gone. Every classic file's IV product is computed directly
  from its file name (`name_product`), so a cold `setup` takes ~3 s (not ~39 h). The 8-byte
  mask is not a runtime global inside VCDS: it is the interface's reply to cable command
  `0x45` (a 32-byte challenge built from the file's `[CMP]` number and a name hash), still
  not derivable offline. A file is shifted exactly when its `[CMP]` number has 8 digits
  (6,204 of 16,576 in English 26.3), and one recovered key gives the whole file's mask
  ([`labels/tttext2.md`](labels/tttext2.md) §3.3b).
- **~~Do not look for a stored measurement `(DID → factor/offset/unit)` scaling in the
  label corpus.~~ OVERTURNED 2026-09-28.** It **is** there — in the global registry `RM.rod`,
  indexed by each unit's `MWB` 1-based row numbers, verified on the car (gearbox 12/12) and
  implemented in `setup`'s step 5 (PR #15;
  [`../vcds-registry/README.md`](../vcds-registry/README.md)). ODIS remains the route for the
  ~41% of files in the shifted-IV regime. `TTTEXT2.ROD` and `MUX.rod` were never the registry;
  `RM.rod` is, and it had not been opened. The original text (kept for the record): "It is not
  there; scaling is live-only. `TTTEXT2.ROD` and `MUX.rod` were the last candidates and both
  came up empty" ([`labels/scaling-audit.md`](labels/scaling-audit.md),
  [`labels/tttext2.md`](labels/tttext2.md), [`labels/mux.md`](labels/mux.md)).
- **OBD-II Mode 01 as the product path** — dropped. Standard OBD-II PIDs survive as
  `vagcan sensors` and as reference readings, not as the measurement model.
- **`MUX.rod` as the measurement registry** — opened 2026-08-04 and ruled out. It is the ODX
  multiplexer table, a leaf of the `STRUC` subgraph a car cannot enter, with no read
  identifier by four independent tests and a median table of three rows
  ([`labels/mux.md`](labels/mux.md)). No standalone decoder ships because nothing a control
  unit reports yields a `STRUC` id.
- **Pooling the `RD.rod` digit substitution across tables** — refuted 2026-08-05, then made
  irrelevant. 95 solved tables have 95 distinct alphabets, so there was nothing to intersect;
  each alphabet is generated directly from the table key via `srand(key)` and two
  Fisher-Yates shuffles ([`labels/fault-naming-hop.md`](labels/fault-naming-hop.md)).

## Command names in older documents

`research/` and `research/.archive/` keep commands as they were typed on the day. Current CLI
surface:

```
setup devices info units adaptations faults sensors watch measure dev
dev: sniff sim glossary recording dash vcds
```

| Older spelling | Today |
|---|---|
| `vagcan survey`, `vagcan dev survey` | gone (2026-09-28) — the car's units are recorded by `watch`, `measure` and `units --identify`; `--diff` and the blind sweep went with it |
| `vagcan calibrate`, `vagcan dev recording calibrate` | gone (2026-09-28) |
| `vagcan sniff` | `vagcan dev sniff` |
| `vagcan vcds …`, `vagcan labels` | `vagcan dev vcds …` |
| `vagcan recording …` | `vagcan dev recording …` |
| `vagcan dash build` | `vagcan dev dash build` |
| `vagcan scan` | gone — one unit's sweep over any range; today `units --identify <unit>` reads that unit's identification block, `F100`–`F1FF`, and nothing else |
| `vagcan properties` | gone — it is `units --identify <unit>`, and now carries the moving-car guard |
| `vagcan-measure …` | `vagcan measure …` (the standalone binary was removed 2026-10-20, PR #46) |

Every command and flag referenced by skills under `.agents/skills/` is verified against
`--help` by `research/tools/skill-commands.py`; `vagcan dev survey` and `faults --from` do
not parse.
