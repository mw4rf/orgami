# Handoff — where the work stopped (2026-12-29)

Temporary file for the lead and its agents. The owner stopped the unattended run to move
the work to another machine. **Delete this file in the first commit once the work has
resumed** and its content has been acted on. Read `AGENTS.md` and `plan/PLAN.md` first;
this file only says what is not yet in `plan/`.

## 1. Standing orders of the owner that live outside the repository

They were in the lead's memory on the old machine; they are also in DEC-037 and DEC-038.

- Finish M1 to M9 unattended, without asking questions and without blocking (DEC-037).
- Push every commit of `master` to `origin` as soon as it is made. The push signs through
  the owner's password manager (SSH agent); when it does not sign, the command hangs: one
  attempt with a time limit, no retry loop, no other credential or transport; say how many
  commits are unpushed.
- Never show anything on the owner's screen (`AGENTS.md` rule 8): headless only, never
  `./og run`, `./og package`, `./og dist`, `open`.
- Never look for the owner's real Org folder. Answer the owner in French.
- The final report must start by saying that `dist/orgami.app` on disk is the old M0
  window and that the finished bundle is the owner's own `./og dist`.

## 2. State of `master`

`master` holds every accepted lot and the plan up to date with them (status tables in
`plan/M1.md` … `plan/M5.md`, DEC-038 items 1 to 28).

| Milestone | State |
|---|---|
| M1, M2 | Accepted, gates passed and recorded. |
| M3 | T01–T05, T07–T13 accepted. Wiring follow-up unfinished (branch below). T06 owner-only. Gate not run. |
| M4 | On `master`: framework, F01, F17, adapter, multi-file reader, F08–F10 (M4-T06). Reviewed but not integrated: F18–F19, F03–F04, F05–F07 (integration branch below). Unreviewed: F15, F12–F13, F20/F21/F14. Unfinished: F11. Not started: F02 (M4-T05), M4-T13. |
| M5 | On `master`: T01–T05. Unreviewed: start check, `state.toml`, outline (T06). Unfinished: write service and inspector (T07, part of T11). Not started: T08–T10, T12–T14. |
| M6–M9 | Not started. |

The last commit of `master` before this file is `60e8da5` (tests wait 60 s instead of 10 s
for the JavaFX thread: three list tests timed out once at a load average over 100).

## 3. Branches pushed with this handoff

None of them is accepted. Method for each (see `AGENTS.md`, DEC-015): fresh clone of
`master`, cherry-pick or rebase, `./og check`, `./og oracle`, read the code, plant a fault
of your own and see tests fail, integrate on `master`, update `plan/`, push.

| Branch | Base | State when stopped |
|---|---|---|
| `integration/M4-T03-T04-T11` | `master` (`60e8da5`) | Lead's stack, conflicts resolved: `M4-T11` ×2 (F18 checkboxes, F19 body edit), `M4-T03` (F03 priority, F04 tags), `M4-T04` (F05, F06, F07 dates). **The first three commits passed `./og check` on `master`** (the lead's run; `./og oracle` was stopped half-way). **The fourth (`M4-T04`) was never built on this stack**: the operation tests were stopped while running. Lead's own planted fault: not done for any of the three lots. Each implementer reported `./og check` green and `./og oracle` without difference on its own branch. |
| `task/M4-T07-notes` | `cfae36d` | F15 notes, `Logbook`, operation fuzzing (`M4-T13` part). Three commits; the implementer was about to run the final check and ten more minutes of fuzzing. No report. Needs a rebase on `master`. |
| `task/M4-T09-refile` | `cfae36d` | F12 refile, F13 promote/demote. One commit; the implementer said its check was green and was starting the final oracle run. No report. |
| `task/M4-T10-archive` | `2c2c6b5` | F20 delete, F21 create file, F14 archive. Two commits; check green by the implementer, oracle run in progress. No report. Was told to use `PropertyDrawer.newLines` instead of a class of its own: check which it did. |
| `task/M4-T08-capture` | `2c2c6b5` | F11 insert heading and capture. **WIP commit of an unfinished tree** (63 files, new oracle cases just recorded, not reviewed by the implementer: check that only F11 cases changed). |
| `task/M5-T06-outline` | `d749e94` | Two commits: start check of `Main --smoke` in a child JVM, `state.toml`, re-reading of the preferences; outline view of a file. The implementer was waiting for its final check and `./og package link`. No report. |
| `task/M5-T07-inspector` | `2c2c6b5` | Write service of the session, mark done, undo/redo, banners, inspector. **WIP commit of an unfinished tree** (35 files, mid-fix of a snapshot width). |
| `task/M3-T07-wiring` | `3375b8c` | Emacs lock policy behind `WritePolicy`, one recheck instead of two; then a **WIP commit** (9 files: log-content test, mutation testing of the coordinator, purity documentation, maintenance bound, in an unknown state). Old base: rebase on `master`. |

The implementers' briefs are not in the repository. What each lot must deliver is in
`plan/M3.md`, `plan/M4.md`, `plan/M5.md` and the guide
`engine/src/test/java/orgami/engine/operations/README.md`.

## 4. What the next lead does first

1. On the new machine: the newest Emacs available (the oracle was recorded with Emacs
   32.0.50 and Org 9.8.7, see `oracle/versions.txt`); run `./og check` and `./og oracle`
   on a clean clone of `master` before anything else, to know the machine reproduces the
   expectations (854 operation cases, 48 syntax dumps, 128 agenda dumps, no difference).
2. `integration/M4-T03-T04-T11`: `./og check` and `./og oracle` (expected: 854 + 31 + 14
   + 28 cases; `INDEX.md` merged without conflict but was not re-read), plant faults,
   then fast-forward `master` to it and apply the plan edits of §5.
3. In `Logbook.insert`, replace `" ".repeat(place.column())` by
   `Metadata.margin(place.column())` (Emacs writes tabs from column 8, then spaces:
   `schedule-indented-deep`, `schedule-log-indented-deep`) and remove the deviation entry
   for `schedule-log-indented-deep` in `F05Cases`. `task/M4-T07-notes` owns `Logbook` and
   may already hold its own fix: reconcile when rebasing it. `PropertyDrawer` could share
   `Metadata.margin`.
4. Any branch that calls `Metadata.add` or `Metadata.remove` must call `Metadata.write()`
   once before `Logbook` or `PropertyDrawer` (`end()` and `planningEnd()` throw
   otherwise): to check on `M4-T07`, `M4-T08`, `M4-T09`, `M4-T10` after their rebase, and
   on `PropertyDrawer.ofEntry` on the integration branch.
5. Conflicts to expect at each integration: `Refusal` (keep both sides),
   `OperationRegistry.FEATURES` (union, sorted), `OperationCase.Step` (components `ids`
   then `again`), `PendingCases`, `Outcome.Question`, `oracle/cases/INDEX.md` (keep both
   sides), the test `README.md`.
6. Then: M4-T05 (F02 repeaters, on `Metadata`, `Stamps`, `StampText`), finish F11,
   M4-T13 (cli operations by entry reference, dry run, full suite, one hour of operation
   fuzzing), the M3 and M4 gates on fresh clones; the inspector plugs the operations as
   they land (priority, tags, dates, notes); the rest of M5; M6 to M9.

## 5. Plan edits prepared but not applied

For F03, F04, F18, F19 (apply when the integration branch is on `master`): run this from
the repository root with the two status rows of `plan/M4.md` (M4-T03 and M4-T11) as
arguments.

```python
import sys
def sub(path, old, new):
    s = open(path, encoding="utf-8").read()
    assert s.count(old) == 1, (path, old[:70], s.count(old))
    open(path, "w", encoding="utf-8").write(s.replace(old, new))
F = "plan/FIDELITY.md"
sub(F, """changed, wherever it is. Removing takes the cookie and one following space; other spaces
stay (`priority-remove-spaces`). Setting the same value still realigns the tags.
""", """changed, wherever it is. Removing takes the cookie and one following space; other spaces
stay (`priority-remove-spaces`). Setting the same value still realigns the tags.

Up and down: from a cookie, one step; a step that lands outside the range removes the
cookie (`priority-cycle-outside-range`), so a lower-case cookie goes
(`priority-cycle-lower-case`). Without cookie: the default of the file, or, when the same
command was just used, the lowest (up) or the highest (down) (`priority-up-from-highest`,
`priority-down-from-lowest`); the caller says whether the gesture is a repetition. A value
or a default outside the range is refused (`priority-out-of-range`,
`priority-default-out-of-range`), as is removing a cookie that is not there
(`priority-remove-absent`). Without keyword the cookie goes before a tab that follows the
stars (`priority-add-tab-no-keyword`). Unlike `org-todo`, F03 and F04 align the tags of a
commented entry. orgami refuses a change after which another cookie, the keyword,
`COMMENT` or the tags would be read differently (no case shows Emacs there).
""")
s = open(F, encoding="utf-8").read()
i = s.index("## F04 — Set tags")
j = s.index("\n## ", i + 5)
s = s[:j].rstrip("\n") + """

The operation takes all the tags of the headline, in order, and refuses a tag that Org does
not accept; the prompt of Emacs takes such characters for separators
(`tags-invalid-characters`), which is for the interface to do. It refuses to remove a group
when the title ends in another one, which would become the tags. In a file with mixed line
endings no tags are added to a title that ends in a carriage return. There is no operation
that adds or removes one tag: the interface sends the whole list.
""" + s[j:]
open(F, "w", encoding="utf-8").write(s)
sub(F, """Items in example blocks are refused; those in drawers and quotes work.
""", """Items in example blocks are refused; those in drawers and quotes work.
Every wrong parent box of the list is corrected, not only the one above; one space is left
after the bullet of a changed item (`checkbox-spaces-after-bullet`); the tags of the
headline are realigned even when its cookie was right
(`checkbox-cookie-same-value-realigns`). Only the cookies of the entry itself are updated,
not those of its ancestors (`checkbox-parent-headline-cookie`). The item is designated by
its line in the entry and the text the user saw; a line that changed since is refused.
orgami refuses lists that Org's commands and its parser read differently, a radio list with
a prefix or `ORDERED`, and cookies in captions, formulas and dynamic blocks (no case shows
Emacs there). `org-checkbox-hierarchical-statistics` has no preference yet: the default of
Org applies.
""")
sub(F, """new headline of a higher level than the edited entry) unless the editor was opened on the
whole file.
""", """new headline of a higher level than the edited entry) unless the editor was opened on the
whole file.

As built (`ReplaceBody`): the text starts after the headline, the planning line, the
property drawer and a log drawer directly below them, and ends at the next headline or at
the end of the subtree; the text before the first headline is a third extent; the whole
file is not offered yet. One replacement of the smallest range of changed lines is
written; a missing final newline is added as a separate declared edit. A save is refused,
with the place in the typed text, when the file no longer holds the text that was loaded;
when a headline would leave the entry; when the first lines would be read as planning,
properties or logbook; when a drawer or a block is opened without its end, more than
before; for NUL, half a surrogate pair or a new lone carriage return; and when an edit of
`#+TODO:` would make a headline of the file read differently, which the gate, parsing with
the old keywords, would not see: such a change goes through the preferences or Emacs.
""")
M4 = "plan/M4.md"
s = open(M4, encoding="utf-8").read()
old = "| M4-T03, T04, T07, T11 | In progress | | Four implementers: F03–F04, F05–F07, F15 (with operation fuzzing), F18–F19. |"
assert s.count(old) == 1
new = sys.argv[1] + "\n" + sys.argv[2] + "\n| M4-T04, T07 | In progress | | Two implementers: F05–F07, F15 (with operation fuzzing). |"
open(M4, "w", encoding="utf-8").write(s.replace(old, new))
```

For F05, F06, F07 (from the implementer's report, to write):

- `FIDELITY.md`, table "Where orgami does not follow Emacs": the two contradictory rows on
  `todo-done-lower-case-planning` become one (still refused);
  `todo-reopen-lower-case-closed` now replays byte-equal and leaves the refusal row. New
  rows: `schedule-change-text-between` and `schedule-remove-text-joined` refused with
  `PLANNING_TEXT_LOST` (Emacs loses the text, or joins it as `beforeafter`);
  `schedule-remove-body`, `deadline-remove-body` and their lower-case variants remove
  only the planning item.
- New rule: a line created with adapted indentation is indented with tabs of 8 columns,
  then spaces (`schedule-indented-deep`, `schedule-indented-tab-stop`,
  `todo-done-indented-deep`, `property-adapt-indentation-deep`); an existing line keeps
  its own. This replaces the sentence "Planning lines and logbooks are indented with
  spaces … until their own cases settle it".
- Rules from cases: with several items of a kind the last is the old date and the first
  is replaced; the same date on an item with a repeater still records; rescheduling keeps
  the first cookie and the next one if it follows after one space, and loses the others
  (`schedule-change-first-delay`, `-habit-delay`, `-cookies-apart`); typing a date over a
  habit timestamp keeps only `.+2d` (`move-new-date-habit`); text after the changed item
  is lost, as in Emacs (`schedule-change-double-spaces`). **Open decision for the lead:**
  whether these byte-equal losses should become refusals.
- orgami's own choices (no case shows Emacs): an end after its start and at most hour 29;
  any year is written; `DateMove.To` refuses a whole range and cookies more than one
  space apart; `MoveTimestamp` refuses property drawers, keyword lines and clock lines;
  the start of a range may move past its end.
- Operations: `SetDate(which, when, repeater, warning, note)` named `set-planning-date`,
  `RemoveDate` `remove-planning-date`, `SetWarning` `set-warning`,
  `MoveTimestamp(at, written, move)` `move-timestamp`. For the interface: dragging a
  scheduled date or a deadline that must be logged is `SetDate`; `MoveTimestamp` on a
  planning line records nothing.

Decisions the lead took and has to record in DEC-038 with these lots: the note editor
refuses an edit of `#+TODO:` that would change how a headline reads; "none" on an entry
without priority cookie is a refusal, as in Emacs; the interface sends the whole list of
tags and splits typed text itself.

## 6. Open points carried over

Those listed in the status tables of `plan/`, plus: the start path of `Main` with a
session has been executed by no accepted test (the check is on `task/M5-T06-outline`);
the cold read budget is not met; the order between two files in the agenda is not dumped
by the oracle; G7 is not run for whole-file operations naming an entry; production code
does not yet enforce that an operation changing an ID designates its entry by content
(the inspector brief asks for one place in `app`); `ArchiveProperties` to unify with
`PropertyDrawer`; user messages for the new `Refusal` keys; `ListItem.checkbox()` does
not report `[x]` in lower case and `PlainList` does not give its affiliated keywords
(`org-core`, worked around in `Checklists`).
