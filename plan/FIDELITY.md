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

Every operation is specified for any value of the preferences. Oracle cases run under at
least two settings profiles: Org's defaults (orgami's built-in defaults) and the sample
`examples/preferences.toml` (log done = time, log into drawer = `LOGBOOK`, log reschedule
and redeadline = time, tags column = 0, no blank line around new headings). Where a
setting changes the written text, both values are covered.

---

## F01 — Set TODO state · `org-todo`

Replace, insert or remove the keyword of the headline.

- Entering a done state with log done = time: put `CLOSED: [now]` first on the planning line,
  creating the line when absent. An existing `CLOSED` is replaced.
- The tags of the changed headline are realigned to the tags column; the other headlines are
  left as they are (oracle case `todo-done-log-time`, under Org's defaults and under the
  sample preferences).
- Leaving a done state: remove the `CLOSED` pair; remove the planning line when it becomes
  empty.
- Keywords configured with logging marks (`!`, `@`) add a record at the top of the logbook:
  `- State "NEW"        from "OLD"        [now]`. **Verify** padding and wording.
- The target state must be a keyword valid for the file (`#+TODO:` overrides preferences).
- Triggers F17 on the parent's statistics cookie.
- When the entry has a repeater and the new state is done: F02 applies instead.

## F02 — Complete a repeating entry · `org-todo` with repeater

- Shift each repeating timestamp of the planning line by its repeater: `+N` once, `++N` to
  the next future occurrence keeping the weekday, `.+N` from today.
- Reset the keyword to the first keyword of the sequence, or to `REPEAT_TO_STATE`.
- Set `:LAST_REPEAT: [now]` in the property drawer.
- Log according to `log.repeat` (default `time`, as Org).
- No `CLOSED` remains. **Verify** every point, including several repeaters in one entry and
  a time-of-day range.

Until the oracle cases pass, the application shows repeating entries and refuses to complete
them, with a message saying so.

## F03 — Set priority · `org-priority`

Insert, replace or remove `[#X] ` directly after the keyword (after the stars when there is
no keyword). Range and default from the settings. Removing leaves exactly one space between
keyword and title.

## F04 — Set tags · `org-set-tags`

Replace the tag group at the end of the headline. With tags column 0: one space, then
`:a:b:`. With another column value: Emacs alignment rule (**Verify** for negative and
positive columns and for wide characters). Empty set: remove the group and the spaces before
it. Tags inherited from ancestors are not written on the entry. Tag order: as chosen by the
user; existing order is kept when adding.

## F05 — Schedule · `org-schedule`

Add, change or remove the `SCHEDULED` pair of the planning line.

- Adding to an entry without planning line: create the line directly under the headline.
- Adding next to existing pairs: position as Emacs does. **Verify** the insertion order
  relative to `CLOSED` and `DEADLINE`.
- Changing: replace the timestamp in place; keep repeater and delay cookies unless the user
  changed them.
- Log reschedule = time: add to the top of the logbook
  `- Rescheduled from "[old]" on [now]`, the old timestamp printed as inactive, with its time
  when it had one. The demo file contains such records.
- Removing: delete the pair; with logging, `- Not scheduled, was "[old]" on [now]`
  (**Verify** wording).

## F06 — Deadline · `org-deadline`

As F05 for the `DEADLINE` pair. Log records: `- New deadline from "[old]" on [now]`,
`- Removed deadline, was "[old]" on [now]` (**Verify**).

## F07 — Move or resize in a calendar view

A drag in the calendar is F05 or F06 with a new date, a new start time or a new time range.
Dragging the occurrence generated by a plain timestamp edits that timestamp in place, without
log record (**Verify** `org-timestamp-change` side effects). Occurrences of a repeater other
than the base date cannot be dragged.

## F08 — Edit the title

Replace the title span. Keyword, priority, tags and trailing whitespace are kept. The new
title is a single line; a title that would be read as a keyword, a priority cookie or a tag
group is refused or escaped by the UI (gate check G8).

## F09 — Set or delete a property · `org-set-property`, `org-delete-property`

- Create the property drawer when absent: directly after the planning line, or after the
  headline.
- New key: appended as the last line of the drawer, formatted with the property format
  (`:KEY:` padded to ten characters, one space, value).
- Existing key: value replaced in place; key spelling and position kept.
- Delete: remove the line. **Verify** whether Emacs removes a drawer that becomes empty.
- A key is never duplicated. Values are single-line.

## F10 — Ensure an ID · `org-id-get-create`

Add `:ID:` with a new UUID through F09 when the entry has none. Letter case from the
preference `ids.case` (lower by default). The ID must be unique in the workspace index.
`.orgids` is never written; Emacs rebuilds it.

When it runs is governed by `ids.ensure` (DEC-028): on demand only (`never`), on headings
orgami creates (`created`), on entries it modifies (`touched`), or on every heading of the
file lacking an ID after each write to that file (`file`). The `file` mode reproduces a
`before-save-hook` that calls `org-id-get-create` on all entries; it runs as a separate
transaction (`SAFETY.md` §10). **Verify** with the oracle which headings such a hook
reaches (inline tasks, headings inside archived subtrees, the zeroth section).

## F11 — Insert a heading · `org-insert-heading`, capture

Insert a new entry: headline, optional planning line, property drawer with ID (per
`ids.ensure`), optional body.

- Level: sibling of, or child of, the reference entry.
- Position: preference `capture.position`, overridable per capture template and per
  capture: first child after the parent's own content (default), last child, by date in
  descending order among open entries (rule in `CONFIG.md` §8), or asked each time.
- The parent's own text (drawers, paragraphs before its first child) always stays attached
  to the parent: insertion happens after it.
- Blank lines: none added unless the preference says otherwise; the final newline of the
  file is handled so that no line is merged.

## F12 — Move a subtree · `org-move-subtree-up/down`, `org-refile`

Cut the entry's text and insert it elsewhere, adjusting only the number of stars of its
headlines by the level difference. Inside one file: one transaction. Across files: two
ordered transactions, destination first (`SAFETY.md` §3). Body text is not re-indented.
**Verify** the blank-line handling of `org-paste-subtree` at both ends.

## F13 — Promote or demote · `org-promote-subtree`, `org-demote-subtree`

Change the stars of every headline of the subtree by one. Refused at level 1 for promotion.
With body indentation off (reference setting), nothing else changes.

## F14 — Archive a subtree · `org-archive-subtree`

Move the subtree to the archive location (`#+ARCHIVE:`, `:ARCHIVE:` property or preference),
adding the `ARCHIVE_TIME`, `ARCHIVE_FILE`, `ARCHIVE_OLPATH`, `ARCHIVE_CATEGORY`,
`ARCHIVE_TODO` properties Emacs adds. Cross-file ordering as F12. **Verify** the property
list, their order, the handling of inherited tags, and the header Emacs writes in a new
archive file. Part of v1 (DEC-029). Archive files are read-only for everything else.

## F15 — Add a note · `org-add-note`

Insert at the top of the logbook:

```
- Note taken on [now] \\
  text of the note
```

Continuation lines are indented by two spaces. The drawer is created after the property
drawer when absent.

## F16 — Clock · `org-clock-in`, `org-clock-out`

Clock in: add `CLOCK: [now]` at the top of the logbook. Clock out: complete it as
`CLOCK: [start]--[end] =>  H:MM`. **Verify** the duration format and rounding. Delivered in
M7; reading clock lines is part of M1.

## F17 — Statistics cookies · `org-update-statistics-cookies`

When the state of a child changes, update `[n/m]` or `[p%]` in the parent's title, counting
direct children with a keyword (or checkboxes for list cookies), as Emacs does with its
default settings. **Verify** the recursive variants and `COOKIE_DATA`.

## F18 — Toggle a checkbox · `org-toggle-checkbox`

Replace `[ ]`, `[X]` or `[-]` in a list item; update parent items and cookies (F17).

## F19 — Edit body text (note editor)

Replace the text of one section, or of one entry including its children when the editor was
opened on a subtree. The declared region is exactly that span. The editor's text is Org
source; what it saves is what the user typed, with the line-ending style of the file.
The gate refuses a save whose text changes the outline outside the region (for instance a
new headline of a higher level than the edited entry) unless the editor was opened on the
whole file.

Editor commands that transform text are edits inside the buffer, saved by F19: structure
commands, list commands, and table commands (alignment as `org-table-align`, row and
column insertion, deletion and moves; formulas are never evaluated, DEC-034). Each is
checked against the oracle output of the corresponding Emacs command (M8).

## F20 — Delete a subtree · `org-cut-subtree`

Remove the entry's span. The removed text stays in the journal for undo.

## F21 — Create a file

Create a new Org file from a template of the preferences (for instance `#+title:`,
`#+CATEGORY:`, `#+STARTUP:` lines). Creation fails if the path exists. This is the only
operation that writes a file without a previous version.

---

## Insertion points, in one place

Order inside an entry, top to bottom: headline line, planning line, property drawer, logbook
drawer, body, children. A new logbook is inserted after the property drawer; a new property
drawer after the planning line; a new planning line after the headline. **Verify** the
position of a new logbook when the body starts with another drawer.

## Operations deliberately absent

Sorting entries, aligning tags across a file, re-indenting, converting timestamps, bulk
normalisation. Each would rewrite text the user did not act on. Completing IDs across a
file exists only as an explicit command or under `ids.ensure = "file"`, always as its own
transaction.
