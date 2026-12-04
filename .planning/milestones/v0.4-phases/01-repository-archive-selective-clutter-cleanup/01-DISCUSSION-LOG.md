# Phase 1: Repository Archive & Selective Clutter Cleanup - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-04
**Phase:** 01-repository-archive-selective-clutter-cleanup
**Areas discussed:** Finished research directories, Ignored `clb-crack` proprietary files, Local `research/logs/` & `research/vcds-data/`

---

## Finished Research Directories

| Option | Description | Selected |
|--------|-------------|----------|
| Keep `odis-dtc/`, `vcds-registry/`, `research/dash/*.md` in place; archive only `dash/layout-editor/` and `dash/probes/` | Matches ROADMAP and preserves `odis-dtc/dump` path for Phase 4 `just research-check` | ✓ |
| Also archive `research/dash/ble-controller-hang.*` and `usbflood.py` | Keep `odis-dtc/` and `vcds-registry/` active | |
| Archive all shipped research (`odis-dtc/`, `vcds-registry/`, `dash/ble-controller-hang.*`) | Would require updating Phase 4 `research-check` paths | |

**User's choice:** Keep `odis-dtc/`, `vcds-registry/`, and `research/dash/*.md` in place; archive only `dash/layout-editor/` and `dash/probes/`.
**Notes:** Aligns directly with ROADMAP.md REPO-03.

---

## Ignored Proprietary `clb-crack` Artifacts (~206 MB)

| Option | Description | Selected |
|--------|-------------|----------|
| Move locally into `research/.archive/clb-crack/` under updated `.gitignore` (delete 189 MB `.venv/`) | Preserves local RE files on disk safely ignored by git | ✓ |
| Delete `bin/`, `ref/`, `samples/`, `decoded_*.txt` (~206 MB) along with `.venv/` | Keep only tracked scripts and notes | |

**User's choice:** Move locally into `research/.archive/clb-crack/` under updated `.gitignore`, delete `.venv/`.
**Notes:** Requires updating `.gitignore` and verifying with `git check-ignore -v` before moving any files.

---

## Local `research/logs/` and `research/vcds-data/`

| Option | Description | Selected |
|--------|-------------|----------|
| Keep both `research/logs/` and `research/vcds-data/` untouched | Same preservation policy as `research/dumps/` and `research/captures/` | ✓ |
| Keep `research/logs/`, delete `research/vcds-data/` symlinks | Delete Parallels Windows VM symlinks | |
| Delete both `research/logs/` and `research/vcds-data/` | Preserve only `dumps/` and `captures/` | |

**User's choice:** Keep both `research/logs/` and `research/vcds-data/` untouched.
**Notes:** Zero local working data deleted.

---

## the agent's Discretion

- Cleanly rewriting `research/.archive/README.md` (removing deleted `specs/`/`tasks/` sections and stray `</content></invoke>` XML tag).
- `.gitignore` rule formatting and comments for `research/.archive/clb-crack/*`.

## Deferred Ideas

None.
