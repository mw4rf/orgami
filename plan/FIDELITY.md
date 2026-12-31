# FIDELITY — Write operations

Every modification the application can make to an Org file is one of the operations below.
Each operation is defined by the Emacs command it reproduces. The reference result is produced
by the Emacs oracle with the settings derived from the preferences (DEC-014, `TESTING.md` §4).

Rules common to all operations:

- An operation is a pure function `(document, target, arguments, settings, clock) -> EditPlan`.
  It performs no I/O and reads no global state. The current time comes from the injected clock.
- The plan lists replacements, the regions they are confined to, and the expected structural
  delta. The store applies it through the gate (`SAFETY.md` §3, §4).
- Only the lines the Emacs command would touch are touched. Blank lines, indentation, tag
  spacing and property order elsewhere stay as they are.
- Inactive timestamps written by the application: `[YYYY-MM-DD Ddd HH:MM]`. Day names use the
  configured locale (English abbreviations by default).
- Statements below describe default Org behaviour as far as known. Every item tagged
  **Verify** must be confirmed by an oracle case before implementation; when the oracle
  disagrees, the oracle wins and this file is corrected.

- The reference is the file as Emacs **saves** it (M4 oracle): Org mode adds a missing
  final newline when it saves, so an operation that changes a file without final newline
  adds it, as a declared edit of its plan. An operation that changes nothing writes nothing
  and the missing newline stays missing (`title-same-no-final-newline`).
- `oracle/cases/INDEX.md` lists every case with the operation and the point it settles; the
  statements below name the cases that carry a surprise.

Every operation is specified for any value of the preferences. Oracle cases run under at
least two settings profiles: Org's defaults (orgami's built-in defaults) and the sample
`examples/preferences.toml` (log done = time, log into drawer = `LOGBOOK`, log reschedule
and redeadline = time, tags column = 0, no blank line around new headings). Where a
setting changes the written text, both values are covered.

---

## F01 — Set TODO state · `org-todo`

Replace, insert or remove the keyword of the headline.

- Setting the state that the entry already has changes nothing, not even stale cookies of
  the entries above (the gate requires the target to change).
- Entering a done state with log done = time: put `CLOSED: [now]` first on the planning line,
  creating the line when absent. An existing `CLOSED` is replaced.
- The tags of the changed headline are realigned to the tags column; the other headlines are
  left as they are (oracle case `todo-done-log-time`, under Org's defaults and under the
  sample preferences).
- Leaving a done state: remove the `CLOSED` pair, and the planning line when it becomes
  empty, if `log.done` is not `none` or any keyword of the file has a logging mark;
  otherwise `CLOSED` stays (`todo-reopen-log-none`, `todo-reopen-log-none-with-marks`). From
  one done state to another, `CLOSED` stays as it was.
- Keywords configured with logging marks (`!`, `@`) add a record at the top of the logbook:
  `- State "NEW"        from "OLD"        [now]`, each quoted keyword padded to 12 columns
  (`todo-mark-time`, `todo-mark-time-long-keyword`). From no keyword, blanks follow `from`.
  The new state's mark wins over the old state's leave mark; leaving for no keyword records
  nothing. `log.done = note` writes `- CLOSING NOTE [now] \\`; a cancelled note keeps the
  state change and `CLOSED`.
- Spaces after the keyword are reduced to one. Without logbook drawer, the record goes after
  the blank lines that follow the headline; with a drawer, before them.
- The `LOGGING` and `LOG_INTO_DRAWER` properties and `#+STARTUP: logdone`, `nologdone` are
  honoured.
- The target state must be a keyword valid for the file (`#+TODO:` overrides preferences).
- With `todo.enforce_dependencies` or `todo.enforce_checkbox_dependencies` (M10-T19), a
  change to a done state is refused as `org-block-todo-from-children-or-siblings-or-parent`
  and `org-block-todo-from-checkboxes` refuse it, `NOBLOCKING` included (oracle, tasks
  family). Several entries are judged one by one on the files as they are.
- Triggers F17 on the parent's statistics cookie.
- When the entry has a repeater and the new state is done: F02 applies instead.
- With required properties (M7-T03), the result is that of `org-set-property`, once for
  each, then `org-todo`, in one write. The properties come first because `org-todo` reads
  some of them (`LOGGING`, `REPEAT_TO_STATE`), and `LAST_REPEAT` goes after them (oracle
  `state-with-properties-*`).

## F02 — Complete a repeating entry · `org-todo` with repeater

- Shift each repeating timestamp of the planning line by its repeater: `+N` once, `++N` to
  the next future occurrence keeping the weekday, `.+N` from today.
- Reset the keyword to the first keyword of the sequence, or to `REPEAT_TO_STATE`.
- Set `:LAST_REPEAT: [now]` in the property drawer.
- Log according to `log.repeat` (default `time`, as Org).
- No `CLOSED` remains. Each planning item repeats by its own repeater; a `SCHEDULED`
  without repeater is removed when the deadline repeats (`repeat-deadline-only-repeats`),
  a `DEADLINE` without repeater stays. Time range and warning cookie are kept; a `--Nd`
  cookie is removed. Active repeating timestamps of the body shift too, outside blocks and
  children (`repeat-body-timestamps`).
- `+N` is one step even if the result is still past; `++N` takes at least one step and goes
  on to the future; `.+N` counts from now, to the minute for hours. A month step from the
  31st overflows (31 January `+1m` gives 2 March) and the overflow persists.
- `LAST_REPEAT` is written only if `log.repeat` is not `none` or the entry has a clock line.
  `log.done = note` turns the record into a closing note. An entry without keyword ends
  without one; an unknown `REPEAT_TO_STATE` is ignored; `+0d` is no repeater.
- The first active timestamp with a repeater in the entry (title, planning line, properties,
  body) decides: if its repeater is zero, the entry does not repeat (`repeat-zero-first`).
  Timestamps in the title and in properties move too.
- The marks of the file do not log the way back; those of a `LOGGING` property do
  (`repeat-logging-property`).
- `.+Nh` on a time range loses the end when it does not fit the shift
  (`repeat-hour-range`, `repeat-hour-range-near`): Emacs is followed, as wherever a command
  rewrites the timestamp it moves (DEC-038 item 32).
- `LAST_REPEAT` is written in capitals whatever the file had (`repeat-last-repeat-lower-case`):
  the command writes the key itself; the rule of F09 is about a key the user names.
- The prefix argument -1 completes the entry and makes every repeater zero
  (`Repetition.END`, `repeat-cancel-*`).
- 75 oracle cases (`repeat-*`). From ten `++` steps on, orgami asks before it writes. For
  what it refuses, see "Where orgami does not follow Emacs". Refused without a case, because
  Emacs does not finish or the result cannot be shown: ending the repeaters when a plain
  active timestamp follows a repeating one; a kind twice or a range of dates on the planning
  line; a planning line with unusual indentation that would disappear.

## F03 — Set priority · `org-priority`

Insert, replace or remove `[#X] ` directly after the keyword (after the stars when there is
no keyword). Range and default from the settings. The first cookie on the line is the one
changed, wherever it is. Removing takes the cookie and one following space; other spaces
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

## F04 — Set tags · `org-set-tags`

Replace the tag group at the end of the headline. With tags column 0: one space, then
`:a:b:`. With another column value: a negative column means the tags end at that column, a
positive one that they start there, always with at least one space. Widths are display
widths: accents 1, combining marks, joiners and variation selectors 0, CJK and emoji 2, a
tab to the next multiple of 8, and the hidden part of a link counts for nothing
(`tags-width-*`). A keycap takes one column, a pictograph with either selector two, and a
skin tone after a sign that takes none is a character of its own (`tags-width-keycap`,
`tags-width-text-selector`, `tags-width-skin-tone`); emoji joined into no standard sequence
are counted as one emoji, unlike in Emacs. Changing the tags removes trailing white space; setting the same tags
keeps it. Empty set: remove the group and the spaces before it. Tags inherited from ancestors are not written on the entry. Tag order: as chosen by the
user; existing order is kept when adding.

The operation takes all the tags of the headline, in order, and refuses a tag that Org does
not accept; the prompt of Emacs takes such characters for separators
(`tags-invalid-characters`), which is for the interface to do. It refuses to remove a group
when the title ends in another one, which would become the tags. In a file with mixed line
endings no tags are added to a title that ends in a carriage return. There is no operation
that adds or removes one tag: the interface sends the whole list.

## F05 — Schedule · `org-schedule`

Add, change or remove the `SCHEDULED` pair of the planning line. `org-schedule` and
`org-deadline` write a given cookie as it is, for every repeater kind and every unit
(`schedule-give-*`, `deadline-give-*`, `schedule-change-catch-up`).

- Adding to an entry without planning line: create the line directly under the headline.
- Adding or changing: the item is written first on the planning line, the old one being
  taken out (`schedule-change-moves-first`, `schedule-add-next-to-others`). Setting a date
  removes `CLOSED`, even on a done entry (`schedule-add-to-closed`).
- A date given without a time drops the old time and range; repeater and `-Nd` are kept
  unless the new timestamp has a repeater; `--Nd` after a repeater is lost. Setting the
  same date records nothing, unless it has a repeater.
- Log reschedule = time: add to the top of the logbook
  `- Rescheduled from "[old]" on [now]`, the old timestamp printed as inactive, with its time
  when it had one. The demo file contains such records.
- Removing: delete the pair; with logging, `- Not scheduled, was "[old]" on [now]`. The
  old text is copied whole in every record, cookies and foreign day name included.

Planning words are read in any letter case; the item that is set is written in capitals,
and the other items of the line stay as they are (`schedule-lower-case-*`,
`deadline-lower-case-*`). When a kind is repeated on the line, the command replaces the
first item (`ORG-FORMAT.md` §3) and the last one is the old date of the record
(`schedule-hostile-two-items`).

Rules read from the cases (M4-T04). The same date on an item with a repeater still records
(`schedule-same-date-repeater`). Rescheduling keeps the first cookie, and the next one if it
follows after one space; the others are lost, as in Emacs (`schedule-change-first-delay`,
`schedule-change-habit-delay`, `schedule-change-cookies-apart`); a date typed over a habit
timestamp keeps only `.+2d` (`move-new-date-habit`). These losses are inside the timestamp
that the command replaces: orgami follows Emacs there (DEC-038 item 32). A line created
under a headline with adapted indentation is indented with tabs of 8 columns, then spaces
(`schedule-indented-deep`, `schedule-indented-tab-stop`, `todo-done-indented-deep`,
`property-adapt-indentation-deep`); a line that exists keeps its own.

orgami's own choices, where no case shows Emacs: the end of a range is after its start and
at most at hour 29; any year is written; a timestamp that orgami and Org do not read alike
is refused (`UNUSUAL_TIMESTAMP`).

As built: `SetDate(which, when, repeater, warning, note)` named `set-planning-date`,
`RemoveDate` named `remove-planning-date`, `SetWarning` named `set-warning`.

## F06 — Deadline · `org-deadline`

As F05 for the `DEADLINE` pair. Log records: `- New deadline from "[old]" on [now]`,
`- Removed deadline, was "[old]" on [now]`.

## F07 — Move or resize in a calendar view

A drag in the calendar is F05 or F06 with a new date, a new start time or a new time range.
Dragging the occurrence generated by a plain timestamp edits that timestamp in place, without
log record; the day name is rewritten and the tags are not realigned. Changing the start
moves the end with it (`move-*`). Occurrences of a repeater other
than the base date cannot be dragged.

As built: `MoveTimestamp(at, written, move)` named `move-timestamp` edits one timestamp
where it is and records nothing, on a planning line too; dragging a scheduled date or a
deadline that must be logged is `SetDate`. orgami's own choices: `DateMove.To` refuses a
whole range and cookies more than one space apart; `MoveTimestamp` refuses timestamps in
property drawers, keyword lines and clock lines; the start of a range may move past its
end. A timestamp with more than 16 characters after its time is refused
(`UNUSUAL_TIMESTAMP`): Org does not find it (`move-day-long-cookies`,
`move-hour-long-cookies`); with 16 it moves (`move-day-sixteen-characters`).

In the calendar (M6-T03), a scheduled date or a deadline is changed with `SetDate` and its
record (`move-schedule-keeps-length`, `move-schedule-end`, `move-deadline-keeps-time`). A
timestamp of the text moves by days or minutes; when its old or new end is past midnight the
range is written again with an hour of 24 or more (`move-new-range-to-midnight`); a time
without range gets one when its end is moved (`move-new-end-at-timestamp`). Both timestamps
of a range of dates move together (`move-day-range-both`, `move-minute-range-both`).
orgami's own choice: a planned date of an entry with `CLOSED` is not draggable, because
setting it would remove `CLOSED`.

## F08 — Edit the title

Replace the title span. Keyword, priority and tags are kept and the tags realigned; white
space after the title goes (`title-no-tags`), white space after the tags stays; `COMMENT`
and a cookie inside the title are part of the title and are replaced with it. Setting the
same title writes nothing. The new
title is a single line; a title that would be read as a keyword, a priority cookie or a tag
group is refused or escaped by the UI (gate check G8). A tab before the title goes with it
(`title-tab-before`); an entry without a title gets the new one after one space
(`title-from-empty-*`). As in Emacs, `COMMENT` is lost when the title of a commented entry
is edited (`title-comment`): the interface should warn.

## F09 — Set or delete a property · `org-set-property`, `org-delete-property`

- Create the property drawer when absent: directly after the planning line, or after the
  headline.
- New key: appended as the last line of the drawer, formatted with the property format
  (`:KEY:` padded to ten characters, one space, value).
- Existing key: the line is rewritten in the property format, at its place, with the
  spelling of the command (`property-replace-other-case`); orgami passes the key as the
  file spells it, so the spelling stays unless the user changes it.
- Delete: remove the line, its `KEY+` lines and duplicates, and the drawer when it becomes
  empty.
- A misplaced or invalid drawer is ignored and a new one is created above it.
- A key is never duplicated. Values are single-line.
- A line takes the indentation of the property line above it, with tabs from column 8 when
  indentation is adapted (`property-adapt-indentation-deep`); the first takes that of the
  drawer. Column widths of the property format are display columns. The value compared for
  "same value" is the joined one (`KEY+` lines), and for `CATEGORY` the inherited one.
- Refused by orgami: special properties (`TODO`, `TAGS`, `ITEM`, `PRIORITY`, the planning
  ones…) and the key `END`, with a reason that names the operation to use; a value that does
  not match its declared type; file-level properties when the file starts with a headline,
  where Emacs acts on the first entry (`property-file-level-headline-first`).
- The drawer of the file goes to the top of the file, above `#+title:` and the other keyword
  lines; only a comment on the first lines stays above it, and the drawer is directly below
  that comment, before any blank line (`property-file-level*`). A file without any text gets
  the drawer alone (`property-file-level-empty-file`). The rules on order, format, change and
  removal are those of an entry; an identifier and the properties share the drawer
  (`property-file-level-after-id`, `-delete-one`). A missing final newline is added, and a
  removal does not take it away again (M14-T06).
- A property of a day that has no heading yet in a date tree is one change,
  `create-day-with-property`: the bytes of F11 then F09 (`property-datetree-day*`).
- Setting a property that has duplicates rewrites the first line while Org reads the last:
  known limit.

## F10 — Ensure an ID · `org-id-get-create`

Add `:ID:` with a new UUID through F09 when the entry has none. Letter case from the
preference `ids.case` (lower by default). The ID must be unique in the workspace index.
`.orgids` is never written; Emacs rebuilds it. The operation is pure: the new ID is an
argument, and the caller checks uniqueness in the workspace; the operation checks the file.
`:ID: nil` and an empty ID are none, `:ID+:` is one; if any `:ID:` line has a value the
entry keeps it. An operation that gives, replaces or removes an ID designates its entry by
content, never by ID (`SAFETY.md` §5).

When it runs is governed by `ids.ensure` (DEC-028): on demand only (`never`), on headings
orgami creates (`created`), on entries it modifies (`touched`), or on every heading of the
file lacking an ID after each write to that file (`file`). The `file` mode reproduces a
`before-save-hook` that calls `org-id-get-create` on all entries; it runs as a separate
transaction (`SAFETY.md` §10). The hook reaches every headline, archived, commented and
empty ones included, and headline-like lines wherever they are, since they are headlines;
it does not reach the text before the first headline (`id-everywhere`). An existing ID in
any key case is kept; an empty one is filled. Emacs keeps the letter case of its generator
(capitals from `uuidgen` on macOS), so `ids.case = "lower"` is orgami's own choice.

## F11 — Insert a heading · `org-insert-heading`, capture

Insert a new entry: headline, optional planning line, property drawer with ID (per
`ids.ensure`), optional body.

- Level: sibling of, or child of, the reference entry.
- Position: preference `capture.position`, overridable per capture template and per
  capture: first child after the parent's own content (default), last child, by date in
  descending order among open entries (rule in `CONFIG.md` §8), or asked each time.
- The parent's own text (drawers, paragraphs before its first child) always stays attached
  to the parent: insertion happens after it. `org-insert-heading` at the end of a headline
  does not do this (the new heading takes the planning line, the drawers and the text,
  `heading-end-of-headline-drawer`); the reference is capture and
  `org-insert-heading-respect-content`.
- Blank lines follow `format.blank_before_new_entry` as `org-capture` applies it. `never`:
  existing ones stay, none added. `auto`, `always`: those above the insertion are deleted,
  and one is written if the rule wants it and none was there, so an existing blank line can
  disappear even under `always` (`capture-*-blank-*`, `capture-*-spaced`). `auto` looks
  above the current entry, or above the next headline for the first entry of the file. None
  is added after the entry. The final newline of the file is handled so that no line is
  merged.
- The parent's statistics cookie is brought up to date (`capture-cookie-without-keyword`).
- A missing or duplicate outline path is refused and nothing is written.
- The text of a template is literal, `%` included (`capture-body-special-characters`);
  headlines in it are shifted with the entry, tabs become spaces and blank lines at its end
  go (`capture-body-headline`, `capture-body-tab`, `capture-body-blank-lines`). In a
  captured entry the order `DEADLINE` then `SCHEDULED` copies `org-schedule` followed by
  `org-deadline`.
- Date trees: headings read `2024`, `2024-02 February`, `2024-02-29 Thursday`. An existing
  year, month or day is found whatever its month or day name, keyword or tags; a day with
  no name at all is not found and is duplicated (`capture-datetree-day-without-name`).
  Creating a heading deletes the blank lines there under every setting; a tree created at
  the very start of a file begins with a blank line (`capture-datetree-empty-file`).
- Not in the oracle, because Emacs has no equivalent: the positions `by-date-desc` and
  `ask`, the target `ask`. They are tested on their specification.

Rules read from the cases (M4-T08). At the top level the tags of a captured entry are not
aligned and nothing is indented (`capture-top-level-tags`,
`capture-adapt-indentation-top-level`). Lower down, with `adapt_indentation`, the planning
line and the drawer are indented under the title, the text by one column per level
(`capture-adapt-indentation`, `capture-adapt-indentation-deep`). Cookies in the title and in
the text of the new entry are filled from its checkboxes, `[50%]` in the text included
(`capture-title-cookie-checkboxes`, `capture-body-cookie`): the one exception to literal
text. A tab in the title becomes spaces (`capture-title-tab`). A heading is found whatever
its letter case and without the cookies around its title (`capture-path-letter-case`,
`capture-path-with-cookie`). A year, a month or a day is found anywhere in a title
(`capture-datetree-year-in-title`). A new first child above a deeper entry takes it as its
child (`capture-first-child-skipped-level`, `heading-child-skipped-level`).

As built: `InsertHeading(place, child, task, title)` named `insert-heading`;
`CaptureEntry(target, position, entry)` named `capture-entry`. orgami's own refusals, where
no case shows Emacs: a title or a text that would be read as something else; a text that
changes the keywords of the file; cookies of the text outside a plain paragraph; under
`adapt_indentation`, footnotes, blocks with `-i` and metadata in the text; a heading that
would cut a block, a drawer or the metadata; a date tree when the property `DATE_TREE` is
that of the file; a year outside 1000 to 2999; a date that does not exist.

## F12 — Move a subtree · `org-move-subtree-up/down`, `org-refile`

Cut the entry's text and insert it elsewhere, adjusting only the number of stars of its
headlines by the level difference. Inside one file: one transaction. Across files: two
ordered transactions, destination first (`SAFETY.md` §3). The span of an entry runs to the
next headline and includes the blank lines after it; it is cut and pasted as it is: no blank
line is added or removed at either end, and `blank_before_new_entry` has no effect
(`refile-target-blank-lines`, `refile-two-blanks-after`, `refile-without-blank-into-spaced`).
Only a missing final newline is added. The tags of headlines whose level changes are
realigned; IDs are kept; inherited tags are not written; the line endings are those of the
target; no statistics cookie is updated. Body text is not re-indented unless
`adapt_indentation` is on. A move swaps two sibling spans exactly and never crosses the
parent. `org-log-refile` writes `- Refiled on [now]`: `log.refile` (M13), which a `#+STARTUP:` word
overrules; `refile.position` is `org-reverse-note-order`. An
unescaped `* ` at the start of a line inside a block or a drawer is a headline for Org, and
the block is cut in two (`cut-hostile-block`, `move-subtree-down-hostile-block`): orgami
reads it the same way.

Rules read from the cases (M4-T09). When no level changes, the tags of the entry are still
realigned, those of its children are not (`refile-same-level-tags`); this holds for an entry
that already is in its place (`refile-to-own-parent-already-last-tags`), and one that skips
a level under its parent comes to the level of a child
(`refile-to-own-parent-skipped-level`). A move past more siblings than there are is refused
whole (`move-subtree-down-prefix-too-far`). `#+STARTUP:` words about levels and refile
records count in the file the entry goes to, not in the one it leaves
(`refile-file-odd-levels`, `refile-file-log-startup`, `refile-file-log-startup-source`), and
win over the setting (`refile-log-time-startup-none`). The record goes to the drawer named
by the entry's own `LOG_INTO_DRAWER`, else by that of the new parent
(`refile-log-time-drawer-own`, `refile-log-time-drawer-inherited`). A cancelled note leaves
no record, and the entry is refiled (`refile-log-note-cancelled`). With `adapt_indentation`,
several levels are passed one at a time, and the text stops where a line has no blank left
to lose (`refile-adapt-indentation-shallower`).

As built: `MoveSubtree` (`move-subtree`), `Refile` within a file, and across two files the
pair `RefileAdd`, then `RefileRemove`, which holds the text that was added and refuses if
the entry or anything under it has changed since (`ENTRY_CHANGED_SINCE_COPY`).

## F13 — Promote or demote · `org-promote-subtree`, `org-demote-subtree`

Change the stars of every headline of the subtree by one. Refused at level 1 for promotion.
The tags of every headline are realigned; with body indentation off (reference setting)
nothing else changes, and no cookie is updated.

With `adapt_indentation`, the planning line and the property drawer go under the title, in
the property format, and a logbook directly after them moves with the title
(`demote-subtree-adapt-indentation-drawers`, `promote-subtree-adapt-indentation-drawers`).
The rest of the text moves as a whole, or stays as a whole when a line has no blank to lose
or would become a headline or a footnote definition
(`promote-subtree-adapt-indentation-short-line`, `-structure`, `-footnote-structure`).
Footnote definitions and the contents of blocks with the switch `-i` stay
(`*-adapt-indentation-footnote`, `*-preserved-block`,
`demote-subtree-adapt-indentation-block-switches`). New indentation has tabs from column 8
on (`*-adapt-indentation-tabs`, `demote-subtree-adapt-indentation-deep`). With
`#+STARTUP: odd` an entry goes to the next or previous odd level: two stars, or one from an
even level (`*-odd-levels-even`).

## F14 — Archive a subtree · `org-archive-subtree`

Move the subtree to the archive location (`#+ARCHIVE:`, `:ARCHIVE:` property or preference),
adding the properties Emacs adds, in this order: `ARCHIVE_TIME`, `ARCHIVE_FILE`,
`ARCHIVE_OLPATH`, `ARCHIVE_CATEGORY`, `ARCHIVE_TODO`, `ARCHIVE_ITAGS`. Empty ones are absent;
they go at the end of an existing drawer, and old ones are replaced in place
(`archive-all-properties`, `archive-already-archived-properties`). `ARCHIVE_ITAGS` holds the
inherited tags minus the entry's own, separated by spaces; they are also written on the
headline only when archiving inside the same file. `ARCHIVE_OLPATH` is joined by `/`,
unescaped, links reduced to their text and cookies dropped (`archive-olpath-links`).
`ARCHIVE_FILE` takes the path of the source with `~` for the home directory. Cross-file
ordering as F12. Since M13 five keys stand for Org's variables (`CONFIG.md` §15.4):
`archive.context` (which properties, `olid` and `ltags` included), `archive.mark_done`,
`archive.inherited_tags`, `archive.newest_first` and `archive.file_header`, each compared
with Emacs. Two refusals come with them: `newest_first` with a heading or a date tree in the
location, and `mark_done` for a repeating entry or an archive file that has other keywords
(`ARCHIVE_OTHER_KEYWORDS`).

A new archive file starts with `#    -*- mode: org -*-`, two blank lines, the line
`Archived entries from file` followed by the real absolute path of the source, two blank
lines, then the entry at level 1; a name ending in `.org` gets one blank line instead of
the mode line and its two blanks (`archive-new-file`, `archive-location-org-extension`). In
an existing archive file one blank line is added before the entry, except after a file
without final newline. The `:ARCHIVE:` property wins over `#+ARCHIVE:`; a location without
`::` is refused. The parent's cookie is updated. Part of v1 (DEC-029). Archive files are
read-only for everything else.

Forms of location (M4-T10): a path relative to the source, absolute or `~/`, one `%s` for
the name of the source, `::` and nothing, a heading with its stars, `datetree/` or
`datetree/* Heading`. An empty file name is the source itself. The heading must be the whole
headline but for its tags, in any letter case, and is created at the end if absent
(`archive-location-heading-*`). A date tree files under the date of `CLOSED`, else today
(`archive-location-datetree-*`). An empty archive file gets the mode line but no
`Archived entries` line; if its name ends in `.org`, only a blank line
(`archive-existing-file-empty`, `archive-existing-org-file-empty`). The tags of every
headline whose level changes are aligned again (`archive-tags-of-children`). Archiving to a
sibling creates or finds `Archive` with the tag `ARCHIVE`, and writes `ARCHIVE_TIME` only
(`archive-sibling-*`).

Refused, since no case shows it or text would be lost: another `%` directive, `~user`, a
directory as file; an archive name with something after `.org`, such as `.org.gpg`; a
heading or date tree in a file with `#+STARTUP: odd`; a date tree with a `DATE_TREE`
property, titles that only look like dates, or day names other than English; an unusual
`CLOSED` when a date tree is used; indented text whose level changes; a carriage return
inside a line; an empty headline just before the place; a location inside the archived
entry; an entry that the receiving file would read differently.

## F15 — Add a note · `org-add-note`

Insert at the top of the logbook:

```
- Note taken on [now] \\
  text of the note
```

Continuation lines are indented by two spaces. The drawer is created after the property
drawer when absent, above another drawer of the body (`note-before-other-drawer`). An empty
note leaves the heading without `\\`; a cancelled one writes nothing; an indented logbook
indents the record; `states_order_reversed = false` puts the note last.

Rules read from the cases (M4-T07). The first drawer of that name in the tree is used,
inside a list item or a quote too (`note-logbook-in-item`, `note-logbook-in-quote`). A blank
line at the place of the record is replaced by it (`note-existing-blank-first`,
`note-body-blank-line-oldest-first`); a new logbook leaves the blank lines below it. A new
record takes the column of the logbook, or, put last, that of the records before it
(`note-existing-items-indented*`); indentation is tabs of 8 columns, then spaces, also when
the logbook has spaces (`note-existing-indented-deep-spaces`). Of a note, the blank lines and
blanks at the start, first lines that start with `# `, and the white space at the end are
dropped (`note-leading-blanks`, `note-comment-line`, `note-hash-alone`, `note-trailing-space`).

## F16 — Clock · `org-clock-in`, `org-clock-out`

Clock in: add `CLOCK: [now]` at the top of the logbook (with `states_order_reversed =
false`, at its end). Clock out: complete it as `CLOCK: [start]--[end] =>  H:MM`: hours are
padded to two characters and never turned into days (`10:25`, `105:54`); seconds are dropped
from both stamps first and the duration is the difference of what is written
(`clock-out-over-midnight`, `clock-out-hundred-hours`, `clock-out-seconds`). Clocking in
elsewhere closes the running clock at the same minute, also in another file; entering a done
state stops the clock; `clock_into_drawer = false` still writes inside a logbook that
already holds clock lines; a clock-out note goes below the line as `- text`. Delivered in
M7; reading clock lines is part of M1. Since M13 `log.clock_into_drawer` is also a number
(the drawer only from that many clock lines), and `[clock]` holds `remove_zero`,
`rounding_minutes`, `out_when_done` and `when_another_runs` (`CONFIG.md` §15.4), compared
with Emacs where they change bytes.

## F17 — Statistics cookies · `org-update-statistics-cookies`

When the state of a child changes, update `[n/m]` or `[p%]` in the parent's title, counting
direct children with a keyword (or checkboxes for list cookies), as Emacs does with its
default settings. Counted: the children of the changed entry's level that have a keyword;
the percentage is rounded down. `COOKIE_DATA: recursive` counts all descendants and updates
each level up to the entry that holds it; `checkbox` means a state change does not touch
the cookie. The parent's tags are realigned only if the cookie text changes (`cookie-*`).

## F18 — Toggle a checkbox · `org-toggle-checkbox`

Replace `[ ]`, `[X]` or `[-]` in a list item; update parent items and cookies (F17). A
parent's box follows its children (`[-]`, `[X]` or `[ ]`); toggling the parent itself does
not change it. Every box of the list and every cookie of the entry is brought up to date,
other items included (`checkbox-wrong-parent-fixed-elsewhere`). `[x]` becomes `[X]`.
`ORDERED` blocks checking out of order, and unchecking an item unchecks those that follow.
Items in example blocks are refused; those in drawers and quotes work.
Every wrong parent box of the list is corrected, not only the one above; one space is left
after the bullet of a changed item (`checkbox-spaces-after-bullet`); the tags of the
headline are realigned even when its cookie was right
(`checkbox-cookie-same-value-realigns`). Only the cookies of the entry itself are updated,
not those of its ancestors (`checkbox-parent-headline-cookie`). The item is designated by
its line in the entry and the text the user saw; a line that changed since is refused.
orgami refuses lists that Org's commands and its parser read differently, a radio list with
a prefix or `ORDERED`, and cookies in captions, formulas and dynamic blocks (no case shows
Emacs there). `org-checkbox-hierarchical-statistics` is `checkboxes.hierarchical` (M13), compared
with Emacs in both values. Emacs also moves the text after the children of an item to their column;
orgami leaves it (`edit-list-toggle-text-after`; lead's decision, a possible small task).

## F19 — Edit body text (note editor)

Replace the text of one section, or of one entry including its children when the editor was
opened on a subtree. The declared region is exactly that span. The editor's text is Org
source; what it saves is what the user typed, with the line-ending style of the file.
The gate refuses a save whose text changes the outline outside the region (for instance a
new headline of a higher level than the edited entry) unless the editor was opened on the
whole file. As built (M8-T01c): the whole file, after a byte order mark, is a fourth extent,
where headlines may be of any level; the other refusals apply.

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

Editor commands that transform text are edits inside the buffer, saved by F19: structure
commands, list commands, and table commands (alignment as `org-table-align`, row and
column insertion, deletion and moves; formulas are never evaluated, DEC-034). Each is
checked against the oracle output of the corresponding Emacs command (M8).

As built, structure commands (`StructureCommands`, cases `edit-structure-*`): a command
changes the buffer only. It is refused before F19 would refuse the save when it would change
the file outside the buffer (a statistics cookie of the parent, for instance), change the
level of the edited entry, let a headline leave it, or put a headline, a planning line or a
property drawer into the text of a section. Commands use the operations where one has the
same effect (state, promotion, move of a subtree). The final newline is left to the save,
except where a blank last line would be lost without it. New lines end as those of the
buffer do. With the caret in the body, `org-do-promote` and `org-do-demote` write a stray
headline at the end; orgami does nothing, as M-left and M-right do in Emacs. Not reproduced,
without a case: a second press of the timestamp key, which makes a range; `org-todo` on
every headline of a selection (only the entry of the caret changes); the keyword sequence
remembered from an earlier state; the empty line and the caret that `C-u C-c C-x d` adds;
the fast selection of a state.

List commands (`ListCommands`) follow `org-list.el`, caret included (`edit-list-*`). Enter in
an item is `org-insert-item`, with a checkbox if the item has one; in an item without text,
on a blank line and in a table it is a plain newline, as Emacs never ends a list by itself
(`edit-list-return-empty`). orgami refuses what Emacs refuses, and also: a split after which
Emacs would lose the place of the children (`edit-list-insert-box-children-shift`), a move
that would make a headline of a body line (`edit-list-outdent-tree-stars`), timer lists, and
lists with `[x]` (except for the toggle).

Table commands (`TableEditor`, cases `edit-table-*`). Formulas are neither computed nor
changed: with a `#+TBLFM:` line below the table, inserting, deleting or moving a row or a
column is refused, and so is Enter where it would add a row above others; alignment, the
other moves of the caret, a new last row by Tab or Enter, and inserting, deleting or
crossing a rule are not.

## F20 — Delete a subtree · `org-cut-subtree`

Remove the entry's span, with the blank lines after it; those before stay. The parent's
cookie is not updated (`cut-*`). The removed text stays in the journal for undo. A count
removes the following siblings too, and is refused if there are fewer of the same level
(`cut-prefix-two`). The byte order mark stays; removing the only entry of a file without
final newline leaves an empty file (`cut-only-no-final-newline`).

## F21 — Create a file

Create a new Org file from a template of the preferences (for instance `#+title:`,
`#+CATEGORY:`, `#+STARTUP:` lines). Creation fails if the path exists. This is the only
operation that writes a file without a previous version. Org has no file-template command,
so templates have no oracle; a capture into a missing file creates it with the entry alone
(`capture-new-file`). As built (`CreateFile`): the operation takes the whole text, and
expanding the template is the caller's work. Refused: a name that does not end in `.org`,
no final newline, a carriage return or byte order mark, a drawer or block without its other
half, a missing directory, a path outside the workspace.

---

## Insertion points, in one place

Order inside an entry, top to bottom: headline line, planning line, property drawer, logbook
drawer, body, children. A new logbook is inserted after the property drawer; a new property
drawer after the planning line; a new planning line after the headline. A new logbook goes
before another drawer of the body.

## Where orgami does not follow Emacs

The oracle shows cases where the Emacs command destroys text outside its target or writes
before it refuses. Rule 1 of this project outranks byte equality there. Each case keeps its
`expected.org` as the record of what Emacs does; the Java tests name these cases in one list
and assert orgami's own result instead (lead's decisions, DEC-038; the lead read the input
and the expected files of every case of the table).

| Case | What Emacs does | What orgami does |
|---|---|---|
| `schedule-remove-body`, `deadline-remove-body` | Removing the date also deletes every item of that kind in the body, inside blocks too, and joins the words around it | Removes the item of the planning line only |
| `schedule-change-text-between`, `schedule-change-double-spaces`, `todo-hostile-planning-text-reopen` | A command that takes an item out of the planning line (a date that is set again, `CLOSED` on reopening) also takes the free text that follows the item, up to the next item or to the end of the line | Refuses (`PLANNING_TEXT_LOST`): the planning line holds text it cannot keep; the user edits the line as text. One rule for the commands of dates and of states (DEC-038 item 33) |
| `schedule-remove-text-joined` | Removing the date joins the words around it (`beforeafter`) | Refuses (`PLANNING_TEXT_LOST`) |
| `todo-hostile-logbook-in-block`, `todo-hostile-logbook-unclosed` | A `:LOGBOOK:` line inside a block or without `:END:` receives the new record | Uses its own tree: the record goes to the real logbook or to a new one at the insertion point |
| `note-drawer-like-line`, `note-drawer-start-like-line`, `note-block-half`, `note-keyword-like-line` | Writes note lines that read as a drawer delimiter, half a block or a keyword line | Refuses (`NOTE_READ_AS_STRUCTURE`) |
| `note-clock-like-line` | Writes a note line that reads as a clock line without an end: the entry then has a clock that nobody started | Refuses (`NOTE_READ_AS_STRUCTURE`) |
| `note-drawer-named-end`, `note-drawer-named-properties` | `LOG_INTO_DRAWER` set to `END` or `PROPERTIES` makes a broken or a second property drawer | Refuses (`INVALID_DRAWER_NAME`) |
| `note-body-orphan-end` | The record takes an indented `:END:` below it, and a later drawer is read otherwise | Refuses (`LOG_READ_DIFFERENTLY`) |
| `note-body-no-break-space` | Joins a text that starts with a no-break space to the last line of the record | Writes the record on lines of its own; the text stays |
| `repeat-hour-without-time` | Resets and records the entry but does not move the date | Refuses, writes nothing |
| `repeat-many-steps-refused` | Answering "no" leaves the date moved nine steps | Asks before writing; "no" writes nothing |
| `schedule-lower-case-remove-body`, `deadline-lower-case-remove-body` | Removing the date also removes the words and the dates of the body (`Text scheduled: <…> and SCHEDULED: <…> more.` becomes `Textandmore.`) | Removes the planning item only |
| `capture-new-file-in-new-directory`, `archive-location-missing-directory` | Creates the missing directory, then the file | Refuses: the directory does not exist (the store creates no directory for an Org file) |
| `title-cookie-like`, `title-keyword-like`, `title-tags-like` | Writes the title as it is, and the headline then reads differently | Refuses (`HEADLINE_READ_DIFFERENTLY`) |
| `title-lower-case-cookie` | Drops `[#a]` with the old title | Refuses (`PRIORITY_IN_TITLE`) |
| `property-delete-last-before-planning`, `property-delete-last-before-drawer` | With the drawer gone, the line below becomes the entry's planning line, or the next drawer its property drawer | Refuses (`TEXT_BECOMES_PLANNING`, `TEXT_BECOMES_PROPERTIES`) |
| `property-file-level-blank-before-drawer` | Adds a second drawer above the first | Refuses (`UNUSUAL_PROPERTY_DRAWER`) |
| `id-existing-then-empty` | Overwrites the first, real ID | Writes nothing: links may lead to that ID |
| `repeat-lower-case-planning` | Under Org's defaults the entry is closed without repeating; under the sample preferences the line ends up below the drawers | Refuses, writes nothing (DEC-038 item 24) |
| `repeat-long-cookies` | More than 16 characters after the time: resets the entry, then does not find the timestamp | Refuses, writes nothing |
| `repeat-caption` | Moves a repeater in a caption | Refuses, writes nothing |
| `repeat-cancel-in-block` | Also ends the repeater of a text in a block | Refuses, writes nothing |
| `repeat-remove-body-scheduled` | Also deletes `SCHEDULED` items in the body and in blocks | Removes the planning item only |
| `refile-top-level-first-steals-children`, `refile-file-top-level-first-steals-children` | An entry refiled first at the top level lands inside the first entry and takes its children | Inserts it before the first headline |
| `archive-parent-cookie-of-another`, `archive-parent-cookie-of-next`, `archive-parent-cookie-last-child`, `archive-olpath-forms` | Updates the cookie of the parent of the headline that follows the archived one's place (or of the last headline), not of its parent; after a last child the parent's own cookie stays wrong | Updates the real parent only |
| `capture-headline-created` | A target `file+headline` that does not exist is created at the end of the file | Refuses (`TARGET_NOT_FOUND`): a mistyped path must not create a heading |
| `heading-before-first-headline-blank-always`, `heading-file-without-headline-blank-always` | With `always` and no blank line there, writes the heading at the end of the line of text above, where it is no headline | Refuses (`NO_LINE_FOR_HEADING`) |
| `heading-todo-child` | A task inserted as a child is counted as a sibling of its parent: the cookie of the grandparent changes (`[0/1]` to `[0/2]`) and the one of the parent does not | Updates the cookie of the real parent and no other |
| `archive-location-heading-just-before` | The entry follows its archive heading directly: Emacs adds the copy, then removes that copy instead of the original; the entry stays where it was, with a blank line more | Archives the entry under the heading |
| `refile-top-level-first-is-first-with-children` | The first entry of the file, refiled first at the top level, is pasted before its first child; Emacs then deletes the wrong text, and the child is there twice | Writes nothing: the entry already is in that place |
| `clock-in-existing-lines`, `clock-in-existing-lines-scattered`, `clock-in-existing-logbook-drawer-named`, `clock-cancel-existing-lines` | Moves existing clock lines of the body into the new logbook, reorders them, deletes a blank line; cancelling does not put them back | Leaves existing lines where they are; the new line goes into the logbook; cancelling restores the file |
| `clock-out-before-start` | Writes a negative duration that is also wrong (`=> -2:55` for 65 minutes) | Refuses |
| `demote-subtree-empty-headline` | Demotes correctly, then signals an error | Demotes without error |
| `todo-done-lower-case-planning` | `org-todo` does not see a planning line whose words are not in capitals: `CLOSED:` goes on a second planning line above it, and the lower-case line becomes body text | Refuses the change of state (`UNUSUAL_PLANNING_LINE`): the user puts the line in capitals first (diagnostic `planning-letter-case`). Reopening, which leaves the lower-case `closed:` as Emacs does, is replayed byte for byte (`todo-reopen-lower-case-closed`) |
| `move-new-date-long-cookies` | More than 16 characters after the time: does not find the timestamp, and writes the new one inside the old one | Refuses (`UNUSUAL_TIMESTAMP`) |
| `repeat-lone-block-line` | Moves a repeater on a line that opens a block which nothing closes | Refuses (`TIMESTAMP_NOT_MOVABLE`): that line stays as it is |
| `capture-datetree-tab-after-keyword`, `datetree-create-tab-after-keyword`, `archive-location-heading-tab-after-keyword` | Removes the blanks at the end of the line above the new heading: a headline whose title is `TODO` and a tab becomes a task | Refuses (`HEADLINE_READ_DIFFERENTLY`) |
| `archive-reversed-same-file-first` | `archive.newest_first` with the file itself as the location, for its first entry: takes away the copy that it has just made, and the entry stays as it was | Writes the entry first in the file, with its archive properties |
| `clock-in-drawer-from-two-reached` | `log.clock_into_drawer = 2`, with the second line: moves the first line into a new drawer and writes the new one after it | Writes the new line in a new drawer and leaves the older line where it is, as for the property (`clock-in-drawer-number-reached`) |
| `edit-structure-toggle-text-in-block`, `edit-structure-toggle-item-in-block`, `edit-structure-toggle-planning` | Puts stars before a line inside a block, which cuts the block, or before the planning line | Refuses (`CUTS_STRUCTURE`) |
| `edit-structure-toggle-region-items-line-start` | A selection that ends at the start of another item of the list: writes an empty headline and puts the text of that item on a line of its own | Refuses (`UNUSUAL_ITEM`) |
| `edit-structure-toggle-region-items-body`, `edit-structure-toggle-region-items-two-lists` | Takes the indentation from the text below an item; makes the second list a child of the first one's last item | Refuses (`UNUSUAL_ITEM`): not reproduced |
| `edit-structure-toggle-item-markup`, `edit-structure-toggle-item-text-timestamp`, `edit-structure-toggle-item-text-diary` | Doubles the blank after a timestamp in the item | Refuses (`ITEM_TEXT_REWRITTEN`) |
| `edit-structure-toggle-item-text-dateonly`, `edit-structure-toggle-item-text-call`, `edit-structure-toggle-item-text-macrospaces` | Adds the day name to a timestamp; drops the empty brackets of a call; drops blanks in the arguments of a macro | Refuses (`ITEM_TEXT_REWRITTEN`) |
| `edit-structure-toggle-item-text-snippet` | Loses an export snippet | Refuses (`ITEM_TEXT_REWRITTEN`) |
| `edit-structure-promote-region-top-level` | Promotes the headlines before the one of the first level, then fails | Refuses before writing (`FIRST_LEVEL`) |
| `edit-structure-move-paragraph-up-over-planning`, `edit-structure-move-paragraph-up-over-properties` | Moves a paragraph above the planning line or the property drawer, which then no longer belong to the entry | Refuses (`NO_ELEMENT_TO_PASS`) |
| `edit-structure-drawer-region-mid-line` | A selection that ends inside a line: cuts the line there | Refuses (`PART_OF_LINE`) |
| `edit-structure-drawer-region-indented`, `edit-structure-drawer-region-after-indented`, `edit-structure-drawer-region-adapt-indentation` | Indents the two lines of the drawer as the text around it | Refuses (`INDENTED_DRAWER`): not reproduced |
| `edit-structure-drawer-region-indented-first` | Takes the indentation from the first line only | Refuses (`INDENTED_DRAWER`) |
| `edit-list-insert-box-children-shift` | M-S-RET, or M-RET behind tabs, splits an item whose children must then move, and loses their place | Refuses (`CHILDREN_MISPLACED`) |
| `edit-table-next-formula-cell`, `edit-table-next-marked-row` | Computes the formula of a cell, or of a row marked `#` | Moves only (DEC-034) |
| `edit-table-next-row-formulas-before-rule`, `edit-table-next-row-formulas-on-rule` | Enter adds a row above others and shifts the references of `#+TBLFM:` | Refuses (`TABLE_WITH_FORMULAS`); a new last row is allowed, as Emacs shifts nothing |
| `edit-table-insert-row-formulas`, `edit-table-delete-row-formulas`, `edit-table-delete-row-formulas-reference`, `edit-table-move-row-up-formulas`, `edit-table-move-row-down-formulas`, `edit-table-insert-column-formulas`, `edit-table-delete-column-formulas`, `edit-table-move-column-left-formulas`, `edit-table-move-column-right-formulas`, `edit-table-rule-and-move-formulas-last` | Changes the table, and the references where needed | Refuses (`TABLE_WITH_FORMULAS`) |
| `edit-table-insert-rule-no-final-newline`, `edit-table-rule-and-move-no-final-newline` | Writes the rule at the end of the last row | Writes the rule on a line of its own |
| `edit-table-insert-column-unclosed`, `edit-table-delete-column-empty-cell`, `edit-table-delete-column-unclosed-row`, `edit-table-move-column-left-unclosed-row`, `edit-table-move-column-right-empty-cell`, `edit-table-move-column-right-short-row` | Leaves out rows that are short, unclosed or have a cell without a space; their cells end up in other columns | Aligns first, as the cases `*-aligned-first` show |
| `edit-table-delete-column-unclosed-end` | Deletes the column before the one of the caret | Refuses (`NOT_IN_A_CELL`) |
| `edit-table-align-rule-text` | Loses the text of a line that starts with a bar and a hyphen | Refuses (`TEXT_IN_RULE`) |
| `edit-table-align-mixed-endings` | Takes the carriage return for a cell | Keeps it as a part of the line ending |
| `edit-table-align-link-across`, `edit-table-align-link-lines`, `edit-table-align-marks-first`, `edit-table-align-marks-script`, `edit-table-align-unassigned` | Aligns by the width drawn | Refuses (`UNKNOWN_WIDTH`) |

orgami's own refusals where no case shows Emacs (M4-T02; each is a refusal, nothing is
written): a tab before the keyword; a planning line that is irregular (free text it cannot
keep, an item it reads differently from Emacs); a note whose lines would read as a drawer or
keyword line; the removal of a planning line when the next line would become one; a
checkbox look-alike inside a block when cookies are counted; any edit that would move a
carriage return belonging to its line, or a file ending in a lone carriage return; a date
when the day names of the preferences cannot be written. New planning lines and property
drawers are indented as Emacs does, with tabs of 8 columns and then spaces (F05). So are
the records of a logbook. From M4-T07 and the operation fuzzing: a record on a line that
holds a carriage return alone; a note with half of a character; a timestamp or a cookie to
change on a line that opens or closes a block alone; a change that would leave a carriage
return next to the newline; an indentation that would give the text another structure; a new
heading below a headline that ends in a carriage return and blanks, in a file with mixed
line endings. New lines in a file with mixed line
endings get `\n`. `* TODO` without a title becomes `* DONE ` with its trailing space, as Org's
source has it. From M4-T09: a change of indentation that would take other characters than
blanks from a logbook line, move a carriage return of its line, or leave a property that is
not read back; a subtree with a carriage return inside a line that goes to another file; a
moved headline that the file it goes to would read otherwise. To pin by oracle cases: same state with a stale cookie above, indentation of
8 columns or more, keyword without a title, tab before the keyword.

**Dependencies and projects (M10-T18, M10-T19).** Lead's decisions. `org-toggle-ordered-property`
is F09 on `ORDERED`, without the tag of `org-track-ordered-property-with-tag`. Where an
open child and an open box both stop a task, the entry is the reason given; in Emacs it
depends on the order of the hooks. A commented entry that Emacs refuses loses its word
`COMMENT` in Emacs; orgami changes nothing. `projects.next_text` is plain text and
case-sensitive: a regular expression of Emacs is not one of Java, and a guess would be
worse than a narrower rule. `"*"` in `projects.next_keywords` means the open keywords of
the file of the project, where Org takes those of all agenda files together.

**Computed dates in the calendar export (M10-T20).** Lead's decisions. Org writes a rule
for most `diary-` forms; for eleven expressions that rule has other days than Org's own
agenda (a fifth weekday, a base day, no month, a reversed block): orgami follows the
agenda. Org looks for `org-anniversary` and `org-class` over 14 days, and its export
stops on an error when one falls within them; orgami exports their days for a year, as
for a repeat that no rule fits. A computed timestamp now takes a number among the
timestamps of its entry, so a plain timestamp after it gets a new `UID` once.

**Groups of tags (M10-T23).** Lead's decisions. A member written `{regex}` is kept and not
matched (a regular expression of Emacs is not one of Java). A group that contains itself
is plain tags, with a notice; Emacs expands it. A group written over two lines makes
Emacs's own match fail; orgami joins the lines.

**Places that orgami's reader does not know (M10-T14, M10-T12).** LaTeX fragments and
environments, source code and calls in a line, export snippets, citations and diary
expressions are text for orgami, and it sees the links written in them. The mentions
leave these places out and no link is written there (`UnreadPlaces`; oracle
`links/mentions`: orgami never offers a mention where Emacs reads no link, and in twelve
listed cases leaves out words that Emacs would link). A rename rewrites a path there
only when the link keeps its form and the new path can neither close nor open the
object; otherwise the link is left behind and listed.

## Upkeep over a workspace (M10)

These have no single Emacs command; each file changes through the gate, and the whole is
one step for Undo.

- **Rename, merge, remove a tag** (M10-T22): each headline is what `org-set-tags` writes
  for the new list of tags (oracle `tags-everywhere-*`); `#+FILETAGS:` and `#+TAGS:` lines
  keep their keys, groups and spacing. An inherited tag changes where it is written.
- **Rename a keyword** (M10-T25): the word changes on headlines and in `#+TODO:`,
  `#+SEQ_TODO:` and `#+TYP_TODO:` lines, with their keys and logging marks. It is no F01:
  nothing is logged, `CLOSED` and repeats are untouched, the old word stays in logbooks.
- **Rename, move, trash a file** (M10-T11): no byte of the file changes (`SAFETY.md` §6).
- **Links follow a file** (M10-T12): only the path of a link changes, in the style it
  had (relative, absolute, `~/`), escaped as F19's links are written; its prefix, search
  option and description stay byte for byte. Archive locations (`#+ARCHIVE:`,
  `:ARCHIVE:`) follow by the rules of F14. `#+INCLUDE:`, `#+SETUPFILE:` and links through
  an abbreviation are left as they are and listed.

## Operations deliberately absent

Sorting entries, aligning tags across a file, re-indenting, converting timestamps, bulk
normalisation. Each would rewrite text the user did not act on. Completing IDs across a
file exists only as an explicit command or under `ids.ensure = "file"`, always as its own
transaction.

## Links to a day (M14-T04)

Not a write of its own: what Insert Link and the completion write for a day. When the note
of the day exists, the link that Link to Note writes; else, with a file for each day, a
`file:` link to the file it will have, which `org-open-at-point` visits; else an inactive
date, on which `org-open-at-point` shows the agenda of that day (seen with the reference
Emacs in batch). `[[2027-02-03]]`: Emacs looks for a heading or a target and offers to
create one; orgami makes the same search first, then looks for a note of that name, then
goes to the day. On a range Emacs shows all its days; orgami goes to the first.

## Carry Over (M14-T05)

Not a write of its own: the bytes of `org-refile` made once for each task, in order (the
cases `refile-file-day`, `refile-two-files-*`, `refile-two-days-day-created`, with the
day of the date tree created first where it is missing). The place is always the last
one where `notes.daily.entry_under` puts an entry, whatever `refile.position`
(`org-reverse-note-order`) says. `log.refile` is followed. org-journal carries items
over by itself when the entry of a new day is made, from the most recent earlier entry
and by a match of the agenda; orgami does it when asked, over the notes of
`notes.daily.carry_over_days` days, for every open keyword and never for a task that has
SCHEDULED or DEADLINE (said of org-journal from its documentation, not verified against
its source).
