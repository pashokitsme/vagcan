# Stack Research

**Domain:** Terminal demo recording (Charm VHS + PTY simulator), GitHub README media optimization, multi-runtime AI agent configuration, and Cargo excluded-crate CI hygiene (additive milestone tooling for an existing Rust + ESP32-C3 repository — see `.planning/codebase/STACK.md` for the existing application/firmware stack)
**Researched:** 2026-12-04
**Confidence:** HIGH (local host/repo state and VHS primary docs verified directly; cross-runtime conventions and GitHub media limits cross-checked at MEDIUM)

## Recommended Stack

### Core Technologies

| Technology | Version | Purpose | Why Recommended |
|------------|---------|---------|-----------------|
| **Charm VHS** (`vhs`) | `0.12.1` (Homebrew stable; **not yet installed** locally) | Declarative `.tape` → animated terminal demos (`.gif`, `.mp4`, `.webm`, `frames/` PNGs) & `Screenshot` `.png`s | Reproducible demos as versioned text files. Drives `xterm.js` in headless Chrome/Chromium via `ttyd`, supports `Set Columns`/`Set Rows` (exact column alignment for `vagcan` tables and `ratatui` TUIs), `Hide`/`Show` (conceals `vagcan dev sim` startup/teardown), `Wait+Screen@<dur> /regex/` (deterministic sync without brittle sleeps), `Env KEY "VAL"`, `Source` (shared theme header), and multi-target `Output` in a single pass. **Confidence: HIGH** (verified via `brew info vhs` + official `charmbracelet/vhs` README). |
| **ttyd** | `1.7.7` (pulled automatically by `brew install vhs`) | Headless PTY-to-WebSocket terminal bridge used internally by VHS | Required runtime dependency of VHS (`vhs` spawns `ttyd` to host the interactive shell and PTY session for `vagcan` + `vag-uds-sim`). Installed automatically by Homebrew with `vhs`. **Confidence: HIGH**. |
| **FFmpeg** | `9.0.1` (**already installed** at `/opt/homebrew/bin/ffmpeg`) | Frame-to-GIF/MP4/WebM encoding for VHS, plus hardware OLED video transcoding (`libx264`) and EXIF/GPS metadata stripping (`-map_metadata -1`) | Required by VHS and already present on the host with `gif`, `libx264`, `libvpx`, and `libvpx-vp9` encoders. Note: this Homebrew build does **not** include `libwebp` — use `img2webp`/`gif2webp` (below) for animated WebP. **Confidence: HIGH** (verified via `ffmpeg -version` & `ffmpeg -encoders`). |
| **libwebp CLI** (`img2webp`, `gif2webp`, `cwebp`, `webpmux`) | Homebrew `webp` (**already installed** at `/opt/homebrew/bin/`) | Converting VHS `frames/` PNGs or GIFs into tiny true-color animated `.webp` demos and compressing hardware photos | Animated WebP renders natively inline on GitHub README (`![]()` / `<img>` / `<picture>`) with reliable autoplay, true 24-bit color (no 256-color GIF dithering on `ratatui` charts/themes), and 5–10× smaller repo footprint than GIF — keeping demos well under GitHub's 10 MB cap while avoiding external `user-attachments` CSP flakiness. **Confidence: HIGH** (binaries verified locally; GitHub WebP support verified at MEDIUM). |
| **Google Chrome** (headless via `go-rod`) | Installed at `/Applications/Google Chrome.app` | Headless Chromium renderer invoked by VHS to rasterize `xterm.js` frames | Already installed on this macOS M4 host; VHS's `go-rod` launcher automatically locates `/Applications/Google Chrome.app` without downloading a duplicate ~170 MB Chromium binary. **Confidence: HIGH** (verified locally). |
| **Cascadia Mono NF** (or JetBrainsMono Nerd Font) | **Already installed** on macOS (`Cascadia Mono NF`, `Cascadia Code NF`) | Monospace font for VHS recordings | `crates/cli/vag-cli-core/src/ui/chart.rs:353` renders live `vagcan watch` charts with `Marker::Braille` (`U+2800..U+28FF`), and `crates/cli/vag-cli-core/src/marks.rs` uses `·`, `✓`, `✗`, `○`, `…`. A Braille-complete monospace font prevents missing-glyph tofu boxes in `xterm.js`. Using `Set FontFamily "Cascadia Mono NF, Menlo, monospace"` works immediately on this host with zero extra cask install. **Confidence: HIGH** (verified via `fc-list` & repo grep). |
| **`AGENTS.md` + `.agents/skills/`** | Open standard (adopted by Codex, Cursor, OpenCode, Zed, Gemini CLI, Claude Code ≥2.1.277) | Canonical single source of truth for cross-runtime AI agent instructions and project skills | Eliminates the 123-reference drift and broken `Claude → Codex` bulk-rename artifacts currently in `AGENTS.md` vs `CLAUDE.md` and the drifted copies in `.agents/skills/` vs `.claude/skills/`. Thin wrappers (`CLAUDE.md`, `GEMINI.md` containing `@AGENTS.md`, or symlinks) and a `.claude/skills -> ../.agents/skills` symlink keep every runtime in sync. **Confidence: MEDIUM** (cross-checked across Claude Code & Gemini CLI docs + verified local repo state). |
| **Cargo `workspace.exclude` + empty `[workspace]` + `just` recipes** | Cargo Resolver 2 / Rust `1.85+` / `just` (**already installed**) | Isolating standalone `research/` crates while keeping host research crates CI-verified | Root `Cargo.toml` `exclude` plus an inner empty `[workspace]` table prevents Cargo from walking upward into parent workspaces (essential inside `.worktrees/`), while a dedicated `just research-check` recipe + CI job prevents workspace API changes from silently breaking `research/odis-dtc/dump` and `research/measure/roles-sweep`. **Confidence: HIGH** (verified against `Cargo.toml`, `justfile`, and `.github/workflows/ci.yml`). |

### Supporting Tools & Optimizers

| Tool | Version | Purpose | When to Use |
|------|---------|---------|-------------|
| **oxipng** | `10.2.1` (Homebrew; optional, not installed) | Lossless multi-threaded PNG compression (Rust binary) | Compressing static PNG screenshots (`vagcan dev dash edit` browser UI, `measure view` HTML chart, VHS `Screenshot` frames) before committing to `docs/assets/`. **Confidence: HIGH** (verified via `brew info oxipng`). |
| **gifsicle** | `1.99` (Homebrew; optional, not installed) | Lossy/lossless GIF optimization (`-O3 --lossy=30 --colors 128`) | Only if `.gif` fallback outputs are committed alongside or instead of animated `.webp`. **Confidence: HIGH** (verified via `brew info gifsicle`). |
| **sips** | macOS built-in (`/usr/bin/sips`) | Fast image resizing (`--resampleWidth 1600`) | Zero-install resizing of phone photos of the ESP32-C3 + SSD1322 OLED hardware before `cwebp` compression. Always pair with `ffmpeg -map_metadata -1` (or `cwebp` without `-metadata all`) to strip GPS/camera EXIF data. **Confidence: HIGH** (verified locally). |
| **`.claude/settings.json`** | Tracked in git (`!.claude/settings.json` in `.gitignore`) | Claude Code `PostToolUse` auto-`rustfmt --edition 2024` hook | Keep tracked specifically for Claude Code (fixing the broken `.Codex/settings.json` text references in `AGENTS.md`). Other runtimes ignore `.claude/settings.json` and rely on `just fmt` / CI `just fmt-check`. **Confidence: HIGH** (verified in repo). |
| **`research/tools/skill-commands.py`** | Repo Python 3 script (existing) | Validates every `vagcan …` command and flag cited in skill files against `vagcan --help` | Update its glob from `.claude/skills/*/SKILL.md` to `.agents/skills/*/SKILL.md` once `.agents/skills/` is canonical, so skill drift is caught automatically. **Confidence: HIGH** (verified in file). |

### Development Tools

| Tool | Purpose | Notes |
|------|---------|-------|
| **`just`** | Single entry point for all local checks, builds, firmware, and demo recording | Add `just research-check` (wired into `just check` and CI) and a local-only `just demos` recipe (NOT in CI, since VHS needs Chrome/ttyd/ffmpeg and visual review). |
| **`vagcan dev sim`** (`crates/uds/vag-uds-sim`) | Unix PTY virtual VAG car speaking LAWICEL slcan | Prints PTY path (`/dev/ttysNNN`) to stdout and status to stderr; pairs with a deterministic synthetic `VAGCAN_HOME` fixture (mirroring `crates/cli/vag-cli/tests/e2e.rs`) for reproducible VHS demos, and supports `vagcan dev sim --from drive.csv --vin <VIN>` to swap in real-car recordings later with zero tape changes. |
| **`Swatinem/rust-cache@v2`** | GitHub Actions Rust dependency cache | Already used in `.github/workflows/ci.yml` with `workspaces: research/dash/host` and `workspaces: crates/dash/vag-dash-fw`; reuse with multiline `workspaces:` for any new `research-check` CI job. |

## Installation

```bash
# 1. Terminal demo recording (pulls ttyd 1.7.7; uses already-installed ffmpeg 9.0.1 & Chrome.app)
brew install vhs

# 2. Optional image/GIF optimizers for docs/assets/ (cwebp, img2webp, gif2webp, sips already installed)
brew install oxipng gifsicle

# 3. Optional font (skip if using already-installed "Cascadia Mono NF")
# brew install --cask font-jetbrains-mono-nerd-font

# Verify VHS toolchain end-to-end
vhs --version && ttyd --version && ffmpeg -version | head -n 1 && img2webp -version
```

> **Already installed on this host (no action needed):** `ffmpeg 9.0.1`, `cwebp`, `img2webp`, `gif2webp`, `webpmux`, `sips`, `Google Chrome.app`, `Cascadia Mono NF`, `just`, `bun`.

## Alternatives Considered

| Recommended | Alternative | When to Use Alternative |
|-------------|-------------|-------------------------|
| **Charm VHS** (`.tape` → `frames/` + `img2webp` / `.gif`) | **asciinema** + **agg** (`.cast` → `.gif`) | Use `asciinema` + `agg` if you want to record an *ad-hoc live* session in a real car on a laptop and turn the raw `.cast` into a GIF later without scripting keystrokes. For scripted, reproducible CLI/TUI demos against `vag-uds-sim` where a single `just demos` re-renders after UI tweaks, VHS is vastly superior. |
| **Animated `.webp`** committed in `docs/assets/` (via VHS `Output frames/` + `img2webp` or `gif2webp`) | **GIF** committed in `docs/assets/` | Use GIF only if a downstream viewer (e.g., an old email client or crates.io renderer without WebP support) fails to animate WebP. On GitHub README, modern browsers, and VS Code Markdown preview, animated WebP renders identically to GIF at 1/5–1/10th the size with full 24-bit color. |
| **Animated `.webp`** (short loops, repo-relative) + **GitHub `user-attachments` H.264 MP4** (longer >15s real-car OLED video only) | **Repo-relative `<video src="docs/assets/demo.mp4">`** | Never use repo-relative `<video>` in GitHub README (unreliable/stripped across GitHub views). Use `user-attachments` H.264 MP4 (uploaded via GitHub issue/PR drag-and-drop and pasted as a bare URL on its own line) **only** for long real-world hardware videos (>10–15 s) where even animated WebP exceeds ~3–5 MB. |
| **Thin `@AGENTS.md` wrapper files** (`CLAUDE.md`, `GEMINI.md`) **or** git symlinks | **Separate maintained `CLAUDE.md` / `GEMINI.md` / `AGENTS.md`** | Never maintain separate copies (caused the current 123-ref drift). Between `@AGENTS.md` wrapper vs `ln -s AGENTS.md CLAUDE.md`: use **`@AGENTS.md` wrapper files** if Windows contributors without git symlink support might clone the repo (also allows runtime-specific 1-line notes, e.g., Claude's `.claude/settings.json` hook), or **symlinks** if macOS/Linux-only simplicity is preferred. Both Claude Code and Gemini CLI natively expand `@AGENTS.md` (`@./AGENTS.md`) at startup. |
| **`.agents/skills/` canonical + `.claude/skills -> ../.agents/skills` symlink** | Duplicate skill directories | Gemini CLI, Codex, and OpenCode natively discover `.agents/skills/`. Claude Code scans `.claude/skills/` and follows relative directory symlinks — a single directory symlink eliminates drift completely while keeping `git diff` clean. (Note: update `.gitignore` to allow `!.claude/skills` as a symlink rather than trailing-slash directory `!.claude/skills/`.) |
| **Explicit list of host research crates in `just research-check`** | Dynamic `find research -name Cargo.toml` loop | A blind `find` loop breaks on `research/dash/probes` (ESP32-C3 `no_std` crate with its own `rust-toolchain.toml` and `.cargo/config.toml` that cannot compile for host) and would re-check `research/dash/host` (already covered by `just host-check`). Explicit per-crate checks in `just research-check` stay fast, predictable, and honest. |

## What NOT to Use

| Avoid | Why | Use Instead |
|-------|-----|-------------|
| `Set Env KEY "VAL"` in VHS `.tape` files | **Invalid VHS syntax** (common AI hallucination); VHS silently fails or errors on parse. | Top-level `Env KEY "VAL"` (verified in `charmbracelet/vhs` README). |
| Combining `Set Columns` with `Set Width` (or `Set Rows` with `Set Height`) | Explicitly forbidden in VHS `0.12.x` (`Set Columns` derives pixel width from font metrics + padding/margin). | Use `Set Columns` + `Set Rows` exclusively for deterministic terminal geometry (e.g. `Set Columns 96` + `Set Rows 28`). |
| `VAGCAN_DEVICE` left visible during non-sim-themed demos without intending it | `crates/cli/vag-cli-core/src/device.rs:125` intentionally prints `note: adapter from VAGCAN_DEVICE=/dev/ttys...` on stderr whenever `VAGCAN_DEVICE` is used without `--device`. | Either embrace it as honest sim usage OR pass `--device "$PORT"` inside a wrapper/alias if showing clean production-like output (while keeping `VAGCAN_HOME` isolated). Never hide or patch `device.rs`'s safety note. |
| Running `vagcan dev sim` inside VHS without a cleanup `trap` | If VHS aborts or finishes, an orphaned background `vagcan dev sim` holds a PTY open until manual kill. | Launch `vagcan dev sim` in a small helper script (e.g., `scripts/demo-env.sh` or `just demos` wrapper) that spawns the sim, captures its stdout PTY line into a file/env, creates a temp `VAGCAN_HOME`, runs `vhs`, and `trap 'kill "$SIM_PID" 2>/dev/null; rm -rf "$TMP"' EXIT` tears everything down cleanly. |
| `#gh-dark-mode-only` / `#gh-light-mode-only` image URL fragments | Officially deprecated by GitHub in favor of standard HTML5 `<picture>`. | `<picture><source media="(prefers-color-scheme: dark)" srcset="..."><source media="(prefers-color-scheme: light)" srcset="..."><img alt="..." src="..."></picture>`. |
| Repo-relative `<video src="docs/assets/foo.mp4">` in `README.md` | Fails to render or autoplay across GitHub web/mobile/raw views. | Animated `.webp` (`![...](docs/assets/demo.webp)`) for terminal demos & short loops; bare `https://github.com/user-attachments/assets/...` URL (H.264 MP4) on its own line for long hardware videos. |
| Committing raw phone photos/videos or large unoptimized GIFs (>3 MB) to git | Bloats clone size permanently in git history (and leaks GPS/device EXIF metadata from car photos!). | Strip metadata (`-map_metadata -1`), resize photos to ≤1600 px (`sips` + `cwebp -q 82`, target <250 KB), keep terminal animated `.webp` files <500 KB–1.5 MB, and never commit raw `.mov`/`.heic`. |
| `vhs publish` (`vhs.charm.sh`) for README assets | Hosts project documentation on an external third-party service outside repository version control. | Commit compact, regenerated animated `.webp` (or optimized `.gif`) + `.tape` sources in the repo (`docs/demos/` + `docs/assets/`). |
| Checking excluded crates with `cargo check --manifest-path ...` from repo root | Cargo discovers `.cargo/config.toml` and `rust-toolchain.toml` from CWD, not `--manifest-path` (explicitly warned in root `Cargo.toml:67-70`). | Always `cd <crate-dir> && cargo ...` inside `just` recipes, matching `fw-check` and `host-check`. |
| Installing `@opengsd/gsd-core` inside `.agents/` | Explicitly out of scope; vendors ~100+ upstream framework files into the project repo. | Keep GSD installed globally/externally and document setup in contributor dev-setup docs. |
| Putting `.claude/skills/` with a trailing slash in `.gitignore` if `.claude/skills` becomes a symlink | In git, `!.claude/skills/` only negates a directory, NOT a symlink (`mode 120000`)! | Use `!.claude/skills` (no trailing slash) in `.gitignore` when `.claude/skills` is a symlink to `../.agents/skills`. |

## Stack Patterns by Variant

### Pattern 1: Charm VHS + `vag-uds-sim` PTY Pipeline (macOS M4)

**Goal:** Reproducible terminal demos for `info`, `units`, `faults`, `watch` (`ratatui` Braille chart), and `measure` — running offline against `vag-uds-sim` today, with a 1-line swap to real-car captures (`vagcan dev sim --from drive.csv --vin <VIN>`) later.

1. **Shared visual preset (`docs/demos/common.tape`):**
   ```tape
   Set Shell "bash"
   Set FontFamily "Cascadia Mono NF, Menlo, monospace"
   Set FontSize 16
   Set Columns 96
   Set Rows 28
   Set Padding 18
   Set Margin 14
   Set MarginFill "#1e1e2e"
   Set BorderRadius 10
   Set WindowBar Colorful
   Set Theme "Catppuccin Mocha"
   Set Framerate 20
   Set TypingSpeed 45ms
   Set CursorBlink false
   ```
   - Why `Framerate 20`: `vagcan` polls at 2–10 Hz and CLI commands print in bursts; 20 fps looks crisp while cutting frame count and file size 3× vs 60 fps.
   - Why `Set Columns 96` + `Set Rows 28`: `vagcan` tables and `ratatui` charts format cleanly at 80–100 columns; exact column sizing prevents awkward line wraps in `faults` and `units`.
   - Why `Source docs/demos/common.tape`: keeps all 5 demos visually cohesive without duplicating settings.

2. **Clean PTY + synthetic `VAGCAN_HOME` orchestration (outside the `.tape`):**
   - Wrap `vhs` in a small bash harness invoked by `just demos`:
     1. Build release `vagcan` (`cargo build --release -p vag-cli`), prepend `$PWD/target/release` to `PATH`.
     2. Populate a temp `VAGCAN_HOME` (either via a tiny synthetic fixture generator reusing the pattern in `crates/cli/vag-cli/tests/e2e.rs`, or a committed synthetic `docs/demos/car.toml` + small synthetic sqlite builder — **never** real Ross-Tech data or VINs in git, per repo policy!).
     3. Start `vagcan dev sim docs/demos/car.toml` in the background with stdout redirected to a temp file; wait for line 1 (`/dev/ttys...`), export `VAGCAN_DEVICE`, `VAGCAN_HOME`, `VAGCAN_PROJECT`.
     4. Set `trap 'kill "$SIM_PID" 2>/dev/null || true; rm -rf "$TMPDIR"' EXIT`.
     5. Run `vhs docs/demos/<name>.tape`.
   - Inside each `.tape`, use `Hide` / `Show` to set a clean prompt (`PS1='$ '`, `clear`) and `Wait+Screen@10s` to sync deterministically on command output or `ratatui` TUI render before `Sleep`ing and sending `q` / `Ctrl+C` cleanly.
   - **Swapping in a real-car recording later:** Run `vagcan dev sim --from drive.csv --vin <VIN> > /tmp/real-car.toml` locally (outside git) and pass `DEMO_CAR=/tmp/real-car.toml DEMO_HOME=~/.vagcan just demos` — the `.tape` scripts need zero edits!

3. **Encoding to lightweight animated WebP (instead of bloated GIF):**
   - Emit lossless PNG frames from VHS (`Output /tmp/vhs-frames/`), or `.gif` + `gif2webp`:
     - **Best quality (true color, zero 256-color dithering on `ratatui` charts):**
       ```bash
       # VHS writes Output target/demo-frames/<name>/ (PNG sequence at 20 fps = 50 ms/frame)
       img2webp -loop 0 -d 50 -lossy -q 85 -m 6 target/demo-frames/<name>/*.png -o docs/assets/demo-<name>.webp
       ```
       *(Or `-lossless -m 6` — on flat terminal backgrounds, lossless animated WebP is often even smaller than lossy and completely razor-sharp! Test both `-lossless -m 6` vs `-lossy -q 85 -m 6` on the first recording.)*
     - **Fast fallback from VHS GIF:**
       ```bash
       gif2webp -q 85 -m 6 docs/assets/demo-<name>.gif -o docs/assets/demo-<name>.webp
       ```
   - Also emit static high-DPI snapshots from the same run using `Screenshot docs/assets/watch.png` (compressed via `oxipng -o 4`) for places where a still image works better than motion (e.g., `docs/` reference pages).

---

### Pattern 2: GitHub README & `docs/` Media Optimization

**If embedding terminal demos (`watch`, `faults`, `units`, `info`, `measure`):**
- Use **repo-relative animated `.webp`** under `docs/assets/` via standard Markdown or `<img width="760">`:
  ```html
  <img src="docs/assets/demo-watch.webp" alt="vagcan watch live telemetry and Braille chart" width="760">
  ```
- Target budget: **< 500 KB** for short CLI demos (`info`, `units`, `faults`), **< 1.5 MB** for animated TUI demos (`watch`, `measure`), total committed `docs/assets/` under **~5 MB**.

**If embedding real hardware photos (ESP32-C3 board, wiring, OLED in car) or browser UI screenshots (`dev dash edit`, `measure view`):**
- Resize photos to ≤1600 px wide, strip EXIF/GPS metadata, and convert to `.webp` (or `.png` + `oxipng` for crisp vector/UI screenshots):
  ```bash
  # Hardware photo: strip EXIF/GPS, resize max width 1400px, encode WebP (~100-250 KB)
  ffmpeg -i raw-oled.jpg -vf "scale='min(1400,iw)':-2" -map_metadata -1 -frames:v 1 /tmp/clean.png
  cwebp -q 82 -m 6 /tmp/clean.png -o docs/assets/dash-oled.webp
  ```
- If providing dark/light-adaptive diagrams or logos, use standard `<picture>` with `prefers-color-scheme` (never `#gh-dark-mode-only`).

**If embedding a longer real-world OLED video (>10–15 s shot on phone in the car):**
- Transcode with `ffmpeg` (`libx264`, web-safe `yuv420p`, audio & GPS metadata stripped, ≤10 MB for GitHub Free accounts):
  ```bash
  ffmpeg -i raw-oled.mov -an -map_metadata -1 \
    -vf "scale='min(1280,iw)':-2,fps=30" \
    -c:v libx264 -profile:v high -level 4.0 -pix_fmt yuv420p -crf 24 -preset slow \
    -movflags +faststart oled-in-car.mp4
  ```
- Upload via GitHub's native drag-and-drop into an issue/PR/README editor to obtain a `https://github.com/user-attachments/assets/<uuid>` URL and paste it on its own line in `README.md` (with a crisp static `.webp` fallback photo right beside/below if CSP ever blocks playback). Do **not** commit multi-MB `.mp4` files into git.

---

### Pattern 3: Multi-Runtime Agent Instructions & Skills

**Canonical layout:**
```
AGENTS.md                      # Canonical project instructions (clean, zero .Codex artifacts)
CLAUDE.md                      # Thin wrapper: `@AGENTS.md` (or symlink -> AGENTS.md)
GEMINI.md                      # Thin wrapper: `@AGENTS.md` (or symlink -> AGENTS.md)
.agents/
  skills/
    cleanup/SKILL.md           # Canonical skills (natively read by Gemini CLI, Codex, OpenCode)
    use-vagcan/SKILL.md
.claude/
  settings.json                # Tracked Claude Code PostToolUse rustfmt hook
  skills -> ../.agents/skills  # Relative symlink so Claude Code discovers canonical skills
```

**Why `@AGENTS.md` wrapper over symlink for `CLAUDE.md`/`GEMINI.md` (or vice versa):**
- **`@AGENTS.md` wrapper (recommended default):** Works identically on macOS, Linux, AND Windows checkouts without requiring git `core.symlinks = true`; both Claude Code (`@AGENTS.md`) and Gemini CLI (`@./AGENTS.md`) natively expand `@`-imports at startup; allows a 1-line runtime note if ever needed (e.g., pointing Claude Code at `.claude/settings.json`). Note: verify whether Claude Code's `@AGENTS.md` and Gemini CLI's `@./AGENTS.md` accept `@./AGENTS.md` uniformly — both parse `@./AGENTS.md` cleanly.
- **Symlink (`ln -s AGENTS.md CLAUDE.md`):** Zero import-parser dependency; best if strictly macOS/Linux. Either way, **never** duplicate prose across files.
- **`.gitignore` update:** Change `!.claude/skills/` → `!.claude/skills` (no trailing slash) when converting `.claude/skills` into a relative symlink `../.agents/skills`, and add `!.agents/` clarity if needed (currently `.agents/` is not ignored).
- **Script update:** Point `research/tools/skill-commands.py` at `.agents/skills/*/SKILL.md` so skill validation checks the canonical source.

---

### Pattern 4: Cargo Excluded Research Crates & CI Hygiene

**Current gap verified in repo:**
- Root `Cargo.toml` `exclude` has 4 entries (`crates/dash/vag-dash-fw`, `research/dash/host`, `research/dash/probes`, `research/odis-dtc/dump`) and is **missing `research/measure/roles-sweep`**.
- `research/measure/roles-sweep/Cargo.toml` and `research/odis-dtc/dump/Cargo.toml` BOTH already have `[workspace]` (empty table) and link workspace crates (`vag-data-labels`, `vag-cli-measure`, `vag-cli-core`), yet neither is checked by `just check` or `.github/workflows/ci.yml`.
- `research/dash/probes/Cargo.toml` is a standalone ESP32-C3 (`riscv32imc-unknown-none-elf`, `edition = "2021"`) hardware recon crate with zero workspace crate dependencies — keep excluded and do **not** mix it into host checks.

**Prescriptive setup:**
1. Add `"research/measure/roles-sweep"` to root `Cargo.toml` `[workspace].exclude`.
2. Add a `research-check` recipe in `justfile` (and wire it into `just fmt` and `just check`):
   ```just
   # CI `research`: host research crates outside the workspace that link workspace crates
   research-check:
       cd research/odis-dtc/dump && cargo fmt -- --check && cargo clippy --all-targets -- -D warnings
       cd research/measure/roles-sweep && cargo fmt -- --check && cargo clippy --all-targets -- -D warnings
   ```
   *(Always `cd` into each excluded crate's directory — never rely on `--manifest-path` from root.)*
3. Add a matching `research` job in `.github/workflows/ci.yml` that runs `just research-check` (with `libdbus-1-dev libudev-dev pkg-config` because `vag-cli-core` pulls `btleplug`/`tokio-serial`, plus `Swatinem/rust-cache@v2` with multiline `workspaces:` covering both paths).

## Version Compatibility

| Package / Tool A | Compatible With | Notes |
|------------------|-----------------|-------|
| `vhs 0.12.1` | `ttyd 1.7.7` + `ffmpeg 9.0.1` + macOS Chrome.app | Verified via Homebrew dependency graph (`vhs` depends on `ffmpeg`, `ttyd`). `vhs 0.12.x` adds `Set Columns`/`Set Rows` and `ScrollUp`/`ScrollDown`. |
| `ffmpeg 9.0.1` (Homebrew macOS) | `gif`, `libx264`, `libvpx`, `libvpx-vp9` | **Does NOT ship `libwebp`** in this Homebrew build. Use Homebrew's `webp` CLI tools (`img2webp`, `gif2webp`, `cwebp`, already installed) for animated and static WebP encoding. |
| `vag-cli-core` (`ratatui 0.29` `Marker::Braille`) | `xterm.js` (inside VHS) + `Cascadia Mono NF` | Requires a Braille-complete monospace font in `Set FontFamily`; verified `Cascadia Mono NF` is installed on host. |
| `CLAUDE.md` / `GEMINI.md` (`@./AGENTS.md`) | Claude Code + Gemini CLI + Codex + OpenCode | Both Claude Code and Gemini CLI expand `@./AGENTS.md`; Codex/Cursor/OpenCode read `AGENTS.md` natively; Claude Code ≥2.1.277 also falls back to `AGENTS.md` when `CLAUDE.md` is absent. |
| `.claude/skills -> ../.agents/skills` | Claude Code + Gemini CLI + Codex + OpenCode | Gemini CLI/Codex/OpenCode read `.agents/skills/` natively; Claude Code follows the `.claude/skills` symlink. Requires `!.claude/skills` (no trailing slash) in `.gitignore`. |
| `research/measure/roles-sweep` (`edition = "2024"`) | Rust `>= 1.85` + workspace `vag-cli-measure`, `vag-cli-core` (`test-util`), `vag-data-labels` | Must stay excluded in root `Cargo.toml` AND keep its empty `[workspace]` table so worktree builds never walk into the outer workspace. |

## Sources

- **Charm VHS official README** (`https://raw.githubusercontent.com/charmbracelet/vhs/main/README.md`) — verified exact `.tape` commands (`Env KEY "VAL"`, `Set Columns`/`Set Rows`, `Wait+Screen`, `Hide`/`Show`, `Source`, `Screenshot`, multi-`Output`) (**HIGH**)
- **Local macOS host verification** (`brew info --json=v2 vhs ttyd gifsicle oxipng`, `ffmpeg -version`, `ffmpeg -encoders`, `fc-list`, `command -v`) — verified installed tools, exact versions, missing `libwebp` in `ffmpeg`, presence of `img2webp`/`gif2webp`/`cwebp`/`Chrome.app`/`Cascadia Mono NF` (**HIGH**)
- **Local repository inspection** (`Cargo.toml`, `justfile`, `.github/workflows/ci.yml`, `.gitignore`, `.claude/settings.json`, `docs/virtual-car.md`, `crates/cli/vag-cli/tests/e2e.rs`, `crates/cli/vag-cli-core/src/device.rs`, `crates/cli/vag-cli-core/src/ui/chart.rs`, `crates/cli/vag-cli-core/src/marks.rs`, `research/*/Cargo.toml`, `research/tools/skill-commands.py`) — verified PTY sim behavior, `Marker::Braille`, `VAGCAN_DEVICE` stderr note, missing `exclude` entry, and skill drift (**HIGH**)
- **GitHub Markdown media & theme support** (cross-checked web search: GitHub docs/blog, community benchmarks) — verified 10 MB image/GIF cap, 10 MB Free / 100 MB Paid video cap, `<picture>` replacing deprecated `#gh-dark-mode-only`, animated WebP inline autoplay, and repo-relative `<video>` / `user-attachments` CSP caveats (**MEDIUM**)
- **Multi-runtime AI agent conventions** (cross-checked web search: `agents.md`, Claude Code docs, Gemini CLI `geminicli.com` docs) — verified `AGENTS.md` standard, `@./AGENTS.md` imports, `context.fileName`, `.agents/skills/` native discovery, and `.claude/skills` symlink compatibility (**MEDIUM**)
- **Cargo workspace exclusion & standalone crates** (cross-checked Cargo docs & community patterns + verified against repo's existing `research/dash/host/Cargo.toml` comment) — verified dual `exclude` + empty `[workspace]` pattern and CWD vs `--manifest-path` rule (**HIGH**)

---
*Stack research for: vagcan consolidation, Charm VHS demos, GitHub README media, multi-runtime agent config, and Cargo research-crate CI*
*Researched: 2026-12-04*
