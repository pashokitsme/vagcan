# Pitfalls Research

**Domain:** Mature Rust workspace + embedded ESP32-C3 (`no_std`) repository cleanup, GSD migration, Claude→AGENTS consolidation, vehicle-safety hardening, and Charm VHS terminal demo pipeline (`vagcan`)
**Researched:** 2026-12-04
**Confidence:** HIGH (directly verified against live repository files, tests, scripts, CI workflow, and git metadata at `HEAD` `9738dd2e`)

## Critical Pitfalls

### Pitfall 1: Moving `.archive/research/` Before Updating `.gitignore` Exposes 206 MB of Proprietary Ross-Tech Binaries (or Leaves Ignored Files Stranded)

**What goes wrong:**
Moving `.archive/research/` to `research/.archive/` either (a) fails to remove `.archive/` because `git mv` only moves tracked files and leaves 206 MB of ignored files behind in `.archive/research/clb-crack/`, or (b) exposes proprietary Ross-Tech binaries, third-party reference source, and decoded label files (`bin/`, `ref/`, `samples/`, `decoded_*.txt`) as **untracked files** in `git status` if moved via `mv` before `.gitignore` is updated — one careless stage leaks proprietary material into git history. Separately, moving archived Rust probes (`rod_crack`, `tttext2-sweep`) inside `research/` silently pollutes `research/tools/orphans.py`, which walks all `.rs` files under `("crates", "research")`.

**Why it happens:**
`.gitignore:25-31` hardcodes exact root-relative paths under `.archive/research/clb-crack/`:
- `.archive/research/clb-crack/bin/`
- `.archive/research/clb-crack/ref/`
- `.archive/research/clb-crack/samples/`
- `.archive/research/clb-crack/decoded_*.txt`

Verified via `git status --ignored -s .archive/`, the local checkout currently contains all four plus `.archive/research/clb-crack/.venv/`, `.archive/research/clb-crack/rod_crack/Cargo.lock`, and `.archive/research/labels/tttext2-sweep/Cargo.lock`. Meanwhile, `research/tools/orphans.py:35-43` walks every subdirectory of `research/` skipping only `"target"` — it has never had to skip `".archive"`.

**How to avoid:**
1. **Update `.gitignore` first** (before moving any files on disk): mirror the four `clb-crack` rules to `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` (keeping the old lines temporarily until the move finishes, then removing them in the same commit).
2. Delete regenerable `.archive/research/clb-crack/.venv/` first.
3. Move tracked files with `git mv .archive/research research/.archive`, then move any preserved local ignored dirs (`bin/`, `ref/`, `samples/`, `decoded_*.txt`) with plain `mv` into `research/.archive/clb-crack/` **only after** verifying `git check-ignore -v research/.archive/clb-crack/bin/foo` matches.
4. Update `research/tools/orphans.py:39` to skip `".archive"` alongside `"target"` in `dirnames`.
5. Update `.archive/research/` citations in `research/`, `crates/`, `ARCHITECTURE.md`, and `AGENTS.md` (50+ files reference `.archive/`), and preserve the "Do not retry" negative-results list from `.archive/README.md:153-175` (minus the committed XML garbage `</content>` / `</invoke>` at lines 176–177) inside `research/.archive/README.md`.

**Warning signs:**
- `git status` suddenly lists `research/.archive/clb-crack/bin/`, `ref/`, `samples/`, or `decoded_*.txt` as untracked.
- `rmdir .archive` fails with `Directory not empty`.
- `python3 research/tools/orphans.py` reports non-zero prod callers inside `research/.archive/`.

**Phase to address:**
Phase 1 (Archive & Local Clutter Cleanup).

---

### Pitfall 2: Blind Git Branch / Stash / Worktree Cleanup Destroys Genuinely Unmerged Work Because Squash-Merged PRs Appear Unmerged

**What goes wrong:**
Deleting all branches reported by `git branch --no-merged HEAD` permanently destroys unmerged research and code on `feat/rod-shifted-poc` (2 commits, +909 lines including `crates/data/vag-data-labels/examples/rod-shifted.rs` and `dev vcds rod --mask` PoC) and `fix/vcds-file-ladder` (1 commit, +82 lines in `research/vcds-registry/README.md`). Conversely, trusting `git branch --merged HEAD` leaves 19 already-squash-merged PR branches (`#44`–`#59`) behind. Furthermore, `git branch -D` refuses to delete branches attached to prunable worktrees until `git worktree prune` runs first.

**Why it happens:**
GitHub squash-merges rewrite commit SHAs on `master`, breaking git ancestry checks:
- **42 `worktree-agent-*` branches**: all 42 are ancestors of `HEAD` (`git branch --no-merged HEAD --list 'worktree-agent-*'` is empty) — safe to delete.
- **21 local `--no-merged` branches**: 19 were squash-merged onto `master` (`chore/cleanup-2026-10-21` = `#57`, `feat/one-source-per-run` = `#56`, `feat/dash-edit-saves` = `#58`, `feat/unit-names-from-source` = `#59`, `feat/odis-freeze-frame-mux` = `#53`, `feat/adaptations-read` = `#51`, `feat/vcds-machine-wide` = `#50`, `feat/virtual-car` = `#49`, `fix/ctrl-c` = `#48`, `feat/faults-freeze-frames` = `#47`, `chore/drop-vagcan-measure-bin` = `#46`, `fix/guard-sensors-unit` = `#44`, etc.), whereas **2 (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`) are genuinely unmerged** and still referenced by prunable worktrees `.worktrees/rod-shifted` and `.worktrees/vcds-ladder`.
- **18 remote-only branches** (`origin/feat/cli-verbosity`, `origin/refactor/dash-core`, etc.) also exist on `origin`.
- **2 stashes**: `stash@{0}` (`85dd13d`) deletes `.archive/research/labels/odis-project-mapping.md` and edits `README.md`; `stash@{1}` (`86353af`) modifies pre-restructure paths (`crates/vag-data/src/rod/crack.rs`, `crates/vagcan/src/*`, `USAGE.md` — deleted 2026-09-13).

**How to avoid:**
1. Run `git worktree prune` first (removes the 3 dead metadata entries `.worktrees/{flash,rod-shifted,vcds-ladder}`).
2. **Explicitly protect `feat/rod-shifted-poc` and `fix/vcds-file-ladder`** (keep the branches or archive their patches / confirm owner disposition before deleting).
3. For each of the other 19 `--no-merged` branches, verify against `git log --grep` / `git diff` that its changes are already on `master` before deleting with `git branch -D`.
4. Delete all 42 `worktree-agent-*` branches with `git branch -d` (lowercase `-d`, which refuses if any turns out unmerged).
5. Inspect full diffs of `stash@{0}` and `stash@{1}` (`git stash show -p`) to confirm nothing unique remains before `git stash drop` (never blind `git stash clear`).
6. Keep remote branch pruning (`git push origin --delete`) separate and explicitly owner-approved.

**Warning signs:**
- Running `git branch -D $(git branch --no-merged ...)` without an explicit verified list.
- `error: Cannot delete branch 'feat/rod-shifted-poc' checked out at '.../.worktrees/rod-shifted'`.
- Deleting `stash@{1}` without checking whether any `.rod` crack heuristic in its 422-line diff was missed when `vag-data` became `vag-data-labels`.

**Phase to address:**
Phase 2 (Agent Consolidation & Git Hygiene).

---

### Pitfall 3: Consolidating `CLAUDE.md`/`.claude/` → `AGENTS.md`/`.agents/` Breaks the Auto-Format Hook, `skill-commands.py`, and `.gitignore`, or Commits Broken `.Codex` Artifacts

**What goes wrong:**
Four independent things break during agent-instruction consolidation:
1. **Broken bulk-rename prose gets committed**: the currently untracked `AGENTS.md` and `.agents/skills/` were created by a mechanical `Claude → Codex` find-and-replace and contain corrupted strings (`Assisted-By: Codex Fable 5 <noreply@anthropic.com>`, `Codex-Session:`, `[.Codex/settings.json](.Codex/settings.json)`, `!.Codex/settings.json`, `"It only fires inside **Codex**. Other editors/agents (Codex, etc.) do not run it"`, and `.Codex/skills/` in `.agents/skills/cleanup/SKILL.md:141,275,377`).
2. **Auto-format hook dies silently**: Claude Code only reads `.claude/settings.json` (never `.agents/settings.json`). Moving or deleting `.claude/settings.json` silently disables the `PostToolUse` `rustfmt --edition 2024` hook, causing formatting drift on Rust edits.
3. **`skill-commands.py` returns a silent false-positive pass**: `research/tools/skill-commands.py:56` hardcodes `glob.glob(".claude/skills/*/SKILL.md")`. If `.claude/skills/` is deleted without updating the script (or symlinking), `glob.glob` returns `[]` and the script prints nothing and exits `0`!
4. **`.gitignore` negation rule stops matching**: `.gitignore:7-18` deliberately uses `.claude/*` (not `.claude/`) with `!.claude/skills/` and `!.claude/settings.json` because git never descends into an ignored directory. Switching to `.claude/` breaks tracking of `.claude/settings.json` and any symlink under `.claude/`.

**Why it happens:**
123 tracked references across `crates/`, `justfile:157,164`, `.github/workflows/ci.yml:160,202`, `crates/dash/vag-dash-fw/ram-budget.sh:9,39,119`, `crates/cli/vag-cli-core/tests/source_guard.rs:1,172`, `ARCHITECTURE.md`, and `docs/virtual-car.md` point to `CLAUDE.md` or `.claude/`. Treating consolidation as a simple rename misses tool-specific discovery paths (`.claude/settings.json`, `CLAUDE.md`, `GEMINI.md`, `.agents/skills/`).

**How to avoid:**
1. **Build canonical `AGENTS.md` from tracked `CLAUDE.md`** (NOT from the broken untracked `AGENTS.md`), rewriting Claude-specific phrasing cleanly by hand (generic `Assisted-By:` example, keep `.claude/settings.json` accurately documented as Claude Code's hook, scrub every `.Codex` artifact).
2. Make `CLAUDE.md` and `GEMINI.md` thin wrappers (or symlinks to `AGENTS.md` — verify `git diff` and tool compatibility; a symlink `CLAUDE.md -> AGENTS.md` keeps 0 drift on macOS/Linux).
3. Keep `.claude/settings.json` tracked in place (keep `.claude/*` + `!.claude/settings.json` in `.gitignore`). Make `.agents/skills/` canonical (fixing `.Codex/skills/` and removing deleted `todo/` / `.archive/` steps from `cleanup/SKILL.md`), and either symlink `.claude/skills -> ../.agents/skills` or update `research/tools/skill-commands.py:56` to read `.agents/skills/*/SKILL.md` **and assert at least one skill file was matched** (`assert skills, "no SKILL.md files found"`).
4. Update the 123 `CLAUDE.md` references in `justfile`, `.github/workflows/ci.yml`, `ram-budget.sh`, `source_guard.rs`, `docs/`, `ARCHITECTURE.md`, and `crates/` comments, and run `grep -rn 'Codex\|\.claude/skills\|CLAUDE\.md'` to verify zero stray broken refs.

**Warning signs:**
- `python3 research/tools/skill-commands.py target/e2e/vagcan` outputs zero lines and exits `0`.
- `grep -rn '\.Codex\|Codex Fable' AGENTS.md .agents/` returns hits.
- Editing a `.rs` file in Claude Code stops auto-formatting with hard tabs.

**Phase to address:**
Phase 2 (Agent Consolidation & Git Hygiene).

---

### Pitfall 4: Unifying `safety::road_speed_kmh` With `vag_uds_client::guard::road_speed` Breaks Every Parked Car If Stripped Payload vs Full PDU Framing Is Confused (and Touches ESP32-C3 `no_std` + RAM Budget)

**What goes wrong:**
`crates/cli/vag-cli-diag/src/safety.rs:32-34` calls `uds.read_data_by_identifier(SPEED_DID)`, which **already strips the 3-byte positive-response header `[0x62, 0xF4, 0x0D]`** and returns only the payload slice (`&[kmh]`, 1 byte). By contrast, `crates/uds/vag-uds-client/src/guard.rs:297-302` (`guard::road_speed(answer: &[u8])`) expects the **full 4-byte raw UDS PDU** `[0x62, 0xF4, 0x0D, kmh]`. Passing `read_data_by_identifier`'s stripped bytes directly to `guard::road_speed(&data)` compiles cleanly and **always returns `None` (`NotStationary::Unknown`)**, silently breaking `units --identify`, `sensors --unit`, `adaptations`, and `faults --extended` on every parked vehicle.

Additionally, `vag-uds-client` is a `no_std` crate linked directly into ESP32-C3 firmware (`crates/dash/vag-dash-fw`). Any change to `crates/uds/vag-uds-client/src/guard.rs` that pulls in `std::` or grows static RAM breaks `just no-std`, `just fw-check`, or `just fw-ram`.

**Why it happens:**
`CONCERNS.md:71` summarizes the J2 fix as "Reuse `vag_uds_client::guard::road_speed` directly in `crates/cli/vag-cli-diag/src/safety.rs`." Without reading both call signatures side by side, it is easy to pass the stripped `Vec<u8>` from `read_data_by_identifier` instead of either:
- extracting a shared `no_std` `pub fn road_speed_data(data: &[u8]) -> Option<u8>` (`match data { [kmh] => Some(*kmh), _ => None }`) called by both `guard::road_speed` and `safety::road_speed_kmh`, **or**
- issuing `uds.request(0x22, &SPEED_DID.to_be_bytes())` in `safety::road_speed_kmh` and passing the full response PDU into `guard::road_speed(&resp)`.

**How to avoid:**
1. Prefer extracting `pub fn road_speed_payload(data: &[u8]) -> Option<u8>` (1-byte strict match `[kmh] => Some(*kmh)`) inside `vag_uds_client::guard`, called by `guard::road_speed` (after matching `[0x62, 0xF4, 0x0D, rest @ ..]`) and by `safety::road_speed_kmh` — zero extra allocation, keeps `AsyncUdsClient::read_data_by_identifier` semantics, and stays 100% `no_std`.
2. Add explicit unit tests in `crates/cli/vag-cli-diag/src/safety.rs` covering:
   - 0-byte payload `&[]` → `None` (`NotStationary::Unknown`)
   - 2-byte little-endian payload `&[0x00, 0x0A]` (25.6 km/h at ×0.01) → `None` (`NotStationary::Unknown`, NOT `Some(0)`!)
   - 1-byte `&[0]` → `Some(0)` (stationary)
   - 1-byte `&[30]` → `Some(30)` (`NotStationary::Moving(30)`)
3. Run `just no-std`, `just fw-check`, and `just fw-ram` before and after any edit to `vag-uds-client`, recording the static-RAM delta (should be `0 B`).

**Warning signs:**
- Existing tests `road_speed_comes_from_the_standard_parameter` and `the_guard_runs_over_any_link_and_hands_it_back` in `safety.rs` fail returning `None` / `NotStationary::Unknown`.
- `just e2e trycmd=identify` or `trycmd=adaptations` fails with `cannot tell whether the car is moving` on the parked virtual car.
- `just no-std` or `just fw-ram` fails after modifying `vag-uds-client`.

**Phase to address:**
Phase 4 (Safety & CI Hardening).

---

### Pitfall 5: Guarding Mode-09 DIDs (`F802`/`F804`/`F80A`) or Touching `--while-driving` in `units --identify` Breaks Pinned CLI Tests and `trycmd` E2E Goldens

**What goes wrong:**
Three coupled tests/goldens break if `crates/cli/vag-cli-diag/src/car.rs:579-689` is edited naively:
1. **Corrupting the `F100-F1FF` count and section**: `car.rs:675-683` reads `F802`, `F804`, `F80A` *after* `scan::scan_dids`. If those three DIDs are simply appended to `ranges` passed into `scan::scan_dids`, `stats.asked` changes from `256` to `259` — breaking `tests/e2e/demo/identify.md:49` (`6 of 256 identifiers of F100-F1FF answered`) — and Mode-09 answers get mixed into `found` (`IDENTIFICATION`) instead of `info`.
2. **Breaking `every_sweep_is_refused_on_a_moving_car` and `tests/e2e/moving/refused.md`**: `crates/cli/vag-cli/src/main.rs:1498-1502` **explicitly asserts** that `units` has a `--while-driving` argument, and `tests/e2e/moving/refused.md:14` pins `help: to read it while driving anyway, add \`--while-driving\``. Changing or removing `--while-driving` without updating both breaks `just test` and `just e2e`.
3. **Destroying trycmd elisions with `just e2e-bless`**: per `docs/virtual-car.md:217-218`, `TRYCMD=overwrite` replaces `[..]` / `[PORT]` elisions next to modified lines with literal machine-specific output (e.g., `/dev/ttys012` or current timestamps), passing locally and failing on CI.

**Why it happens:**
The codebase encodes safety and UX contracts in three places at once: `crates/cli/vag-cli/src/main.rs` unit tests, `crates/cli/vag-cli-diag/tests/*.rs` integration tests, and `tests/e2e/*/*.md` trycmd goldens. Also, `crates/cli/vag-cli-diag/src/scan.rs:24-26`, `CLAUDE.md:130-133`, `AGENTS.md:130-133`, and `todo/label-lookup/04-vcds-follow-ups.md:26-29` all still claim `units --identify` uses `witness: None` — even though `car.rs:608-638` already probes `0xF187` and passes `witness: Some(PART_NUMBER)`.

**How to avoid:**
1. Keep `F100-F1FF` in its own `scan::scan_dids` call (preserving `stats.asked == 256` and `found`), then run the 3 Mode-09 DIDs (`F802`, `F804`, `F80A`) through a second guarded `scan::scan_dids` (with the same `&mut guard`, `delay = 2ms`, `keepalive_every = 0`) — or feed each answer into `monitor.saw(did, Answer::of(&res))` plus a final `guard.confirm(&mut uds)` — and check `monitor.halted()` again before rendering `props::render(...)`. Add a unit/integration test where the unit goes silent on `F802`/`F804`/`F80A` and assert the command halts with a STOPPED notice.
2. For J3 (`--while-driving` help on `NotStationary::Unknown`): only emit the `--while-driving` hint when `matches!(why, NotStationary::Moving(_))` (or confirm owner decision before removing `--while-driving` altogether, which would also update `main.rs:1498-1502` and `tests/e2e/moving/refused.md:14`).
3. Update all drifted witness docs (`AGENTS.md`, `crates/cli/vag-cli-diag/src/scan.rs:24-26`).
4. Never commit `just e2e-bless` output without reviewing `git diff tests/e2e/` line by line to ensure `[PORT]`, `[HOME]`, `[VERSION]`, and `[..]` elisions stayed intact.

**Warning signs:**
- `tests/e2e/demo/identify.md` diffs `6 of 256` → `6 of 259`.
- `just test` fails on `every_sweep_is_refused_on_a_moving_car`.
- `git diff tests/e2e/` shows `/dev/ttys` or `2026-12-04` replacing `[PORT]` or `[..]`.

**Phase to address:**
Phase 4 (Safety & CI Hardening).

---

### Pitfall 6: Retiring `todo/` Drops Active Hardware Verification Checkpoints, Owner Decisions, and `cleanup` Skill Links

**What goes wrong:**
Deleting all 17 files under `todo/` after only skimming `todo/README.md` silently discards:
- **~20 unverified real-car hardware checkpoints** (`todo/README.md:80-86,162-210`) — including the unexplained ESC (`713`) silence bug across ignition-on (`todo/README.md:176-187`), `dash/17` §2 item 8 (USB unplug in adapter mode), `dash/19` items 4–6, `dash/04` knock-retard/misfire drive checks, clutch temp DIDs `02:102A`–`102C`, reverse-gear `0x0C` vs `7`, and `dashcfg state` `exch=/s` calibration.
- **~40 dated owner decisions** (`todo/README.md:88-131`), e.g., why `calibrate` and `dev survey` must never return, why BLE has no pairing, why `GPIO8/20/21` is the OLED wiring standard, why the rev v0.4 board is run without BLE, and enclosure CAD revision `44c19c7` in `~/CAD/projects/vagcan/`.
- **Detailed design specs for 5 parked/open tasks**: `todo/dash/21-runs-in-flash.md`, `todo/dash/22-oled.md` (`turned`), `todo/dash/23-power-consumption.md`, `todo/measure/01-pedal-at-rest.md` (15.69% pedal at rest), `todo/measure/02-cross-check-tracks.md` (6-unit speed interleave), `todo/label-lookup/04-vcds-follow-ups.md`.
- **~65 cross-references to `todo/`** in `README.md`, `ARCHITECTURE.md`, `AGENTS.md`, `.agents/skills/cleanup/SKILL.md`, `research/`, and `crates/` comments.

**Why it happens:**
`todo/README.md` is a dense 350-line operational log whose sub-files (`todo/dash/*.md`, `todo/measure/*.md`, `todo/label-lookup/04-vcds-follow-ups.md`) hold specific test steps and open owner questions that do not appear in full in `todo/README.md` or `CONCERNS.md`.

**How to avoid:**
1. Audit **every single one of the 17 files** under `todo/` with an explicit disposition table (file → destination in `.planning/`):
   - Open features / bugs / parked work → `.planning/BACKLOG.md` or GSD milestone/todos (`.planning/todos/pending/`).
   - Hardware verification checklist (car + bench checkpoints) → dedicated `.planning/HARDWARE-CHECKLIST.md` (preserving exact DIDs, plan hashes, flashed commit `4db21f6`, and failure observations like ESC `713`).
   - Owner decisions table → `.planning/DECISIONS.md` (or `PROJECT.md` Key Decisions + dedicated `DECISIONS.md` so permanent product rules stay discoverable).
2. Update `.agents/skills/cleanup/SKILL.md`, `AGENTS.md`, `README.md`, and `ARCHITECTURE.md` to reference `.planning/` instead of `todo/` (leave historical commit-era comments inside `crates/` untouched unless misleading, or update active pointers).
3. Delete `todo/` only after verifying every open item from all 17 files appears in `.planning/`.

**Warning signs:**
- `git diff --stat` deletes 17 files under `todo/` while adding fewer than 50 lines to `.planning/`.
- Searching `.planning/` for `ESC`, `713`, `15.69%`, `exch=`, `44c19c7`, or `0x0C` returns nothing.
- `.agents/skills/cleanup/SKILL.md` still instructs agents to edit `todo/README.md`.

**Phase to address:**
Phase 3 (`todo/` Migration to GSD).

---

### Pitfall 7: Non-Selective Local Clutter Cleanup Wipes Irreplaceable `research/dumps/`, `research/captures/`, or FRF Binaries

**What goes wrong:**
Running `git clean -fdX` (or broadly deleting ignored paths under `research/`) destroys:
- `research/dumps/` (~2.1 GB of irreplaceable VCDS minidumps and RE binaries — explicitly out of scope to delete),
- `research/captures/` (`init-only.pcapng`, `reading-ecus.pcapng` — explicitly preserved),
- `research/tuning/FL_06K907425B__0004.frf` (local ECU calibration file),
- `research/vcds-registry/scratch/` and `research/vcds-data/` (local RE workspace),
- `vendor/vcds-*/` (unpacked VCDS installations beside Git LFS archives).

**Why it happens:**
All of these live in `.gitignore`, so any automated "clean ignored files" command treats irreplaceable RE artifacts identically to `.DS_Store`, `.superpowers/`, `.playwright-mcp/`, and `research/dash/host/target/` (~2.3 GB).

**How to avoid:**
1. **Never run `git clean -X` or `git clean -x`.**
2. Delete local clutter exclusively via an explicit allowlist of regenerable/stale paths:
   - `.superpowers/` (488 KB stale specs/diffs)
   - `.playwright-mcp/` (152 KB stale browser logs)
   - `.DS_Store`, `research/.DS_Store`, `research/dumps/.DS_Store`
   - `research/dash/host/target/` (~2.3 GB regenerable Cargo build artifacts)
   - `research/**/__pycache__/`, `.archive/research/clb-crack/.venv/` (regenerable Python caches)
3. Verify before and after cleanup that `ls research/dumps/ research/captures/` is completely intact.

**Warning signs:**
- Any script or command invoking `git clean` with `-x` or `-X`.
- `research/dumps/` or `research/captures/` shrinking or disappearing.

**Phase to address:**
Phase 1 (Archive & Local Clutter Cleanup).

---

### Pitfall 8: VHS `.tape` Recording of `vagcan` (`watch`, `measure`, `faults`, `units`, `info`) on `vag-uds-sim` Fails or Produces Unusable Demos Due to `test-root`, PTY Races, Ratatui Alternate-Screen Quirks, and Missing `measure` Channels

**What goes wrong:**
Six concrete failure modes hit VHS recordings in this repo:
1. **Missing toolchain**: Verified on this machine — `ffmpeg` is installed (`/opt/homebrew/bin/ffmpeg`), but **`vhs` and `ttyd` are NOT installed** (`which vhs ttyd` → not found).
2. **`test-root` binary poisoning**: `target/debug/vagcan` built during `cargo test` compiles with `vag-cli-core/test-root` enabled (`crates/cli/vag-cli/tests/e2e.rs:11-16`), printing a `test-root` startup notice on every run and ignoring `HOME/.vagcan`. Recording against that binary pollutes every frame and fails to find demo catalogs.
3. **`tests/e2e/demo/car.toml` cannot run `vagcan measure`**: `tests/e2e/demo/measure.md` literally tests that `vagcan measure` exits `1` (`error: no gear channel in this car's catalogs`) because the e2e demo profile has no gear or road-speed catalog channels.
4. **Background `vagcan dev sim` PTY startup race & orphan processes**: `vagcan dev sim <car.toml>` prints `/dev/ttysXXX` on stdout and stays running until Ctrl-C (`docs/virtual-car.md:11-25`). Launching it in the background inside a VHS `Hide` block without polling until the port file is written races `vagcan` against an empty `VAGCAN_DEVICE`; forgetting `trap 'kill $SIM_PID' EXIT` leaks orphan sim processes holding PTYs.
5. **Ratatui full-screen TUI + `ttyd` timing + `VAGCAN_DEVICE` stderr noise**:
   - `vagcan watch` and `vagcan measure` detect `stdout.is_terminal()` (`main.rs:928`, `measure/src/lib.rs:1118`) and enter `term::full_screen()` (`Switch::Raw`, `Switch::Alternate`, plus `Switch::Mouse` in `watch`, `term.rs:208-221`). In VHS (`ttyd` PTY), launching without a generous `Sleep` drops initial keystrokes or captures a blank/loading frame; quitting without `Type "q"` + trailing `Sleep` leaves alternate-screen ghosting or truncates the final frame.
   - `VAGCAN_DEVICE=/dev/ttysXXX` prints `note: adapter from VAGCAN_DEVICE=/dev/ttysXXX` on stderr on every command (`docs/virtual-car.md:36-37`).
   - Too-narrow VHS dimensions (< 100 cols / < 28 rows) clip `watch`'s chart and table, whereas `faults`/`units`/`info` look sharpest at ~90–100 cols.
6. **Real-car or Ross-Tech data leaking into committed demo fixtures**: using `~/.vagcan` directly in a `.tape` file exposes the owner's VIN (`XW8AD4NE9JH008917`) and Ross-Tech label text in committed GIFs/profiles, violating `AGENTS.md` ("No car-specific data in the code").

**Why it happens:**
`vagcan`'s TUI and sim were built for human terminals and headless `trycmd` (`watch --for 1` CSV mode), not scripted PTY video capture. VHS runs inside headless Chromium over `ttyd`, introducing WebSocket keystroke latency and real-time clock coupling against `vag-uds-sim`'s `[unit.did]` `series` timelines.

**How to avoid:**
1. Document and install VHS prerequisites (`brew install vhs ttyd ffmpeg`, plus Chromium) in the developer setup guide, and pin a clean `just` recipe (e.g. `just demos`) that first builds a clean non-test release binary (`cargo build --release -p vag-cli`, putting `target/release` first on `PATH`).
2. Create a dedicated **100% synthetic demo fixture generator** (like `e2e.rs`'s `home()` — synthetic VIN, synthetic ODIS cache in a temp `VAGCAN_HOME`, rich `demo-car.toml` with looping `series` for RPM, boost, coolant/oil temp, gear, and a 0→100 km/h speed ramp for `measure`, plus realistic synthetic faults with freeze frames). Provide a clean env-var override (`VAGCAN_DEMO_CAR` / `VAGCAN_DEMO_HOME`) so real-car captures (`vagcan dev sim --from units.json --from drive.csv`) can be swapped in locally without modifying `.tape` files or committing vehicle data.
3. Wrap sim startup in a deterministic helper script invoked inside VHS `Hide`…`Show`: starts `vagcan dev sim`, waits until the PTY path appears and is a character device, exports `VAGCAN_DEVICE` + `VAGCAN_HOME`, and traps `EXIT` to kill the sim cleanly.
4. Tune each `.tape` explicitly:
   - `Set Shell "bash"`, `Set Width 1200`, `Set Height 700` (≥ 100 cols × 30 rows for `watch`/`measure`), `Set FontSize 15`, `Set Theme ...`, unset `NO_COLOR`.
   - Use `Sleep 1s`–`2s` after launching `watch`/`measure` so UDS identification completes and live `series` frames populate before sending navigation keys (`Sleep 300ms` between keys).
   - Exit TUIs cleanly with `Type "q"` followed by `Sleep 1s` before ending the tape.
5. Check GIF/MP4 sizes before committing (prefer MP4/WebM or optimized GIFs via `ffmpeg`/VHS settings, or keep `.tape` files in repo and rendered media lightweight so git history does not bloat by tens of MB).

**Warning signs:**
- Recorded GIF shows `note: test-root:` or `error: no gear channel in this car's catalogs`.
- `watch` / `measure` GIF shows only a blank terminal or exits immediately back to shell.
- `ps aux | grep 'vagcan dev sim'` shows leftover background processes after running VHS.
- Real VIN `XW8AD4NE9JH008917` appears in any committed `.tape`, fixture, or GIF.

**Phase to address:**
Phase 5 (README, Dev-Setup & VHS Demo Pipeline).

---

### Pitfall 9: Adding `research/measure/roles-sweep` to `Cargo.toml` Exclude + `just research-check` Breaks CI or Pulls Archived Broken Crates

**What goes wrong:**
1. **Globbing `research/**/Cargo.toml` hits broken archived crates and firmware probes**: `research/dash/probes` targets ESP32-C3 (`riscv32imc`), and once `.archive/research/` moves to `research/.archive/`, `research/.archive/labels/tttext2-sweep/Cargo.toml` contains stale `#[path]` links to pre-restructure `crates/vag-data-labels/src/{tea,rod}.rs` that cannot compile.
2. **Missing Linux system libraries in CI**: `research/measure/roles-sweep/Cargo.toml:12` depends on `vag-cli-core` (which pulls `vag-dash-ble` → `btleplug` → BlueZ/D-Bus and `serialport` → `libudev`). Running `just research-check` in a CI job that lacks `libdbus-1-dev libudev-dev pkg-config` fails on Linux even though it passes on macOS.
3. **Violating `just`-first CI rule or `source_guard.rs` / `dead-code` / `rustfmt` rules**:
   - Putting `cargo check` directly in `.github/workflows/ci.yml` instead of a `justfile` recipe violates `AGENTS.md`.
   - Any edit to `crates/cli/*` or `crates/dash/vag-dash-cfg` that introduces a literal `·`/`•` or direct `project::vcds()` / `project::current()` call fails `crates/cli/vag-cli-core/tests/source_guard.rs`.
   - Editing `crates/cli/vag-cli-core` or excluded crates without running `just fmt` (remember `cargo fmt --all` skips `research/dash/host` and `crates/dash/vag-dash-fw`!) fails CI `fmt` / `host-check` / `fw-check`.

**Why it happens:**
Root `Cargo.toml:71-76` excludes `crates/dash/vag-dash-fw`, `research/dash/host`, `research/dash/probes`, and `research/odis-dtc/dump`, omitting `research/measure/roles-sweep`. Each excluded crate has its own `[workspace]` table and must be built from its own directory (`cd <dir> && cargo check`).

**How to avoid:**
1. Add `"research/measure/roles-sweep"` to `exclude` in root `Cargo.toml:71-76`.
2. Add an explicit `research-check` recipe in `justfile` that checks **only** the active host research crates by exact path:
   - `cd research/measure/roles-sweep && cargo check`
   - `cd research/odis-dtc/dump && cargo check`
   (Never glob `research/**/Cargo.toml`.)
3. If wired into `.github/workflows/ci.yml`, run it in a job that installs `libdbus-1-dev libudev-dev pkg-config` (or add it as a step inside `bench-host`, which already installs those exact packages at `.github/workflows/ci.yml:185-186`).
4. Run full `just check` (all 9 recipes + `research-check`) after every code/manifest change, and verify `just fmt` formats workspace + `research/dash/host` + `crates/dash/vag-dash-fw`.

**Warning signs:**
- `cargo check` in `roles-sweep` fails on Ubuntu CI with `The system library dbus-1 was not found`.
- `just check` passes on macOS but fails `fmt` on `research/dash/host` or `vag-dash-fw`.
- `source_guard.rs` fails with `a literal separator` or `a reader opening a store by itself`.

**Phase to address:**
Phase 4 (Safety & CI Hardening).

---

## Technical Debt Patterns

Shortcuts that seem reasonable during cleanup/hardening but create long-term problems.

| Shortcut | Immediate Benefit | Long-term Cost | When Acceptable |
|----------|-------------------|----------------|-----------------|
| Keeping both `CLAUDE.md` and `AGENTS.md` as separate edited copies instead of one canonical file + thin wrapper/symlink | Avoids thinking about symlink/wrapper compatibility | Immediate drift between agents (already happened: `AGENTS.md` drifted with `.Codex` artifacts while `CLAUDE.md` stayed tracked) | Never |
| Running `just e2e-bless` and committing `tests/e2e/` without reading the diff | Fast golden updates after safety/CLI edits | Overwrites `[PORT]` / `[HOME]` / `[..]` elisions with local PTY paths, breaking CI and masking unintended output regressions | Never |
| Checking in large rendered GIFs (> 5 MB each) for every CLI demo directly into git | Zero external hosting setup | Permanently bloats git clone size alongside existing 469 MB LFS objects | Only if each GIF/asset is aggressively optimized (< 1–2 MB) or generated/linked cleanly |
| Leaving `VAGCAN_DASH_WASM_REQUIRED` unset in `just build` / `just install` and omitting `wasm32-unknown-unknown` from dev-setup docs | Faster setup without adding wasm target | Contributors build a `vagcan` binary whose `dev dash edit` silently embeds an empty `dash.wasm` and fails at runtime (`CONCERNS.md:59-63`) | Never in dev-setup docs; fix `just build`/`install` or emit loud warning |
| Deleting `.archive/README.md` outright when removing root `.archive/` | One fewer file to edit | Loses the "Do not retry" negative-results index (clone AES key `K_epoch`, clone XOR keystream, `RM.rod` reversal), risking future agents repeating dead-end RE | Never — migrate cleaned content into `research/.archive/README.md` |
| Leaving `need_rows!()` tests silently skipping in CI when modifying `plan`/`watch`/`measure` | Tests stay green without building fixtures | 22 tests silently no-op in CI (`CONCERNS.md:304-311`), giving false confidence | Acceptable only for untouched modules in this milestone; never add new `need_rows!()` tests |

## Integration Gotchas

Common mistakes when connecting tools, scripts, and CI workflows in this repository.

| Integration | Common Mistake | Correct Approach |
|-------------|----------------|------------------|
| **Claude Code `PostToolUse` hook** | Moving `.claude/settings.json` to `.agents/settings.json` or ignoring `.claude/` as a whole directory | Keep `.claude/settings.json` tracked via `.claude/*` + `!.claude/settings.json` in `.gitignore`; keep `--edition 2024` in the `rustfmt` hook command |
| **`research/tools/skill-commands.py`** | Deleting `.claude/skills/` without updating line 56 (`glob.glob(".claude/skills/*/SKILL.md")`) | Update path to `.agents/skills/*/SKILL.md` (or symlink `.claude/skills -> ../.agents/skills`) AND assert non-empty match list so 0 files fails loud |
| **Git LFS (`vendor/*.zip`)** | Enabling `lfs: true` globally in CI or running `git lfs pull` inside automated checks | Keep `GIT_LFS_SKIP_SMUDGE: "1"` and `lfs: false` in `.github/workflows/ci.yml` — zero workspace tests read `vendor/*.zip` |
| **Linux CI (`btleplug` / `serialport`)** | Adding a new CI job that compiles `vag-cli-core` (e.g., `roles-sweep`) without system libraries | Install `libdbus-1-dev libudev-dev pkg-config` (or colocate inside `bench-host` which already installs them) |
| **Charm VHS + `ttyd` + `vag-uds-sim`** | Running `vagcan` from `target/debug` (may be a `test-root` build) or racing `vagcan dev sim` PTY startup | Build clean release binary (`cargo build --release -p vag-cli`), wait for sim PTY path file inside `Hide` block, trap `EXIT` to kill sim, use `Sleep` buffers around Ratatui TUI launch/keys/quit |
| **ESP32-C3 excluded firmware crate (`vag-dash-fw`)** | Running `cargo check --manifest-path crates/dash/vag-dash-fw/Cargo.toml` from repo root | Always `cd crates/dash/vag-dash-fw` (or use `just fw-check` / `just fw-ram`) so Cargo reads `crates/dash/vag-dash-fw/.cargo/config.toml` (`riscv32imc` + `build-std`); otherwise Cargo targets host and fails in `portable-atomic` |

## Performance Traps

Patterns that work locally or at small scale but fail in CI, on the ESP32-C3 board, or in repo history.

| Trap | Symptoms | Prevention | When It Breaks |
|------|----------|------------|----------------|
| **ESP32-C3 single-region SRAM ceiling** | `just fw-ram` fails (`static > 156,000 B` or `stack < 140,000 B` with BLE; `145,000 / 168,000` without BLE) | Run `just fw-ram` before and after any change touching `vag-dash-fw` or `no_std` crates (`vag-uds-*`, `vag-dash-render`, `vag-dash-core`); keep bit-packed pixels, avoid extra statics | ~17 KB headroom with BLE (real car plan adds ~1.7 KB unmeasured by CI's `VAGCAN_DASH_NO_CAR=1`) |
| **Uncapped VHS GIF size & framerate in git** | Multi-MB GIFs slow `git clone`/PR diffs and fail GitHub README rendering (> 10 MB) | Record at sensible framerate (`Set Framerate 24` or `15`), short focused clips (8–15 s), optimize output, check file sizes before committing | Any GIF > 2–3 MB (or > 10 MB hard GitHub limit) |
| **Shared `CARGO_TARGET_DIR` across parallel builds** | Corrupted incremental builds or wrong binary flashed to board (`AGENTS.md`: happened during PR #14) | Keep work sequential in main worktree or set distinct `CARGO_TARGET_DIR` per parallel build; `ram-budget.sh` isolates local runs to `target/ram-budget` | Any 2 concurrent `cargo` builds in the same checkout |

## Security Mistakes

Domain-specific safety, vehicle-security, and IP/licensing mistakes for `vagcan`.

| Mistake | Risk | Prevention |
|---------|------|------------|
| **Accidental commit of Ross-Tech binaries/labels during `.archive/research/` move** | Redistributing copyrighted proprietary software (`VCDSLoader64.exe`, DLLs, `.rod`/`.clb` dumps) into public git history | Update `.gitignore` to `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` BEFORE moving files; verify with `git check-ignore` and `git status --short` before every `git add`; never use `git add -A` or `git add .` |
| **Real vehicle VIN / proven measurements / drive captures in VHS demos or `tests/e2e/`** | Leaks owner's personal VIN (`XW8AD4NE9JH008917`) and violates mandatory "No car-specific data in the code" rule | Build VHS demos strictly on synthetic profiles (`SIMVIN00000000001`, synthetic ODIS cache) in a temporary `VAGCAN_HOME`; keep real-car swap mechanism external via env vars |
| **Silent failure in `safety::road_speed_kmh` (J2) or unguarded Mode-09 reads (`F802`/`F804`/`F80A`)** | Multi-byte `F40D` response decoded as `0 km/h` permits sweeps or `0x10 0x03` extended session on a moving vehicle (safety hazard if driver-assistance ECU drops out); unguarded Mode-09 reads continue after ECU silence | Enforce exact 1-byte length via shared `vag_uds_client::guard` helper, guard `F802`/`F804`/`F80A` with `scan::Guard` / `anomaly::Monitor`, and keep strict read-only UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) untouched |
| **Running `just bench` without reflashing `dash` / `slcan`** | Board left with `cantx` floods `0x7E0` from power-on if plugged into a car | Never remove `required-features = ["bench"]` gating in `crates/dash/vag-dash-fw/Cargo.toml`; keep warning prominent in `AGENTS.md` and dev-setup docs |
| **Weakening `source_guard.rs` or mixing ODIS + VCDS in fixtures/code** | Violates mandatory "ODIS and VCDS are independent sources" invariant | Never bypass `source::Run` or widen `ALLOWED` in `source_guard.rs` without explicit justification; test ODIS-only and VCDS-only paths separately |

## UX Pitfalls

Common user- and contributor-experience mistakes in this milestone.

| Pitfall | User Impact | Better Approach |
|---------|-------------|-----------------|
| **Verbose/hedging prose or resurrecting `USAGE.md` during README overhaul** | Violates owner's explicit doc standard (`AGENTS.md`: "short, plain, unambiguous. No lecturing, no reasoning the reader did not ask for, no hedging"; `USAGE.md` was explicitly deleted 2026-09-13) | Keep `README.md` crisp with tables for commands, one idea per bullet, fenced command blocks, and dated Roadmap; put detailed developer/GSD setup in `docs/` (e.g., `docs/development.md`), never `USAGE.md` |
| **Forgetting `wasm32-unknown-unknown` in dev-setup docs** | Contributor runs `just build`/`just install`, gets a binary where `vagcan dev dash edit` fails at runtime with an empty WASM bundle | Explicitly list `rustup target add wasm32-unknown-unknown` (plus `riscv32imc-unknown-none-elf`, `just`, `espflash`, and optional `vhs`/`ttyd`/`ffmpeg` + GSD install command) in dev-setup docs |
| **Showing noisy `VAGCAN_DEVICE=/dev/ttys012` / synthetic `SIM00` clutter unintentionally in README demos** | Demo GIFs look cryptic or distracting to first-time readers | Design clean, realistic-looking (yet 100% synthetic) car/channel names in the demo profile and clearly note in caption that demos run on `vagcan dev sim` (with documented path to re-record against a real car) |
| **Editing `README.md` without updating Roadmap date** | Violates mandatory `AGENTS.md` rule ("`README.md`'s Roadmap is always current… with the date on its first line") | Update `README.md`'s Roadmap content and date in the same commit that completes any roadmap item |

## "Looks Done But Isn't" Checklist

Verify every item before marking a phase complete:

- [ ] **Phase 1 (Archive & Clutter Cleanup):** `.archive/` is completely gone from repo root AND `git status --ignored -s research/.archive/` shows `clb-crack/{bin,ref,samples,decoded_*.txt}` properly ignored (zero untracked proprietary files); `research/.archive/README.md` preserves the "Do not retry" section without the XML `</content></invoke>` tags; `research/dumps/` and `research/captures/` are untouched; `research/tools/orphans.py` skips `.archive`.
- [ ] **Phase 2 (Agent Consolidation & Git Hygiene):** `AGENTS.md` and `.agents/skills/` contain **zero** occurrences of `.Codex` or `Codex Fable`; `CLAUDE.md` and `GEMINI.md` point to `AGENTS.md`; `.claude/settings.json` still exists and is tracked by git; `python3 research/tools/skill-commands.py target/e2e/vagcan` matches `>= 2` skill files and exits `0`; `git worktree list` shows only the main worktree; `feat/rod-shifted-poc` and `fix/vcds-file-ladder` were explicitly preserved/triaged (not silently lost); `git stash list` is empty only after full diff inspection.
- [ ] **Phase 3 (`todo/` Migration to GSD):** All 17 files in `todo/` are accounted for in a migration audit; every unverified hardware checkpoint (especially ESC `713` silence, `4db21f6` board state, `dash/17`, `dash/19`, `adaptations`, freeze frames) and owner decision lives in `.planning/`; `.agents/skills/cleanup/SKILL.md` no longer points at `todo/README.md`; `todo/` directory is deleted and `grep -rn 'todo/' README.md ARCHITECTURE.md AGENTS.md .agents/` returns zero stale links.
- [ ] **Phase 4 (Safety & CI Hardening):** `safety::road_speed_kmh` rejects 0-byte and multi-byte (`&[0x00, 0x0A]`) payloads as `None` (`NotStationary::Unknown`) AND accepts 1-byte `&[0]` as `Some(0)`; `units --identify` guards `F802`/`F804`/`F80A` with `scan::Guard`/`anomaly::Monitor` while preserving `256` count in `tests/e2e/demo/identify.md`; witness docs in `AGENTS.md` and `scan.rs` match `car.rs:608-638`; `research/measure/roles-sweep` is in root `Cargo.toml` `exclude` and passes `just research-check` alongside `research/odis-dtc/dump`; full `just check` (all 9 recipes, including `fw-ram` delta = `0 B` or justified) passes green.
- [ ] **Phase 5 (README, Dev-Setup & VHS Demos):** `README.md` stays short/plain with current Roadmap date and no `USAGE.md`; dev-setup doc covers Rust/wasm/`just`/`espflash`/GSD (external install, nothing vendored in `.agents/`); every `.tape` file runs end-to-end against a clean non-test `vagcan` binary + synthetic `vag-uds-sim` with zero orphan sim processes, zero `test-root` banners, and zero real-car VIN/Ross-Tech data; `watch` and `measure` demos actually render live updating TUI frames and exit cleanly.

## Recovery Strategies

When pitfalls occur despite prevention, how to recover cleanly.

| Pitfall | Recovery Cost | Recovery Steps |
|---------|---------------|----------------|
| **Accidentally deleted an unmerged branch (`feat/rod-shifted-poc` or `fix/vcds-file-ladder`)** | LOW (if caught within reflog window) | Recover exact commit SHA immediately from `git reflog` (or `origin/feat/rod-shifted-poc` / `origin/fix/vcds-file-ladder`, both currently exist on `origin` at `779ac404` and `2e50a331`) and run `git branch <name> <sha>`. |
| **Proprietary `clb-crack` files accidentally staged before `.gitignore` update** | LOW (if unpushed) / HIGH (if pushed) | If uncommitted: `git reset HEAD research/.archive/clb-crack/...`, fix `.gitignore`, verify `git status`. If committed locally: `git reset --soft HEAD~1` (or interactive rebase) before pushing. Never push proprietary files to remote. |
| **Broken `just e2e-bless` overwrote `[PORT]`/`[..]` elisions** | LOW | `git checkout -- tests/e2e/` and re-apply only the intentional diff lines manually (or restore `[PORT]`/`[..]` tokens after `just e2e-bless`), then re-run `just e2e`. |
| **`safety::road_speed_kmh` refactor breaks parked-car check or `vag-dash-fw` `no_std`** | LOW | Run `cargo test -p vag-cli-diag safety`, `just e2e`, `just no-std`, `just fw-check`, `just fw-ram`; keep payload helper `no_std` and verify 1-byte `[kmh]` vs 4-byte `[0x62, 0xF4, 0x0D, kmh]` framing. |
| **Orphan `vagcan dev sim` process left holding PTY after aborted VHS run** | LOW | Run `pkill -f 'vagcan dev sim'` and remove temp port files in `/tmp`; add `trap 'kill $SIM_PID' EXIT` to the demo wrapper script. |
| **Dropped hardware checkpoint during `todo/` removal** | LOW | Recover verbatim from git history (`git show 9738dd2e:todo/README.md` or `git show 9738dd2e:todo/dash/<file>.md`) and append to `.planning/HARDWARE-CHECKLIST.md`. |

## Pitfall-to-Phase Mapping

How roadmap phases should address and verify each pitfall.

| Pitfall | Prevention Phase | Verification |
|---------|------------------|--------------|
| 1. `.archive/research/` move leaking 206 MB ignored proprietary files + polluting `orphans.py` | Phase 1: Archive & Local Clutter Cleanup | `git check-ignore -v research/.archive/clb-crack/bin/x`; `git status --short` shows zero untracked `clb-crack` files; `test ! -e .archive`; `grep '.archive' research/tools/orphans.py` |
| 7. Overbroad clutter cleanup deleting `research/dumps/` or `research/captures/` | Phase 1: Archive & Local Clutter Cleanup | Explicit allowlist deletion only; verify `ls research/dumps/ research/captures/` unchanged; `.superpowers/` and `.playwright-mcp/` removed |
| 2. Blind branch/stash/worktree pruning wiping `feat/rod-shifted-poc` or `fix/vcds-file-ladder` | Phase 2: Agent Consolidation & Git Hygiene | `git worktree list` shows 1 worktree; `git branch` confirms preserved unmerged branches; `git stash list` triaged from diffs |
| 3. `CLAUDE.md`/`.claude/` → `AGENTS.md`/`.agents/` breaking hook, `skill-commands.py`, `.gitignore`, or committing `.Codex` | Phase 2: Agent Consolidation & Git Hygiene | `grep -rn '\.Codex\|Codex Fable' AGENTS.md .agents/` returns 0 hits; `git ls-files .claude/settings.json` non-empty; `python3 research/tools/skill-commands.py target/e2e/vagcan` lists commands and exits `0` |
| 6. Retiring `todo/` losing hardware checkpoints, owner decisions, and skill links | Phase 3: `todo/` Migration to GSD | 17-for-17 file disposition audit in `.planning/`; `ESC 713`, `4db21f6`, `dash/17`, `dash/19`, `measure/01` present in `.planning/`; `test ! -e todo` |
| 4. `safety::road_speed_kmh` vs `guard::road_speed` PDU framing bug + `no_std`/RAM regression | Phase 4: Safety & CI Hardening | New multi-byte/empty unit tests in `safety.rs`; `just test`, `just e2e`, `just no-std`, `just fw-check`, `just fw-ram` all green with RAM delta logged |
| 5. Guarding `F802`/`F804`/`F80A` & `--while-driving` breaking `main.rs` tests and `tests/e2e/` goldens | Phase 4: Safety & CI Hardening | Unit test proving silence on `F802`/`F804`/`F80A` halts run; `just test` + `just e2e` pass; `git diff tests/e2e/` preserves all `[PORT]`/`[..]` elisions |
| 9. `roles-sweep` / `just research-check` CI deps, archived broken crates, `source_guard.rs` & `rustfmt` | Phase 4: Safety & CI Hardening | `research/measure/roles-sweep` in `Cargo.toml` `exclude`; `just research-check` passes cleanly; full `just check` green |
| 8. VHS `.tape` demos failing on `test-root`, PTY race, ratatui TUI timing, missing `measure` channels, or data leakage | Phase 5: README, Dev-Setup & VHS Demo Pipeline | `just demos` (or documented VHS command) renders clean `info`/`units`/`faults`/`watch`/`measure` demos from synthetic `vag-uds-sim`, exits with 0 orphan sims, zero `test-root` lines, zero real VINs |
| 10. README style drift, `USAGE.md` regression, or missing `wasm32` / GSD setup steps | Phase 5: README, Dev-Setup & VHS Demo Pipeline | `README.md` adheres to `AGENTS.md` plain/table style with current Roadmap date; `test ! -e USAGE.md`; dev-setup doc lists `wasm32-unknown-unknown`, `just`, and external GSD setup |

## Sources

- Repository files inspected directly (`HEAD` `9738dd2e`):
  - `.gitignore`, `Cargo.toml`, `justfile`, `.github/workflows/ci.yml`, `.claude/settings.json`, `CLAUDE.md`, `AGENTS.md`
  - `.archive/README.md`, `.archive/research/clb-crack/rod_crack/Cargo.toml`, `.archive/research/labels/tttext2-sweep/Cargo.toml`
  - `todo/README.md` (and file inventory of all 17 files under `todo/`)
  - `crates/cli/vag-cli-core/tests/source_guard.rs`, `crates/cli/vag-cli-core/src/ui/term.rs`, `crates/cli/vag-cli-core/src/datadir.rs`, `crates/cli/vag-cli-core/src/plan.rs`
  - `crates/cli/vag-cli-diag/src/safety.rs`, `crates/cli/vag-cli-diag/src/car.rs`, `crates/cli/vag-cli-diag/src/scan.rs`, `crates/cli/vag-cli-diag/src/watch/mod.rs`
  - `crates/cli/vag-cli-measure/src/lib.rs`, `crates/cli/vag-cli-measure/src/channels.rs`
  - `crates/cli/vag-cli/src/main.rs`, `crates/cli/vag-cli/tests/e2e.rs`
  - `crates/uds/vag-uds-client/src/guard.rs`
  - `crates/dash/vag-dash-fw/ram-budget.sh`
  - `tests/e2e/moving/refused.md`, `tests/e2e/demo/{identify,watch,measure}.md`, `tests/e2e/demo/streams.toml`
  - `docs/virtual-car.md`
  - `research/tools/{skill-commands.py,orphans.py,sigint.py}`, `research/measure/roles-sweep/{Cargo.toml,src/main.rs}`, `research/odis-dtc/{dump/Cargo.toml,dump/src/main.rs,reference-survey.py}`
  - `.claude/skills/{cleanup,use-vagcan}/SKILL.md`
- Git metadata inspected directly (read-only): `git status --ignored`, `git worktree list --porcelain`, `git stash list` + `git stash show --stat`, `git branch -a`, `git branch --no-merged HEAD`, `git log` squash-merge history.
- Codebase audit docs: `.planning/PROJECT.md`, `.planning/codebase/{CONCERNS,TESTING,CONVENTIONS}.md`.
- Charm VHS + `ttyd` + Ratatui recording behavior (web search verification, 2026-12-04): `ttyd` dependency + WebSocket input latency, `EnterAlternateScreen` / `LeaveAlternateScreen` ghosting, `Sleep` timing buffers for TUI init/exit.

---
*Pitfalls research for: vagcan cleanup, GSD migration, safety hardening & VHS demo pipeline*
*Researched: 2026-12-04*
