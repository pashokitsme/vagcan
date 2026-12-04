# Phase 1: Repository Archive & Selective Clutter Cleanup - Context

**Gathered:** 2026-12-04
**Status:** Ready for planning

<domain>
## Phase Boundary

Eliminate the root `.archive/` directory by consolidating archived research under `research/.archive/` (with `.gitignore` protection verified before any move), retire finished `research/dash/{layout-editor,probes}` into `research/.archive/`, update `Cargo.toml` and `research/tools/orphans.py`, and remove allowlisted local clutter without exposing Ross-Tech proprietary files or disturbing preserved local research data.

</domain>

<decisions>
## Implementation Decisions

### Finished Research Directories
- **D-01:** Keep `research/odis-dtc/`, `research/vcds-registry/`, and `research/dash/*.md` (`ble-controller-hang.md`, `ble-controller-hang.fix.diff`, `usbflood.py`, `can-bring-up.md`, `alarm-thresholds.md`, `README.md`) in place.
- **D-02:** Move only `research/dash/layout-editor/` and `research/dash/probes/` (as `research/.archive/dash-probes/`) into `research/.archive/`, updating root `Cargo.toml` `[workspace].exclude` from `research/dash/probes` to `research/.archive/dash-probes`.

### Ignored Proprietary `clb-crack` Artifacts (~206 MB)
- **D-03:** Move ignored `.archive/research/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` locally into `research/.archive/clb-crack/` **after** updating `.gitignore` and verifying with `git check-ignore -v` so zero proprietary files are lost on disk or staged in git.
- **D-04:** Delete `.archive/research/clb-crack/.venv/` (~189 MB) rather than moving it.

### Preserved Local Research Data vs Allowlisted Clutter
- **D-05:** Preserve `research/dumps/`, `research/captures/`, `research/logs/`, and `research/vcds-data/` completely untouched on disk.
- **D-06:** Delete allowlisted local clutter strictly by explicit paths (never `git clean -X`): `.superpowers/`, `.playwright-mcp/`, `.DS_Store` (root and nested under `research/`, excluding untouched data contents except `.DS_Store`), `.venv/`, `__pycache__/`, and `research/dash/host/target/` (~2.3 GB).
- **D-07:** Delete retired `.archive/specs/` and `.archive/tasks/` (git history retains them; live decisions migrate in Phase 3) and remove root `.archive/` completely.

### the agent's Discretion
- Rewriting `research/.archive/README.md` to drop the deleted `specs/`/`tasks/` index sections, strip the stray `</content></invoke>` XML artifact at the end of the file, and document the consolidated `research/.archive/` contents (including moved `layout-editor/` and `dash-probes/`).
- Exact `.gitignore` comments and ordering for the updated `research/.archive/clb-crack/*` rules.

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Planning
- `.planning/ROADMAP.md` — Phase 1 goal, requirements (`REPO-01..04`), and success criteria
- `.planning/REQUIREMENTS.md` — Detailed definitions of `REPO-01`, `REPO-02`, `REPO-03`, `REPO-04`
- `.planning/research/ARCHITECTURE.md` — Target `research/.archive/` layout and move ordering
- `.planning/research/PITFALLS.md` — Pitfalls #1 (`.gitignore` before `git mv` for `clb-crack` proprietary binaries), #6 (`orphans.py` walking `.archive`), and selective clutter deletion rules

### Repository Files Modified in Phase 1
- `.gitignore` — Lines 25-31 (`clb-crack` proprietary ignore rules)
- `Cargo.toml` — `[workspace].exclude` lines 71-76 (`research/dash/probes`)
- `research/tools/orphans.py` — `rs_files()` directory walker lines 35-44
- `.archive/README.md` — Archive index to be migrated and cleaned as `research/.archive/README.md`

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `research/tools/orphans.py` already prunes `"target"` from `dirnames` in `os.walk`; adding `".archive"` to the pruned list is a 2-line change.
- `.gitignore` lines 25-31 already enumerate all four ignored patterns under `.archive/research/clb-crack/` (`bin/`, `ref/`, `samples/`, `decoded_*.txt`).

### Established Patterns
- Root `Cargo.toml` `[workspace].exclude` lists non-workspace crates (`crates/dash/vag-dash-fw`, `research/dash/host`, `research/dash/probes`, `research/odis-dtc/dump`); moving `research/dash/probes` requires updating its exclude entry in the same commit so `cargo` never attempts to include it.
- Commits must use Conventional Commits with impersonal subjects and end with `Assisted-By: Gemini 4 Neon <noreply@google.com>` (never `Co-Authored-By:`).

### Integration Points
- Phase 2 will update prose references to `.archive/` in `AGENTS.md`, `ARCHITECTURE.md`, and docs; Phase 3 will move additional historical notes from `todo/` into `research/.archive/`.
- Phase 4 will wire `research/odis-dtc/dump` (which remains in place per D-01) into `just research-check`.

</code_context>

<specifics>
## Specific Ideas

- Verify `git check-ignore -v research/.archive/clb-crack/bin/foo` (and `ref/`, `samples/`, `decoded_test.txt`) **before** moving any files from `.archive/research/clb-crack/`.
- After moving, run `git status --short` and confirm zero Ross-Tech binaries/samples appear as untracked or staged.
- Verify `research/dumps/`, `research/captures/`, `research/logs/`, and `research/vcds-data/` still exist with unchanged contents after clutter cleanup.

</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within phase scope.

</deferred>

---

*Phase: 01-repository-archive-selective-clutter-cleanup*
*Context gathered: 2026-12-04*
