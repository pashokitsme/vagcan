# Phase 2 Deferred Items (Out-of-Scope Discoveries)

## ~~Pre-existing Workspace Test Failure (`crates/cli/vag-cli-diag/tests/levels.rs:527`)~~ — RESOLVED

- **Status:** Resolved in Phase 4 (`4dfc8bd7`: `test(04-01): align levels.rs:527 with gateway silence summary note`); `just check` passes 100% green.
- **Discovered during:** Plan `02-02`, Task 2 (`cargo test --workspace`)
- **Test:** `vag-cli-diag` integration test `every_car_command_keeps_data_on_stdout_and_the_rest_on_stderr_at_every_level` (`crates/cli/vag-cli-diag/tests/levels.rs:527`)
- **Failure:** Asserts `faults[0].stderr.contains("warning: 70E fault list not read: ")`, but actual stderr is `"note: no answer from 70E, listed by the gateway\n"`.
- **Root cause:** Pre-existing regression from commit `e5715b14` (`fix(faults): a unit that answers nothing is one line after the walk, not three timeouts`, 2026-10-29), which updated `crates/cli/vag-cli-diag/src/faults.rs` and `tests/e2e/{demo/faults.md,demo/width.md,flaky/misbehaving.md}` to print `note: no answer from 70E, listed by the gateway` without updating the stale assertion in `crates/cli/vag-cli-diag/tests/levels.rs:527`.
- **Why deferred:** Out of scope for Plan `02-02` (which only edits comments, docs, and help text across its 36 target files). Every other workspace test across all 58 other suites (~2,590 tests) and the full `just e2e` suite passed with zero failures.
- **Suggested follow-up:** Update `crates/cli/vag-cli-diag/tests/levels.rs:527` to assert `note: no answer from 70E, listed by the gateway` in Phase 4 (CI/test hygiene).
