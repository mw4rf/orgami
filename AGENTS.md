# AGENTS.md — orgami

Instructions for coding agents (Claude Code, Codex, and any other agent) working in this
repository. Read this file first, then `plan/PLAN.md`.

orgami is a general-purpose desktop Org system (calendar, tasks, notes) whose only backend
is a directory of Emacs Org-mode files. It is written in Java with JavaFX.

## 1. Reading order

1. `AGENTS.md` (this file): rules of engagement.
2. `plan/PLAN.md`: vision, scope, non-goals, document map.
3. `plan/DECISIONS.md`: decisions already taken. Do not reopen them; propose a new DEC instead.
4. `plan/SAFETY.md`: the data-integrity contract. It outranks every other document.
5. The milestone file you were assigned (`plan/M0.md` … `plan/M17.md`) and the documents it cites.

## 2. Non-negotiable rules

1. **Never corrupt an Org file.** Every write goes through the write gate described in
   `plan/SAFETY.md`. No code path may write an `.org` file by any other means. A change that
   weakens an invariant of `SAFETY.md` is rejected, whatever it gains elsewhere.
2. **Never copy real user data.** A user's real Org files are confidential; the owner's are
   covered by professional secrecy. They must never appear in the repository, in tests, in fixtures, in logs, in commit
   messages, in issue text, or in an agent transcript. Only `plan/examples/demo.org` (anonymised)
   and synthetic fixtures are allowed. Tools run against a real directory may output only paths,
   line and column positions, counts and hashes (DEC-017).
3. **Never guess Emacs behaviour.** Anything marked **Verify** in the plan must be established
   with the Emacs oracle (`plan/TESTING.md` §4) before code depending on it is written. Replace
   the marker with the finding and a reference to the oracle case.
4. **No new dependency without a record.** See `plan/DEPENDENCIES.md`. Adding a library,
   Gradle plugin or tool without an approved `DEP-NNN` entry is a rejected change.
5. **Stay inside the task.** Implement the task you were given. Do not refactor neighbouring
   code, rename public types or reformat files outside the task's scope.
6. **No reflection, no FXML, no dynamic class loading** in production code (DEC-002). The code
   must stay compatible with a closed-world build.
7. **Nothing use-case specific in the code** (DEC-026). orgami is general-purpose. Keywords,
   tags, property names, views and templates of `plan/examples/` are one user's
   configuration: they may appear in fixtures and tests, never in production code or
   resources. Built-in defaults are Org's defaults.
8. **Never show anything on the owner's screen** (owner, 2026-12-28). An agent, lead
   included, never opens a window, an application, a Dock icon, a menu-bar item, a
   notification or a system prompt on the machine it works on. Agents therefore never run
   `./og run`, `./og package`, `./og package dmg` or `./og package measure`, never pass
   `-Porgami.training=screen`, never use `open`, never start a packaged application on the
   screen, and start a JavaFX program only on the headless platform
   (`-Dglass.platform=headless -Dprism.order=sw`, which `./og check` and `./og test` set
   themselves). Two packaging commands are theirs to run: `./og package link`, which links
   the image and starts nothing, and `./og dist`, which starts the application on the
   headless platform only (DEC-047). `./og package dmg` shows nothing either, but stays the
   owner's: a signature for distribution asks the keychain. Every agent shell exports
   `JAVA_TOOL_OPTIONS="-Dglass.platform=headless -Dprism.order=sw"` as a guard. Emacs is
   started with `--batch` only. Interface work is judged on headless tests and on the images
   that `orgami.app.testing.Snapshots` renders off screen. Whatever needs a visible window is
   prepared, then left to the owner and listed in the report.
9. **Work is finished only on `master`, merged and pushed** (owner, 2026-12-31). A task, a
   milestone or any change that was asked for is not done while it sits on a task branch, an
   integration branch or a worktree, or on a local `master` that `origin` does not have. The
   lead always carries the work to the end without being asked: merge every accepted branch,
   bring `master` in if it moved, pass the gate (`./og check`), move `master` to the result,
   and push it to `origin`. A report never calls work finished before that push has
   succeeded; if the push cannot be made (it signs through the owner's password manager),
   the report says first that the work is not finished, and how many commits wait.

## 3. Roles (DEC-015)

Implementation always proceeds as follows.

- **Lead: Fable, latest generation available when the session opens.** The lead reads the plan,
  chooses the next task, writes the task brief, reviews every diff, runs the checks, and is the
  only one who marks a task done. The lead may write code for spikes and for review fixes.
- **Implementers: Opus agents, latest generation available.** They write the code and tests for
  one task at a time, inside the scope stated in the brief, on a dedicated branch. They never
  approve their own work, never merge, and never change `plan/` except to propose an edit in
  their report.
- **Owner: the human owner of the repository.** The owner decides product questions, pending
  decisions (`DECISIONS.md`, status "Pending") and non-UI runtime dependencies.

No model version is frozen here: "latest generation" is evaluated at the start of each session.

### Task brief (written by the lead)

```
Task: M3-T05 — Atomic replace
Goal: one sentence
Scope: files and packages that may change
Out of scope: explicit list
Documents: SAFETY.md §4, ARCHITECTURE.md §5
Acceptance: the criteria copied from the milestone file
Checks: ./og check ; ./og test :store
```

### Implementer report

```
Summary of the change
Files touched
Checks run and their result (paste the last lines, never file contents of real data)
Open questions / proposed plan edits
```

### Review checklist (lead)

- Acceptance criteria met, demonstrated by tests that fail without the change.
- `./og check` is green on a clean checkout, run by the lead: compilation with
  `-Xlint:all -Werror`, formatting, unit tests. No hosted CI will catch what the lead misses.
- Nothing from the sample configuration leaked into production code (DEC-026).
- No write path bypasses the gate; no new I/O in `org-core`; no JavaFX type outside `app`.
- No real data, no new dependency, no reflection.
- Every **Verify** touched by the task is resolved.
- Interface work follows the owner's rule (`plan/UI.md` §1, principle 6, DEC-044): the
  lead reads the off-screen images for it before accepting.
- `plan/` updated when behaviour or a decision changed (same commit).

## 4. Working conventions (DEC-016)

- Language: Java 25, `--release 25`. Style: Google Java Style, enforced by the formatter task.
- Build: Gradle Wrapper only (`./gradlew`), driven through the wrapper script `./og`. There
  is no hosted CI (DEC-031): `./og check` on a clean checkout is the gate, and a pre-push
  hook runs it.

  | Command | Effect |
  |---|---|
  | `./og check` | format check, compile all modules with `-Werror`, unit tests |
  | `./og test [:module]` | tests of all modules or one |
  | `./og oracle [--update]` | Emacs oracle suite (needs Emacs, see TESTING.md); `--update` rewrites the expectations |
  | `./og fuzz [--minutes N] [--seed S] [--target T]` | round-trip fuzzing of the parser (`parser`, `inline`, `timestamp`, `codec`, `diary`, `all`), or with `--target operations` the operations on generated files through the gate (not in `all`); prints the seed, never the input |
  | `./og history <dir> <FILE> [--limit N]` | the versions of a file of a workspace that is a repository (M15-T05): for each, its kind, its date and its hash, with counts; never a name, a subject or a line of text |
  | `./og bench` | performance benchmarks |
  | `./og run` | run the application on the JVM |
  | `./og package` | app image with its AOT cache trained on the screen, started on the screen with and without it (PACKAGING.md); owner only |
  | `./og package link` | link the app image and check its content without starting it |
  | `./og package dmg [-Porgami.name=value...]` | the app image and its installer, built and checked off the screen; signed for distribution and notarised only when the properties are given |
  | `./og package measure [runs]` | time to the first frame, time to the loaded workspace and memory of the image of the last `./og package`, on generated files; opens many windows, owner only |
  | `./og dist` | the macOS application in `dist/` (ignored by Git), replaced at each run; built, trained and checked off the screen, so it needs no display (DEC-047) |
  | `./og corpus <dir> [--keywords 'A,B\|C,D'] [--preferences file.toml] [--today YYYY-MM-DD]` | read-only report on a directory of Org files: integrity, and counts of what the engine finds; never content |
  | `./og apply <dir> <operation> <FILE:LINE \| id:ID \| FILE> [arguments] [--preferences FILE] [--now YYYY-MM-DDTHH:MM] [--write --data DIR] [--despite-lock] [--diff]` | what an operation would change in a directory of Org files; writes nothing without `--write`, prints no content without `--diff`, which is never used on real data in a transcript; `./og apply --help` lists the operations |
  | `./og settings check\|export\|import <FILE> [--data DIR] [--home DIR] [--only PARTS] [--root 'OLD=NEW'] [--replace] [--write]` | checks a settings file, exports the settings of an application directory, or imports a file into one (nothing is written without `--write`; never on a directory where orgami runs): counts, places and orgami's own file names, never content |
  | `./og format` | apply the formatter to all Java sources |
  | `./og hooks install` | install the pre-push hook, once per clone |

- Commits: imperative subject, task id as prefix (`M3-T05: atomic replace with read-back`).
  One task per branch `task/M3-T05-atomic-replace`. No force-push on shared branches.
- Decisions: a decision that constrains future work is recorded in `plan/DECISIONS.md` as
  `DEC-NNN` in the same commit as the code that depends on it.
- Tests are written with the change. A bug fix starts with a failing test.
- Logging uses `orgami.store.Log`: a literal message and `LogValue`s. Log messages never
  contain Org file content, a path or the message of an exception: only codes, offsets,
  counts, durations, classes, hashes and operation names.
- Public API of `org-core`, `store` and `engine` carries Javadoc stating invariants.

## 5. Definition of done

A task is done when the lead has verified that:

1. every acceptance criterion in the milestone file is demonstrated;
2. `./og check` passes on a clean checkout;
3. the suites named in the task (`oracle`, `fuzz`, UI tests) pass;
4. documentation in `plan/` reflects the result;
5. the milestone's task table is updated (status and commit).
6. the result is merged into `master` and `master` is pushed to `origin` (rule 9): until
   then the task is not done, whatever its branch holds.

A milestone is done when its exit criteria and its demo scenario pass on the packaged
application, not only from the IDE.

## 6. When blocked

Stop and report instead of improvising when: a requirement contradicts `SAFETY.md`; an Emacs
behaviour cannot be established with the oracle; a dependency seems necessary; a pending
decision blocks the task; a test would need real data. State the question, the options with
their trade-offs, and a recommendation.
