# UI — Interface

Decisions: DEC-011, DEC-044 and DEC-045 (spacious, single window, the journal layout by
default, the three panes and other layouts by choice, palettes), DEC-012 (in-house calendar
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
6. **Powerful functions, a sober interface** (the owner's rule, DEC-044). The interface is
   well built and well organised: it can be understood without help; each function is
   identified to the eye and keeps one place, one name and one look everywhere; the
   elements are consistent with one another (the same spacing, the same kinds of buttons,
   the same words for the same things); and it is beautiful by what it leaves out. A new
   function finds its place in what exists before it adds a control; what is rarely
   needed goes to a menu and to the palette, not to the window.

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
- The status bar shows the synchronisation while `git.enabled` is set: never run, running
  with its step, or the last result with its time or short reason. A click opens the log of
  the last runs. After an export of the calendar it shows the number of events and the
  file, or the reason of the failure (M7-T06, M7-T07).
- The header is a unified title bar when the pinned JavaFX provides it as a final API
  (DEC-025); otherwise a toolbar under the system title bar.
- The system menu bar is used on macOS, with the standard application, Edit, View and
  Window menus. With `ui.menu.in_window`, and always on Windows and Linux, the menus are in
  the window (OFF-03, DEC-051): a row in the style of the window (`ui.menu.form = "bar"`),
  or one button with three lines that opens all of them (`"button"`). The row is the title
  bar of an extended window, above the bar of the layout; in the strip of such a window it is under that bar.
  The button is the last of the bar in every layout, beside that of the panel at the right,
  and does not take the keyboard from what has it. F10 (Ctrl-F10 on macOS) goes to either.

As built (M8-T06, M8-T07): the sidebar has a group Notes after Files, by title; none without
a notes folder. The inspector lists what links to the entry, or to the file when no entry is
selected. The list of a day has the note of that day above it, unless `notes.daily.mode` is
`off`.

As built (M10-T06 to M10-T08): the groups of the sidebar and their order are
`ui.sidebar.groups`: Views, Pinned, Recent, Files, Notes, Categories, Tags. Notes are in
their folders unless `ui.sidebar.notes` is `"flat"`; a folder opens and closes with the
arrow keys and is remembered. The title of Notes and of Files has a menu for the order:
title, file name, last change, creation. Pin and Unpin are in the menu of a line and in the
palette, with Move Pinned Up and Move Pinned Down; Recent holds the ten last files opened.
The menu of a line opens with the pointer or with the key of the menu.

As built (M10-T10): lines of files, notes and folders are dragged onto a folder, rows
of entries onto a file or a note, pinned lines among themselves; a target is outlined,
a place between two pins is a bar, and a line that refuses shows the pointer of a
refusal and says why at release. Refile to File… is the command for the keyboard.

As built (M10-T23, M10-T24): Tags are a tree by their groups; the arrow opens a group,
the rest of the line chooses it. A click takes one tag alone, Cmd/Ctrl-click adds or
removes one, Alt-click leaves one out; the menu of a line, the View menu and the palette
have the same three. The title Tags chooses between all of the tags and any of them. The
filter is said in words above the list, with Take Off, and is kept in `state.toml`
(`sidebar.tags`, `sidebar.without_tags`, `sidebar.tags_match`).

### Layouts (DEC-044, M11)

`ui.layout` chooses how the window is arranged; the drawing above is `"panes"`, the
default until DEC-045 made it `"journal"` (below). A layout moves things and changes no behaviour: every command does the same in
each. The choice is in the Preferences window and in View > Layout, which writes the
preference.

```
Focus                          Planner                        Strip
+--------------------------+   +--------------------------+   +-----------+
| [=] < Today >  Title  + [i]| | [=] < Today > D W M  + [i]|  |[=]< T > +[i]|
+--------------------------+   +----------------+---------+   | Search    |
|       |          |       |   |                | To plan |   +-----------+
|       |  one     |       |   |  the day,      |  entry  |   | Today     |
|       |  column  |       |   |  hour by hour  |  entry  |   |  entry    |
|       |  of text |       |   |                |  entry  |   |  entry    |
|       |          |       |   |                |         |   |  entry    |
+--------------------------+   +----------------+---------+   +-----------+
| status                   |   | status                   |   | status    |
+--------------------------+   +--------------------------+   +-----------+
```

- **Drawers.** In these three layouts the sidebar and the inspector are not beside the
  content: their buttons and commands bring them over it from their edge, with a veil on
  what is behind. Escape, a click on the veil or the command again closes a drawer; one is
  open at a time; choosing a place in the sidebar closes it. The buttons look pressed
  while their drawer is open. As built (M11-T01): Escape goes first to what has the
  keyboard (an editor, a field), then closes the drawer; Tab and the arrows stay in the
  drawer; a field entered in a drawer has nothing selected; a drawer is as wide as its
  pane was, at most the window less 48 px, and is never remembered.
- **Focus**: one column. Pages of text are 760 px wide in the middle of the window;
  calendar grids take the whole width. The header has no choice of the view. As built:
  the measure follows `ui.font_scale`; the List of the calendar is a page of text; the
  bands at the top of a page in the column have the page's background, so that no box is
  drawn around it.
- **Planner**: the calendar of today by day, with the entries to plan always beside it;
  the header offers the periods on which an entry can be dropped (day, week, month). As
  built (M11-T02, M11-T04): the choice of the periods is in the header when the longest
  title of a day fits beside it; else the menu, the shortcuts and the palette have it. Show
  Entries Beside the Calendar is checked and refused there; the user's own switch is kept
  for the other layouts.
- In every layout (M11-T04): the header gives its room by what is left of it — the search
  field shortens first, then the choice of views goes, and the title is cut last. The
  list beside a day's note goes under it in a page narrower than 800 px × the text size.
  A list that has the keyboard without a current row shows the ring of the application.
- With any font (M11-T05): in the strip, Previous and Next, then Today, are left to the
  menu before a button is cut; the names of the menus come nearer, then go down to 10 px,
  the smallest text of the interface. No part makes the content wider than the window: a
  button name wider than its pane takes several lines, and the palette hides the keys of a
  command before it cuts its name.
- **Strip**: a narrow window (360 px, 300 to 520) against an edge of the screen, with its
  own remembered frame, above the other windows if `ui.strip.on_top` is set. The search
  field is a second row of the header. Lists, the day, its note, the outline, the search
  and the editor are shown; the wider calendars are refused with their reason. As built
  (M11-T03): the drawers take the whole width, and a page that opens behind the inspector
  closes it; Previous and Next give way when the buttons of the system leave no room; what
  is side by side elsewhere is one above the other; the status bar leaves out its counts
  first; every sheet fits at 300 px. Full screen and the entries beside the calendar are
  refused too. Leaving the strip gives back the wide frame, not the full screen.

### The journal layout (DEC-045, M12; the Journal as a daily journal: DEC-049, M14)

`ui.layout = "journal"`, the default. One window, no side pane: a top bar with three tabs,
the page of the tab, one line at the bottom. The sidebar and the inspector are drawers
(M11). The drawings are in words here; the owner's pictures are not in the repository.

```
+------------------------------------------------------------------------------+
| (mark) orgami           Journal   Agenda   Wiki          (search) | + Capture | (panel) |
+------------------------------------------------------------------------------+
|                         the page of the tab                                  |
+------------------------------------------------------------------------------+
| file of the page                                    ... status ...   ✓ Saved |
+------------------------------------------------------------------------------+
```

- **Top bar**: the mark and the name; Journal, Agenda, Wiki in the middle, the current one
  in the accent with a line under it; at the right the search (opens the search page),
  Capture (the capture sheet) and the button of the panel, which opens the sidebar as a
  drawer from the right (its icon is a window with a panel at that side; the three lines are
  for the menus only, OFF-03): views, pinned, recent, files, notes, categories, tags, as in the other layouts.
  Each is a command (Show Journal, Show Agenda, Show Wiki, in the View menu and the
  palette). A tab is current when its page is shown; a page that belongs to none (a view,
  the outline of a file, the notices) leaves none current. Agenda goes to the calendar
  shown last, the week the first time.
- **Bottom line**: the status bar of the window. At its left the name of the file of what
  the page shows, at its right the state of the text (Saved, Modified, Not saved with its
  reason); between them what the status bar has in every layout, the counts leaving first.
- **Type and look**: a serif face of the system for everything (the first that is
  installed of a short list, else the face of the system), larger titles, the palette
  garnet: a cream window, ink that is nearly black, one accent (garnet) for what is
  current, selected or to click; thin lines, no boxes. Dark appearance: the same accent
  made lighter on a warm near-black. The list of faces is Charter, Iowan Old Style, PT
  Serif, Georgia, Cambria, Noto Serif, DejaVu Serif, Liberation Serif; a face is measured
  before it is used, because JavaFX gives some faces a line that is not theirs, and the
  user's stylesheet keeps the last word.

**Journal** (the home page; the first drawing):

```
|  Mon 11    Tue 12   [Wed 13]   Thu 14    Fri 15    Sat 16    Sun 17         |  the week
+---------------------------------+--------------------------------------------+
|  13  Wednesday                  |  Journal / House on the river              |  where
|      January 2027               |  Visit of the site                    (pen)|  title
|  -----------------------------  |  v Observations                            |
|  09:00 (v) Review of the plans  |    The light comes through the glass roof… |
|  10:30 (o) Visit of the site    |    See also [[Plan of the room]]           |
|            House on the river   |  v To check                                |
|  -- 11:26 - - - - - - - - - - - |    [x] Access to the yard                  |
|  14:00 ( ) Call Léa             |    [ ] Height of the rails                 |
|  16:30 ( ) Light workshop       |  ------------------------------------------|
|  -----------------------------  |  Links to here                             |
|  To do                          |    (page) House on the river               |
|  [ ] Compare the quotes         |    (page) Journal of 12 January            |
|  [ ] Send the statement (flag) 15 Jan.                                       |
+---------------------------------+--------------------------------------------+
```

- The week: the seven days of the week of the day shown, in the order of
  `agenda.week_start`; the day shown is filled with the accent, today is marked; a click
  or Left and Right choose a day, Previous and Next go by a week, Go to Today comes back.
- Left column, about a third: the number of the day, large, with the weekday and the month
  and year; then the lines of that day in the agenda that have a time, in order: time, the
  mark of the state (done: checked and struck; open; an open task that is under way now
  has a ring with a dot, here and in the band of the month), title, and under it in italics the category or the heading above. On today a
  dashed line with the time stands between what is past and what is to come. Then **To
  do**: the other lines of the day in the agenda (no time, late, deadlines in their warning
  period), each with a box that marks it done and, for a deadline, a flag and its date.
  Events of the system calendar are shown as elsewhere and are not entries.
- A click or Up and Down select a line; the right pane then shows it. With no line
  selected the right pane shows the note of the day (M10-T01), or the offer to create it.
- Right pane, the **page** of the selected entry (or of the day's note): where it is (the
  tab, then the file or the heading above; a click goes there), its title, a pencil; then
  the text as a page: each heading below is a section that folds, paragraphs, lists, boxes
  that can be checked, links that can be followed, tables and blocks in a fixed-width face;
  drawers are not shown, the planning line is said in words under the title. Under a line:
  **Links to here**, the entries and files that link to it (M8-T07). The page is written
  where it is read (DEC-048, M12-T12): a click in the text puts the caret there; Enter
  puts it at the start of the row that has the keyboard; the pencil and `Cmd-E` put it at
  the end; Escape or the pencil again leaves (with the keys of Vim, where Escape belongs
  to the text, the pencil). What is
  written is the Org text of the entry with its children, by the note editor in its page
  face: the same document, commands and way through the gate, drawn as the page (`UI.md`
  §8). The marks of Org are shown, dimmed, only in the paragraphs, or the other lines, that the caret
  or the selection touches; the box of an item is always the drawn one, and its characters show
  only when the caret is moved into them; blank lines, `#+` lines, comments, clocks and
  folded drawers take no room until the caret is on them. Nothing is out of reach of the
  arrow keys, and copy gives the Org text. Keyword, priority and tags of the headings
  below show in their line while written, and their planning line small under it. There
  is no row with Save and Close: the page saves by itself (§8), and the bottom line says
  Saved, or what is not saved and why. A notice of conflict or refusal stands above the
  text. The lines of a paragraph, or of the text of an item, that is cut by hand in the file
  are written as one text that flows, with the breaks of the read page (M12-T15); the
  file keeps its lines, and none is filled again. Up, Down, Home and End go by the lines
  drawn, Ctrl-A, Ctrl-E and the motions of Vim by those of the file; a triple click takes
  the paragraph. The images that its lines link to are below it.
- As built (M12-T05): Today is at the right of the week. A task without an end counts as
  under way for 30 minutes. An entry without a state has a dot and no box. A link of the
  page, or a row of Links to here, goes to the entry in its outline, to be read. In a file
  that cannot be written the boxes are disabled and the pencil is not offered. When the
  window is narrower than 40 times the size of the text, the page goes under the lines.
  With tabs, the list of a day and the note of a day are this one page. Where the week
  has no room, Today is shortened, then the seven days together: name and number, initial
  and number, number; the head of the day shortens the weekday and the month the same way.

**Journal, as the journal of a day** (DEC-049, M14). The page above is kept and turned
round: the note of the day is the heart of the page and stays in sight; the lines of the
day are a column that says, in parts, everything that concerns the day. Where this text
and the one above disagree, this one holds.

```
| Day Week Month Year All | <  Mon 1  Tue 2  [Wed 3]  Thu 4  Fri 5  Sat 6  Sun 7  > (month) Today |
+----------------------------+-------------------------------------------------------+
|  3  Wednesday              |  Week 5 · February · 2027            (bar) (pen) (…)  |  the head
|     February 2027          |  Candlemas · Birthday of Léa (34)                     |  the dates
|  3 of 7 done · 2 h 40      |  Mood good · Sleep 7 h                                |  properties
|  SCHEDULE          (hours) |  -----------------------------------------------      |
|  09:00 (v) Review of plans |  Frost on the panes this morning. See                 |
|  10:30 (o) Visit of site   |  [[Plan of the room]].                                |  the note,
|  -- 11:26 - - - - - - - -  |  10:45  Call from Léa: she confirms…                  |  written
|  14:00 ( ) Call Léa        |  [ ] Ask who lends a small digger                     |  in place
|  TO DO                     |  ( ) TODO Compare the quotes                          |
|  [ ] Send the statement    |  + Add an entry…                                      |
|  [ ] Quote, painter (flag) |  -----------------------------------------------      |
|  LATE (2)      To today    |  LINKED TO THIS DAY                                   |
|  [ ] Remind the notary 3 d.|   (page) House by the lake > Visit                    |
|  DEADLINES AHEAD           |   (date) Tools: "… ordered on 3 February"             |
|  [ ] Statement  (flag) 2 d.|  ON THIS DAY                                          |
|  UNDER WAY                 |   2026  "First snow on the yard…"                     |
|  (o) Write the report      |                                                       |
|  EARLIER NOTES (1)  Carry  |                                                       |
|  DONE                      |                                                       |
|  (v) 09:40 Review of plans |                                                       |
+----------------------------+-------------------------------------------------------+
```

- **The row under the top bar.** At its left the level: Day, Week, Month, Year, All (the
  current one in the accent, as the choice of the Agenda). Then Previous, the cells of the
  level, Next, the small month and Today. For Day the cells are the seven days of the
  week; a day that has a note has the turned corner of the small month, a day that has
  entries its dot, today its mark. The button of the small month opens the month in a
  popover, with the same marks, to go to any day; Go to Date… asks for a day in words or
  figures. A line of the column dragged onto a cell is given that day (the write of
  Schedule). Previous and Next (`go-back`, `go-forward`) are the period before and after,
  a week for the days, as since M12; Back and Forward (`place-back`, `place-forward`, in
  the View menu, M14-T12) walk the places that were shown in the Journal, however one
  came to them: at most 200, for the window, not saved; a place gone to after Back drops
  those ahead. In the Wiki they do what Previous and Next do there; elsewhere they are
  disabled. They have no default shortcut: Cmd-[ is Control-[ on Windows and Linux,
  which is Escape in the keys of Vim.
  As built (M14-T13): the marks of the row and of the popover follow the filter and the
  choice of counting closed entries, as those of the sidebar do; `ui.sidebar.month_marks`
  governs the month of the sidebar only. There is no mark of a note when daily notes are
  off. A day chosen in the popover closes it and is shown; Escape gives the keyboard back
  to the button. Go to Date… (`go-to-date`, on every page once a folder is open) says in
  words the day that it understood before Enter, and refuses in place what it cannot read
  or a date with a time; Show the Small Month (`show-small-month`) is of the Journal.
  Neither has a shortcut. The choice of level takes no room while there is one level.
- **The column of the day**, at the left, a third. The number of the day, the weekday,
  the month and year; under them the count of the tasks of the day that are done and in
  all, and the time clocked that day. Then the **parts**, in the order of
  `ui.journal.parts`; a part with nothing is not shown; a part has its name, its count
  when folded, a triangle that folds it (kept for the window), and at most one action.
  - **Schedule**: what has a time, and the events, with the line of now on today. Its
    action shows it as **hours**: the time grid of one day (M6), where a line of the other
    parts is dropped to get a time and stretched to get a length (the writes of M10-T04).
    As built (M14-T14): a toggle with a clock at the head of the part, and the command
    `toggle-journal-hours` (View), show it as the time grid of the calendar for the day
    shown (`journal.DayHours`, one `TimeGridView` with `amongLines`), limited to the
    entries of the part; at the level Day only, while the band and the panel of the
    Agenda always list. What the grid does not draw (the state changes and the clocks
    of `agenda.log_mode`) stays as lines under it, in their order, and the count in the
    head is that of the list. The grid takes 62 % of the height of the lines, from 10
    to 44 em; it opens with now in sight, or at the first entry on another day. A line
    of another part dropped on it gets that time (the bytes of the same drop on the
    calendar of a day); bars move and stretch as on the calendar. A click selects, a
    double click or Enter opens the page. An empty day has its hours too. By the
    keyboard a task gets a time with Schedule… and a date with a time. The choice is
    kept in `state.toml`, `[journal] hours`.
  - **To do**: what has its date on this day and no time: scheduled, due, a plain date,
    and, with `notes.daily.tasks = "show"`, the open tasks of the note of this day.
  - **Late** (today only): what was scheduled before today and is still open, with the
    number of days, and what is past its deadline. Its action, To Today, schedules its
    scheduled entries for today in one step.
  - **Deadlines ahead** (today only): deadlines in their warning period, with the days
    left.
  - **Under way** (today only): entries whose range of days holds today, with their part
    (2/5); the entry whose clock runs, with its time; open entries scheduled in the past
    whose deadline is still to come (`ui.journal.scheduled_before_deadline`); and the
    entries that the query `ui.journal.under_way` finds (none by default: a user whose
    keywords have a state for work in progress names it there).
  - **Earlier notes** (today only): the open tasks without a date left in the notes of
    earlier days. Its action, Carry Over, moves them to the note of today (a refile; one
    step for Undo); a line has the same action for itself.
    As built (M14-T15): each line has the day of its note; it is a line like any other
    (a box marks it done in its own note; scheduled, it leaves the part). Carry Over at
    the head moves the tasks listed, after a sheet that names them and says from how
    many days they come; To the Note of Today on the open line moves one, with what it
    contains, at once. The command Carry Over Open Tasks… (`carry-over-open-tasks`,
    menu Entry, and the menu of the note on today) takes every task of the earlier
    notes; disabled, it says why. Tasks in files that cannot be written stay, and the
    sheet names those files. A folder of the note that is missing under a root that
    exists (a new month) is created first, as for a new note, and stays; a missing root
    hides the part. The band and the panel of the Agenda list the part too. The action
    of a part goes under its name when both do not fit on one line.
  - **Habits**: the habits of the day with their graph (M10-T17).
  - **Done**: what was closed that day, what was clocked that day with its length, the
    changes of state and the notes taken that day (`ui.journal.done`). On a past day it
    is open; on today it is folded until something is in it.
  - A user's own parts: `[[ui.journal.section]]` gives a name and a query; it is listed
    on today, or on every day if it says so.
  As built (M14-T08): the column is at least 18 times the size of the text wide. Folds
  are kept by part (`[journal] parts` of `state.toml`); Done is folded at first, except
  on a past day, which is remembered apart. Up and Down walk the lines across the open
  parts; Left goes to the head of the part, where Left and Right fold and unfold and Up
  and Down go to the other heads. The note of the day stays while lines are selected;
  Enter or a double click opens the page of a line in its place, and "Note of the day"
  above it, or Escape, comes back. The changes of state and the words of a note stand
  under the title of their line, not at its right. A query that cannot be evaluated is
  said under the count.
- **A line** has its mark (the box or the ring of the page), its title, under it in
  italics its place (`ui.journal.line_detail`), and at its right the sign of why it is
  there: a flag and the days for a deadline, the days for what is late, the part of a
  range, a clock that runs. Space or a click on the mark marks it done. A click on the
  title, or Right, **opens it in its place**: the first lines of its text, its boxes to
  check, its dates in words, and one row of actions (State, Schedule with Today, Tomorrow,
  Next Week, a date and No Date, Clock In or Out, Add a Link to the Note, Open, and the
  menu of an entry). Left closes it; one line is open at most. Enter, a double click or
  Open show its whole page in the place of the note, written where it is read as before;
  a line "Note of the day" above it, or Escape, comes back to the note.
  As built (M14-T09): one line is open at most; a second click, Left or Escape closes it.
  It survives a refresh and closes when its entry leaves the day. Its actions: State,
  Schedule (Today, Tomorrow, Next Week, a date, No Date; the three first behave as a
  drop: times and repetition stay), Clock In or Out, Open, Add a Link to the Note
  (`link-to-day-note`, which creates the note if the day has none), and the menu of the
  entry. Tab walks its boxes and actions, then goes to the next line. A file that cannot
  be written, or a dry run, disables what writes. To Today (in French Replanifier) moves
  the scheduled lines of Late only, after the sheet of Move Late Tasks to Today, which
  says their number; deadlines are left alone. A line dragged onto a day of the row is
  scheduled on that day. The head of the column says "3 tasks" until one is done.
  The first four lines of the text are shown with the ends of lines of the page: the
  lines of a paragraph are joined, unless the preferences keep them (M14-T20).
- **The head of the note**, at the right. First line: the week, the month and the year
  of the day, each a link to its page in the Journal; at the right the writing bar, the
  pencil and the menu of the note (Open in the Wiki, Show the Org Text, Carry Over, Show
  in the Folder). Second line, the **dates of the day**, shown only when there are some:
  the holidays of `[[agenda.holiday]]` and the diary lines of the day that have no time
  (an anniversary with its years); a diary line with a time is a line of Schedule. Third
  line, the **properties of the day**: each name of
  `notes.daily.properties` with its value, or a dash; a click opens the editor of its type
  (§6 of `CONFIG.md`), and the value is written as a property of the note.
  As built (M14-T16): the line is `journal.NoteProperties`; each value is one Tab stop,
  after the links and the menu of the head and before the text; a click, Enter or Space
  opens the editor of the inspector (`controls.PropertyEditor`) in its place. Enter or
  leaving the field writes, Escape gives up, an empty field or None in a list removes
  the property. A `read_only` property and a uuid are text only; a dry run or a file
  that cannot be written disables the values with the reason. The text being written is
  saved and left first. The line wraps, is absent when the list is empty or the daily
  notes are off, and is on the level Day only: neither All nor the Agenda has it. Edit
  the Properties of the Day (`edit-day-properties`, menu Entry) puts the keyboard on
  the first value that can be changed.
- **The note**, written where it is read (DEC-048). A day without a note shows its
  template, pale, and the caret: looking creates nothing; the first character typed, a
  first entry added or a first property set creates the file from the template, as the day
  page of the other layouts does. A heading of the note that has a state has the mark of
  a line of the column, to mark it done. Typing `[[` offers the notes, the headings and
  the days (today, tomorrow, a weekday, a date); what is chosen is written as a link.
  While the caret is in the text, the **writing bar** is at the right of the head: Task,
  Box, Heading, List, Link, Date, Time; each is a command of the editor. The last row of
  the note is **Add an entry…**: a field whose text is added to the note of the day shown
  by the pattern `notes.daily.entry` (the command Add to the Note of the Day…); a keyword
  typed first makes it a task.
  As built (M14-T10): the head is `journal.NoteHead`, held by `journal.JournalNote`; a
  link of a period leads to its level in the Journal, whatever the mode of its note
  (M14-T18). On a
  day without a note a click, or a space alone, opens the text and creates nothing; the
  first character creates the note; a pale page that has the keyboard has the focus
  ring around the line of its caret (with the keys of Vim the first key is a key of the
  normal mode, as on the day page of the other layouts). A heading with a state has a
  ring if its SCHEDULED date has a time, else a box (`controls.TaskMark`, which draws
  the mark of the column too), in the page that is read and in the one that is written
  (saved first); in the Agenda the note of the day in the panel has them too. Add an
  entry… adds to the day shown and keeps the keyboard; Escape goes back to the note; an
  entry that cannot be added comes back into the field. The command keeps its id,
  `add-to-daily-note`: in the Journal it puts the keyboard in the field for the day
  shown, elsewhere it opens the sheet for today. Under the field come the lists of
  M14-T12, on a day without a note too.
  As built (M14-T20, the finishing touches): the note keeps its title and eight lines,
  or all of it, before the lists under it; these yield down to their head and first
  row, and take at most 34 %. A hairline above the field says that text is hidden. The
  hours open at the whole hour before the first entry, or before now if that is earlier
  today; when they come, the head of Schedule is in sight; the wheel scrolls them, then
  the column. In All, a month of another year than the month in sight says its year.
  Under the search kind Journal the days are in `ui.journal.stream_order`, then the
  weeks, months and years. In the Journal layout the period links of the calendar are
  named for where they lead.
  As built (M14-T12, after the images at 1000×700): the heads of the two lists fold
  them, with a click or the keys of a part (Enter, Space, Left, Right); a folded list is
  its head with its count, and lists that are all folded take only their heads, so that
  the note has the room. It is kept for the window (`state.toml`, `[journal] under`). A
  hairline is at the top of the text when some of it is scrolled up under the head, and
  at its end when some is hidden there.
  As built (M14-T11): the list is under the caret and the text keeps the keyboard; Up,
  Down, Enter, Tab and Escape are the list's while it is open; there is none in a block,
  in code, in a comment, in a property drawer or in a link that is complete. A day in
  whole words or in figures comes before the notes; a word only begun gives two days at
  most, after them. A link that needs an identifier in the file being written saves the
  text first, as Insert Link and Link to Note now do. The bar stands in the margin above
  the page and moves nothing; a click leaves the caret in the text and `Ctrl-Tab` reaches
  it. Its commands: Make a Task (`make-task`), Make a Box (`make-checkbox`: an item with
  an empty box of a plain line, the box of an item that has none, the check of one that
  has), Heading, List (`toggle-item`, the bytes of `org-toggle-item`; on a blank line it
  starts an item, where Emacs does nothing), Insert Link, Insert Date, Insert Time
  (`insert-time`). None has a shortcut.
- **Under the note**: **Linked to this day** lists the entries and files that link to the
  note of the day, the entries elsewhere whose text names the day by an inactive date
  (`[2027-02-03 Wed]`), and what mentions the note by its name (`ui.journal.linked`);
  each row says its page and the line that names the day, and goes there. **On this day**
  lists the notes of the same day of earlier years, with their year and their first
  words (`ui.journal.on_this_day`). Both are left out when empty.
  As built in the engine (M14-T03): an entry is listed once under the links and once
  under the dates, at the first place. Dates that Org wrote to record what was done are
  left out, since Done lists them: `CLOSED`, clock lines, the first line of a logbook
  record, `LAST_REPEAT`. The text of a note in a logbook counts, and so does `CREATED`.
  What the note of the day holds itself is never listed. On this day has the notes of
  leap years only on 29 February.
  As built (M14-T12): the two lists replace Links to here for the note of the day, and
  are there for a day without a note too, which has links and dates but no mentions. The
  kinds have a small head when more than one has rows; ten rows of each, then Show all
  (N), and `links.shown` at most. The date or the link stays whole in a line that is
  shortened around it. An entry with a date opens on its day, one without in its file,
  what is in the note of a day on that day, a note in the Wiki. The years are counted
  from today. The page of an entry keeps Links to here.
- **A link to a day.** A link by name whose name is a date, or the name that the file of
  a day has, leads to the Journal on that day, in both modes of the daily notes, whether
  the note exists or not; it never offers to create a note of the Wiki. A click on a date
  of a page (active or inactive) goes to the Journal on that day.
  As built (M14-T04): in the layouts without tabs both go to the page of the day. A date
  is underlined in the secondary colour of the text, is a stop of the keyboard, and is
  said with the day it goes to. In the text that is written, Open Link and a click with
  the command key work on a date; a plain click and Return do nothing new there. A name
  that is also the title of a note that is no daily note leads to that note.
- **Week, Month, Year.** The same page for a period: the cells of the row are the weeks
  of the month, the months of the year, the years; the column lists the days of the week
  (or the weeks, or the months) with, for each, the mark of a note, the tasks done and the
  time clocked, then the totals of the period and a table of the properties of its days
  with the sum or the mean of the numbers; at the right the note of the period, written
  in place (with `mode = "off"` for that period, a line says so and leads to its setting),
  and under it its days in a row.
  As built in the engine (M14-T07): a week runs from `agenda.week_start`; its note is that
  of the ISO week that has most of its days, and when both differ the page says which. In
  a month, a week at its edge counts only the days of the month, so that the rows add up
  to the total; the page of that week counts its seven days. A task listed on several
  days counts on each. The mean of a property is over the days that have a value, also
  for a year. The dots and the corners of a year are those of the small month
  (`DayMarker`).
  As built (M14-T18): the levels are `JournalLevel` `WEEK`, `MONTH`, `YEAR`, between
  Day and All, each a command (`show-journal-week`, `-month`, `-year`) and kept in
  `state.toml`. The row has seven cells centred on the period shown (`PeriodCells`); the
  dates of a week are in its tooltip and said. The column (`PeriodColumn`) has the
  head, the totals, a row for each day, week or month, and the table of the properties
  (total and mean; a property that cannot be summed says on how many days it has a
  value); the rows are one Tab stop, and Enter, Space or a click goes one level down, a
  step of the history. At the right the note of the period: without a file the page is
  pale and typing creates it, by the creation of M12; with its mode off the page keeps
  its figures and says where to turn the note on. Under the note stand the days of the
  period that have a note, and today (`DayStream`, bounded); the note takes at most
  55 % of the height. Where the row has no room for the five levels they are one menu.
  The links above the note of a day always lead to the level, whatever the mode of the
  note. A year with 365 notes is shown in 15 to 65 ms.
- **All**: the days in a row. Every day that has a note, one under another, the newest
  first (`ui.journal.stream_order`), each with its date in words, its count and the note
  as a page to read: boxes are checked and links followed there; a click in a text, Enter
  or the pencil goes to that day with the caret at that place. Days are read from the
  files as they come in sight. The search page has one more kind, Journal: the notes of
  days and periods only.
  As built (M14-T17): All (`journal.DayStream`) has every day with a note, and today
  without one, strictly in the order of the dates, newest or oldest first
  (`ui.journal.stream_order`); each has its date, its count (`DaySummary`) and its note
  to be read. Boxes and links work in place; a text is written on the page of its day (a
  click on a date goes to the day; Enter on a date, and the pencil, write at the end of
  the note). One flat virtual list of lines: with 2,000 notes 98 nodes are alive at
  most, and a frame of scrolling takes under 2 ms at p95. The row has the months with
  notes (`journal.MonthCells`), Previous and Next go by such a month, Today scrolls to
  today. Tab walks what is in sight, then leaves; Control-Tab leaves at once. The level
  is kept for the window (`[journal] level` in `state.toml`, written once chosen). Back
  and Forward keep the level with the date: in All, scrolling moves the current place,
  and going to a day is a step. The search kind Journal (`SearchKind.JOURNAL`, the
  command Search the Journal, `search-journal`) covers the notes of days and periods
  wherever they are, date trees and areas out of the agenda included; a result of a day
  opens the level Day on it, one of a period the level of the period, with its note. The commands of the notes of
  this week, month and year and the period links of the calendar go there too; the
  other layouts open the note by itself. The heads of days one under another are
  shortened by one rule (`DateWords.headings`): the year if it is known without it, the
  name of the day, the month, then the day of the week; Today, Yesterday and Tomorrow
  are never dropped. Images in the
  text are not drawn in the days, as in no page that is read.
- **Narrow window**: under 40 times the size of the text the column goes above the note,
  its parts folded but Schedule and To do.
- The other layouts keep their day page as it is. The band of the month and the panel of
  the Agenda list a day by the same parts, in their own size.
  As built (M14-T19): one list, `journal.DayGlance`, for the band of a day of the month
  and for the panel of the Agenda with nothing selected (This Day; with an entry selected
  the middle part is its Tasks, as before): the parts of `ui.journal.parts`, the marks
  and the signs of the column, the count over them, the names of the day under the
  title; no action of a part, no line opened in its place, no line of now. A box does
  what it does in the Journal; a line, or Enter, goes to the Journal on that day. The
  parts fold in the panel, with the folds of the Journal (`journal.PartFolds`); they do
  not fold in the band, where Done is open. The words of the count are
  `journal.DaySummary`, for the column, the band and the panel.

**Agenda** (the second and third drawings): a row under the top bar has Previous, Next,
the title of the period, and the choice Day, Week, Month. The year, the three days and the
continuous list stay in the menu and the palette and are shown as in the other layouts.

```
Week                                               Month
| <  >  11–17 January 2027      Day [Week] Month |  | <  January 2027  >      Today  Month v |
|        08   09   10 |11   12   13   14  …  18  |  | MON  TUE  WED  THU  FRI  SAT  SUN     |
| Mon 11      [Sketches   ]       [Budget]       |  |  4    5    6    7    8    9   10      |
| Tue 12      [Scouting      ]                   |  | 11   12  [13]  14   15   16   17      |
| Wed 13      [Plans][10:30 Visit ]  [Call] [Wk] |  +----------^---------------------------+|
| Thu 14           [Model           ]            |  | Wednesday 13 | Note of the day (pen) | Linked pages (x)|
| Fri 15                              <> Quote   |  | 09:00 Review | Keep the north wall…  |  (page) House…  |
| Sat 16                                         |  | 10:30 Visit  | [ ] Check the access  |  (page) Plan…   |
| Sun 17                                         |  +--------------------------------------+|
+================================================+  | 18   19   20   21   22   23   24      |
| LINKED NOTE        | TASKS          | WIKI     |
| Visit of the site  | [ ] Check the… | (page) … |
| 10:30 – 12:00      | [ ] Send the … | (page) … |
| Keep the north…    |                |          |
```

- **Week, by lines**: a line for each day and a column for each hour, from
  `agenda.day_start_hour`, the other hours reached by scrolling; an entry is a bar from
  its start to its end with its title (and its start before it, where there is room for
  the time and the first word: M12-T14), an entry without a
  time is a small bar at the start of its line, a deadline has the sign of a deadline.
  Today's line is tinted; the line of now crosses all the lines with its time above. A bar
  is selected by a click or the arrows, moved and resized by the pointer and by the keys
  of the time grid, with the same steps, the same writes and the same refusals (M6); the
  keys are turned as the drawing is: Left and Right walk the bars of a day, Up and Down
  change the day, Alt with Left and Right moves in time, Alt with Up and Down by a day. Zoom
  of the hours with `+`, `-`, `0` and with the buttons at the right of the bottom line.
- **The panel under the week** (its height is the user's): for the selected entry, its
  title, its time, and its text as a page with the pencil; the boxes and child tasks of
  the entry, to check; the pages it links to and that link to it. With nothing selected:
  the note of the day of the cursor. The heading of the pages has a button that opens the
  Wiki on the first note among them, else on the note that the panel shows, else on its
  list (M12-T14); it is not there without pages.
- **Day**: the time grid of one day (M6), with the same panel.
- **Month**: the grid of the month (M6). Choosing a day opens it in place, in a band
  under its week, with a mark that points to the day: the lines of the day with their
  time, the note of the day with its pencil and its boxes, the pages linked from the day's
  entries and note; a cross, Escape or the day again closes it. One day is open at most.
  The band takes 45 % of the height of the weeks at most and scrolls; Enter opens the day
  of the cursor, Enter again goes to its entries, Tab goes into the band, Escape comes
  back, then closes.
- As built (M12-T08): the calendar is the same one in every layout, shown this way in a
  window with tabs. The panel is about 30 % of the height at first (35 % since the polish, and at least 12 em, so that the start of the text is in sight with larger letters); while its text is
  edited, the editor has the whole panel, and Tasks and Pages come back afterwards. The
  band has three parts: the lines of the day (one goes to the Journal on that day), the
  note of the day (its boxes are checked in place; its pencil goes to the Journal with the
  note in the editor) and the linked pages. A double click in the month still asks for a
  new entry. Zoom In, Zoom Out and Reset Zoom are commands of every layout; both zooms and
  the height of the panel are kept in `state.toml`. After the lead's reading of the
  images: no strip of the day's note above the month; the band is as high as its content,
  up to its limit; the left part of the panel has the where line, a smaller title, one
  line for the time and the text; a title of the row is never cut (the longest form of
  the date that has room is chosen by measuring, and the day is named once); the line of
  now has the accent and hides only the names of hours that it covers; the tasks have the
  boxes of a page and the lines of the band the marks of the Journal; the bottom line
  names the note of the open day.
- As built (M12-T14), in the journal layout only (`daysJoined` of the month view): an
  entry of several days is one bar in each week, above the entries of one day, with its
  title again in each week; a click selects it and opens the day under the pointer, and
  each day keeps its own place for the keyboard and for a screen reader. If one of its
  days has no room for it, it is behind "+N" on all its days of that week. A day with
  room for one line shows its first entry with "+N" beside it. Every week keeps room for
  one line, so a low window scrolls the month. The other layouts keep a chip for each
  day. While the text of the panel is written, the page that is written has the whole
  panel.

**Wiki**: the notes as pages. Left column: a field that filters by name, then Pinned,
Recent and the notes in their folders (the model of the sidebar). Right: the page of the
file, as the right pane of the Journal, with Links to here and what mentions it; a link
followed stays in the Wiki, and Back and Forward walk the pages. New Note and the Map of
the Links are at the top of the column.

- As built (M12-T09): a row above the page has New Note and Map of the Links at the left,
  Back and Forward at the right. With tabs a note opens here from a link of any page or
  of the editor, the map, the search, the palette and the sidebar's Notes, Pinned and
  Recent; its outline stays in the group Files of the sidebar. The tab opens on the page
  read last, else on the most recent note, else on the offer to choose one. The map takes
  the whole width and is no step of Back. While the field filters, only Notes is shown.
  In a narrow window the page goes under the column.

**Search** (the fourth drawing): a page, opened by Search and by typing in it.

```
| >  [House on the river] [:expo:] [this week] |                                |
| All   Agenda   Tasks   Notes   Links                         (mark) Save the view |
| WED 13   [v] 09:00  Review of the plans              project-house.org        |
|          (c) 10:30  Visit of the site                project-house.org     -> |
| FRI 15   (f)  —     Send the quote                   project-house.org        |
| WIKI     (p)        Plan of the room                 wiki/expo.org            |
+------------------------------------------------------------------------------+
| journal.org / Visit of the site (pen)                 | 2 links to here       |
| Keep the north wall free for the prints.              |  Plan of the room     |
| [ ] Review the access [[Plan of the room]]            |  Hanging guide        |
+------------------------------------------------------------------------------+
| (Up)(Down) Browse    (Enter) Open    (Tab) Preview    (Esc) Clear             |
```

- The field holds the query of §4. Each condition is drawn as a token once it is typed.
  Two ways to write are added: `:tag:` for `tag:tag`, and the words of the interface for a
  period (today, this week, next week, this month…) for `date:`. The error of a query is
  told as in §4.
- All, Agenda (entries with a date), Tasks (entries with a state), Notes (files and their
  headings in the notes folder), Links (entries and
  files that have a link whose target or words match). Save the View is Save the Search as a View (§4).
- Results: entries with a date under their day, in order; then those without; then the
  notes. A line has the sign of its kind, the time, the title, and its file at the right.
  The selected line ends with an arrow, the sign of what Enter does; an entry of a day
  without a time has a dash (M12-T14).
- The preview under the results shows the selected result as a page, with its links to
  here; Tab goes into it, Enter opens the result where it lives (an entry in the Journal
  on its day, or in the outline of its file when it has no date; a note in the Wiki),
  Escape empties the field, then leaves the page. The last line names these keys.
- As built (M12-T06): the field stays text; a condition is drawn as a token once the
  caret is past it, and is text again when the caret comes back into it. The words of a
  period are those of the language of the interface and always the English ones (today,
  tomorrow, yesterday, this, next and last week, month and year), whatever their case and
  accents; they and `:tag:` are read on this page only. An entry with only a CLOSED date
  is under No date. The kinds are commands (Search All, Agenda, Tasks, Notes, Links). An
  error leaves the last results, faded. Links cannot be written as a query: a view saved
  from it holds what was found, and its row says so. The notes (the files of the folders
  of `notes.roots`, their headings and their links) are always searched, also when their
  area has `agenda = false`: the headings of such an area are listed under Notes only,
  never by day nor under Agenda or Tasks, as in the search of the other layouts.

As in every layout, every text is in English and in French, every action is a command,
and the accessibility audit passes (§11).

### Palettes (DEC-045, M12)

A palette gives each colour token of §9 a value for the light and for the dark
appearance, and nothing else. `ui.palette` names it: `"garnet"`, `"slate"`, the others
that are built in, or the name of a file `themes/<name>.css` beside `preferences.toml`.
Absent, it is garnet in the journal layout and slate in the others. A name that is not
found, or a file that leaves a token out, is a notice, and the palette of the layout is
used. The choice is in the Preferences window, under the theme.

As built (M12-T07): the palettes built in are `garnet`, `slate`, `azure` (a blue on
white), `lime` (a lime on deep blue) and `violet` (a violet on deep blue), each for both
appearances; a name built in wins over a file of the same name. Of a user's file only the
tokens are read (a value is a colour or another token), and the sheet that is applied is
written again from them; a file that cannot be read is a notice too, which names the first
token that is missing and its appearance. The file is followed: a change shows at once,
and while `preferences.toml` has errors the last palette stays. The contrast of a user's
palette is not checked. The field is Colours, under Appearance: Of the layout, the five,
then those of the folder.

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
  (any active timestamp), `inactive:` (any inactive timestamp of the title, the properties
  or the body, logbooks included, clock lines and `CLOSED` not; M14-T03), `file:`. Dates: a day, month or year, `today`, `+7d`, `this-week`,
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
  actions only; since W2 it also lists, after the actions and in this order, the views with
  their key, the files by name and `#+title:`, and the entries by title from two letters on:
  at most 20 files and 20 entries, with the number of the others, looked for in the index in
  the background. Entries are left out by the rule of the search; archive files are too.
  Enter takes the first line that matches by more than letters in order, whatever its kind
  (provisional, lead); a file opens its outline, an entry is selected in it where it now is,
  or the window says that it is gone.
- As built (M7-T01), a property column shows its value by type: a web address without its
  scheme, numbers aligned. Its width follows its content, from 3 to 14 em; the tooltip and
  the accessible text have the full value. A value that does not match its type is shown
  as text with a notice. The total of a property that is shown as a column stands under
  that column, written as its values are.
- As built (M7-T10): after a command on several entries the same entries stay selected;
  those that left the view are no longer selected. The menu of a selected row acts on the
  whole selection. In a calendar the menu is for the one selected entry.

- As built (DEC-040): "Move Overdue to Today…" (Entry menu, palette, no shortcut) sets to
  today the scheduled date of every open entry whose scheduled date is over, in the files
  that lists show. A sheet first says how many entries in how many files, how many repeat,
  and how many stay in archives or files that cannot be written. Time and cookies are kept,
  deadlines are not touched, and a date over several days is left out and told. It is one
  step for Undo. It is not available while the note editor is open.
- As built (W2): Alt with the menu key or Shift-F10 opens the menu of the list itself while
  an entry is selected. View > Go to View… (`Cmd-Shift-G`) opens the palette on the views
  only and waits for a key; a complete key opens its view without Enter, and in the palette
  a key typed alone selects its view. The key of a view is in its tooltip and accessible
  text in the sidebar. In the lists of tags (inspector, several entries, row menu > Tags)
  the letter of `tags.key` is shown beside the tag; typing it adds or removes the tag and
  closes the list.
- As built (W2), notes: View has Open Today's Note, Add to Today's Note…, Open This Week's /
  Month's / Year's Note, none with a shortcut; the last three are disabled with a reason
  while their mode is off. Above the list of a day: the note of the day with "Add…" and
  "Open" or "Create", then links to the notes of its week, month and year. Adding asks for
  one line; a refusal brings the sheet back with its text.

- As built (M10-T03, M10-T05): with `notes.daily.tasks = "show"`, a task written in the
  note of a day is on that day in the lists and the calendars with the sign of a page,
  and a screen reader hears that it comes from the note; it cannot be moved. New Note…
  and Link to a Note… have a choice of the kind when `[[notes.kind]]` declares one.
- As built (M10-T09): View > Go to… (`Cmd-P`) is the palette on the files, the notes
  and the entries alone; before a letter is typed it lists the places opened last.
  The year view counts the holidays of the preferences and names them in the tooltip
  and the accessible text of a day (M10-T20).
- As built (M10-T14, M10-T16): the inspector lists, under what links to the entry or the
  file, the places that mention it without a link, each with Link. Map of the Links
  (View menu, palette) is a page with the files as points and their links as lines, a
  choice of the whole workspace or of the surroundings of a file, and a list of the
  same files; the inspector names the selected file. A click on a sidebar line chooses
  the line on which the button went down, also when the sidebar is remade meanwhile.
- As built (M10-T12, M10-T13): the File menu, the palette and the menu of a line of
  Notes, Files, Pinned or a folder have New Note Here…, New Folder…, Rename… (`F2` on the
  line: the name is edited in place, without its extension), Move to Folder… (a list of
  the folders, with a filter), Move to Trash (`Cmd-Backspace` on the line), Show in the
  File Manager and Trash… (what the trash holds; Put Back). Before a rename or a move
  that changes links, a sheet says how many links in how many files change, which are
  left behind and why, and which keys of the preferences name the file.
- As built (M10-T04): Show Entries Beside the Calendar shows a column with a list
  beside the calendar of a day, three days, a week or a month; the year and the list
  have none. Its rows are dragged onto the calendar to schedule them, and Schedule
  acts on its selected rows from the keyboard. Whether it is shown is kept in
  `state.toml` (`last.entries_column`).
- As built (M10-T17 to M10-T21): a habit has its graph at the end of its row in the list of
  today and in the agenda of a day; the graph goes when the list is too narrow, its words
  stay. Stuck Projects is the fourth built-in view. A task that has to wait is pale in
  lists, calendars and today's menu, and a screen reader hears "has to wait"; rows of an
  outline are not dimmed. "Do Entries Below in Order, or Not" is in the Entry menu and the
  palette. Filter Outline (`Cmd-Shift-L`) puts a query field above the outline of a file:
  what is found stays with its ancestors, pale; Enter or Down goes to the first entry
  found, Escape shows the whole outline again. The filter ends when another file opens.
- As built (M10-T01, M10-T02): Show Note of the Day (`Cmd-6`, "Note" in the header) is a
  page with the note editor on the note of one day and the list of that day in a column
  beside it. Open Today's Note goes there and no longer creates the note: a day without one
  shows an empty text and Create the Note; the first change creates the file from the
  template, and what was typed goes below it. Previous, Next, Today and the small month
  move the page, saving first. The small month marks the days that have a note with a
  turned corner. With `notes.daily.mode = "off"` there is no page, command or mark.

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
  (late scheduled entries, deadline warnings, overdue deadlines) are not in the calendar,
  except a late date whose repeat is due today, which is shown on today as that repeat: at
  its time, or after the other entries without one (lead's decision, DEC-038 item 50).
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
  description names the date it repeats. A repeating deadline, which has no bar, has a
  dashed frame. Where a chip has not room for both, the keyword stays and the sign goes.
- Timeline: a heading for each day that has entries, and for today; the heading of the
  first day in sight stays at the top. A line has the time with its end, or "All day",
  "Deadline" or "Closed", then the chip. Its lines and their order are those of the month.
  It opens at today with 60 days on each side and asks for more near an end; where there is
  nothing more it goes on only when the user does.
- Timeline, keyboard: Up and Down by entry, Page Up and Down by page, Home and End to today,
  then to the first and last day loaded (with Command, at once), Enter opens the entry.
- Log overlay: off by default, one toggle for all the calendar views, independent of
  `agenda.log_mode`. An entry is on the day of its `CLOSED` date, at its time or in the
  all-day lane, with a check mark and a faint frame, and counts in the year. An entry
  planned and closed on the same day is there twice, as in Org's log. It cannot be moved.
- Colour comes from category by default, from keyword or tag by preference.
- "Today" and "now" indicators; week numbers; first day of week from settings.

As built (M6-T08 to M6-T10), the calendar in the window:

- All calendar views share one date. The mini month and Go to Today move the calendar when
  it is shown, and otherwise open the list of the day. A week is named by its ISO number and
  the month of its Thursday. The next start shows the last view, at its date if it was last
  seen the same day, else at today. A calendar on today follows midnight.
- A refused move is explained in the grid and by a refusal banner that names the entry; the
  banner goes once the entry is changed after all. Under a dry run the entry goes back and
  the sheet shows the change, without a banner. A move that the file already has says
  nothing.
- A drawn range snaps to 15 minutes (5 with Alt), stays in its day and may end at 24:00;
  Escape cancels it. A double click on the hours gives a time without an end; above the
  hours, or in the month, it gives the day. The date applies whatever the template.
- Colour follows `agenda.color_by`. For tags: the entry's own first, then those of the
  nearest headline above; a tag without a colour is passed over.
- Month: an entry dragged to another day keeps its time; Alt with the arrows moves it by a
  day or a week.
- Timeline: the List position of the header; Back and Forward go by a week.
- Closed entries: View menu, "Closed Entries in the Calendar"; one setting for all calendar
  views, off by default, remembered.
- Enter or a double click on an entry, in a list, the outline or a calendar view, opens it
  with its child entries in the editor, as `Cmd-E` does. Closing the editor comes back to
  the same view, day and selection. A calendar command leaves the editor as any other place
  does, and changes no date if the user keeps the text.
- The commands that refile, archive, move and delete entries also act on the entry selected
  in a calendar view. The secondary button on an entry of a calendar view selects it and
  shows the menu of the rows; the menu key does so for the selected entry.
- Shortcuts: `Cmd-5` is the list by day. `show-three-days`, `show-last-list` (the view, day
  or search shown last) and `toggle-closed-entries` have no default shortcut.

As built in the second wave (DEC-040, DEC-041):

- Note of the day: above the calendar, except in the year (the year has only the link to its
  own note, if yearly notes are on), one line that never changes height has the note of the
  day the cursor is on: its date, its first words, a "+" that adds a line to it, and a button
  that opens or creates it (same question before a missing folder, refused in a dry run).
  Not there when `notes.daily.mode` is `off`.
- Notes of periods: that line has, after the note of the day, a link to the note of the
  period that the view is about: the ISO week of the cursor's day in the week, three days
  and list, the month shown in the month, the year in the year; the day has all three when
  there is room, else the week. A period that is `off` has no link. The line keeps its
  height: the month and the year go first, then the text. Closing a note returns to the
  calendar as it was left.
- A new entry by the keyboard, in the hours: Shift with Up and Down draws a range by 15
  minutes, from the start of the selected entry, else now, else the first whole hour in
  sight. The arrows alone move it by 15 minutes or a day; Page Up and Down by an hour, or
  its edge with Shift. Enter opens the sheet; Escape, a click or losing the focus gives up.
  Each step is told to a screen reader.
- The dots of the small month mark the days with a line in the agenda, under the filter of
  the sidebar and with the closed entries if they are shown; today also for a reminder.
  Their accessible text says so. They mark the days of the user's own entries only.
- The choice of the view in the header goes when the title would be cut beside it; the
  search field shortens before that (M11-T04; a fixed width of 900 px before).
- Events of the system calendar and of calendar files are shown beside the entries and are
  not entries: hatched in the colour of their calendar, with a neutral outline. They are in
  the hours, the strip above, the month, the continuous list, and in the lists, in every
  block with `agenda`: grouped by day, under the title of each day they touch, above its
  entries, where a day with events only has a title too; otherwise at the top of the block,
  once each, with their date unless the block is about one day. The title of a day counts
  entries and events apart. The year does not count them. They are never selected for a
  command, moved, resized or opened; a click or Enter shows a read-only popover. A screen
  reader hears "event of the calendar <name>, not in your files". View > Show System Events
  hides them and is remembered. The closed-entries switch does not apply.
- If the calendar of the system ended orgami the last time, it is not called: a notice says
  so, with "Try Again". The preference is not changed, and another version tries again
  once. In a dry run the events of the system are off; the hint of the field says so and no
  notice does. Without the packaged application on macOS the notice says that the events
  cannot be shown.
- One notice names the calendar files that cannot be read (three at most, then a count)
  with the reason: missing, unreadable, larger than 20 MB, not a whole iCalendar file. When
  files are named, a system calendar that is not available or refused gives no notice. The
  preferences pane says how many files and events were read, and how many events have a
  repeat, a time zone or a date that is not understood. Files are still shown in a dry run.

## 6. Editing

- **Inspector**: the selected entry as a form. Each field change is one operation. Keyword
  picker lists the states valid for the file. Dates use a popover with calendar, time, range,
  repeater and warning fields, and accept typed input such as `+3d`, `fri`, `14:00-15:30`.
  Typed properties get typed editors; other properties are text. "Show source" reveals the
  entry's Org text read-only, with "Open in editor".
- **Date popover**, as built (M5-T08): a typed field, a month, the time (start and end),
  the repeater and the warning or delay. Enter sets the date, Escape or a press beside it
  gives up, Tab stays inside, and the focus returns to where it was opened. The chosen day
  has the accent, today an outline.

  | Typed | Means |
  |---|---|
  | `2026-12-02` | that day |
  | `.`, `today`, `tomorrow`, `yesterday` (and the words of the interface) | from today |
  | `+3d`, `-1w`, `+1m`, `+1y`, `+3` (days) | from today |
  | `++2d`, `--1w`, `++2` | from the date shown when the popover opened |
  | `fri`, `friday` (3 letters or more; interface language first, then English; accents optional) | the next one, today included |
  | `15` | the next 15th, today included |
  | `15 mar`, `mar 15`, `03-15`, `15.3.` | the next such day |
  | `15 mar 2025`, `15.3.2025` | that day |
  | `14:00`, `2pm`, `2:30pm`, `14h`, `14h30` | time; the day stays |
  | `14:00-15:30`, `14:00+1:30`, `23:00+2` | range; the end may pass midnight, up to the limit of the operations |
  | a day and a time, in either order | both |

  Refused, with the reason under the field: unknown words, `3/5`, days not in the calendar,
  a month or a year alone, a name that fits several (`15 jui`), an end before the start, two
  times. A typed day leaves the time that is shown; a typed time replaces the whole time. If
  nothing has changed, nothing is written.

  Repeaters (`+`, `++`, `.+`) and warnings or delays may be given in hours, days, weeks,
  months and years. The limit of a habit (`/4d`) and a `--` delay are kept where Org keeps
  them, but cannot be given. A repeater or a delay that Org would drop is announced before
  the date is set. Removing the last cookie while keeping the date is not offered. A
  timestamp of the text keeps its repeater and its warning, a range of days moves as a
  whole, and it cannot be removed.

  For several entries the time, the repeater and the warning default to "As each has it". A
  typed time applies to all; "No time" removes it from all; an empty time is not a choice.

  Opened from a sheet, the popover lies above it; Escape or a press beside it closes only
  the popover, and the focus returns to the field of the sheet. In the capture sheet, a date
  picked in the popover, or removed there, takes the place of one typed in the title line,
  whose word goes from the line. "Remove Date" is shown only when there is a date.

  Where this differs from Org's own date prompt, by decision (DEC-038 item 49): a typed day
  keeps the time shown; unknown text is refused, not ignored (`2024-02-30` is not 1 March);
  `+1m` from the end of a month gives the last day of the next, as in queries; `14:00 fri`
  counts from today; `3/5` is refused as ambiguous; an unchanged date writes nothing; a
  change of the warning alone, in days, leaves no record.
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
- **Dry run**: with the preference on, every edit opens a sheet with its diff, and with what
  the policy would say, and writes nothing. Changes asked for together, or while the sheet is
  open, are its pages ("Change 2 of 3"), in the order made. No banner is added, except for a
  change that would be refused or would change nothing. Capture shows the same lines in its
  own sheet. Undo, Sync and the calendar export are refused with their reason. In the note
  editor the text stays modified after the sheet, is never saved by itself, and leaving asks.
- **Show Last Change**: what the last write of this session changed, undo included: file,
  operation, time, fingerprints before and after, diff. Two writes that go together, or a
  batch, are pages of one sheet.
- **Show Backups**: the backups of the file shown, selected or edited, newest first, each
  with its time, the write it was made for if the journal knows it, and its size. Each is
  compared with the file as it is now. "Restore" gives the file that content; it can be
  undone. A refused restoration keeps the sheet open with the reason, and compares again;
  "Restore Anyway" is offered when only the policy refuses. If the file is open in the note
  editor, a changed passage is a conflict there (`SAFETY.md` §7).
- **Refused note**: a note typed for a change that is refused is asked for again, with its
  text, the reason and, for the policy, "Write Anyway". The text of the note editor is not
  in a sheet: it stays in the page.
- **Notices** ("Show Notices", or the count in the status bar): folders and files that
  cannot be read, read-only files, problems of the preferences, and the findings in the
  files, by kind with an explanation; Enter goes to the entry or the line.
- **Clocks**: one runs at a time. "Clock In" while another runs, in any file, names that
  one and its start, and asks whether it stops now, stopped at an earlier time, or is
  cancelled; Escape starts nothing. Both files are one step for Undo. If only the first is
  written, a banner says that no clock runs, and why. The inspector lists the clock lines
  of the entry, its own time, and the time with the entries under it. An entry is not
  archived while its clock, or that of an entry under it, runs.
- **Properties** (M7-T01, M7-T03): each has an editor by its type. An inherited value says
  where it is from; changing it writes on the entry shown, and it cannot be deleted from
  there. A state that requires values the entry lacks opens a sheet with their editors and
  the lines that will be written. The order of the questions is: required values, many
  repetitions, note. Giving up at any of them writes nothing. Several entries that lack the
  same values are asked for them once. Values typed for a change
  that was not made come back for the same entry and state only, until they are written.
- Menus of states show the letter of each state, which chooses it. When a tag takes others
  of its exclusive group off, the inspector names them until the next change of tags or an
  undo.
- **Several entries** (M7-T10): the inspector shows what they have in common, "Several
  values" where they differ, and on how many a tag or property is. A typed tag waits for
  its button: add, or replace all. `++2d` moves the date of each. One command is one undo
  step. Entries that cannot be changed are named before anything is written, and the
  others can still be changed. Required values, each kind of note and many repetitions are
  asked for once; values can be asked for each entry, and identifiers always are. Giving
  up writes nothing. Links and what links here are for one entry alone.

## 7. Custom controls

| Control | Role |
|---|---|
| `TimeGridView` | Day and week grids, drag and resize, overlap layout |
| `MonthGridView`, `YearView` | Month and year |
| `WeekLineView` | The week by lines of the journal layout: the model, moves and writes of `TimeGridView` (M12-T03) |
| `PageView` | An entry or a file as a page to read; asks for a box, a link, the editor, and writes nothing itself (M12-T02) |
| `MiniMonth` | Sidebar navigation |
| `AgendaListView` | Virtualised grouped list |
| `OutlineView` | Virtualised foldable tree |
| `EntryChip`, `KeywordBadge`, `TagPill`, `PriorityMark` | Entry rendering |
| `DateTimePopover` | Timestamp editor |
| `InspectorPane` | Form over an entry |
| `OrgEditor` | Note editor (DEC-023) with Org highlighting, folding, link completion |
| `CommandPalette` | Actions, navigation, search |
| `DiffView` | Dry run, last change, backups, conflicts of the note editor. Numbers, signs and words, not colour alone; line endings other than a plain newline are named; three lines around each change; only the lines in sight have nodes |
| `Banner`, `Toast` | Read-only, lock file, refused write, undo |
| `DiagnosticsPanel` | List of notices with navigation |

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
- As built (M8-T01c, M8-T03): `Cmd-E` opens the selected entry with its children, or the
  whole file in an outline without selection; the inspector opens the entry's own text.
  Escape, when the key map has no use for it, and Close save and go back. Leaving (close,
  another entry, the window, quitting) saves first and asks "back to the text / discard"
  only when the save is refused, in conflict or under a dry run. The save by itself happens
  when the main window loses the focus (the Preferences window counts; menus, popovers and
  sheets do not), never moves the caret and does not repeat a refused text. On a page of
  the journal layout (M12-T12) the text is also saved after 2 s without a key and when
  the keyboard goes to another part of the window; never under a dry run (the bottom
  line says why), while text is composed, while a sheet is open, in a conflict, or again
  for a refused text that still has its problem. While the editor
  has the keyboard, undo is its own and never reaches the files; elsewhere it undoes the
  save. A refusal names its line.
- As built (M8-T12), robustness:
  - Line endings: a new or pasted line ends as the line it goes in. In a file with both
    endings, a command leaves the breaks where they are: lines that it moves or rewrites end
    as those there before, and a line more ends as the one above. This is unlike Emacs,
    where the ending goes with the line (decision 56 of DEC-038, provisional).
  - A lone `\r` is a character. It is cut and pasted as it is inside orgami, and goes only
    when it is deleted. An edit that would put a line feed right after it is not made, and
    the line under the text says so. Another change of its line is refused at save.
  - Undo: to undo a text that was taken from the file asks, as for any two texts, before a
    save writes the older one.
  - Folds: hidden lines that are copied or removed with a selection are said. A command that
    changes hidden text opens the fold (the owner may reverse this).
  - Input methods: while text is composed, its keys start no command. Text composed while a
    command asks goes in the text, and the answer is then not used.
  - Long lines: at most 500 styled ranges per line. Lines of 100,000 characters and more go
    over the frame budget.
- As built (M8-T01), the control itself:
  - `\r\n` is one line break; a lone `\r` is a visible sign in its line. The clipboard gets
    `\n`. For the ending of new lines see "As built (M8-T12)" below.
  - Undo: a run of typing is cut at the next word after 20 characters, a run of deletions
    at 1,000; Enter, paste and cut are steps of their own; undo restores the selection. The
    history keeps 16 million characters, and always the last step.
  - Backspace or Delete that would reach hidden lines only opens the fold; a selection
    across a fold deletes them. Enter inside a folded headline opens the fold. Undo does not
    close a fold again.
  - Left and Right follow the order of the text, in right-to-left text too. Home, End and
    the Page keys move the caret; Alt-Page only scrolls. Tab writes a tab where Org does not
    fold with it; Ctrl-Tab leaves the editor.
  - Composed text is shown after the selection, which is replaced on commit only.
  - To a screen reader, lines are the lines of the document, folded text included.
  - The caret blinks by a timer, and is steady under reduced motion.
- As built (M8-T02), Org in the control: drawers are folded on load, blocks are not. Tab on
  a headline goes through folded, children and subtree; on the first line of a drawer or
  block it opens and folds it; elsewhere it keeps its other meaning. A fold ends in "…",
  which opens it on a click and is a button to a screen reader. A fold whose element
  changes extent opens. Link targets stay visible, in a faint colour. Headlines are all of
  one size, so that tags stay aligned; open keywords share one colour, done ones another.
- As built (M8-T08b), commands on the text: in the three key maps Enter, Tab, Shift-Tab,
  Alt-Enter, Alt-Up and Alt-Down, with and without Shift, do what they do in Org on tables,
  lists, headlines and paragraphs, and keep their other meaning elsewhere. Alt-Left and
  Alt-Right do so in Emacs and Vim; in the macOS map they go by words everywhere, and the
  commands are on Ctrl-Alt-Left and Ctrl-Alt-Right. In Vim, Enter and Alt-Enter do so in
  insert mode only, and Tab goes only from cell to cell in normal mode. Shift-Enter is
  always a plain new line. Emacs has `C-c` followed by `C-t`, `C-c`, `*`, `.`, `!`, `-`,
  `RET`, `C-x C-b`, `C-x d`; Vim has `<<` and `>>`, without count or repeat. With text
  selected, the keys of tables and lists leave it alone, but for Tab in a table, which goes
  to the next cell; the table and checkbox commands of the Format menu act at the caret. A
  refusal is said under the text until the next key. While the user is asked which text
  stays, also while both are compared, no command changes it; typing does. An answer is
  not used for a text that has changed meanwhile. What an input method composes is never
  interrupted. A keyword line counts once it is saved. Enter in an empty item begins a new
  line, and Shift-Enter is the way out of a list; with
  `editor.enter_on_empty_item = "end-list"` it takes the item one level out, and at the
  first level removes it and ends the list, each in one undo step (settled by M13-T14).

As built (M13-T14): the text can be a column in the middle (`editor.text_width`), with the
numbers of the lines of the file beside it (`editor.line_numbers`), also where one entry is
shown; a wrapped line has one number and folded lines are counted. The numbers are no part
of the text. The line of the caret can have a background (`editor.highlight_current_line`),
only with focus and without a selection. Brackets and `"` can be closed as they are typed
(`editor.auto_pair`), in Vim in insert mode only. A note can be saved some seconds after
the last change (`editor.autosave_seconds`), exactly as when it is left; a refused text is
not tried again until it changes.

As built (W2), links: a link follows the abbreviations that `#+LINK:` lines of its file
define; the address said under the text is the full one, and an abbreviation that runs a
function is refused with its reason. A link of a text that is not saved leads where it will
once it is. If no file has the name in the link, the only one that differs by letter case or
by the composition of accents is opened, and the note says so; if there are several, none
is opened.

### Key maps (DEC-032)

Chosen in preferences; application shortcuts work in all three.

| Profile | Content |
|---|---|
| macOS (default) | Standard text-editing keys of the system |
| Emacs | Movement by character, word, line, paragraph and buffer; kill and yank with a kill ring; mark and region; transpose; incremental search; undo |
| Vim | Modal editing subset: normal, insert and visual (character and line) modes; counts; motions `h j k l w b e 0 ^ $ gg G { } f t`; operators `d c y` with motions and text objects `iw aw ip ap i" a"`; `x p P o O r J u Ctrl-R . / ? n N`; `:w` saves. Not included: registers, macros, ex commands beyond `:w`, split windows, plug-in behaviours |

A mode indicator shows the Vim mode. The limits of each profile are documented.

As built (M8-T11). The behaviour tables are `MacTableTest`, `EmacsTableTest` and
`VimTableTest`.

- **Who gets a key.** Command is the application's in all profiles, but for the text keys
  of macOS. A Control or Option key is the profile's if it binds it, the window's otherwise.
  An application command on a Control key gives way to Emacs and Vim while the editor has
  the focus. Escape always belongs to Vim; in Emacs it goes to the window when there is
  nothing to cancel.
- **Tab, in every key map**: on a headline, or on the first line of a drawer or block, Tab
  opens and folds it, also in a read-only text. Elsewhere it writes a tab (macOS, Emacs, Vim
  insert) or is left to the window (Vim normal and visual). In Vim's visual modes, Tab folds
  at the cursor's line and keeps the mode.
- **Kill ring and register** are one list of 60 texts per editor, shared by Emacs and Vim.
  Each kill, copy or Vim delete also goes on the clipboard; a yank takes the clipboard if
  something else was put there since. Ctrl-K of the macOS profile has a text of its own and
  leaves the clipboard alone.
- **Folds.** Motions go over hidden lines; a search or a line number that leads to one
  opens the fold. Commands on whole lines (`dd`, `yy`, `V`) take the lines that the fold
  hides, and one `u` restores them. `J`, `C-k`, `M-d` and `M-Backspace` that would reach
  hidden lines only open the fold.
- **Search** is for plain text inside a line, folded lines included, without regular
  expressions. Case counts only if the text has a capital letter. In the search and command
  lines, a key with Control that the profile does not bind goes to the window; a character
  written with Control and Alt is text.
- **macOS**: Ctrl-K, Ctrl-Y, Ctrl-T, Ctrl-O, Ctrl-V are bound; no Ctrl-L.
- **Limits, Emacs.** Meta is Option: with a bound key (b d f t v w y, `<`, `>`, `{`, `}`,
  Backspace) it no longer types its character; with any other it does. `C-x C-s` saves,
  `C-x C-x` exchanges point and mark, `C-x u` undoes; no other `C-x` command, no numeric
  arguments, no mark ring. Typing or yanking replaces a shown region. Words are those of
  the macOS profile. Undo is linear; redo is Shift-Cmd-Z. `C-c` begins the commands of Org
  listed above.
- **Limits, Vim.** Beyond the table: `i a I A`, `v V`, `gg`; arrows, Home and End as
  motions; C-[ and C-g as Escape; Cmd-C and Cmd-X as `y` and `d` in the visual modes. In
  insert mode the keys are those of macOS. `/ ? n N` are not motions for an operator. `j`
  and `k` go by lines of the text and count characters, not columns. Text objects of words
  and quotes stay on one line. `cc` keeps no indentation. The empty line after the last
  line break takes text but is not a line for `G` and `dd`. `:w` saves; there is no other
  command line.

As built (M8-T04), links in the editor: only http, https and mailto links leave orgami; code
in a link is never run. The address that is opened is said under the text, its host in
ASCII, shortened to 160 characters but never before the end of the host. A web address with
a name before its host is refused, and so is a mail address that asks for a file to be
attached. A link that needs an identifier is inserted only once the identifier is written,
and only if its place is still certain. A refused identifier has the banner of any refused
change; when it is written from its banner, the user is told to insert the link again.
Insert Link is `Cmd-L` (Emacs `C-c C-l`); Open Link is `Cmd-Shift-O` (Emacs `C-c C-o`, Vim
`g x`). New Note, Open Today's Note and Link to a Note have no default shortcut. While text
is composed these commands do nothing.

A link to a note that does not exist offers to create it (M12-T11): a banner says that the
note does not exist and has the button Create the Note. What counts is a `file:` link
(abbreviations included) to an Org file in a folder of `notes.roots` with nothing there on
disk. The note is written by the code and through the path of New Note (the gate, its
refusals, the dry run), under the name the link has, so that the link then leads to it;
its title is the text of the link when New Note would give that title this file name, else
the name of the file; a folder of a declared kind gives the template of that kind. There
is no offer when the folder of the note is missing and the preferences do not name it
(`SAFETY.md`), nor in the preview of the search, which is only read. The banner is one for
all offers and leaves as the other banners of information do.

A link that has only a name, `[[Plan of the room]]`, leads to what has this name in its
file, as in Org (a heading, a target, a `#+name:`), else to the note of `notes.roots`
with this title or file name (M12-T13; letter case and extra spaces ignored): the one in
the folder of the link, else the first by path, and the user is told when there are
several. Org itself never looks in another file; orgami only goes on where Org finds
nothing. `[[*Heading]]`, `[[#id]]` and `file:…::name` never go to a note. Following,
linked pages, the map and the mentions share this one rule (the engine's resolver; the
CLI's does not look for notes by name). When no note has the name, the same banner
offers to create it in the first folder of `notes.roots`; the linking file is never
written, and renaming a note does not rewrite the links by name. On a read page such a
link without description is shown as `[[name]]` and said without the brackets. With
tabs, the note of a day whose title is only its date is called "Journal of 12 January"
wherever pages are listed (with the year when it is not the present one); its own page
keeps its title.

## 9. Theming

- CSS themes, light and dark, following the system appearance, with a manual override.
- A base theme library may be adopted (DEC-013, candidates in `DEPENDENCIES.md`); the
  application's own stylesheet defines spacing, typography and the calendar.
- System font by default; font scale and density in preferences.
- An optional user stylesheet is loaded after the theme; the style classes of entries,
  keywords, tags and calendar elements are documented and stable. One that is missing is
  reported and ignored. Notes on preferences that this version does not use are listed last
  among the notices and are not counted.
- Colours for keywords, tags and categories come from preferences, with accessible defaults.
- As built (M5-T01): the theme is orgami's own stylesheet over Modena (`theme/orgami.css`);
  no base library is in the build (DEP-006). Colours are `-og-*` tokens defined for both
  appearances at the top of the stylesheet; no colour is written elsewhere (tested).
- The calendar and the editor have stylesheets of their own (`theme/calendar.css`,
  `editor/editor.css`), which use the tokens only (tested). So have the months, the
  capture sheet and the clocks. The style classes of Org text are the constants of
  `OrgStyles` (`org-*`) and `code-keyword`, `code-string`, `code-comment`, `code-number`.
  `-og-block` is the translucent background of blocks.
- As built (M12-T01 to T04): the journal layout has `theme/journal.css`, read last and
  scoped to its window; the page and the week by lines have `theme/page.css` and
  `theme/weekline.css`; a palette is a file of `theme/palettes/` that gives the tokens
  their values for both appearances. Two tokens were added: `-og-base`, the colour from
  which Modena derives its controls, and `-og-focus-on-accent`, the ring of the focus on
  something filled with the accent.

## 10. States to design explicitly

Empty workspace (first launch: choose a directory, declare keywords); loading; file
read-only (reason); Emacs lock file present; write refused (reason, retry on fresh content);
conflict in the editor; external change reloaded; diagnostics present; Git operation
running or failed (a write asked for meanwhile is refused with the reason and can be asked
for again; a failure says what to do); no results.

As built (M5-T15), for the structure of entries: an entry in two files after a half-done
move (which file has the copy, why, and whether Undo removes it); a command stopped on the
way (files done, files not done, why, and whether Undo takes back what was done); a deletion
(how many entries, and how many under them, asked once); a first archiving into a new file
(Undo cannot take it back). A dry run of a command shows each write as a page of one sheet,
in the order of writing. A command on entries waits for the one before it; while the note
editor has the keyboard the structure commands of the window are disabled.

Banners, as built (M5-T16): at most three, the latest first. If there are more, the least
important goes: reminders, then information, then warnings, the oldest first within each.
Only information leaves by itself. A refusal, a change that is not certain and a command
stopped on the way never go for lack of room: the oldest wait, a last line says how many
("and 2 more, in the list of notices") and opens that list, where they are all in words.
A refusal names its entry and what was asked for, and each has its own "Write anyway". It
goes when the user closes it, when its entry is changed after all, or when orgami deletes
or moves that entry away; a refusal for several entries goes when the same command succeeds
on them. If another program removed the entry, it stays. A change of an entry that is
refused again is offered once, with the values given last. With several folders, a title
names the file with its folder.

A command on several entries of which some were refused (M7-T10): one banner with how many
were changed, the reasons by entry, and buttons to see them in the notices, to select them
and, if only the policy refuses, to write anyway. Each is a notice with its own button and
goes when its entry is changed. If a write is not certain, the banner says how many
entries were changed for certain and offers no "write anyway". A dry run has one page per
file.

## 11. Accessibility and localisation

- Full keyboard operation, visible focus, sufficient contrast in both themes, accessible
  names on custom controls, respect for reduced motion.
- As built (M9-T06): a field says its name and its content, a choice button its name and
  its value, an overdue date that it is overdue. Text has at least 4.5:1 and a focus ring
  3:1, in both themes; the frames of controls are fainter (the owner's choice). Control-Tab
  leaves a text area and the editor, and they say so. An information banner stays while it
  has the focus or the pointer. The menu key or Shift-F10 opens the menu of the lead row
  in lists and the outline; with nothing selected, that of the list.
- As built (M9-T07): French texts have their non-breaking spaces and counted forms for 0, 1
  and more; English buttons are in title case. The interface language is the preference
  `ui.language`, or that of the system.
- All strings in resource bundles from the first UI task (DEC-021). Dates and numbers follow
  the interface locale; text written into files follows `[format]` settings only.

## 12. Shortcuts (defaults; every one can be reassigned in preferences)

| Shortcut | Action |
|---|---|
| `Cmd-N` | Quick capture |
| `Cmd-Shift-N` | New entry under the selection |
| `Cmd-K` | Command palette |
| `Cmd-P` | Go to a file, a note or an entry by its name |
| `Cmd-F` | Search |
| `Cmd-Alt-F` | Save the search as a view |
| `Cmd-1` … `Cmd-5` | Day, week, month, year, list |
| `Cmd-T` | Go to today |
| `Cmd-Y` | Show History: the bar of time of the note (M15-T13). On Windows and Linux `Ctrl-Shift-Y`: `Ctrl-Y` is Redo there |
| `Cmd-Enter` | Mark done (first done state) |
| `Cmd-Shift-S`, `Cmd-Shift-D` | Schedule, deadline |
| `Cmd-Shift-T` | Tags |
| `Cmd-Z`, `Cmd-Shift-Z` | Undo, redo |
| `Cmd-E` | Open in editor |
| `Cmd-S` | Save (note editor) |
| `Cmd-Shift-U` | Check or uncheck an item (note editor) |
| `Cmd-Shift-H` | Turn into a heading or text (note editor) |
| `Cmd-Shift-K` | Next state of the heading (note editor) |
| `Cmd-;` | Insert a date (note editor) |
| `Ctrl-Alt-Left`, `Ctrl-Alt-Right` | Column, level or item to the left, right (note editor, macOS map) |
| `Ctrl-Alt-Shift-Left`, `Ctrl-Alt-Shift-Right` | Delete, insert a column; level of the subtree; item with its children (note editor, macOS map) |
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
`mark-done-stop-repeating`, `clock-in`, `clock-out`, `clock-cancel`,
`remove-scheduled`, `remove-deadline`, `copy-diagnostics`, `insert-drawer`,
`insert-properties`, `insert-row`, `delete-row`, `insert-column`, `delete-column`,
`insert-rule`, `copy-report`, `export-report`, `refile`, `archive`, `toggle-archive-tag`,
`move-up`, `move-down`, `promote`, `demote`, `delete-entry`, `set-state`, `set-priority`
and `set-property` have no default shortcut;
neither have `show-diagnostics`, `show-last-change`, `show-backups`, `new-note`,
`open-daily-note`, `link-to-note`, `show-three-days`, `show-last-list` and
`toggle-closed-entries`, nor `sync`, `show-sync-log`, `export-calendar` and `show-reminders`,
which exist only while their preference is on. `docs/keyboard.md` lists every command with
its default (`DocumentedCommandsTest`).

In the sheet of required values: Enter goes to the next value, then to the button;
`Cmd-Enter` changes the state; Escape gives up.

Help > Copy Diagnostics puts plain English text on the clipboard and says so in the status
bar: versions, language and theme, which sections of the preferences differ from the
defaults, counts, the last 50 refusals and failures, the last synchronisations and the last
200 lines of the log. Nothing is sent.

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
  As built (M7-T08b): beside the notifications, a reminder
  shows in the window: one banner for all, which does not take the focus, and their number
  in the status bar until each is dismissed. The banner of the reminders never takes the
  place of another one, and is the first to go when three others need the room; it does not
  come back afterwards. `show-reminders` lists them, the latest first, with title, date,
  rule and whether they were missed (told more than two minutes late). Enter or a click goes
  to the entry and does not dismiss; Delete or the cross dismisses one, a button all.
  Dismissing writes nothing in Org files. Those not dismissed are not listed again at the
  next start. Another date of an entry is another reminder, even if the former one was
  dismissed; one that a change puts more than two minutes in the past is not announced.
  Another `all_day_at` that is still to come makes a reminder fall due again. A rule whose
  query is not valid is named in the list, and in the status bar when nothing is due.
  Without a rule there is no list, no timer and no command.
- **Menu-bar item**: today's agenda at a glance and an entry point to quick capture; an
  optional global shortcut opens quick capture from any application.

Both can be switched off. Their mechanism is settled by the spike M0-T12; if a capability
proves impossible from a JavaFX application, it is dropped with a DEC entry rather than
approximated.

As built (M7-T09): the menu has the date, the entries of today that are not done (15 at
most, then how many others), New Entry… and Show orgami. It is rebuilt at each snapshot. An
entry brings the window to the front and is selected there; when a sheet is open, only the
window comes forward. The shortcut opens the capture sheet in the window. Both are there
while the window is, and follow the preferences at once. What the system refuses is said
once, and not tried again until the preference changes.

Before the first native call of the menu-bar item or of the global shortcut, orgami records
the trial in its own folder, and takes the record back once the part has survived its first
use or orgami has ended in order. At a start that finds the record of the same version, or
one it cannot read, the part is not installed: a notice says that it ended orgami last time
and stays off, with the button "Try Again". The preference is not changed. Another version
tries again once. Without a record that can be written the part is not installed, and this
is told as a failure. In a dry run nothing is recorded, so both parts are off; the hints of
the two preferences say so, and no notice does.

By system (DEC-041): on macOS with Apple Silicon the item is native. On Windows and Linux it
is an icon in the tray, by `java.awt.SystemTray`, with the same lines, the date as tooltip,
and a double click that shows the window. macOS on Intel has neither item nor shortcut: AWT
beside JavaFX is not known to be safe there (**Provisional**: the owner may decide
otherwise). A desktop without a tray has no item and no message; the hint of the preference
says that this can be. The global shortcut exists on macOS with Apple Silicon only:
elsewhere its field is disabled with a hint, a value in the file is kept and gives a note,
and "New Entry…" is in the menu of the tray. AWT is not loaded while the preference is off,
in a dry run, without a screen, or in the smoke check and the training.

Notifications (W2): with `ui.notifications`, each reminder is also a notification of the
system, once, beside the banner and the list. The title is that of the entry, the text its
date, and for a missed one when it was due. More than three at once are one notification,
which opens the list. A click brings the window forward and goes to the entry; it does not
dismiss. A dismissed reminder takes its notification away where the system can; all go when
orgami quits. What was due before they were turned on or allowed is in the window only. On
macOS with Apple Silicon they need the packaged application and the user's permission, asked
when the preference is turned on or from a notice, never at a start. On Windows and Linux
they are shown at the icon in the tray, so not without it; the first click on the icon
within a minute counts as one on the message. macOS on Intel has none. They have a trial
record as the menu-bar item does. A refusal, a missing icon or an unpackaged start is said
in the preferences only; not asked yet, a failure and an ended trial also give a notice.
Nothing is called without a rule or in a dry run. No notification has been shown by an
agent: the first one is the owner's.

## 14. The Preferences window (DEC-046, M13)

A window of its own, on the model of the owner's other application. At the left, a search
field over a tree of categories and their pages; at the right, the page: sections with
titles, and in them one row for each setting. A row has the title of the setting with its
explanation under it, smaller and muted; its control; and a button that returns to the
default, which shows only when the file sets the key and so marks what was changed. A
setting that applies at the next start says so under its explanation, where what the
reader refuses is said too.

Typing in the search field puts a list of the settings found in the place of the page:
the title, the path "Category › Page › Section", the key as `preferences.toml` writes it
and the Org variable, with the found letters marked. Letter case and accents do not
count, every word must be found, and no value that the user entered is searched. Enter or
a click goes to the setting on its page, with the focus in its control; Escape returns to
the page that was shown. A toggle keeps only the settings that the file sets.

Each change is written to the file at once, as before; while the file has errors, the
errors take the place of the pages. Every setting has a title and an explanation in both
languages (tested). The categories and their pages are in `M13.md`, T01.

As built (M13-T03, T17): the tree has an icon for each category and the pages under it; a
page is cards with a title, and a row is a title, an explanation, the control and the return
to the default. In a narrow window the control goes below the text. The page of the
shortcuts keeps compact lines. The filter beside the search field keeps only the settings
that the file changes, and the pages that have one.

The search. A word is looked for at the beginning of words, without its French or English
ending, whatever its case and accents, and articles do not count beside other words; every
word must be found, in any order. Beyond what it shows, a setting is found by the words that
people use for it (`preferences.field.<id>.words` in both bundles), and the result then says
which one it was found by. Titles come first, then these words, the category, page and
section, the names of the choices, the explanation and the key; what looks like a key or an
Org variable is looked for there first, and shortcuts come after the settings. Within a
place, a whole word comes before the beginning of a word. Enter opens the first result;
Escape empties the field, then closes the window. A table of what people type, in both
languages, is held by `QueryWordsTest`. Known and left: "bandeau" finds the layout of that
name before the banner of the reminders, since titles come first.

## 15. Versions (DEC-050, M15)

What git gives is shown in the words of the notes: version, change, restore. The words
commit, branch, merge and diff are not in the interface, except on the page Git of the
Preferences and under "Details" of a failure.

### The bar of time

Show History puts a thin bar above the text of the note, in the page of the journal
layout and above the editor of the other layouts:

```
+--------------------------------------------------------------+
| <  o--o--o----o--o==(O)   12 Dec, 14:32 · this Mac   >  Now  |
|    2 tasks done, 1 paragraph added        Restore...   ...   |
+--------------------------------------------------------------+
| Project meeting                                              |
|                                                              |
| [x] Send the minutes                         TODO -> DONE    |
| [ ] Book the room                    Deadline 12 -> 15 Dec   |
|                                                              |
| Text that this version added is tinted and underlined;       |
| text that it removed stands where it was, struck through.    |
+--------------------------------------------------------------+
```

- A mark for each version, grouped by day; a named version has a larger mark and its
  words. A version is a commit, a backup of orgami that is in no commit, or the file as
  it is now.
- Left and right go from version to version, Home and End to the ends, Escape and Now
  back to today. A click on a mark goes there.
- The second line says what changed in words and counts, and holds Restore… and a menu:
  Show Changes, Compared with (the version before | now), Fold What Did Not Change, Mark
  This Version…, Go to Named Version, Show Age of the Text.
- In the past the note is read only and the bar says "As it was on …, read only".
  Unsaved text of today is kept and comes back.

### What changed, in the note

- Added text: the tint of an addition and an underline. Removed text: where it stood,
  struck through, as lines of display. A bar in the margin beside every changed line.
- A changed entry says it at the end of its heading: "TODO → DONE", "Scheduled 12 → 15
  Dec", "+tag", "−tag", "Priority A → B", "Moved from …", "New". A removed entry is one
  struck line that opens.
- Next Change and Previous Change. No mark is a colour alone.
- In the present, Show Changes Since… marks the margin and the labels only.

### Restoring

- Restore This Version…: a sheet says in counts what will change; one step for Undo.
- Restore This Entry, on a heading in the past: the entry takes the place of today's, or
  comes back where it stood.
- Take Back This Passage, on removed text: it goes into today's text at its place, as
  typed text.
- Deleted Notes… lists the notes that were deleted, shows each as it last was, and
  restores it under its name.

### An entry, a day, the folder

- Show History of the Entry: made, state, dates, tags, moved, text, each with its date
  and its machine; a line opens the note at that version.
- Show Age of the Text: a short date in the margin at the first line of each stretch of
  the same age.
- The page Changes: a period, the notes that changed with their summary; after an
  exchange, one notice ("3 notes changed on another machine") and a mark on those notes
  until they are opened.
- The search kind Past finds words in earlier versions.
- In the Journal, under the note of a day: Changed that day (when
  `ui.journal.linked` lists `"changes"`).

### Exchanges

- The status bar, item `sync`: up to date · n to send · n to receive · exchanging · no
  network (since when) · needs your choice · on this machine only · git not ready.
- Needs your choice opens a sheet: for each note, the entries that both machines changed,
  mine and the other's side by side with their changes marked, and Mine, Theirs, Both;
  what merged by itself is one line of counts. Nothing is written before Merge; Later
  leaves everything as it is.
- Check the Connection (Preferences, Synchronisation; the item `sync` when git is not
  ready): lines that hold or say what to do, in plain words; in a folder that is no
  repository, Make a Repository Here, after a sheet that says what it will do.
- A question of ssh (a passphrase, a host seen for the first time) is asked in a sheet
  of orgami; nothing typed there is kept.

As built (M15-T13 to T22):

- The bar shows "Restore…" for lack of width; the whole name is its tooltip. A passage
  is taken back only where the lines around its place are unchanged, else it is offered
  to copy. The context menu of the text has the commands of the past first and Show
  History of the Entry last.
- The history of an entry takes the place of the form of the inspector, newest first,
  one line for all that a commit did; properties, the log and the level alone make no
  line. "Look Further Back" goes on.
- The choice: side by side at 1000 px, one above the other at 760; keys M, T, B, K, D;
  "for All" where a note has several; a deletion against a change is Keep or Delete; no
  default button, Escape is Later.
- The log of Sync has no line for a look that found nothing: its head says when git
  last looked.
- A deleted note of the page Changes offers Deleted Notes… with that note selected.
- Mark This Version…: one line of at most 72 characters; a named version has a lozenge
  and its words beside it.
- Where the bar has no room the origin of the version goes under the line, and a button
  goes into the menu More Actions at its end. Show Age of the Text is in the bar and in
  the menu View.
- A note opened from the page Changes as it is now shows the bar "Since" with the
  changes of the period marked.
- The words as built: "1 passage changed", "this machine", "Fold Unchanged Lines",
  "Synchronising: …", "Create a Repository Here…". "Not committed yet" in the margin of
  the ages and the button Merge of the choice are the two places outside the page Git
  and the log of Sync where a word of git is read: both were asked for by this section.

States to design explicitly: a note without versions; a folder without a repository; a
version that cannot be read as text; the list of versions still loading; no network; an
old git; a restore refused; the past shown while the file changes on disk.

## 16. Other calendars (DEC-052, DEC-053, M16)

What §5 says of the events of the system calendar and of calendar files holds; this
section adds the reminders of the system, the calendars by address, and the places where
the calendars themselves are seen. Everything here is only read and is never an entry.

Words: "events of the system" and "reminders of the system" (« événements du système »,
« rappels du système »), whatever their source, so that nobody takes them for the entries
or for orgami's own reminders (§13). "Other calendars" for all the sources together.

### A reminder of the system, where a day is shown

- Its sign is a hollow circle in the colour of its list: not a box, since it cannot be
  ticked here. Done (only with `calendar.reminders.show_done`): the circle filled, the
  title struck.
- Lists (every block with `agenda`): under the events of its day and above the entries:
  circle, time if it has one, title, the name of its list, muted. On today, after those of
  the day, the late ones with their lateness in the words of an entry.
- Journal: the part **Reminders of the system** (`"system_reminders"` in `ui.journal.parts`;
  after To do otherwise): the same lines. One with a time is also in the column of the
  hours at its time.
- Hours (day, days, week): with a time, a flag one line high at its time, with the circle,
  beside what overlaps it; without a time, in the strip above, after the events of whole
  days. Week by lines: the same flag at its time, and those without a time and the late
  ones in the lane at the left. Continuous list: together after the entries and the events
  of the day, each with its time, its circle, its title and, at the right, its lateness
  and the name of its list. Month: a line with the circle after the events, counted in
  "+N". Year: not counted. In a narrow column the lateness goes before the title does.
- Never selected for a command, dragged, resized or opened in the editor. A click or
  Enter opens the popover. A screen reader hears "reminder of the system, list <name>,
  not in your files". The title of a day counts entries, events and reminders apart.

### The popover

Read only, as today. An event: title, times, place, calendar and account, then its notes
(twelve lines, then "…") and its address as a link (http and https only; anything else is
plain text). A reminder: title, when it is due, list and account, priority in a word,
notes, address, and "Done on …" if it is.

### One item in several calendars (DEC-053)

With `calendar.merge_duplicates` (on by default), an event or a reminder that several of
the calendars shown hold is one item, in the colour of the first of them.

- The popover names every calendar it is found in, one line each: the colour, the name,
  the account. The line of the first is as for any item.
- A row that names the calendar of an item names the first, then "+1", "+2"…, muted;
  its tooltip names them all.
- A screen reader hears the names of all the calendars.
- It is counted once in the title of a day and in "+N".
- Hiding one of its calendars in the panel leaves the item, in the colour of the next
  calendar that holds it; hiding all of them removes it.
- The switch **Show once what several calendars hold** is on the page Other calendars,
  in the card What is shown.

### The page System Reminders

Every reminder of the system that is not done. Groups by list, with the colour and the
name of the list (and its account when two lists have one name); in a group the dated
ones in order, the late ones marked, then those without a date. Folded at the end, with
`show_done`: those done in the last seven days. Command Show System Reminders (View, the
palette, the panel Calendars). Empty states: no source of reminders is on, with the
button to the preferences; none to show; not allowed, with Ask for Access.

### The panel Calendars

```
Calendars
  System                          (the name of each account as a smaller title)
    [x] (colour) Home
    [x] (colour) Work
    [ ] (colour) Birthdays
  Reminders of the system
    [x] (colour) Errands
  By address
    [x] (colour) Team                       not reached since Tue 09:12
  Files
    [x] (colour) holidays
  Refresh      System Reminders      Other Calendars…
```

- One line for each calendar and each list: the box in its colour, its name, and at the
  right a muted word when it is not read. A click or Space shows or hides it at once and
  is written to `calendar.hidden_calendars` (`CONFIG.md` §19).
- It is the group Calendars of the sidebar (last by default), and the popover of the
  button Calendars in the header of the calendar and of the Agenda, and the command
  Calendars…. While no source is on, the group is not shown, and the popover says what
  can be connected and has the button to the preferences.
- A source that was never asked has Ask for Access at the foot; a source that is refused
  says so in one line with where to allow it.

### Preferences > Calendar > Other calendars

Cards, in this order: **Calendar of the system** (the switch, its state in words, Ask for
Access, its calendars with their boxes), **Reminders of the system** (the same, then
`show_done` and `late_days`), **Calendars by address** (one row for each: name, address,
colour, rhythm, `allow_http`; under it, read at an instant with how many events and
reminders, or not reached since an instant and why; the address is masked after its host
while its field has no focus), **Calendar files** (as today), **What is shown** (only
these, never these, whole days, in the lists, once what several calendars hold). Then **Check the Calendars**: one line for
each step, a mark and numbers, never a name, a title or an address; Copy the Report.

### Notices

One for each source, as the system calendar has today. A subscription gives none while
its copy shows something and the address was reached in the last day; then one notice
for all the subscriptions that are not reached (three names at most, then a count), with
the reason in plain words and Try Again. Reasons: no network, no answer in time, the
certificate is not trusted, the address refuses (with the class of the answer), nothing
at this address, more than 20 MB, the address leads to one that is not encrypted, what
is there is not a calendar.

States to design explicitly: no source on; the system never asked; refused; a system
without such a calendar; a subscription never read and no network; a copy shown while the
address is not reached; a calendar with nothing in sight; thousands of reminders; two
calendars of one name; a calendar without a colour.

## 17. The settings file (DEC-054, M17)

Every setting in one file, to set up another computer (`CONFIG.md` §20, `M17.md`).

**File > Export Settings…** asks where the file goes (`orgami-settings.toml`) and writes
it; the status bar says that it is written and what it holds, in counts. Nothing is asked
beside the place: the file always holds everything there is. While the preferences have
errors the command says that they must be mended first and offers to open them.

**File > Import Settings…** asks for a file, reads it, and shows **the review** before
anything changes:

- where the file comes from: the version of orgami, the day, the system;
- its parts, each with a box: Preferences, with how many settings change and, folded,
  their titles as the Preferences window names them, by category; Palettes and
  stylesheet; Pinned files; Arrangement of the window;
- the folders of the workspace that are not on this computer, each with Choose…, which
  points it to its place here: every path under it follows; and, folded, the other
  paths that are not here;
- one sentence on what applies when orgami is opened again.

Cancel and Escape leave everything as it was. Import writes, and a banner says "Settings
imported" with Undo. A file that cannot be imported gives no review: one dialog says
why, with line and column where there is one.

**File > Restore Settings Before Last Import** is present while a copy exists; it asks
first and names the instant of the copy.

The same three commands are buttons on the page **Settings file** of the Preferences
window, under a sentence that says what the file holds and that it names the folders and
the addresses of the preferences. On a first start, beside the button that opens a
folder, a second one imports settings.

As built (M17-T06): the review and the refusal are sheets of the window, as the sheet
that asks for the properties of a state: the middle scrolls and the buttons stay in
sight. The notice of an import stays until it is closed, with Undo; that of a restore
goes by itself. A button of the page Settings file closes the Preferences window, which
first writes what waits, and runs its command in the main window. While a sheet of
these commands is open, Import and Restore are disabled.

States to design explicitly: a file that is not a settings file; a `preferences.toml`
given by mistake; a file of a newer orgami; preferences with errors, in the file and on
this computer; nothing would change; only comments change; a folder that is missing; a
folder chosen that is not a folder any more at the import; a palette of the file that
would replace one of this computer; the file changed on the disk during the review; an
import that stops half-way; no copy to restore.
