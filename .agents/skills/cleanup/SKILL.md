---
name: cleanup
description: Use when this project needs a consolidation pass — a context window is about to reset, the docs no longer match the code, research files have piled up, dead command paths are suspected, or the next goals have gone unclear.
---

# Cleanup — a consolidation pass over vagcan

## Overview

A cleanup pass is **lossy by default**, and this project cannot afford loss: most of
what it knows was measured on one car, once, and several of its most valuable
documents are records of things that did **not** work. Tidying is the operation most
likely to throw those away.

So the core principle is: **nothing leaves without a destination.** Not deleted —
moved. Research goes to `research/.archive/`, a one-shot tool becomes a subcommand, a fact goes
to the file that owns that kind of fact. The only thing a cleanup pass may actually
delete is code that no longer compiles into anything.

## Do the phases in order

Verification comes first because every later phase acts on claims, and in this
repository the claims have been wrong.

The phases are: verify, route the facts, archive research, retire code, re-verify the
skills, state the next goals.

### Phase 1 — verify before consolidating

1. `cargo test --workspace` and `cargo clippy --workspace --all-targets`. Green
   before, green after. A cleanup pass that changes behaviour is not a cleanup pass.
2. `git status` must be clean, and **stays** clean for anyone else: stage by explicit
   path, never `git add -A`, `git add .` or `git commit -a`. Twice in this repo a
   blanket add swept a subagent's uncommitted work into an unrelated commit
   (`dcaee71`, `dec37a1`).
3. Take every status claim in `.planning/ROADMAP.md`, `.planning/STATE.md`, and
   `.planning/HARDWARE-CHECKPOINTS.md` and check it against the code with
   `grep`, not against memory. Real drift found this way: an earlier status doc said `faults` was
   "in the working tree, not yet merged" long after it was merged.

   **For a claim about which command owns a capability, grep is not enough — follow the
   call.** One pass wrote three such claims and all three were wrong, with the right
   lines in front of it each time: that `watch` needed a survey for its unit list (its
   `wanted` list is `preselect + ENGINE`, but the callee `units::identify` reads the
   gateway itself); that an ODIS project had taken over "which identifiers a unit
   answers" (it declares them — 505 of 2,251 declared actually answer); and that
   `survey`'s fault read duplicated `faults` (those records are what `faults --from`
   names offline, and dropping them would delete the car-free test of the naming chain).
   The failure mode is reading a call *site* and stopping. A conclusion of the form "X is
   the only thing that does Y" is worth one `grep` for Y's other callers before it is
   written down, and deleting on the strength of one is how a working path dies.

### Phase 2 — route the facts to the files that own them

Consolidation is not summarising into one place. It is putting each kind of fact in
the file that survives a context reset **for that kind of fact**:

| what was learned | where it belongs |
|---|---|
| a proven measurement — read address, scaling, unit | `~/.vagcan/data/<project>/measurements/<part number>.json` |
| how something was proven, or refuted, and with what data | `research/<topic>.md` |
| current state, milestones, what to do next | `.planning/ROADMAP.md` and `.planning/STATE.md` |
| dated owner decisions | `.planning/DECISIONS.md` |
| unverified bench and car checkpoints | `.planning/HARDWARE-CHECKPOINTS.md` |
| unstarted features, parked items, owner-decision bugs | `.planning/BACKLOG.md` |
| goal, stack, workflow | `AGENTS.md` |
| anything that risks the car | `AGENTS.md` — it belongs there as a rule, not as an anecdote |
| a rule the tool must obey forever | `AGENTS.md` |
| a path nobody should retry | `research/.archive/`, plus one line under "Do not retry" in `research/.archive/README.md` |

Rules for the writing itself:

- **Absolute dates.** "Last session", "recently" and "now" mean nothing after a
  reset. Every status line carries a date.
- **State the evidence, not the conclusion alone.** "Proven against X, N points,
  R² = …" survives; "confirmed" does not.
- **One statement of a fact.** Two files claiming the same thing will disagree within
  a month. Pick the owner from the table, and cross-reference from the others.

### Phase 3 — archive research, and re-check the refutation first

Before moving a research file to `research/.archive/`, establish which it is:

- **A dead end that is still true** — archive it. It is what stops a future session
  paying for the same negative result twice. Keep the reasoning; a bare "does not
  work" is worthless.
- **A dead end that died of a bug in our own tooling** — do not archive. Re-run it.
  The recorded refutation "STRUC does not carry the fine scalings" rested on
  `glyphs::decode` silently dropping the decimal point; the path was alive the whole
  time.

So: for every refutation about to be archived, name the reason it failed and check
whether that reason still holds today. If the reason was a defect in this codebase,
the refutation is void until re-run.

Never delete a research file. Archived, it costs a directory entry; deleted, the next
session repeats the experiment.

### Phase 4 — retire code by relocation

- **A one-shot tool is not dead code.** The `.rod` key search and the label-file dump
  each ran once and produced a committed artefact, and each keeps its value for the
  next label files, on another machine, or when an artefact is doubted. They were retired
  into `vagcan dev vcds rod` and `vagcan dev vcds dump` rather than into `git rm`; do the
  same with the next one.
- **Every one-shot tool states three things in its help text**, because by the time
  it is needed again nobody will remember them: **what it is for** (and what it
  produced last time, so the artefact can be recognised), **what it expects on
  input** — the exact file or directory, not "a path" — and **what it writes on
  output**, named. A tool whose help does not answer all three is not retired
  properly, whatever directory it ends up in.
- **Two tools doing one job is a defect, not redundancy.** Merge them into the
  survivor, or delete the older one outright — never leave both. Two commands for one
  job means the next session picks the wrong one and gets a subtly different answer.
  Pick the survivor by capability, not by age: whichever covers the other's flags.
  If the older one has a mode the survivor lacks, port that mode first, then delete —
  the merge is not finished while a capability is stranded.
- **Genuinely dead** means: no caller outside its own tests, **and** the reason it was
  kept has since been refuted. Both halves, and the second is the one that gets
  skipped. `mwb.rs` is the worked example of failing it: exported from `lib.rs`,
  called by nothing but its own tests — and still not dead, because the MWB→TTTEXT
  name join it is held for is recorded as a live prediction
  (`research/.archive/labels/label-linkage.md` §5, `.planning/BACKLOG.md`). Uncalled is half a case.
- **The top level of the CLI is for commands used with the car in front of you.**
  That is the whole test: if it needs an adapter and a running vehicle, it is a
  top-level command. Everything that reads static files — a VCDS installation, a
  recovered catalog, a recording this tool made earlier — belongs in a subcommand
  group, however useful it is. A top level crowded with offline analysis is a top
  level nobody can scan while standing at an open driver's door. Group by **what the
  input is**, not by how the code is organised: files that came from VCDS are one
  group (`dev vcds`), recordings we made are another (`dev recording`). The one
  offline exception is `setup`: it is the first thing a new owner runs (`vagcan --help`
  opens with it under START HERE), and it is what a car command that stopped for want
  of label data offers to run. The test `the_top_level_is_only_what_needs_a_car` in
  `crates/cli/vag-cli/src/main.rs` holds the denylist.
- **Never simplify a data-driven path into a table in Rust.** `AGENTS.md` forbids
  car-specific data in code, and cleanup is exactly when someone "tidies" a JSON
  lookup into a `match`. Cleanup should move data *out* of code, never in.
- **Never remove a safety guard while consolidating.** `require_stationary` and the
  read-only UDS allowlist are not boilerplate. If a command resembles a sweep and is
  unguarded, the cleanup finding is "guard it", never "it has been fine so far".

### Phase 5 — re-verify the skills against the program

The skills under `.agents/skills/` are documentation of a moving target, and they
fail in a way ordinary docs do not: an agent reading a stale skill runs a command
that no longer exists, gets an error, and starts improvising. A wrong skill is worse
than no skill.

So a cleanup pass ends by checking them against the binary, not against memory:

1. Extract every `vagcan …` invocation from every skill, and run each one's `--help`.
   A command that does not resolve is a defect found; fix the skill in the same
   commit that moved the command.

   **Split the words yourself — the shell here does not.** This check has produced a
   false "MISSING" on two consecutive passes, both times for the subcommands
   (`vcds dump`, `measure view`), and both times the commands were fine. The cause is
   zsh: an unquoted `$c` is **not** word-split, so `vagcan $c --help` passes
   `vcds dump` as a single argument and clap rejects it. Use `${=c}`, or an array.
   Then confirm any failure by running it by hand before believing it — a cleanup pass
   that "fixes" a command which was never broken is the loss this file exists to
   prevent.
2. Re-read **this** file. A rule that has been superseded — a phase that names a
   command by its old path, a hazard that no longer exists — gets updated here, or
   the next pass enforces something untrue.
3. If the pass established a new rule, write it down while it is still an argument
   you remember making. A rule with no reason attached is one the next session talks
   itself out of.

This phase is not optional and is not "documentation polish". It is the phase that
keeps every other phase from decaying.

### Phase 6 — say what to do next, and why it is next

End with a short ordered list. Each item names the goal from `AGENTS.md` it moves,
and says whether the car is needed — that single fact decides what can be done
tonight. An item nobody can start without a drive belongs in its own section, not
mixed in.

### Rules established on the 2026-09-10 pass

- **`research/` and `research/.archive/` keep old command spellings on purpose.** `f21897f` moved
  commands and left those logs unedited, because they record what was typed on a
  given day and editing them falsifies the record. A cleanup pass fixes a command's
  name only in forward-looking text (a design statement, a table presented as
  current), and keeps one mapping table — old spelling → current — in
  `research/.archive/README.md` ("Command names in older documents"). Do not sweep the logs.
- **A directory move is a reference sweep, not a `git mv`.** Moving `research/labels`,
  `car` and `clb-crack` touched 174 references across code comments, docs, `.gitignore`
  and the archive's own notes; the sweep is `perl` with a lookbehind so an already-moved
  path is not prefixed twice, then `git grep -P` for the old form must come back empty.
  Two things the sweep does not catch: relative links inside the moved tree, whose
  depth changed, and **ignored junk that becomes tracked** — `.gitignore` globs are
  anchored to the old path, so 21 `.pyc` files rode the move into the archive.
  `git ls-files` under the new path, filtered by the ignore patterns, before the commit.
- **A wrapper script is not a one-shot tool.** `drive-survey.sh` wrapped
  `dev survey` and `--diff`, produced no artefact of its own, and every capability it
  had lives in the subcommand; the owner decided to delete it and nothing is stranded.
  The rule above ("move, never delete") is for tools whose *capability* would otherwise
  vanish; check that first, then it is the owner's call.

### Rules established on the 2026-09-13 pass

- **Check that the proven rows are on disk, not only that the docs mention them.**
  A status doc once said "the 23 proven rows stay where they are" while
  `~/.vagcan/data/SK37X/measurements/` did not exist — nothing read them, so nothing failed,
  and `dev dash build` quietly marked every channel `declared`. `ls` the directory in
  Phase 1. If it is gone, the rows are in git history at `0e263b1^:catalogs/vehicles/`
  (the commit that took them out of the repository); restore them there unchanged and date it
  in the status. They are one owner's car and never go back into the checkout.
  **Then run the tests again**: 29 tests in `plan`, `watch` and `measure`
  read those rows through `need_rows!` and skip without them, so a machine without rows — and CI, always — never
  runs them. Restoring the rows on 2026-09-13 surfaced one that had gone stale behind the
  skip (its survey fixture predated the `asked` field).
- **A superseded research or design note is kept with its reasoning.** Retired research moves
  to `research/.archive/`, with a row in `research/.archive/README.md` naming what replaced it
  (planning and task tracking live in `.planning/`; the old root archive directory was retired). Sweep any
  relative markdown links and code comments to point at the new path.
- **Code implementing a superseded design is flagged, not deleted, by a cleanup pass.**
  `sleep.rs` and `sleeptest` implement the archived `07-sleep`; both halves of "genuinely
  dead" are arguable (a caller exists; its reason was superseded by the owner's power
  decision, not refuted), so it is listed as the owner's call in the next goals. The owner
  decided the same day: delete it, entirely.

### Rules established on the 2026-09-15 pass

- **A status line naming a branch is checked against git, not against its own prose.**
  A status doc once said `ble-uds` was "not on `master` yet" and `link-icons` "ready to merge"
  a day after PR #2 and PR #3 had merged. `git log origin/master --merges` (or
  `git merge-base --is-ancestor <branch> origin/master`) is Phase 1's check for every branch a
  status line names in `.planning/STATE.md` or `.planning/ROADMAP.md`.
- **Phase 1's gates include the two crates `--workspace` does not reach.** `research/dash/host`
  (fmt, clippy, tests) and `crates/dash/vag-dash-fw` (clippy) are not workspace members and CI
  checks each; `AGENTS.md` has the commands. Twice in two days a green workspace hid a red CI.
- **Scratch worktrees are checked before they are removed.** A `git worktree remove --force`
  of a prototype chained after its own `git status` took the prototype's uncommitted edits
  with it (a rendered variant the owner had already seen, so nothing of value). Read the
  status, then decide; save a patch when anything is modified.

### Rules established on the 2026-09-22 pass

- **A dated status section takes no later news.** On 2026-09-22 a "New board" bullet was
  appended to the "Where things stand (2026-09-15)" section, and within hours it said an
  item failed that had since passed, under a heading dated a week earlier. News goes into a
  section with its own date; the old section then moves to the history file verbatim, without
  the later bullets. Phase 1 reads every bullet's date against its heading's.
- **A scratchpad tool that found a bug is a one-shot tool, and scratchpads do not survive.**
  The USB flood that found three firmware faults lived in the session's scratch directory;
  it was committed as `research/dash/usbflood.py` with what it is for, what it takes and what
  it writes. Before a pass ends, look for tools the record cites that the checkout does not
  hold.

### Rules established on the 2026-09-26 pass

- **Fixing a protocol rule means finding every copy of it, not every caller of it.** VW's
  `+0x6A` response rule lived in `UnitAddress::from_request`, in the sniff analysis
  (`analyse.rs`) and in `units --identify` (`main.rs`). A fix that stopped `0x796..` from
  answering on an id past `0x7FF` closed the first and left the other two, and it took a
  second review round to find the third. Before calling such a fix done, grep for the
  constant (`0x6A`, `+ 8`, the range's ends) across `crates/` and `research/dash/host`; a copy
  gets replaced by a call, never fixed in place.
- **Remove a merged worktree's `target/` in the same pass.** Each is 1–12 GB (the firmware's
  adds 3–6 GB). On 2026-09-26 the disk filled twice and killed a working agent mid-build, and
  once the shell itself could not start. `du -sh .worktrees/*/target
  .worktrees/*/crates/dash/vag-dash-fw/target` in Phase 1; the source and the branch stay.
- **A status line that says "in flight" is checked against `gh pr list --state merged`**, not
  against the branch list: three PRs merged on 2026-09-26 while the roadmap doc still called
  them in flight (check `.planning/STATE.md` and `.planning/ROADMAP.md` against merged PRs).

### Rules established on the 2026-09-27 pass

- **Run the pass from a worktree of `origin/master`, and read this file from there.** `/cleanup`
  loads the skill from whatever branch the main checkout sits on. On 2026-09-27 that was a
  stale hand-off branch, and the text that loaded lacked the 2026-09-26 rules. Phase 1 starts
  with `git fetch` and `git worktree add -b chore/cleanup-<date> .worktrees/cleanup-<date> origin/master`
  (dated: the last pass's worktree may still be there, merged and waiting for the owner's word).
  Then diff `.agents/skills/cleanup/SKILL.md` against the loaded text before acting on it.
- **A reviewer's probe counts under the 2026-09-22 rule too.** The tool that found PR #12's
  window-edge bug (board and laptop 65 ms apart on a sample exactly 400 ms after the first moving
  one) was a review subagent's, and it lived in a copy of the tree under the scratchpad
  (`pr12-probe-*/…/examples/swprobe.rs`), not in the session's own files. The fix's unit test pins
  one case, and the sweep is what finds the next one. Look through `scratchpad/*probe*` before
  the pass ends. It was committed as `research/dash/host/examples/stopwatch_parity.rs`, in the
  bench crate, because `vag-cli-measure` may depend on `vag-cli-core` alone.
- **While another writer shares the worktree, commit with `git commit -- <paths>`.** A plain
  `git commit` takes everything staged, including files a subagent staged a moment ago. The
  `--` form commits only the paths named.

### Rules established on the 2026-09-28 pass

- **Data a merge makes stale is migrated in the pass right after it.** PR #18 refused `dash.toml`'s
  `survey =` key and moved the car's unit list into `~/.vagcan/cars/<VIN>/units.json`, so the
  owner's own files would have stopped his next firmware build. The pass after the merge wrote his
  `units.json` through the tool's own record code, removed the key with the file kept beside it
  (`dash.toml.before-units-record-2026-09-28`), and built his plan with master's binary on a copy
  of his data before calling it done. Never on the live files first, never without the backup.
- **The build dirs in the session's scratchpad count, not only a worktree's `target/`.** On
  2026-09-28 the implementers' and reviewers' own target dirs filled the disk to 93 % (about
  40 GB) with nothing inside any worktree. Phase 1 lists them (`find <scratchpad> -maxdepth 4
  -name 'target*' -type d`) and removes those of merged work.
- **Phase 5 runs a binary built from the tree it checks, built for the purpose.** `cargo test -p
  vag-cli` does not rebuild the `vagcan` bin; on 2026-09-28 an implementer's first "after" run was
  a stale binary. `cargo build -p vag-cli` first. And zsh splits nothing: `set -- $var` fails the
  same way as `vagcan $c`, and an extractor that lets `\s` cross a newline reads a skill's
  frontmatter (`name: use-vagcan` / `description:`) as a command.
- **A pub item the dead-code check cannot see is found with `research/tools/orphans.py`**: rustc
  does not warn on a library crate's pub items, so after a removal a function whose last caller
  went is silent. The script diffs two checkouts; each hit still goes through Phase 4's two-part
  test. Kept, with `research/tools/sigint.py` and `research/measure/roles-sweep/`, under the
  2026-09-22 and 2026-09-27 rules.
- **Prose never goes through an unquoted heredoc.** A script header written with `<<EOF` ran every
  backticked span as a command — one of them a whole `cargo check --workspace`, which also left a
  `target/` in the worktree — and the header came out full of holes. Write text with the Write
  tool or a quoted `<<'EOF'`, then grep the file for one of its spans before committing.

### Rules established on the 2026-09-30 pass

- **What a board runs is checked by its image's source tree, not by a PR number.** The board in
  the car was flashed from a PR branch at `46ddfb8`, and the PR was then squashed and merged as
  `959c6d5`, so the commit the image came from is on no branch of `master`. "The board runs
  master" was written only after `git diff 46ddfb8 origin/master -- crates/` showed that the
  squash changed `oledtest`, a driver method `dash` never called and a removed probe, and not
  `dash`. A status line about a board names the commit it was built from and says how that
  commit differs from `master`.
- **The housing's record lives in the CAD workspace, and this repository points to it.**
  `~/CAD/projects/vagcan/` is its own git repository: `housing.py`'s header and `print/README.md`
  hold every print, parameter and test piece. `.planning/HARDWARE-CHECKPOINTS.md` keeps a dated line per
  change with a pointer, not a second copy, or the two disagree within a day — they already had
  once, when a row here said the display would take wires soldered into bare holes after the
  module had come with a pin header.

### Rules established on the 2026-10-19 pass

- **Crates outside the workspace and outside CI are built in Phase 1.** A crate with path
  dependencies on the workspace that no CI job builds rots with every gate green: PR #24 added
  `dash::Input::strip` and the layout editor's catalog stopped compiling the same day. Both of
  those are in the workspace now (`vag-cli-diag/src/dash/catalog.rs`, `crates/dash/vag-dash-wasm`)
  and CI's `test` job compiles the renderer for `wasm32-unknown-unknown` with
  `VAGCAN_DASH_WASM_REQUIRED` set. For anything still outside both — `ls research/*/*/Cargo.toml`
  and every non-member a CI job does not name — `cargo check` it in the pass; a break is fixed
  in the pass, not noted.
- **A file an agent prepared from the owner's data is checked against that data's mtime.** The
  thresholds engineer wrote the owner's migrated `dash.toml` from the file as it was when it
  started; the owner's new layout was written into the live file an hour later, so the migration
  carried the old pages. Before applying anything an agent derived from `~/.vagcan/`, compare the
  live file with what the agent read (`diff`, or its `.before-*` backup's time) and redo it on
  the current file.

### Rules established on the 2026-10-21 pass

- **Phase 5 is `research/tools/skill-commands.py`, and it checks flags too.** It splits the words
  itself, so zsh's unsplit `$c` cannot fake a "MISSING" again, and it looks for every `--flag` a
  skill names in that command's `--help`: a removed flag leaves its subcommand resolving
  (`faults --from` went on 2026-09-28 and `faults` still parsed), so a subcommand check alone
  passes a skill that tells an agent to type something clap refuses. Give it a non-test build
  (`target/e2e/vagcan` after `just e2e`); a test build prints a note on every run.
- **Phase 4 runs `research/tools/orphans.py` over the range since the last pass**, every pass,
  not only after a removal. On 2026-10-21 it found `rod::recover_classic_key` with no caller: a
  performance PR (#40) dropped its one call site, and that PR's review never asked what the
  change orphaned. The base is the last pass's commit or the first merge after it; `git archive`
  of the two commits into the scratchpad is enough, no worktree. Each hit still goes through the
  two-part "genuinely dead" test, and one that fails the second half is the owner's call.
- **A merged agent's worktree goes in the same pass, not only its `target/`.** Ten were left on
  2026-10-21, each with its branch merged and nothing in `git status`. The check per worktree is
  `gh pr list --state merged --head <branch>` naming a PR and an empty `git status --porcelain`;
  then `git worktree remove` (never `--force`) — the branch stays.
- **When a board's image does not record its commit, date it from the session log.** The flash's
  timestamp in the transcript (`Flashing has completed`), against `git log --format='%h %cI'` on
  `master`, names the commit `master` was at; the status line says it was found that way.

## What a cleanup pass produces

Five things, and no more:

1. Commits that move files and delete nothing of substance, each staged by path.
2. `.planning/ROADMAP.md`, `.planning/STATE.md`, and `.planning/DECISIONS.md` /
   `.planning/HARDWARE-CHECKPOINTS.md` / `.planning/BACKLOG.md` accurate as of today's date,
   with milestones and status matching what the code actually does.
3. New or moved files under `research/.archive/`, each still carrying its reasoning.
4. Skills under `.agents/skills/` whose every command was just run against `--help`.
5. The next-goals list from Phase 6, in the answer as well as in the file.

## Never

- **Run a subagent over the working tree while anything is uncommitted.** Twice in one
  session an agent "tidied up" with `git reset --hard` and took the session's
  uncommitted work with it — once mid-rename, once mid-feature. Commit first, or give
  the agent its own worktree (`isolation: "worktree"`), and tell it in the prompt that
  `reset --hard`/`checkout --`/`stash`/`clean` are forbidden. An agent that cannot see
  your work cannot destroy it.
- **Let a bulk find/replace loose on prose.** A blind `corpus` → `label files` sweep
  produced `label label files`, `copy_label files`, a merged comment line and
  `let label files = vec![` — a variable with a space in its name, in code that had
  compiled a minute earlier. A rename that changes a word's *number* changes its verbs
  too; drive it from a script with an explicit verb list, then grep for the
  disagreements it left, then build.
- `git add -A`, `git add .`, `git commit -a`.
- Delete a research file, a capture, a recording, or a catalog row measured on the
  car. None of it can be re-collected without the car.
- Delete a one-shot tool. Move it.
- Trust a recorded refutation without checking that its cause still holds.
- Remove a safety guard, or add a write service, while "consolidating".
- Update a status line without a date.

## Rationalization table

| Excuse | Reality |
|---|---|
| "This research file is obsolete" | Obsolete research is the archive's whole purpose. Move it. |
| "The tool already ran, its output is committed" | Then it will need to run again on the next label files. Relocate it, and document its input and output while you still remember them. |
| "Both tools work, leaving both is harmless" | Two commands for one job means the next session picks the wrong one. Merge or delete. |
| "Nothing calls this, so it is dead" | Uncalled is half the test. The other half is that its reason has been refuted. |
| "The doc says this path is refuted" | Check what refuted it. Once here it was our own bug. |
| "`git add -A` is faster, everything is mine" | It was not, twice. Stage by path. |
| "This guard is over-cautious for a read-only tool" | Read-only bounds what can be *changed* about a car, not what can be *provoked*. A sweep is a fuzz test of a diagnostic server. |
| "I'll fold this JSON into a small table, it is cleaner" | That is the one thing `AGENTS.md` forbids outright. |
| "Tests were green before, no need to re-run" | The pass is judged by green after. Run them. |

## Red flags — stop

- About to type `git add -A`.
- About to run `git rm` on anything under `research/`, `vendor/` (the LFS-tracked VCDS
  archives) or anything under `crates/`. (Proven measurement rows no longer live in the repo at
  all — they are in `~/.vagcan/data/<project>/measurements/`, outside git; deleting one there is just
  as unrecoverable, and just as forbidden.)
- Writing "recently", "last session", "currently" into a status document.
- A cleanup diff that touches `safety.rs`, `address.rs` or the UDS allowlist.
- `cargo test` not run since the pass began.
