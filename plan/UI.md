# UI — Interface

Decisions: DEC-011 (spacious, single window, three panes), DEC-012 (in-house calendar
components), DEC-013 (third-party JavaFX libraries allowed), DEC-025 (title bar), DEC-026
(general-purpose: every name on screen comes from the user's files and preferences),
DEC-032 (key maps), DEC-033 (presence).

## 1. Principles

1. **Calm and spacious.** Generous spacing, few borders, one accent colour, restrained use of
   colour for keywords and categories. NotePlan is the reference, not a template to copy.
2. **The text is never far.** Every item can reveal its Org source; the note editor edits the
   real text.
3. **Direct manipulation, exact result.** Dragging, checking and typing produce the same
   lines as the Emacs commands (`FIDELITY.md`). The view shows the result read from the file,
   not a prediction.
4. **Keyboard first.** Every action has a shortcut and appears in the command palette.
5. **Honest about state.** Read-only files, refused writes, conflicts and diagnostics are
   visible and explained.

## 2. Vocabulary shown to the user

The interface speaks Org: keyword, tag, priority, scheduled, deadline, property, category.
Keyword and tag names are the user's own. The interface adds nothing to the files to make
itself work.

## 3. Window layout

```
+------------------------------------------------------------------------------+
| [sidebar toggle]   <  Today  >   Day  Week  Month  Year  List      Search  + |  header
+--------------+-------------------------------------------+-------------------+
| Mini month   |                                           | Inspector         |
|              |                                           |  keyword priority |
| Today        |        Content: calendar, list,           |  title            |
| Upcoming     |        outline or note editor             |  tags             |
| Deadlines    |                                           |  scheduled        |
| User views   |                                           |  deadline         |
|              |                                           |  properties       |
|              |                                           |  logbook          |
| Files        |                                           |  notes            |
| Categories   |                                           |                   |
| Tags         |                                           |  [show source]    |
+--------------+-------------------------------------------+-------------------+
| status: files loaded, sync state, diagnostics count, last write               |
+------------------------------------------------------------------------------+
```

- Sidebar and inspector collapse. Minimum window width keeps the content pane usable alone.
- While a clock runs, the status bar shows the title of its entry (a click goes there), the
  time since its start, changed each minute without animation, and "Clock Out". A clock
  that starts in the future, or several that run, are named as a problem, without a
  duration.
- The header is a unified title bar when the pinned JavaFX provides it as a final API
  (DEC-025); otherwise a toolbar under the system title bar.
- The system menu bar is used on macOS, with the standard application, Edit, View and
  Window menus.

## 4. Navigation and lists

- **Views** are named pages made of blocks, each a query with grouping, sorting, columns
  and optional sums (`CONFIG.md` §7). Built-in views: Today (agenda semantics: scheduled
  today, overdue, deadlines within the warning period), Upcoming, Deadlines. They are
  defined like user views and can be replaced. A view may have a selection key.
- **Files** shows the workspace tree; selecting a file opens its outline. **Categories** and
  **Tags** filter the current view.
- **List view**: rows grouped by day, category, keyword or parent. A row shows the keyword
  badge, priority, title, tags, category, date information and typed properties chosen per
  list. Rows are virtualised. When a list is narrow it leaves out the category first, then
  the dates, then the columns from the last. Under a day title a row shows the kind of its
  date and its time, not the day again. When a list is narrow, all kinds of dates share one
  column: deadline, else scheduled, else other, else closed.
- **Outline view**: the hierarchy of one file, foldable, honouring `#+STARTUP:` folding.
  Levels count stars. An entry shows all its children or none, so two rare cases differ
  from Org: children of unequal levels, and an entry whose own `VISIBILITY` is `all` inside
  a folded one. Left and Right fold and walk the tree, with Alt for the whole subtree; `+`,
  `-` and `*` unfold, fold and unfold everything in the entry. The first lines of the texts
  are shown on demand.
- **Search** (`Cmd-F`, `Cmd-K` for the palette): text plus the query language (as built at
  M2-T09). Conditions side by side or joined by `and` must all hold; `or` binds less, `not`
  more; parentheses group. Filters: `todo:` (a keyword, or `any`, `none`, `active`, `done`),
  `done`, `tag:` (inherited tags included), `cat:`, `prio:` (`prio:>=B`), `prop:KEY` with
  `=`, `!=`, `<`, `<=`, `>`, `>=` or `~` (contains), `sched:`, `dead:`, `closed:`, `date:`
  (any active timestamp), `file:`. Dates: a day, month or year, `today`, `+7d`, `this-week`,
  `last-month`, a range `a..b`, `<`, `>`, `any`, `none`; repeats are not expanded. A value
  with a space, a parenthesis or a quote, or a text that contains `word:`, goes between
  double quotes. Any other word is searched in titles and bodies, whatever its letter case.
  An invalid query gives an error with its position, never an exception.
  The error is underlined in the field and told below it; the results of the last valid query
  stay, faded. Results follow the typing; Enter or Down goes to them, Escape goes back to what
  was shown before. A search starts without the filters of the sidebar, which can then narrow
  it. Results can be grouped, and saved under a name as a view of the preferences, with the
  grouping, the order and the filters in use. The palette finds actions by the start of the
  title or of its words, a part, or letters in order, without regard to case or accents; an
  action that is not available is shown with its reason. As built at M5-T10 the palette lists
  actions only; views, files and entries by name are a later task.

## 5. Calendar views (in-house)

| View | Content |
|---|---|
| Day, 3-day, week | Time grid; all-day lane for date-only entries; deadlines lane |
| Month | Six-week grid; entries as chips; overflow counter opening a popover |
| Year | Twelve mini months with a density indication; click opens the day |
| Timeline list | Agenda as a continuous list by day |

Rules:

- An entry appears on its `SCHEDULED` date, at its time or range when it has one; a time
  without range uses the default displayed length.
- A `DEADLINE` appears on its date in a distinct style, and in Today within its warning
  period.
- Plain active timestamps create occurrences too. Repeaters generate occurrences inside the
  visible range; only the base occurrence is draggable.
- Done entries are dimmed or hidden per settings. `CLOSED` dates appear in a log overlay
  toggled by the user.
- Overlapping timed entries are laid out in columns; the algorithm is deterministic and
  tested separately from rendering. An entry widens to the right over the columns that are
  free during its whole displayed time. The number of columns of a day is capped; entries
  that find no column are not drawn, and each span of time where some are hidden shows a
  "+N" marker that opens their list.
- A short entry is displayed with a minimum height, and overlaps are decided on what is
  displayed. Near midnight the rectangle is moved up rather than cut below the minimum.
- An entry that crosses midnight is drawn as one part per day, and the edge shows that it
  continues. An entry that ends at 00:00 is not drawn on the day that begins then. Every
  day of the grid has 24 hours.
- A time without range is drawn with the default length, cut at midnight; it never
  continues on the next day. A range whose end is before its start is drawn the same way,
  as the agenda reads it: orgami does not guess that it ends the next day.
- A deadline is always in the deadline lane, with its time as text. The reminders of Today
  (late scheduled entries, deadline warnings, overdue deadlines) are not in the calendar.
- A range over one midnight and shorter than 24 hours is on the grid on both days; a longer
  range is in the all-day lane of each of its days, with its part ("1/3") and its time.
- The grid has all 24 hours, opens at `day_start_hour` and shades the hours outside the
  working day. An empty lane takes no height; a lane has at most four lines, the last
  being "+N".
- The width of a day limits its columns (3 em each, at most 8). "+N" stands at the right of
  the day as long as what it stands for is in sight, and opens a menu of the hidden
  entries. When room is short a chip drops the time first, then the keyword.
- The line of now is on today's column only. Zoom of the hour height goes from 0.5 to 4 in
  steps of 1.25, around the middle of the view, with `+`, `-` and `0`.
- Month: a day shows its entries in the order of the agenda, the time first and without
  its end; the last line is "+N" when some are hidden, and opens the list of all the
  entries of the day. A range is on each of its days with its part. Week numbers are ISO
  weeks; when weeks do not start on a Monday, a row has the number of the ISO week that
  has most of its days.
- Month, keyboard: arrows by day and week, Home and End to the ends of the week, Page Up
  and Down by month. Enter goes into the entries of the day, Escape back to the day.
- Year: the density of a day is the number of its lines in the agenda, reminders left out,
  in four steps (1, 2, 4, 7); the number is in the tooltip and the accessible text. A click
  opens the day. The year scrolls where its days would be too small to read.
- Drag to another day or time, and resize, perform F07. During the drag the chip follows the
  pointer; on drop the write runs; the chip settles where the new snapshot places it or
  returns with an explanation.
- The time that results from a drag snaps to 15 minutes, to 5 with Alt; less than half a
  step leaves it as it is. A move keeps the length; a range is never made shorter than a
  step. In the lanes only the day changes, and nothing goes from a lane to the hours.
- What cannot be moved says why at the bottom of the grid and to a screen reader. A dropped
  entry looks pending until the days shown come from the file that has it; until then it
  cannot be moved again.
- A repeat has a small sign and a paler bar, in the time grid and in the month, and its
  description names the date it repeats.
- Colour comes from category by default, from keyword or tag by preference.
- "Today" and "now" indicators; week numbers; first day of week from settings.

## 6. Editing

- **Inspector**: the selected entry as a form. Each field change is one operation. Keyword
  picker lists the states valid for the file. Dates use a popover with calendar, time, range,
  repeater and warning fields, and accept typed input such as `+3d`, `fri`, `14:00-15:30`.
  Typed properties get typed editors; other properties are text. "Show source" reveals the
  entry's Org text read-only, with "Open in editor".
- **Quick capture** (`Cmd-N`): optional template chosen by its key (`CONFIG.md` §8), title
  with inline shortcuts for keyword, tags and dates, a target chooser (file and parent,
  with recent targets), the insertion position when it is asked, and a preview of the lines
  that will be inserted. As built (M5-T09): a sheet. The title line is read as Org reads a
  heading: a state of the file, then `[#A]`, at the start; `:tags:` at the end; `sched:` and
  `dead:` with a date anywhere, between double quotes if it has a space. A typed state or
  date replaces that of the template; tags are added. Typed dates: an ISO day, today,
  tomorrow, yesterday, `+3d`, `-1w`, `+2m`, `+1y`, a day name (the next one, today
  included), each with an optional `H:MM` or `H:MM-H:MM`; a time alone is today; words in
  English or in the language of the interface. Escape keeps the draft until the application
  quits; "Start over" drops it. The chooser offers only headings that Org finds again by
  their titles (no twin, no skipped level, not archived; counters such as `[1/3]` are no
  part of a place); a name ending in `.org` makes a new file in the first folder.
- **Inline edits** in lists: click the keyword badge to cycle or choose a state; edit the
  title in place.
- **Undo** (`Cmd-Z`) reverts the last committed operation through the journal; a toast shows
  what was undone. Redo likewise.
- **Dry run**: with the preference on, every edit shows its diff and writes nothing.
- **Clocks**: one runs at a time. "Clock In" while another runs, in any file, names that
  one and its start, and asks whether it stops now, stopped at an earlier time, or is
  cancelled; Escape starts nothing. Both files are one step for Undo. If only the first is
  written, a banner says that no clock runs, and why. The inspector lists the clock lines
  of the entry, its own time, and the time with the entries under it. An entry is not
  archived while its clock, or that of an entry under it, runs.

## 7. Custom controls

| Control | Role |
|---|---|
| `TimeGridView` | Day and week grids, drag and resize, overlap layout |
| `MonthGridView`, `YearView` | Month and year |
| `MiniMonth` | Sidebar navigation |
| `AgendaListView` | Virtualised grouped list |
| `OutlineView` | Virtualised foldable tree |
| `EntryChip`, `KeywordBadge`, `TagPill`, `PriorityMark` | Entry rendering |
| `DateTimePopover` | Timestamp editor |
| `InspectorPane` | Form over an entry |
| `OrgEditor` | Note editor (DEC-023) with Org highlighting, folding, link completion |
| `CommandPalette` | Actions, navigation, search |
| `DiffView` | Dry run, conflicts, backups |
| `Banner`, `Toast` | Read-only, lock file, refused write, undo |
| `DiagnosticsPanel` | List of findings with navigation |

Controls follow the JavaFX control and skin separation, are styled only through CSS, and are
testable without a workspace.

## 8. Note editor

- Edits the Org source of a section, a subtree or a whole file (F19).
- Highlighting for headlines, keywords, tags, timestamps, drawers, blocks, links, emphasis,
  lists and tables. Drawers fold by default. Source blocks are highlighted by language and
  never executed.
- **Lists and checkboxes**: Enter continues a list, Tab and Shift-Tab indent and outdent,
  ordered lists renumber, a click or a shortcut toggles a checkbox and updates parents and
  statistics cookies.
- **Tables**: Tab and Enter move between cells, columns align as you type, rows and columns
  can be inserted, deleted and moved. Formulas are shown and preserved, never evaluated.
- Link insertion with completion over headings and IDs; following a link navigates; a
  backlinks panel lists entries linking to the current one.
- Notes and daily notes live where the preferences say (`CONFIG.md` §10); creating a note
  uses the configured template (F21). In the day view, the day's note can be shown beside
  the agenda.
- Save is explicit and automatic on focus loss; conflict handling per `SAFETY.md` §7.
- As built (M8-T01), the control itself:
  - A new or pasted line break is `\r\n` only if every line break of the text is, `\n`
    otherwise (the rule of the operations, `FIDELITY.md`). `\r\n` is one line break; a lone
    `\r` is a visible sign in its line. The clipboard gets `\n`.
  - Undo: a run of typing is cut at the next word after 20 characters, a run of deletions
    at 1,000; Enter, paste and cut are steps of their own; undo restores the selection. The
    history keeps 16 million characters, and always the last step.
  - Backspace or Delete that would reach hidden lines only opens the fold; a selection
    across a fold deletes them. Enter inside a folded headline opens the fold. Undo does not
    close a fold again.
  - Left and Right follow the order of the text, in right-to-left text too. Home, End and
    the Page keys move the caret; Alt-Page only scrolls. Tab writes a tab until a later task
    binds it; Ctrl-Tab leaves the editor.
  - Composed text is shown after the selection, which is replaced on commit only.
  - To a screen reader, lines are the lines of the document, folded text included.
  - The caret blinks by a timer, and is steady under reduced motion.
- As built (M8-T02), Org in the control: drawers are folded on load, blocks are not. Tab on
  a headline goes through folded, children and subtree; on the first line of a drawer or
  block it opens and folds it; elsewhere it keeps its other meaning. A fold ends in "…",
  which opens it on a click and is a button to a screen reader. A fold whose element
  changes extent opens. Link targets stay visible, in a faint colour. Headlines are all of
  one size, so that tags stay aligned; open keywords share one colour, done ones another.

### Key maps (DEC-032)

Chosen in preferences; application shortcuts work in all three.

| Profile | Content |
|---|---|
| macOS (default) | Standard text-editing keys of the system |
| Emacs | Movement by character, word, line, paragraph and buffer; kill and yank with a kill ring; mark and region; transpose; incremental search; undo |
| Vim | Modal editing subset: normal, insert and visual (character and line) modes; counts; motions `h j k l w b e 0 ^ $ gg G { } f t`; operators `d c y` with motions and text objects `iw aw ip ap i" a"`; `x p P o O r J u Ctrl-R . / ? n N`; `:w` saves. Not included: registers, macros, ex commands beyond `:w`, split windows, plug-in behaviours |

A mode indicator shows the Vim mode. The limits of each profile are documented.

## 9. Theming

- CSS themes, light and dark, following the system appearance, with a manual override.
- A base theme library may be adopted (DEC-013, candidates in `DEPENDENCIES.md`); the
  application's own stylesheet defines spacing, typography and the calendar.
- System font by default; font scale and density in preferences.
- An optional user stylesheet is loaded after the theme; the style classes of entries,
  keywords, tags and calendar elements are documented and stable.
- Colours for keywords, tags and categories come from preferences, with accessible defaults.
- As built (M5-T01): the theme is orgami's own stylesheet over Modena (`theme/orgami.css`);
  no base library is in the build (DEP-006). Colours are `-og-*` tokens defined for both
  appearances at the top of the stylesheet; no colour is written elsewhere (tested).
- The calendar and the editor have stylesheets of their own (`theme/calendar.css`,
  `editor/editor.css`), which use the tokens only (tested). So have the months, the
  capture sheet and the clocks. The style classes of Org text are the constants of
  `OrgStyles` (`org-*`) and `code-keyword`, `code-string`, `code-comment`, `code-number`.
  `-og-block` is the translucent background of blocks.

## 10. States to design explicitly

Empty workspace (first launch: choose a directory, declare keywords); loading; file
read-only (reason); Emacs lock file present; write refused (reason, retry on fresh content);
conflict in the editor; external change reloaded; diagnostics present; Git operation
running or failed; no results.

## 11. Accessibility and localisation

- Full keyboard operation, visible focus, sufficient contrast in both themes, accessible
  names on custom controls, respect for reduced motion.
- All strings in resource bundles from the first UI task (DEC-021). Dates and numbers follow
  the interface locale; text written into files follows `[format]` settings only.

## 12. Shortcuts (defaults; every one can be reassigned in preferences)

| Shortcut | Action |
|---|---|
| `Cmd-N` | Quick capture |
| `Cmd-Shift-N` | New entry under the selection |
| `Cmd-K` | Command palette |
| `Cmd-F` | Search |
| `Cmd-Alt-F` | Save the search as a view |
| `Cmd-1` … `Cmd-5` | Day, week, month, year, list |
| `Cmd-T` | Go to today |
| `Cmd-Enter` | Mark done (first done state) |
| `Cmd-Shift-S`, `Cmd-Shift-D` | Schedule, deadline |
| `Cmd-Shift-T` | Tags |
| `Cmd-Z`, `Cmd-Shift-Z` | Undo, redo |
| `Cmd-E` | Open in editor |
| `Cmd-,` | Preferences |
| `Cmd-O` | Choose the folder |
| `Cmd-W`, `Cmd-Q`, `Cmd-M` | Close the window, quit, minimise |
| `Cmd-Alt-Left`, `Cmd-Alt-Right` | Back, forward |
| `Cmd-Alt-S`, `Cmd-Alt-I` | Show or hide the sidebar, the inspector |
| `Ctrl-Cmd-F` | Full screen |
| `Cmd-Alt-B` | Show or hide the text of entries (outline) |
| `Cmd-Alt-Up`, `Cmd-Alt-Down` | Fold all, unfold all (outline) |
| `Alt-Up`, `Alt-Down` | Move the entry by a step (time grid) |
| `Alt-Left`, `Alt-Right` | Move the entry by a day (time grid) |
| `Alt-Shift-Up`, `Alt-Shift-Down` | Move its end by a step (time grid) |

A move by keys in the time grid is written when Alt is released; Escape cancels it.

The name of a command in `[shortcuts]` is its identifier in kebab case (`mark-done`,
`show-week`). A shortcut needs a modifier unless it is a function key. `add-note`,
`mark-done-stop-repeating`, `clock-in`, `clock-out` and `clock-cancel` have no default
shortcut.

## 13. Presence while running (DEC-033)

Closing the main window quits orgami. While it runs:

- **Reminders**: rules in preferences (`CONFIG.md` §11) produce system notifications before
  matching entries; clicking one opens the entry. Reminders that fell due while orgami was
  closed are listed once at the next start, the latest first, seven days back at most; at
  the very first start there are none. A reminder is recognised after a change of the files
  by the entry (its `ID`, else its place and title), the date, the rule and the lead time:
  rescheduling moves it, editing the body does not. Due times are local; on a day of clock
  change, a time that does not exist is taken later and one that exists twice is taken the
  first time.
- **Menu-bar item**: today's agenda at a glance and an entry point to quick capture; an
  optional global shortcut opens quick capture from any application.

Both can be switched off. Their mechanism is settled by the spike M0-T12; if a capability
proves impossible from a JavaFX application, it is dropped with a DEC entry rather than
approximated.
