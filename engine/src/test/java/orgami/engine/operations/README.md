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
   - `samples()`: the operation with random arguments, wrong ones included.
   - `deviations()`: the entries of `PendingCases` that are yours, moved here, with
     `Deviation.refuses(reason)` or `Deviation.writes(profile, text)`.
   - `notReplayed()`: cases that cannot be replayed, with the reason. Empty is the aim.
   - `writtenBeforeFailure()`: only what `failuresLeaveTheFileOrAreDeviations` names.
2. Remove those entries from `PendingCases`.
3. Add `new F05Cases()` to `OperationRegistry.FEATURES`, in order.

Every case of the feature, by `oracle/cases/INDEX.md`, is now replayed under its profiles, with other
line endings, and among hostile neighbours; `GeneratedFilesTest` runs the samples on generated files.

## 4. Run

```sh
export JAVA_TOOL_OPTIONS="-Dglass.platform=headless -Dprism.order=sw"
./gradlew --offline spotlessApply :engine:test --tests 'orgami.engine.operations.*'
```

The counts are printed in `engine/build/test-results/test/`. `./og check` once before the commit.

## Helpers

| Class | What it does |
|---|---|
| `Headline` | `of`, `withKeyword`, `withPriority`, `withTitle`, `withTags`, `withComment`, `withCookies`; `aligned(column)` places the tags, only when the cases show that Emacs does |
| `Metadata` | the planning line: `add` puts an item first and creates the line, `remove` drops an item and the text after it, `removeDates` leaves that text; the places `planningEnd()` and `end()`; `indentation()` |
| `Logbook` | `add(record, rules)` puts a record in the drawer or the body; after the change of the planning line |
| `LogRules`, `LogText` | what is recorded for this entry; the lines of a record |
| `Stamps` | timestamps; ask `canWriteDayNames()` first |
| `Statistics` | counts for the cookies above; `SetState.updateAbove` writes them |
| `Lines`, `InheritedText` | line ends, indentation; inherited properties |

`HeadlineTest` and `PlanningAndLogTest` try them on named cases of F03, F04, F05, F06, F08 and F15.

## Limits

- `Metadata` makes only one change of the planning line per plan.
- Nothing writes a property drawer or a property yet; `Metadata.planningEnd()` is where Emacs puts a
  new drawer.
- `OperationCase` does not read `:file`, `:type`, `:ids`, `:variables` nor the other files of a case.
  Whoever needs one adds it, and compares the other files too: today only `input.org` is.
