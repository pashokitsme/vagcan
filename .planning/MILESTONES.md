# Milestones

## v0.5 Android Auto Telemetry & ESP32 BLE Bridge (Shipped: 2026-12-31)

**Phases completed:** 5 phases (Phases 6–10), 14 plans, 78 commits (`b9a6b4ba..9eae5c4f`)

**Key accomplishments:**
- Scaffolded `apps/android/` (`dev.vagcan.dash`, Kotlin 2.1.21, `androidx.car.app 1.7.0`, Gradle 8.13) with `just aa-{rust,test,build,install,dhu}` recipes and proved sideloaded `NAVIGATION` + `SurfaceCallback` hardware-accelerated projection on Pixel 9 Pro (Android 17 / AA 18.2) and macOS DHU 2.0 without Google Play Console (`installer=com.android.vending`).
- Upgraded `vag-dash-core` and `vag-dash-fw` with allocation-free rate-aware ride-along BLE batching (`ble_batch::Batcher`, zero added delay on fastest cadence, coalescing slower readings up to `UART_MTU` with bounded fallback) and automatic `BLE HOST` quiet-OLED mode yielding 100% CAN budget to BLE hosts while keeping `just fw-ram` growth to `+184 B` BLE / `+24 B` no-BLE and preserving strict read-only `Guard` invariants.
- Built `crates/data/vag-data-profile` (`schema_version = 1`, pure Rust gzip-JSON + SHA-256) and `vagcan export-profile [VIN] [-o | --qr]` compiling single-source ODIS or VCDS per-car bundles with atomic writes, ODIS/VCDS/two-source `trycmd` e2e suites, and an in-memory tokenized LAN HTTP server (`/p/<VIN>?t=<6-hex>` + `X-Vagcan-Sha256` header) rendered as a compact dark-native framed side-by-side QR v3 (`29×29`) card.
- Created `crates/mobile/vag-mobile-core` (UniFFI `0.29.5`, Android `arm64-v8a` NDK r28 with 16 KB ELF alignment, 0 B firmware RAM delta) sharing `vag-uds-transport::link`, `vag-uds-client`, and `vag-data-profile` with Kotlin; implemented `BleTelemetryService` (`connectedDevice`, `GattOperationQueue`, MTU 247, single-write coalesced subscription updates, `IdleLeaseController`), LAN QR/SAF profile import, and a 4-tab Jetpack Compose dark Operate-mode phone companion with an in-app Pages editor (`1/5/10/20 Hz`, VAG ECU-number sorting).
- Built the custom 60 fps Android Auto dashboard (`CarComposeSurfaceHost` on `VirtualDisplay` + `Presentation` + `ComposeView`) styled in neutral Native Coolwalk Carbon (`#000000` OLED canvas, borderless `#171717` graphite tiles) with centered numeric/gauge/chart tiles, fillable range bars & 240° gauge arcs with vertical `SPEC` tick + colored under/overshoot drift segments, non-overlapping two-line header + 4-button `ActionStrip`, profile-driven bounds/drift `AlarmEvaluator` (alarm-focused `Dismiss` + `Faults` strip), `Priority::Timing` `0–100` `StopwatchEngine` on ESP32 `boardAtMs` timestamps, and a strictly read-only flat `CarFaultsView`, verified live on DHU 2.0 (fullscreen `800×400` and Coolwalk `400×400`) and Pixel 9 Pro.

---

## v0.4 Repository Cleanup, Safety & Visual Docs (Shipped: 2026-12-04)

**Phases completed:** 5 phases, 13 plans, 39 tasks

**Key accomplishments:**
- Protected proprietary Ross-Tech `clb-crack` artifacts in `.gitignore` before migrating `.archive/research/` into `research/.archive/`, retiring `.archive/specs/`, `.archive/tasks/`, and `.venv/`, and eliminating root `.archive/`.
- Archived `research/dash/layout-editor/` and `research/dash/probes/` into `research/.archive/{layout-editor,dash-probes}/`, updated root `Cargo.toml` and `research/tools/orphans.py` to exclude `.archive`, and removed ~2.3 GB of allowlisted local clutter while preserving all local research data intact.
- Canonical `AGENTS.md` and `.agents/skills/` rebuilt from tracked clean sources with relative Claude/Gemini symlinks, non-empty `skill-commands.py` assertion, and repo-wide reference alignment
- Purged all scattered refusal, clean-room interop, legal/policy caveat, proprietary-fixture, and redistribution disclaimers across 36 tracked config, doc, crate, and research files while preserving every ignore rule, factual technical finding, and CLI/e2e test contract
- Pruned all 3 dead worktrees, cherry-picked `2e50a331` (`§6c` VCDS file-selection ladder and list-assembly research) onto `master` with canonical archive paths, deleted all 63 stale local branches leaving only `master`, and dropped both obsolete stashes
- Extracted all dated owner decisions, permanent dash invariants, 36 hardware checkpoints, unstarted/parked/deferred backlog items, negative results, and command-name history from all 17 `todo/` files into `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, `ARCHITECTURE.md`, and `research/.archive/README.md` with zero `todo/` files deleted yet
- Deleted all 17 legacy `todo/` files (`git rm -r todo`), aligned `AGENTS.md`, `README.md`, and `.agents/skills/cleanup/SKILL.md` natively to `.planning/` and `research/.archive/` (verified against `target/debug/vagcan`), and eliminated every `todo/` and unprefixed root-archive reference across all 44 affected `research/` files
- Eliminated all 192 legacy `todo/` and unprefixed root-archive comment references across all 80 affected Rust files in `crates/`
- Unified laptop `0xF40D` road-speed decoding with `vag_uds_client::guard::road_speed` (0 B firmware SRAM delta), brought `units --identify` Mode-09 reads under `scan::Guard` + `guard.confirm` with `Moving(_)`-only `--while-driving` advice, aligned witness docs, and repaired `tests/levels.rs:527`.
- Excluded `research/measure/roles-sweep` and wired explicit `just research-check` (`roles-sweep` + `odis-dtc/dump`) into `just fmt`, `just check`, and CI; enforced `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`; added live-PID skipping to `datadir::remove_stale_copies` and a TTY-guarded reflash prompt to `research/dash/bench.sh`; and verified all 10 `just check` recipes (0 B ESP32-C3 static-RAM delta) plus `skill-commands.py` 100% green.
- Generated 6 curated 4x-scaled (1032x264) OLED renderer previews via `just dashsim --preview` and authored `docs/media-checklist.md`, `docs/development.md`, and `docs/dash/hardware.md` in concise, plain English.
- Installed Charm VHS 0.12.1 (`ttyd 1.7.7`), built the 100% synthetic `docs/demos/` terminal demo pipeline (`car.toml`, `mkfixture.py`, `common.tape`, 5 tapes, `run-demos.sh`) wired to local-only `just demos`, and rendered all 5 verified animated `.webp` demos into `docs/assets/demos/` (1.91 MB total).
- Overhauled `README.md` with the animated `watch.webp` hero, 30-second `vagcan dev sim` quickstart, Mermaid architecture diagram, inline/expandable CLI demos, 6-image OLED gallery, 5 `MEDIA SLOT` anchors, dated `2026-12-04` Roadmap, and full `docs/` links; aligned `AGENTS.md` and `docs/media-checklist.md`; and verified all 10 `just check` recipes plus `skill-commands.py` green.

---
