---
phase: 01-repository-archive-selective-clutter-cleanup
verified: 2026-12-04T15:23:07Z
status: passed
score: 5/5 must-haves verified
covered_files:
  - ".gitignore"
  - ".planning/phases/01-repository-archive-selective-clutter-cleanup/01-01-PLAN.md"
  - ".planning/phases/01-repository-archive-selective-clutter-cleanup/01-01-SUMMARY.md"
  - ".planning/phases/01-repository-archive-selective-clutter-cleanup/01-02-PLAN.md"
  - ".planning/phases/01-repository-archive-selective-clutter-cleanup/01-02-SUMMARY.md"
  - "Cargo.toml"
  - "research/.archive/README.md"
  - "research/.archive/car/identifier-map.md"
  - "research/.archive/clb-crack/FINDINGS.md"
  - "research/.archive/dash-probes/Cargo.toml"
  - "research/.archive/labels/rod-labels.md"
  - "research/.archive/layout-editor/README.md"
  - "research/tools/orphans.py"
covered_digest: "v4:sha256:b81f7f572ceb75d9c4fe9d7e407053e5300d6162067a37b84b3e48dbc5074455"
behavior_unverified: 0
overrides_applied: 0
---

# Phase 1: Repository Archive & Selective Clutter Cleanup Verification Report

**Phase Goal:** Root `.archive/` is eliminated with archived research safely consolidated under `research/.archive/`, and allowlisted local clutter is removed without exposing proprietary Ross-Tech files or touching preserved research dumps and captures.
**Verified:** 2026-12-04T15:23:07Z
**Status:** passed
**Re-verification:** No — initial verification

## Goal Achievement

### Observable Truths

| # | Truth | Status | Evidence |
| --- | --- | --- | --- |
| 1 | `git check-ignore -v` confirms `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` are ignored before and after the move, and `git status` shows zero untracked or staged Ross-Tech binary files (leaving `AGENTS.md` and `.agents/` untouched). | ✓ VERIFIED | Pre-move commit `f1308acd` is an ancestor of move commit `1082452a` and added all 4 destination ignore rules first; live `git check-ignore -v` matches `.gitignore` lines 26, 28, 29, and 31; zero legacy `.archive/research/clb-crack/*` rules remain; zero proprietary paths appear in any Phase 1 commit diff; `git status --short` shows strictly `?? .agents/` and `?? AGENTS.md`. |
| 2 | Root `.archive/` no longer exists, tracked research history survives under `research/.archive/` (with committed XML artifacts removed from `research/.archive/README.md`, retired `specs/`/`tasks/` sections dropped, `## Do not retry` preserved, and all relative links resolving), retired `.archive/specs/` and `.archive/tasks/` are deleted, and `.archive/research/clb-crack/.venv/` is deleted. | ✓ VERIFIED | `test ! -e .archive` passes and `git ls-files .archive` is empty; `research/.archive/` holds `car/`, `clb-crack/`, `labels/`, `clone-crypto.md`, `vag-hex-framing.md`, `vcds-rus-crack.md`, `layout-editor/`, `dash-probes/`, and `README.md`; `git log --follow` traces pre-move history across moved files; `research/.archive/README.md` has 0 `</content>`/`</invoke>` tags, 0 retired `specs/`/`tasks/` headings, preserves `## Do not retry`, and 37/37 relative links resolve on disk; `research/.archive/clb-crack/.venv` is absent. |
| 3 | Finished `research/dash/layout-editor/` and `research/dash/probes/` live under `research/.archive/` (as `layout-editor/` and `dash-probes/`), active `research/odis-dtc/`, `research/vcds-registry/`, and `research/dash/` files stay in place, root `Cargo.toml` `[workspace].exclude` is updated for the moved path, and `research/tools/orphans.py` skips `.archive` directories. | ✓ VERIFIED | `research/dash/{layout-editor,probes}` are absent; `research/.archive/{layout-editor/README.md,dash-probes/Cargo.toml}` exist with preserved `git log --follow` history; `research/odis-dtc/`, `research/vcds-registry/`, and active `research/dash/` files (`README.md`, `alarm-thresholds.md`, `bench.sh`, `ble-controller-hang.md`, `ble-controller-hang.fix.diff`, `can-bring-up.md`, `usbflood.py`, `host/`) remain intact; `Cargo.toml` line 74 lists `"research/.archive/dash-probes"` (and not `"research/dash/probes"`); `cargo metadata --no-deps --format-version 1` and `just fmt-check` exit 0; `research/tools/orphans.py` line 39 prunes `("target", ".archive")` and passed a live behavioral test. |
| 4 | Allowlisted local clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `research/.DS_Store`, `research/dumps/.DS_Store`, `.venv/`, `__pycache__/`, `research/dash/host/target/`) is removed without running `git clean -X`, while `research/dumps/`, `research/captures/`, `research/logs/`, `research/vcds-data/`, and `research/.archive/clb-crack/{bin,ref,samples,decoded_*.txt}` remain intact on disk. | ✓ VERIFIED | All 10 allowlisted clutter paths are absent on disk (including `research/dash/host/target/`); preserved local research data is intact: `research/dumps/` (38 entries, 2.1 GB), `research/captures/` (6 entries, 25 MB), `research/logs/` (6 entries, 1.2 MB), `research/vcds-data/` (2 symlinks: `en`, `rus`), `research/.archive/clb-crack/bin/` (5 entries, 10 MB), `ref/` (1 entry, 28 KB), `samples/` (3 entries, 5.1 MB), and 8 `decoded_*.txt` files. |
| 5 | All Phase 1 commits follow impersonal Conventional Commits with `Assisted-By: Gemini 4 Neon <noreply@google.com>` and zero `Co-Authored-By:` trailers. | ✓ VERIFIED | Verified programmatically across all 5 Phase 1 commits (`f1308acd`, `1082452a`, `7c0cdcfa`, `fb375ded`, `5279e403`): every subject matches Conventional Commits, includes `Assisted-By: Gemini 4 Neon <noreply@google.com>`, and contains zero `Co-Authored-By:` lines. |

**Score:** 5/5 truths verified (0 present, behavior-unverified)

### Required Artifacts

| Artifact | Expected | Status | Details |
| --- | --- | --- | --- |
| `.gitignore` | Ignore rules protecting `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` with legacy rules removed | ✓ VERIFIED | `gsd-tools verify.artifacts` PASS; lines 26–31 match all 4 paths via `git check-ignore -v`; zero legacy `.archive/research/clb-crack/` rules remain. |
| `research/.archive/README.md` | Cleaned consolidated archive index with `## Do not retry`, `layout-editor/`, `dash-probes/`, zero XML tags, and valid relative links | ✓ VERIFIED | `gsd-tools verify.artifacts` PASS; 133 lines, 0 `</content>`/`</invoke>` tags, 0 retired `specs/`/`tasks/` headings, 37/37 relative links resolve on disk. |
| `research/.archive/clb-crack/FINDINGS.md` | Moved tracked TEA crack documentation preserving git history | ✓ VERIFIED | Exists; `git log --follow` traces `1082452a` → `a8d7e8f0` → `33fbb886`. |
| `research/.archive/labels/rod-labels.md` | Moved tracked label RE documentation preserving git history | ✓ VERIFIED | Exists; `git log --follow` traces `1082452a` → `091b0b67` → `a00ece6c`. |
| `research/.archive/car/identifier-map.md` | Moved tracked reference-car evidence preserving git history | ✓ VERIFIED | Exists; `git log --follow` traces `1082452a` → `a8d7e8f0` → `dc9ab821`. |
| `Cargo.toml` | `[workspace].exclude` updated to `"research/.archive/dash-probes"` | ✓ VERIFIED | `gsd-tools verify.artifacts` PASS; line 74 excludes `"research/.archive/dash-probes"`; `cargo metadata --no-deps --format-version 1` exits 0. |
| `research/tools/orphans.py` | Directory walker pruning both `"target"` and `".archive"` in `rs_files()` | ✓ VERIFIED | `gsd-tools verify.artifacts` PASS; line 39 prunes `("target", ".archive")` in place; behavioral test passed. |
| `research/.archive/layout-editor/README.md` | Archived layout-editor notes preserving git history | ✓ VERIFIED | Exists; `git log --follow` traces `fb375ded` → `390de67c` → `451e3b5f`. |
| `research/.archive/dash-probes/Cargo.toml` | Archived ESP32-C3 Wi-Fi/BLE bring-up probes preserving git history | ✓ VERIFIED | Exists; `git log --follow` traces `fb375ded` → `d4f7d29e` → `97a9d4e2`. |

### Key Link Verification

| From | To | Via | Status | Details |
| --- | --- | --- | --- | --- |
| `.gitignore` | `research/.archive/clb-crack/bin/` | `git check-ignore -v` matching all 4 `research/.archive/clb-crack/*` rules | ✓ WIRED | `gsd-tools verify.key-links` PASS; live `git check-ignore -v` matched lines 26, 28, 29, 31. |
| `research/.archive/README.md` | `research/.archive/clone-crypto.md` | Relative local link `(clone-crypto.md)` | ✓ WIRED | `gsd-tools verify.key-links` PASS; resolves on disk (lines 32, 118). |
| `research/.archive/README.md` | `research/vcds-registry/README.md` | Relative sibling link `(../vcds-registry/README.md)` | ✓ WIRED | `gsd-tools verify.key-links` PASS; resolves on disk (lines 47, 126). |
| `Cargo.toml` | `research/.archive/dash-probes/Cargo.toml` | `[workspace].exclude` entry `"research/.archive/dash-probes"` | ✓ WIRED | `gsd-tools verify.key-links` PASS; `cargo metadata --no-deps --format-version 1` succeeds cleanly. |
| `research/tools/orphans.py` | `research/.archive/` | `rs_files()` pruning `".archive"` from `dirnames` during `os.walk` | ✓ WIRED | `gsd-tools verify.key-links` PASS; live behavioral run excluded `research/.archive/probe/old.rs`. |
| `research/.archive/README.md` | `research/.archive/layout-editor/README.md` | Relative link `(layout-editor/README.md)` | ✓ WIRED | `gsd-tools verify.key-links` PASS; resolves on disk (line 102); `(dash-probes/Cargo.toml)` also resolves (line 108). |

### Data-Flow Trace (Level 4)

Not applicable — Phase 1 modifies repository structure, `.gitignore`, `Cargo.toml`, archive markdown, and a static Python directory walker (`research/tools/orphans.py`) with no UI/API dynamic rendering components.

### Behavioral Spot-Checks

| Behavior | Command | Result | Status |
| --- | --- | --- | --- |
| Destination `.gitignore` protection for `clb-crack` artifacts | `git check-ignore -v research/.archive/clb-crack/{bin/foo,ref/foo,samples/foo,decoded_test.txt}` | 4 matches (`.gitignore` lines 26, 28, 29, 31) | ✓ PASS |
| Cargo workspace validity after moving `dash-probes` | `cargo metadata --no-deps --format-version 1 >/dev/null` | Exit 0 | ✓ PASS |
| Workspace formatting check (without rebuilding `research/dash/host/target/`) | `just fmt-check` | `cargo fmt --all -- --check`, exit 0 | ✓ PASS |
| `orphans.py` skips `.archive` while reporting live & active research symbols | Synthetic temp fixture run of `python3 research/tools/orphans.py <tmp>` with `crates/live.rs`, `research/active/active.rs`, `research/.archive/probe/old.rs` | Reported `live_sentinel_fn` and `active_research_fn`; omitted `archived_sentinel_fn` | ✓ PASS |
| Archive link & cleanliness check | Python link/XML check on `research/.archive/README.md` | 0 XML tags, 0 retired headings, 37/37 relative links resolve | ✓ PASS |
| Working-tree hygiene & zero leaked proprietary files | `git status --short` | Only `?? .agents/` and `?? AGENTS.md` | ✓ PASS |

### Probe Execution

Not applicable — Phase 1 declares no `scripts/*/tests/probe-*.sh` probes.

### Requirements Coverage

| Requirement | Source Plan | Description | Status | Evidence |
| --- | --- | --- | --- | --- |
| REPO-01 | `01-01-PLAN.md` | `.gitignore` protects `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` before any move, preventing proprietary binaries from leaking into `git status` | ✓ SATISFIED | Pre-move commit `f1308acd` added all 4 rules before `1082452a`; `git check-ignore -v` matches all 4 paths; zero proprietary files in `git status` or commit diffs. |
| REPO-02 | `01-01-PLAN.md` | Root `.archive/` eliminated, `.archive/research/` moved to `research/.archive/` with git history, XML artifacts stripped from `README.md`, retired `specs/` and `tasks/` deleted | ✓ SATISFIED | Root `.archive/` absent on disk and in `git ls-files`; `git log --follow` history intact; `research/.archive/README.md` has 0 XML tags and 37/37 working links; `.venv` deleted. |
| REPO-03 | `01-02-PLAN.md` | `research/dash/{layout-editor,probes}` archived to `research/.archive/{layout-editor,dash-probes}`, `Cargo.toml` exclude updated, `research/tools/orphans.py` skips `.archive` | ✓ SATISFIED | Both directories moved with preserved git history; active `research/` directories kept in place; `Cargo.toml` updated and `cargo metadata` passes; `orphans.py` skips `.archive` in live test. |
| REPO-04 | `01-02-PLAN.md` | Allowlisted local clutter removed without `git clean -X`, preserving `research/dumps/` and `research/captures/` | ✓ SATISFIED | All 10 allowlisted clutter paths absent (including `research/dash/host/target/`); `research/dumps/` (38), `research/captures/` (6), `research/logs/` (6), `research/vcds-data/` (2), and `research/.archive/clb-crack/` artifacts intact. |

Orphaned requirements mapped to Phase 1 in `.planning/REQUIREMENTS.md`: **None** (`REPO-01`..`REPO-04` all claimed and verified).

### Anti-Patterns Found

| File | Line | Pattern | Severity | Impact |
| --- | --- | --- | --- | --- |
| `research/tuning/frfscope/vendor/VW_Flash/` | — | Nested third-party git repo contains its own `.venv/` and `__pycache__/` | ℹ️ Info | Intentionally ignored by `research/tuning/frfscope/vendor/.gitignore` (`VW_Flash/`); outside Phase 1's explicit clutter allowlist (`01-CONTEXT.md` D-06). Not a blocker. |

Zero debt markers (`TBD`, `FIXME`, `XXX`), zero stubs, and zero blockers found in any Phase 1 modified file (`.gitignore`, `Cargo.toml`, `research/tools/orphans.py`, `research/.archive/README.md`).

### Human Verification Required

None — all Phase 1 requirements, filesystem states, git history invariants, Cargo metadata checks, markdown links, and `orphans.py` directory-pruning behavior were verified programmatically.

### Gaps Summary

No gaps found. Phase 1 achieved its goal completely across all 4 ROADMAP success criteria and all 4 requirements (`REPO-01`..`REPO-04`), with clean git hygiene and preserved local research corpora.

---

_Verified: 2026-12-04T15:23:07Z_
_Verifier: the agent (gsd-verifier)_
