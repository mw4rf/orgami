# Operations: how to write one and have it replayed

An operation is a pure function from a `Situation` to an `Outcome`. The tests here send its plan
through the real gate and compare the bytes with what Emacs wrote (`oracle/cases/`).

## 1. Write the operation

A public record in `orgami.engine.operations` that implements `Operation`:

- `name()` is a constant for the journal, verb and object: `"set-state"`. It never holds an argument
  and never changes. So no component of the record may be called `name`.
- `Situation` gives `file()`, `target()`, `preferences()` and `now()`. Never read a clock, a zone or
  a locale.
- `reach()` is `ENTRY`; override it if the plan changes a `SUBTREE` or the `WHOLE_FILE`.
- Return `Planned`, `NoChange`, `NeedsInput(question)` or `Refused(reason, offset)`. Never throw for
  something the user can cause. Put a new `Refusal` next to the related ones, not at the end: other
  branches add some too.
- A record that holds a title, tags or a note overrides `toString` and prints none of it, as
  `NoteInput.Text` does.
- Every byte written is one that a case shows. Name the case in the comment. Where no case shows it,
  refuse, or ask for a case.

## 2. State the delta, then edit

Both go through one `PlanBuilder`:

1. `plan.outline(entry, outline -> outline.withKeyword(...))` states what the entry becomes. Do it
   before `plan.headline(...)`, and never derive it from the new text: the gate compares the two.
2. Edit with `headline`, `withinLine`, `insertLines`, `deleteLines`. Offsets are those of the text
   before the change. Lines have no ending.
3. `plan.entries(...)` states an entry added or removed, `zerothOutline` a change before the first
   headline.
4. Return `plan.build()`. It adds and declares the missing final newline, chooses the line endings,
   sorts the edits, and gives `NoChange` when there is none.

`plan.refuse(reason, offset)` wins over everything else, and the first reason counts.

## 3. Register it

For F05, say:

1. Create `F05Cases.java` here: a `final class F05Cases implements FeatureCases`. `F01Cases` is the
   model.
   - `feature()`: `"F05"`.
   - `commands()`: each Emacs command of its cases that no other feature has, to your operation. Two
     features with one command fail with `registered twice`.
   - `fileCommands()`: the same for a command that acts on another file, on two, or creates one; see
     "Several files".
   - `variables()`: the names in `:variables` that your translations read. A case with another one
     fails until it is in `notReplayed()`.
   - `samples()`: the operation with random arguments, wrong ones included.
   - `deviations()`: the entries of `PendingCases` that are yours, moved here, with
     `Deviation.refuses(reason)`, `Deviation.asks(question)` or `Deviation.writes(profile, text)`. If
     only the last of several steps is refused, give the texts before it too (`F16Cases`).
   - `notReplayed()`: cases that cannot be replayed, with the reason. Empty is the aim.
   - `writtenBeforeFailure()`: only what `failuresLeaveTheFileOrAreDeviations` names.
2. Remove those entries from `PendingCases`.
3. Add `new F05Cases()` to `OperationRegistry.FEATURES`, in order.

Every case of the feature, by `oracle/cases/INDEX.md`, is now replayed under its profiles, with other
line endings, and among hostile neighbours; `GeneratedFilesTest` runs the samples on generated files.

### Several files

A case may have files beside `input.org` (`files/`, `expected/`, `expected.<profile>/`). Every file
is compared: one that differs, is missing or should not be there fails the case.

`fileCommands()` maps a command to a `FilesTranslation`, which gets the `Step` and a `CaseFiles` and
returns a list of `FileChange`:

- **one change**: `FileChange.onEntry(file, entry, operation)`, or `FileChange.onFile(file,
  operation)` for an operation that reaches the `WHOLE_FILE`. A file that is not there is created: the
  operation gets an empty one.
- **two changes, of two files**: the one that adds first, then the one that removes; for a clock the
  one that stops, then the one that starts. Neither is made if one is refused. A change within one
  file is one operation, not two.

`CaseFiles` has `file()` and `entry()` of the step, `file(name)`, `names()`, `exists(name)`,
`path(name)`, `find(name, titles)` for a heading given by its titles, `home()` for `~`, `preferences()` and
`one().variables()`. The step has `file()`, `type()`, `at()`, `prefix()`, `input()` and `note()`. Take
paths from here and from `Situation.file().path()`, never from the case: the replay through the
coordinator is in another directory.

`SampleMove` is the model. Two rules of it matter:

- **The operation that removes holds the text that the other one adds, and refuses if the entry has
  another.** The reference of an entry covers its own text, not the entries under it: what was added
  there since would be lost.
- `PlanBuilder.addEntries(position, lines, outlines)` adds entries; the outlines come from where they
  were, not from the lines. To remove a subtree, state `EntryChange.Removed` and call `deleteLines`
  for each entry of it.

An operation that adds to archive files returns true from `writesArchives()`; the store refuses the
others. It reaches the `WHOLE_FILE`, and may write a file with any name.

Each case is replayed through the gate, then on real files through the coordinator: preview, write,
undo, redo. A pair is also stopped between its two halves: the text must then be in both files.
Creating a file cannot be undone, so undoing ends there. The store creates no directory:
`capture-new-file-in-new-directory` and `archive-location-missing-directory`, where Emacs does, cannot
pass through the coordinator as they are.

`varies(case, file, variant)` and `surrounds(case, neighbours)` leave out what makes no sense, such as
text inside an entry that moves, or entries at the end of the file where the operation writes. Say
why in a comment, and leave out no more than that.

## 4. Run

```sh
export JAVA_TOOL_OPTIONS="-Dglass.platform=headless -Dprism.order=sw"
./gradlew --offline spotlessApply :engine:test --tests 'orgami.engine.operations.*'
```

The counts are printed in `engine/build/test-results/test/`. `./og check` once before the commit.

`./og fuzz --target operations --minutes 10` runs the samples of every registered feature on every
entry of generated files and of damaged cases, and once more on the result. A finding gives the
feature, the seed and the entry, never text; the file is written in `engine/build/fuzz/`.

## Helpers

| Class | What it does |
|---|---|
| `PlanBuilder` | the edits and the delta, see above; `addEntries` for new entries |
| `Headline` | `of`, `withKeyword`, `withPriority`, `withTitle`, `withTags`, `withComment`, `withCookies`; `aligned(column)` places the tags, only when the cases show that Emacs does |
| `Metadata` | the planning line: `add` puts an item first and creates the line, `remove` drops an item and the text after it, `removeDates` leaves that text, `restamp` and `rewrite` change an item in place. Any number of changes, then `write()` once, before the `Logbook`. `forDates` reads the words in any letter case, as `org-schedule` does; the constructor in capitals only, as `org-todo`. The places `planningEnd()` and `end()`; `indentation()` |
| `PropertyDrawer` | `ofEntry`, `ofFile`, then `set`, `delete` as often as needed and one `write()`; after `Metadata`, before `Logbook`; `newLines` for an entry that is not in the file yet |
| `SubtreeRemoval` | the span and the end of a subtree; `remove` takes entries out of the file with their structure, `plan` does nothing else |
| `PlanSequence` | several changes of one file, each planned on the result of those before, as one plan |
| `Logbook` | `add(record, rules)` puts a record in the drawer or the body; after the change of the planning line |
| `LogRules`, `LogText` | what is recorded for this entry; the lines of a record |
| `Stamps` | timestamps; ask `canWriteDayNames()` first |
| `StampText` | a timestamp of the file taken apart, its cookies kept as written: to move it |
| `Repeaters` | the active timestamps of an entry with a repeater: `move` or `end`, then each part of the entry takes its own |
| `DateRecord` | the records of a changed or removed date |
| `Statistics` | counts for the cookies above; `SetState.updateAbove` writes them |
| `HeadingPlace` | a new heading at a place, with the blank lines that each command of Emacs writes or deletes around it: `capture`, `createHeading` (date trees), `insertAfter`, `insertAbove`, `insertBelow`, then `write` |
| `EntryLines` | the lines and the structure of an entry that is not in the file yet, as `org-capture` fills and shifts them |
| `OutlinePaths`, `DateTree`, `HeadingLevels` | a heading by its titles; a day of a date tree and what is missing of it; the levels of children, with `#+STARTUP: odd` too |
| `Lines`, `InheritedText` | line ends, indentation; inherited properties |

`HeadlineTest` and `PlanningAndLogTest` try them on named cases of F03, F04, F05, F06, F08 and F15.

## Limits

- `Step.ids()` has every identifier of the case (`:ids`), not only those that are left for the step.
- `:empty-lines`, `:immediate-finish` and `:prepend` are options
  of a capture template inside `:variables`, given as data.
