# Using the window

This page goes through the window part by part. All commands are in the menus and in the Command
Palette (`Cmd-K`), which also says why a command is not available. Their shortcuts are in
[Keyboard](keyboard.md).

## The menus

- **On macOS** the menus are in the menu bar at the top of the screen. To have them in the window, as on the other
  systems, turn on **Show the menus in the window** in **Preferences… > Appearance > Layout**
  (`ui.menu.in_window`). The menu bar at the top of the screen then keeps only the menu of the application.
- **On Windows and Linux** the menus are in the window.

In the window they have one of two looks, which **Look of the menus** (`ui.menu.form`) chooses on the same page:

- **Menu bar**: the names of the menus in a row at the top of the window. In the Strip layout the row can be under
  the buttons.
- **Menu button**: a single button with three lines, at the right end of the bar, beside the button of the panel
  at the right. It opens all the menus.

Both apply at once, and the shortcuts are the same everywhere. `F10` (`Ctrl-F10` on macOS) goes to the menus of
the window.

## The Journal layout

This is how the window is at first: one page at a time, under a bar with three tabs. Four other arrangements
are in [Layouts](#layouts).

- **The tabs** are **Journal**, **Agenda** and **Wiki**. The window opens on the Journal of today.
- **At the right of the bar** are the search (`Cmd-F`), **Capture** for a new entry (`Cmd-N`), and a button,
  a window with a panel at its side, that opens [the sidebar](#the-sidebar) from the right, over the page. The
  sidebar has your views, your files, the categories and the tags. A view or a file that you choose there takes the place of the page.
- **The line at the bottom** says which file the page shows, and whether its text is saved.
- **The inspector** opens over the page with `Cmd-Alt-I`.

### Journal

One day on one page: what it holds at the left, and its note at the right. The window opens on today. Looking
at a day, or at any other page of the Journal, creates and changes nothing.

#### The day

At the left are the number of tasks of the day, or how many of them are done, and the time that was clocked. Its
parts come under that:

| Part | What it has |
|---|---|
| **Schedule** | What has a time, in the order of the day. Today, a line marks the time that it is now |
| **To do** | The tasks of the day without a time |
| **Late** | Today: what was scheduled before and is still open, and the deadlines that have passed |
| **Deadlines ahead** | Today: the deadlines that are near enough to be announced |
| **Under way** | Today: what lasts several days, the entry whose clock runs, and what the preferences count as under way |
| **Earlier notes** | Today: the open tasks without a date that you left in the notes before |
| **Habits** | The habits of the day, with their graph |
| **Done** | What was closed or clocked that day, the changes of state and the notes taken |

A part with nothing in it is not there. A click on the name of a part folds it. **Done** is folded at first,
except on a past day. `ui.journal.parts` in the [preferences](configuration.md) chooses the parts and their
order, and `ui.journal.section` adds your own, each with a query.

A task has a box, or a ring when it has a time; a click on it marks the task done, or opens it again. The ring has
a dot while the task is under way. An entry that is no task has a dot alone. Under a title stands the heading
that the entry is in, or its category. At the right stands why the line is there: how late it is, how far its
deadline is, with a flag, the day of a range, or the time clocked.

#### The note

The note is written where you read it. A click in the text puts the caret there, and the page
[saves by itself](#reading-and-editing-a-page).

- **A day without a note** shows in pale what its note will begin with. Type, and the note is created with what
  you type below that. In a dry run nothing is created, and the line at the bottom says so.
- **Links.** Type `[[` and a part of a name: a list offers your notes, and after `[[*` the headings of all files. It
  offers days too: type `[[tomorrow`, `[[friday` or `[[2027-02-03`. Enter writes the link. A click on a link to a day,
  or on a date in the text, goes to that day.
- **The buttons above the text**, while you write, make a task, a box, a heading, a list item, a link, a date or
  the time of what is at the caret.
- **A heading with a state** has the box or the ring of the lines at the left. A click marks it done, or opens it
  again.
- **Add an entry…**, under the note, adds what you type to the note of the day that is shown, with the time, and is
  ready for the next one. A keyword typed first, as in `TODO Call the plumber`, makes it a task.
- **The menu** above the note opens it in the Wiki, shows its Org text, or shows its file in the folder.

Under the week, the month and the year of the day stand its holidays and the names that your diary gives it, if
there are some. If the preferences want no daily notes, the page says so and leads to the setting.

#### A line and what can be done with it

A click on the title of a line opens it in its place: the first lines of its text, its dates, its boxes and its
actions. One line is open at a time; a second click, or Escape, closes it.

- **State** chooses another state.
- **Schedule** offers today, tomorrow, next week, a date of your choice or no date.
- **Clock In** starts its clock, and **Clock Out** stops it.
- **Open** shows the page of the entry in the place of the note, and so does a double click on the line. **Note of
  the day** above that page, or Escape, comes back.
- **Add a Link to the Note** puts a link to the entry at the end of the note of the day, and creates the note if
  there is none.
- **…** is the menu of the entry.

Drag a line onto a day of the week above to schedule it on that day. It keeps its time and its repetition.

#### What is late

**To Today**, at the head of **Late**, schedules for today all that the part has with a scheduled date, as one
change to undo. It says first how many entries that is. What is there for its deadline alone is left as it is.

#### Tasks left in earlier notes

**Earlier notes** has the open tasks without a date from the notes of the last 30 days, each with the day of its
note. Nothing moves by itself.

- **Carry Over**, at the head of the part, moves them all to the note of today, with what is under them. A sheet says
  first how many they are and from how many days. **Carry Over Open Tasks…** in the menu Entry, and in the menu of
  the note of today, does the same.
- **To the Note of Today**, on an open line, moves that one at once.
- A task that you mark done or schedule there stays in its note and leaves the part.

Each move is one change to undo. The note of today is created if there is none, and stays after an undo; its folder
is created only once you agree. If one task cannot be moved, none is, and orgami says which file is in the way.
`notes.daily.carry_over_days` says how far back orgami looks, and `notes.daily.carry_over = "off"` turns this off.

#### The hours

The button with a clock, at the right of **Schedule**, shows that part as hours, as the calendar has them. They
open at the whole hour before the first entry, or before now if that is earlier today.

- Drag a line of another part onto the hours to give it that time on the day shown.
- Drag an entry to move it, or its end to make it longer.
- While you hold a line, the top and the bottom edge of the lines bring the rest into sight.
- A click selects an entry, and a double click opens its page.

What the calendar does not draw, such as the changes of state, stays in lines under the hours.

#### Properties of the day

`notes.daily.properties` names a few values that you fill in each day, such as how you slept. They stand above the
note, with a dash for what has no value yet. A click on a value opens the field or the list for its type. Enter,
or leaving the field, writes it, and Escape gives it up. An empty field, or **None** in a list, removes the
property. The first value creates the note if there is none.

They are Org properties: in the drawer at the top of the file of the day, or in that of its heading in a date
tree. **Undo** takes back one value at a time. An identifier, and a value that the preferences protect, can only be
read. **Edit the Properties of the Day**, in the menu Entry, goes to the first value.

#### Under the note

- **Linked to this day** has the links to the note, the inactive dates of this day in your files, and the places that
  name the note without a link, each with its line. Ten of each are shown, and **Show all** shows the others. A
  day without a note has its links and its dates too.
- **On this day** has the notes of the same day of earlier years.
- **Changed that day**, with git and `"changes"` in `ui.journal.linked`, has the notes that were changed on
  that day: see [Versions](versions.md#what-changed-in-the-folder).

A click on the name of a list folds it to that line, with its count, and leaves the room to the note.

A click on a row goes to the day, the note or the entry. `ui.journal.linked` and `ui.journal.on_this_day` choose what
is listed.

#### From one day to another

At the top is the week. The day that is shown is filled, and today is marked. A dot is for entries, and a turned
corner for a note.

- A click on a day shows it. **Previous** and **Next** go by a week, and **Go to Today** comes back.
- The button with a calendar, or **Show the Small Month**, opens a month to choose a day in.
- **Go to Date…** asks for a day, on every page: `tomorrow`, `fri`, `15`, `+3d` or `2026-12-02`.
- **View > Back** returns to where you were before, however you left it, and **Forward** goes on again.

#### Week, Month and Year

At the left of the row at the top you choose a longer time, which is shown in the same way. The row then has the
weeks, the months or the years.

- **At the left** are the tasks done, the time clocked, and a row for each day of the week, week of the month or
  month of the year, with its own figures. A click on a row goes there.
- **Under the rows** are the properties of the day, added up: the total and the mean of numbers and durations, and for
  others on how many days there is one.
- **At the right** is the note of the week, the month or the year, written like that of a day, and under it the days
  that have a note, one under another.

The week, the month and the year above the note of a day lead there too. Notes of periods are off at first: the page
says so, and a button leads to the setting. The note of a week is that of the week from Monday to Sunday, also if
your weeks start on another day; the page then says which one it is.

#### All days in a row

**All** shows every day that has a note, one under another, and today: its date, its figures and its note. Boxes are
checked there and links followed. A click in a text opens the day with the caret at that place, the pencil at the
end of its note, and a click on a date only goes to the day. **View > Back** returns to the place where you were.

The row at the top has the months with notes; one of another year than the month in sight says its year. `ui.journal.stream_order` puts the oldest day first.

**Search the Journal**, in the menu Edit, looks in the notes of the days, weeks, months and years only. It is the kind
**Journal** of the [search](#search). The days come first, the newest at the top unless `ui.journal.stream_order`
says otherwise, then the weeks, the months and the years. A result opens in the Journal, on its day, week, month or year.

#### The same day in the Agenda

An open day of the month, and the panel under the week and the day, list the day in the same parts, with its note
beside: see [Agenda](#agenda).

#### What the window keeps

The parts and the lists under the note that are folded, the hours or the lines of **Schedule**, and the choice between **Day**, **Week**,
**Month**, **Year** and **All** are the same at the next start. The day is always today.

In a narrow window the note is under the lines, and only **Schedule** and **To do** are open.

### Reading and editing a page

A page shows your Org text as something to read: headings that fold, paragraphs, lists, boxes and links,
with the dates in words. Drawers are left out, and tables and code are shown as they are written.

- **A box** is checked by a click, and a **link** followed. A link to a note opens it in the Wiki, and a
  link to an entry goes to the outline of its file.
- The page of a file that cannot be written has no pencil, and its boxes cannot be checked.

You write a page where you read it:

- **A click in the text** puts the caret there. **The pencil** or `Cmd-E` puts it at the end. Escape, or the
  pencil again, leaves the text. With the Vim keys, Escape belongs to the text: use the pencil.
- **What you type is Org text.** The page keeps its look, and the marks of Org, such as the stars or the
  brackets of a link, show in pale only where the caret is. The box of a list item is always drawn. Enter in
  an item gives the next item, and Shift-Enter a plain new line.
- **The page saves by itself**, two seconds after the last key and when the keyboard goes elsewhere. `Cmd-S`
  saves at once. The line at the bottom says **Saved**, or why the text is not saved. In a dry run nothing is
  saved by itself.
- **The file keeps its lines.** A paragraph that is cut into lines in the file is shown as one text that flows,
  but orgami changes no line that you did not touch. Each save goes through the same
  [checks](safety.md) as any other change.

The keys, the Format menu and the questions about a text that cannot be saved are those of the
[note editor](#the-note-editor). The other layouts have that editor instead.

**View > Show History** (`Cmd-Y`) shows the page as it was before, with what changed marked, and brings back what you
choose of it: see [Versions](versions.md#the-history-of-a-note).

### Agenda

The calendar, by day, week or month: choose at the top. The other views are in the View menu, and all that
[The calendar](#the-calendar) says holds here.

**The week** has a line for each day, and the hours go from left to right. Drag an entry to another hour or
another day, or drag its end. The buttons in the line at the bottom, or `+`, `-` and `0`, change the size of
the hours in the week and in the day. A bar shows its start before its title when there is room.

**The panel** under the week and the day shows the text of the entry that is selected, its tasks, and the
pages that it links to and that link to it. With nothing selected, it is about the day: its note, and in the
place of the tasks the lines of the day, in the same parts as in the Journal. A part that you fold here is
folded there too. A task can be checked there, and the text [written](#reading-and-editing-a-page) in its
place: it then has the whole panel. The button beside the title **Pages** opens the first note among them in
the Wiki. Drag the upper edge of the panel to change its height, which is remembered. In the note of the day, a
heading with a state has its box or its ring, as in the Journal.

**The month** opens a day in place: click the day, and its lines, its note and the linked pages appear under
its week. The lines are those of the Journal on that day, in the same parts, with the count of what is done
over them; a click on a box marks a task done there. One day is open at a time. The cross, Escape, or the day
again closes it. A click on the title of a line goes to the Journal on that day, and so does a click in the
text of its note or on its pencil, to write there. An entry of several days is one bar across them. A day with
room for one line shows its first entry, and `+N` for the N others.

### Wiki

Your notes at the left, and the page of one at the right, with what links to it and what [mentions](#links)
it. In a narrow window the page is under the notes.

- **Find a note** keeps the notes with that name, or whose file has it. Under it are the notes that you
  pinned, those that you read last, and all of them in their folders.
- The Wiki opens on the page that you read last.
- A link to a note stays in the Wiki. **Previous** and **Next** go back and forth through the notes that you
  have read.
- **New Note…** and **Map of the Links** are above the page, and with git **Show Changes**, which lists the
  [notes that changed](versions.md#what-changed-in-the-folder). The menu of a line has the [commands for
  files](#files-and-folders).

What is a note is said in [Notes and the note of the day](#notes-and-the-note-of-the-day).

### Search

`Cmd-F` opens a page with a field. It takes words and [filters](configuration.md#queries). Two short ways of
writing are read as filters too: a tag as Org writes it, `:garden:`, and a period in words, such as `today`,
`next week` or `last month`, in the language of the interface or in English. Put them between quotes to
search for the words. A filter that is understood is marked in the field.

The results are in the order of the days, then come those without a date, then the notes. **All**,
**Agenda**, **Tasks**, **Notes**, **Links** and **Journal** choose which are listed; **Journal** has the notes
of the days, weeks, months and years, wherever you keep them, and opens them in the Journal. Under them is the text of the
result that is selected, with its links. An arrow marks the end of the selected line.

- **Enter** opens the result: an entry with a date in the Journal on its day, a note in the Wiki, another
  entry in the outline of its file.
- **The pencil** above the text opens the result in the same place, ready to be written.
- **Escape** empties the field, then goes back to where you were.
- **Past** looks for the words in the old versions of your notes: see
  [Search the past](versions.md#search-the-past).
- **Save the View…** keeps the search as a view of the sidebar.
- Archives and commented entries are not found. The entries of the areas with `agenda = false` are not
  listed by day, nor under **Agenda** or **Tasks**; the notes are always searched, with their headings and
  their links, and are listed under **Notes**.

## Layouts

A layout says how the window is arranged. The lists, the calendar, the note editor and the sheets are the
same in each, and so is what the commands do to your files. The tabs and their pages are in the Journal
layout only.

| Layout | For | What you see |
|---|---|---|
| **Journal** | Writing day by day | One page at a time under three tabs: see [The Journal layout](#the-journal-layout). The layout at first |
| **Three Panes** | Everything at hand | The sidebar, the page and the inspector side by side |
| **Focus** | Reading and writing | One column in the middle of the window. A calendar with hours or weeks takes the whole width |
| **Planner** | Planning a day | The calendar, and beside it the open tasks that have no date yet, to be dragged onto it |
| **Strip** | orgami beside another application | A narrow window at the edge of the screen |

Choose one in **View > Layout**, in the Command Palette (type `layout`), or in
**Preferences… > Appearance > Layout**. The window changes at once and stays on the page that it shows, and
the next start has the same layout. The preference is [`ui.layout`](configuration.md).

**Drawers.** In Journal, Focus, Planner and Strip, the sidebar and the inspector are not beside the page but
over it, when you ask for them. **View > Show or Hide Sidebar** (`Cmd-Alt-S`) and **Show or Hide Inspector**
(`Cmd-Alt-I`) open them, and so do the two buttons at the ends of the header. The Journal layout has the
button of the sidebar only, at the right of its bar. One is open at a time. Escape, a click beside the
drawer, or the same button closes it, and the keyboard is back where it was. Choosing something in the
sidebar closes it too. The inspector stays open while you change an entry. In the strip a drawer takes the
whole width of the window.

**Focus** has no choice of views in the header. The View menu, the shortcuts and the palette have them.

**Planner** starts with today by day, whatever was shown last. When you choose it in a window that is
open, it goes to the calendar, on the date you are on. The tasks beside the calendar are always there, in
the days, the week and the month. The menu above them chooses another view. Drag a task onto an hour to
plan it. The header offers the day, the week and the month; the other views are in the View menu.

**Strip** puts the window against the right edge of the screen, as high as the screen. With
`ui.strip.side` it is the left edge, and with `ui.strip.on_top` the window stays above the others. Move it
or change its size: it is found again there. The place and the size of the wide window are kept apart, and
come back with the other layouts. A narrow window has no room for some things. Three days, the week, the
month, the year, the entries beside the calendar and the full screen are refused there, and the palette
says "Not in the Strip layout". The day and the list by day remain.

**When there is little room.** In a narrow page, the list of a day goes under the note of the day instead
of beside it. In the header, the search field becomes shorter first, then the choice of views goes. The
title is cut last.

**Widths.** Drag the edge of the list beside the calendar, or of the list beside the note of a day. Its
width is remembered.

The width of the column of Focus, the side of the sidebar, the tabs of Journal, the buttons of the views and
what the line at the bottom says are in **Preferences… > Appearance**, on the pages **Layout** and **Sidebar**.

**From a source checkout**, `./og run --layout NAME` starts in a layout whatever the preferences say, with one of
the names of `ui.layout`. The choice of another one is then refused until the next start.

## Colours

Five sets of colours, called palettes, come with orgami: **Garnet**, **Slate**, **Azure**, **Lime** and
**Violet**. Choose one under **Colours** in **Preferences… > Appearance > Theme and colours**.
**Of the layout**, the choice at first, is Garnet in the Journal layout and Slate in the others. Each palette
goes with every layout, and has a light and a dark appearance.

You can add one of your own: see [A palette of yours](configuration.md#a-palette-of-yours).

The fonts of the window, of the note editor and of code, the size of the text and the space between the lines
are on the page **Text** beside it. How dates and hours are shown, such as on 12 hours, is on the page
**Language and formats**. It changes nothing in your files.

## Lists, files and the inspector

- **The sidebar** has your views, what you pinned and opened last, your files, your notes, the
  categories and the tags: see [The sidebar](#the-sidebar).
- **A list** shows entries. Click an entry to see it in the inspector, on the other side.
- **A file** is shown as an outline that you can fold and [filter](#filter-an-outline).
- **Search** (`Cmd-F`) takes words and [filters](configuration.md#queries). A search can be saved as a
  view. In the Journal layout it is [a page](#search); in the others the results are a list.
- **The Command Palette** (`Cmd-K`) also goes to a view, a file or an entry by its name: see
  [Going somewhere by its name](#going-somewhere-by-its-name).
- **The inspector** changes the state, the priority, the tags, the dates and the properties. It also
  shows the records and clock times of the entry, and what links to it. **Show History of the Entry** lists there
  [what happened to the entry](versions.md#the-history-of-an-entry).

If a state needs values that the entry does not have (`requires` in the preferences), a sheet asks for
them, and shows the lines to be written. Giving up writes nothing.

Enter, a double click or `Cmd-E` opens an entry, with the entries under it, in the
[note editor](#the-note-editor). **Preferences… > Tasks > Lists** can have a single click open it, or have it
open in the outline of its file or in the inspector; it also says what a row shows.

**Dates** can be typed: `2026-12-02`, `today`, `fri`, `15`, `+3d`, `14:00`, `14:00-15:30`, or a day and
a time together. `++2d` counts from the date that the entry has. What orgami does not understand is
refused, never guessed.

**Moving entries.** The Entry menu has **Refile…** (under another heading), **Archive**, **Move Up**,
**Move Down**, **Promote**, **Demote** and **Delete Entry…**. Each takes along what is under the entry.
Refile offers the headings of `refile.targets`; without this key, the top headings of the same file.
**Refile to File…** moves the entries to the end of a file, at its first level. Dragging them from a list
onto a file or a note of the sidebar does the same.

**A task that has to wait.** In Org, a task can wait for the entries below it, or for those before it. Turn
this on with `todo.enforce_dependencies`, and with `todo.enforce_checkbox_dependencies` for the boxes in
its own text. Both are off at first, as in Org. Then:

- marking such a task as finished is refused, and the message says why;
- it is pale in the lists and in the calendar, or left out: see `agenda.dim_blocked`;
- `blocked` finds these tasks in a [query](configuration.md#queries).

**Do Entries Below in Order, or Not**, in the Entry menu, sets or removes the property `ORDERED`, as
`org-toggle-ordered-property` does: each entry below then waits for those before it. An entry with the
property `NOBLOCKING` never waits. A state that you type yourself in the note editor is not refused.

### Going somewhere by its name

Press `Cmd-K` and type a part of a name. The palette lists the commands, then your views, the files and the
entries, each kind in this order. A file is found by its name and by its `#+title:`, an entry by its title,
from two letters on. Letter case and accents do not matter, and the first letters of the words are enough.

Enter takes the line that is chosen: the first one that matches well, whatever its kind. A file opens as
an outline. An entry is selected in the outline of its file. If it was moved meanwhile, orgami goes where it is
now; if it is gone, orgami says so.

**View > Go to…**, or `Cmd-P`, finds the files, the notes and the entries alone. Enter opens a file in the
[note editor](#the-note-editor), and selects an entry in the outline of its file. While nothing is typed,
both palettes offer what you opened last: first the files, then the entries opened since orgami was
started. `Cmd-K` has them after the commands and the views.

At most 20 files and 20 entries are listed, with the number of the others: type more letters to find those. As
in the search, archived entries, commented ones and archive files are left out, and so are the entries of
the areas with `agenda = false`. The files of these areas are found.

### Filter an outline

**View > Filter Outline** (`Cmd-Shift-L`) puts a field above the outline of a file. It takes the words and
filters of the [search](configuration.md#queries). The entries that are found stay, with those above
them in pale. **Filter Outline by State**, **by Tag** and **by Text** start the filter for you.

Enter or Down goes to the first entry found. Escape shows the whole outline again, folded as it was. The
filter also ends when you open another file. Archived and commented entries are not found. Nothing in the
file changes.

## The sidebar

It has seven groups: Views, Pinned, Recent, Files, Notes, Categories and Tags. `ui.sidebar.groups` in the
preferences says which are shown, and in which order.

- **Pinned.** **View > Pin in the Sidebar**, or the menu of a line, keeps a file or a note at hand. **Move
  Pinned Up** and **Move Pinned Down**, or dragging, change the order.
- **Recent** has the files that you opened last, ten of them unless `ui.sidebar.recent_count` says otherwise.
- **Files** and **Notes** have a menu on their title for the order: by title, by last change, by file
  name or by creation, each in both directions. Folders come first. The creation is that of the file on
  the disk. orgami keeps it when it saves, where the system allows it: on macOS and Windows, but not on
  Linux. Another program that replaces the file, a synchronisation or a checkout by git can give it a new
  one. Where the system does not tell the creation, the last change counts.
- **Notes** are in their folders. With `ui.sidebar.notes = "flat"` they are in one list. The notes of days,
  weeks, months and years are each under one line, such as Daily Notes.

The pinned and recent files are kept in `places.toml`, and the order and the open folders in `state.toml`,
in the [folder of orgami](getting-started.md#where-orgami-keeps-its-own-files). Your Org files know nothing
of them.

### Files and folders

These commands are in the File menu, in the Command Palette and in the menu of a line of the sidebar. They
are about the line that the cursor of the sidebar is on, else about the file that is shown.

| Command | What it does |
|---|---|
| New Note Here… | Makes a note in that folder, or in the folder of that file. A [kind of note](#notes-and-the-note-of-the-day) then gives the name and the first lines, not the folder |
| New Folder… | Makes a folder there |
| Rename… (`F2` on the line) | Changes the name, in the line itself |
| Move to Folder… | Offers the folders that are open. Dragging the line onto a folder does the same |
| Move to Trash (`Cmd-Backspace` on the line) | Puts a file or a folder away, after a question |
| Trash… | Lists what is in the trash. **Put Back** returns a file or a folder to its place |
| Show in the File Manager | Shows it in the Finder, or in what your system has |

Renaming and moving change no byte of the file itself. The **links** to it, and the relative links in it,
follow in the same step, and so do the archive locations (`#+ARCHIVE:`, `:ARCHIVE:`). A
[link by name](#links) stays as it is. If there is something to know, a sheet says before anything is written:

- how many links change, in which files;
- the title of the note (`#+title:`), if the name of the file came from it: you can change both;
- what is left as it is and will lead nowhere: links in files that cannot be written, links through an
  abbreviation of `#+LINK:`, the lines `#+INCLUDE:` and `#+SETUPFILE:`, and links in code or a formula that
  the new name would change;
- the keys of the preferences that name the file. Change those yourself.

The whole is one step for **Undo**. A name that is taken is refused: nothing is ever replaced.

**The trash** is a folder of orgami, not the trash of your system. A file goes there whole, and so does a
folder with all that is in it: the list has one line for it. orgami never empties the trash. The links to the file stay as they are: the question says how many will lead nowhere. Nothing
is put back if something else has its name by then.

What cannot be done: renaming or putting away a folder that you opened as a whole, moving a folder to
another disk, and
renaming, moving or putting away anything while the note editor has text that is not saved.

### Tags in the sidebar

A click on a tag shows only the entries that have it. A second click shows all again. You can combine tags:

- **Several tags**: `Cmd`-click adds a tag or takes it off. An entry must have all of them. For an entry
  with any of them, choose **Any of the Tags** in the menu of the title Tags.
- **Without a tag**: a click with `Alt` leaves out the entries that have it.

The menu of a tag has the same choices, and three commands of the View menu are for the tag at the cursor of the sidebar.
The filter is written above the list, with **Take Off**. A saved search keeps it, and so does the next start.

**Groups of tags.** A tag can stand for others, as in Org's `#+TAGS: { where : home garden }` or with
`parent` in [the preferences](configuration.md#tags-and-priorities-tags-priorities). The sidebar shows the
others under it, and choosing it finds them all. So does `tag:where` in a query, unless
`tags.group_search` is `false`. A member written as a regular expression, such as `{P@.+}`, is kept and
reported, and finds nothing.

### Change a tag or a keyword everywhere

| Command, in the Edit menu | What it does |
|---|---|
| Rename Tag… | Gives a tag another name |
| Merge Tag… | Replaces a tag by another one that exists. An entry that had both has it once |
| Remove Tag… | Takes a tag off every entry |
| Rename Keyword… | Gives a state such as `WAIT` another name |

They change the headings of all your files, and the lines `#+FILETAGS:` and `#+TAGS:`, or `#+TODO:`. A
sheet first says how many entries in how many files, and one Undo takes all of it back. Archives, and files
that cannot be written, stay as they are and are named.

- These commands wait until you leave the note editor, whose text could have the tag or the word.
- The preferences that name a tag are listed and not changed.
- For a keyword, a box also changes it in the preferences. Undo takes back the files, not the preferences.
- Renaming a keyword is no change of state: nothing is logged, and the records of the past keep the old
  word.

## Several entries

Select them with Shift and the arrows, or with a click and `Cmd` or Shift. Most commands and the
inspector then act on all of them.

- Where the entries differ, the inspector says "Several values".
- `++2d` moves the date of each entry by two days.
- A tag is added to all, or takes the place of all their tags, as you choose.
- A question, such as a note or a required value, is asked once for all.
- Entries that cannot be changed are named before anything is written. You can go on with the others.
- Commands that move or delete entries are different: they do all or nothing.
- The whole is one step for Undo.

**Unfinished entries of past days.** **Move Overdue to Today…**, in the Entry menu, sets the
scheduled date of every open task that was scheduled before today to today. A sheet first says how
many entries in how many files. Deadlines are not touched; the time of day and the repetition are
kept, and a repetition counts from today. Tasks in archives and in files that cannot be written
stay as they are, and so does one that is scheduled over several days.

## The calendar

| Command | Shows |
|---|---|
| Show Day, Show Three Days, Show Week | The hours, and above them the deadlines and what has no time. `calendar.days_count` gives the second view 2 to 6 days |
| Show Month | Six weeks. In the Journal layout, a click opens a day in place |
| Show Year | Twelve months, darker where there is more. A click opens the day |
| Show List | A continuous list, day by day |

All of them share one date. **Previous**, **Next** and **Go to Today** move it, and so does the small
month in the sidebar. **Show Last List** goes back to the list that you left.

- **Move an entry**: drag it to another time or day. Times go by 15 minutes, or by 5 with `Alt`: both steps
  are preferences.
- **Change its length**: drag its end.
- **Make one**: draw on an empty place, or double-click. The sheet of a new entry opens with that date.
  With the keyboard, `Shift-Down` draws a range among the hours. Enter opens the sheet.
- **Give an entry a time**: **View > Show Entries Beside the Calendar** puts a list beside the day, the three
  days, the week or the month: what is not scheduled, or the view that you choose. Drag an entry onto an
  hour to schedule it for that time. Dropped on a day of the month, or above the hours, it gets the day and
  keeps the time that it had. With the keyboard, select the entry and use **Schedule…**.
- **Escape** gives up. An entry that cannot be moved says why.

Only the date that is written can be moved, not its repeats. The colours follow the category, the state
or the tag, as `agenda.color_by` says. **View > Closed Entries in the Calendar** also shows what is
finished, on the day it was closed.

A dot in the small month marks each day that has something in the calendar. The dots follow the filter of
the sidebar and the closed entries. A turned corner marks each day that has a note.

In the layouts other than Journal, except in the year, the line above the calendar is the note of the day you are on: its first words, and a
button that opens it or makes it. If you have notes of periods, the line also has a link to the note of the
week, in the month to that of the month, and in the year to that of the year. The day has all three when
there is room. Closing a note goes back to the calendar.

**Preferences… > Calendar** has the rest: the first view and the first day of the week, the hours that are shown,
the days of the weekend, which can be tinted or left out, the numbers of the weeks, how the finished entries
look, and what a click, a double click and a drag do.

The next start shows the last view again. In the Journal layout the window opens on the Journal of today, and
the tab Agenda has the view that you used last. Planner starts with today by day.

### Habits

A habit is a task with the property `STYLE: habit` and a scheduled date that repeats, such as
`.+2d/4d`: every two days, and four at most. In Today and in the list of the day, a graph at the end of its
line shows the days before and after: when it was done, when it was due, when it was late. Marking it
done moves its date, as for any task that repeats.

A habit is listed on today only, after the other entries, and only when it is due: that is what org-habit
does. `agenda.habit.only_for_today = false` also shows it on the days to come, and
`agenda.habit.show_all_today = true` lists it when it is not due. The other keys of
[`agenda.habit`](configuration.md#agenda-agenda) say how many days the graph has. If orgami cannot read a
habit, for example because its date does not repeat, it is listed as any other task, and a notice says so.

### Stuck projects

The view **Stuck Projects** lists the projects without a next action, as `org-agenda-list-stuck-projects`
does. What is a project, and what a next action, is said in [`projects`](configuration.md#projects-projects).

### Anniversaries, computed dates and holidays

orgami reads seven of the dates that Emacs computes, wherever Org reads them:

| Form | On which days |
|---|---|
| `%%(org-anniversary 1990 12 4) Ada is %d` | Each year. `%d` is the number of years |
| `%%(diary-anniversary 12 4 1990)` | The same |
| `%%(diary-date 12 24 t)` | A date; `t` stands for any day, month or year |
| `%%(diary-block 12 20 2026 12 31 2026)` | From one date to another |
| `%%(diary-cyclic 14 1 31 2026)` | Every so many days from a date |
| `<%%(diary-float t 4 2)>` | A day of the week in a month: here the second Thursday of each |
| `%%(org-class 2026 9 7 2026 12 18 1)` | A day of the week between two dates |

The functions named `diary-` have the month first. If your Emacs has another `calendar-date-style`, say the
same in `agenda.diary_date_style`. The two others always have the year first.

These days are in the calendar, the year included, in the lists of days, in the queries and in
[Export Calendar](git-and-export.md#export-calendar). An entry with such a date is announced by the
[reminders](#reminders); a line `%%(…)` of its own is not. A computed date cannot be moved. Any other
function is not run: it is on no day, and [Notices](#notices) counts it.

**Holidays** are yours to declare, in [`agenda.holiday`](configuration.md#agenda-agenda): a fixed date, a day
of the week in a month, or a number of days from Easter. No reminder is given for them.

### Events of the system

With `calendar.system_events = true`, in **Preferences… > Calendar > Other calendars**, the calendar
also shows the events of the calendar application of your system, and so do Today, the list of a day and
Upcoming, above the entries of the day. Your own views have them in the blocks with `agenda`: under
their day with `group_by = "day"`, else at the top with their date. The month and the hours have them
too; the year does not, as it counts your entries.

They are hatched and have an outline: they are not entries. A click shows the title, the time, the
place and the calendar. They cannot be selected in a list, moved, changed or opened in the editor, and no
command applies to them. **View > Show Other Calendars** hides them for a while, and is remembered;
**View > Refresh Calendars** reads them again. If something is missing, **View > Check the Calendars**
looks at each source and says what it finds, as marks and numbers only; **Copy the Report** copies that in
English, without a title, a name or an address.

The first time, turn the preference on in the packaged application. macOS then asks whether orgami may
have full access to your calendars: that is its name for reading them, and orgami changes nothing in
them. Choose to allow it, and the events appear. The question comes when you turn the preference on, not
when orgami starts; if it was not answered, a notice has the button **Ask for Access**.

If you refuse, nothing else changes. To allow it later, open **System Settings > Privacy & Security >
Calendars** and give orgami full access. If the events do not appear by themselves then, start orgami
again.

#### Calendar files

On Linux and Windows, and on macOS without the calendar of the system or beside it, point orgami at files
in the format iCalendar (`.ics`), for example those that a synchronisation tool such as vdirsyncer keeps:

```toml
[calendar]
ics = ["~/calendars/home", "~/work.ics"]
```

- A folder stands for the `.ics` files directly in it, not for those of its folders: name each of them.
- orgami looks for changes every two seconds, and never writes to these files.
- It fetches nothing: an address such as `https://…` is refused. Let another program download the file.
- A calendar has the name that its file gives, else that of the file. In a folder with one file for each
  event, it has the name of the folder. `calendar.system_calendars` selects by these names.
- The file of **Export Calendar** is left out: its events are your entries.
- An event that the system and a file both have is shown once, unless `calendar.merge_duplicates` is false.
- A notice names the files that cannot be read. Under the preference, a line counts the events whose
  repeats or time zone orgami does not understand: see [Limitations](limitations.md).

The events are never written: not into your files, the calendar export, the log or the diagnostics.

## The note editor

It edits the Org text itself: an entry with what is under it, the text of one entry, or a whole file. In the
Journal layout, a page is [written in its place](#reading-and-editing-a-page) instead, without the buttons
**Save** and **Close**.

Titles, dates, links, lists, tables and code have their styles. Drawers are folded at first.

- **Save** with `Cmd-S`. The text is also saved when you go to another application, and when you leave
  the editor. `editor.save_on_focus_loss = false` ends the first, and `editor.autosave_seconds` also saves some
  seconds after the last change. Under a dry run it is never saved by itself.
- **Close** or Escape goes back to where you were. With the Vim keys, Escape belongs to the editor.
- **If the text cannot be saved**, the message gives the line. Your text stays in the editor.
- **If the file changed meanwhile**, you choose: keep both, compare, or give up your text.
- **Lists**: Enter goes on with the list, Tab and Shift-Tab change the level, `Cmd-Shift-U` checks a box.
  Shift-Enter makes a plain new line; that is the way out of a list. With
  `editor.enter_on_empty_item = "end-list"`, Enter in an empty item is another.
- **Tables**: Tab and Enter go from cell to cell and align the columns. The Format menu adds and removes
  rows and columns. Formulas are kept, never computed.

The [versions](versions.md) of a text are shown in its place, with **View > Show History** (`Cmd-Y`).

The properties that a state requires are not asked for when you change the state in this text.

**Preferences… > Editor** has what is off at first: line numbers, the line of the caret marked, a text of limited
width, closing brackets, a click that follows links, hidden stars. There too are the keys, the caret, the
colours, and what is folded when a text opens.

### Images

**Format > Show Images** shows the images of the text under the lines that link to them. The same command
hides them. `editor.inline_images` says whether they are shown at first; without it, the line
`#+STARTUP: inlineimages` of the file does.

- Shown are `png`, `jpg`, `jpeg` and `gif` files of your folders, without animation. An image from the web is
  not fetched.
- As in Org, only a link without a description is an image.
- A line `#+ATTR_ORG: :width 300` above it sets the width: in pixels, in percent of the text (`50%`) or as
  a fraction (`0.5`).

## Links

**Insert Link…** (`Cmd-L`) looks for an entry or a file by its title. **Open Link** (`Cmd-Shift-O`)
follows the link at the caret.

- A link to an entry or to a file of your folders opens it in orgami.
- **A link by name**, such as `[[Plan of the garden]]`, leads to what has this name in its own file, as in Org:
  a heading, a target or a `#+name:`. If nothing there has it, the link leads to the note with this title or
  this file name in the folders of `notes.roots`. Letter case does not matter. If several notes have the name,
  orgami opens one and says so.
- A link by name counts among the links to that note. If no note has the name, orgami offers **Create the
  Note**. A page shows such a link with its brackets, unless it has a description. Renaming a note does not
  change the links by name.
- **A link to a day** goes to this day, whether it has a note or not: to the Journal, or to the page of the
  day in the layouts without tabs. It names the day by its date, as `[[2027-02-03]]`, by the name or the file
  of its note, or by its heading in the date tree. If another note of yours has that name, the link leads to
  this note.
- A date in the text of a page goes to its day too, active or not, and a range to its first day. In the
  editor, **Open Link** does the same with the caret on a date.
- If a link names a file that does not exist in a folder of `notes.roots`, orgami offers **Create the Note**,
  which makes that file as **New Note…** does and opens it.
- Only `http`, `https` and `mailto` links leave orgami. The address that was opened is then shown under
  the text.
- An `attachment:` link leads to a file attached to the entry, as Org keeps them: in the folder of its
  property `DIR`, else in that of its ID under `attach.directory`.
- An attached file that is a document is opened by the system, and so are the extensions of
  `attach.open_extensions`; an attached Org file is opened in orgami. The documents are
  [a fixed list](configuration.md#moving-archiving-and-notes-refile-archive-attach-notes), and programs are never
  opened.
- Nothing else is opened, and the code in a link is never run.
- Abbreviations that `#+LINK:` lines of the same file define are followed, as in Emacs, unless they
  run a function.
- If no file has the name in the link, but one differs from it only by capitals or by the form of
  its accents, orgami opens that one and says so. If there are several, it opens none.

With `ids.link_with_id = true`, a link uses the ID of the entry, and the entry gets one if it has none.
Without it, orgami uses the title, as Org does. The inspector lists the places that link to the selected
entry, or to the file. A page of the Wiki, and that of an entry in the Journal, has them under **Links to here**.

**Mentions.** Below them, the inspector and the Wiki list the places that name the entry or the file without a link: whole words,
whatever their letter case, of at least three letters or digits. Words in a formula, in code or in a citation
are left out, as a link would break them. **Link** makes a link of the words. 20 places are shown
(`links.mentions_shown`), and the count stops at 1,000. `links.mentions = false` searches none. Where no link can be made, as in the log of an entry or in a file that cannot be
written, orgami says why.

**View > Map of the Links** draws your files as points and the links between them as lines, with a list of the
same files beside. Choose **All Files**, or the files at one, two or three links around the one that is
selected. The arrow keys go to the nearest point, and Enter or a double click opens the file. A line does not
say in which direction the link goes, and links between entries of one file are not shown.

## Notes and the note of the day

A note is an Org file in one of the folders of `notes.roots`. **New Note…** asks for a title and makes
the file. If you have declared kinds of notes with `notes.kind`, it also asks for the kind, which gives the
note its folder, its name and its first lines. **Link to a Note…** puts a link to a note in the text, and
can make the note. No existing file is ever replaced.

**View > Show Note of the Day** (`Cmd-6`), or **Note** above the calendar, shows the note of one day with the
agenda of that day beside it. In the Journal layout this is the tab [Journal](#journal), which has its own section. In
the others, write in it at once: if the day has no note, orgami makes it as soon as you type, or with **Create the
Note**. Looking at a day makes nothing.

- **Previous**, **Next** and **Go to Today** go from day to day, and a click in the small month goes to that
  day. What you typed is saved first. If it cannot be saved, orgami asks and stays.
- **Control-Tab** leaves the text for the agenda. What you select there is in the inspector, and
  the commands are then for that entry.
- Drag the line between the two, or use the arrow keys on it, to change their widths. The agenda has no
  room for dates and times when it is narrow. The width is forgotten when orgami quits.
- In a dry run, typing makes no note.
- Undo takes back what you typed. It does not take away the file that was made.

**Open Today's Note** goes to that page for today. The list of a day also shows the note of that day,
above the entries. With `notes.daily.mode = "off"` there is no page, no command and no mark.

**Add to the Note of the Day…** asks for a line and puts it in the note of today as a heading with the time.
In the Journal it goes to **Add an entry…** instead, for the day that is shown. A keyword typed first, such as
`TODO`, makes the heading a task.
**Add…** above the list of a day, or above the calendar, does the same for that day. The note is made
first if there is none.

A task that you write in the note of a day without a date is on no day, as in Emacs. With
`notes.daily.tasks = "schedule"`, the commands that make it a task also schedule it for the day of the
note: **Next State of Heading**, **Add to the Note of the Day…** and the sheet of a new entry. With `"show"`,
orgami lists it on that day as long as it is open and has no date, and writes
nothing: Emacs does not list it.

The week, the month and the year can have a note too: turn them on with `notes.weekly.mode`,
`notes.monthly.mode` and `notes.yearly.mode`. **Open This Week's Note** and the two commands after it open
them or make them, and so do the links with the note of a day. In the Journal layout they show the Journal by week,
month or year, where the note is made once you write in it. Weeks start on Monday and have their ISO
number. These notes are listed with the others.

To share your notes with org-roam or org-journal, see
[Notes that Emacs makes too](emacs.md#notes-that-emacs-makes-too).

In the Journal layout, the note of a day whose title is only its date is listed as **Journal of 12 January**, with
the year if it is another one. Its own page and its file keep their title.

If the folder of the notes does not exist, orgami asks before it makes it.

## Reports

A block of a view that has `sum` adds up a property, or the clocked time with `sum = "CLOCKSUM"`, for
each group. If the block has a `period`, its title offers other periods, for this session only.

**File > Copy Report** puts the totals on the clipboard. **File > Export Report…** saves them as a CSV
file. How times are shown, how long a day is in a duration such as `2d`, and what stands between the
columns of the file are in **Preferences… > Sync and export > Reports**. These commands are there while
such a view is in the preferences. An export never replaces an Org file, and is refused under a dry run.

## Reminders

With a `[[reminder]]` rule in the preferences, orgami tells you about an entry before its date. It does so
in its own window, while it runs: a message, and the number of reminders in the status bar. **View > Show
Reminders** lists them. Enter goes to the entry, Delete dismisses the reminder. The Org files are not
touched.

What fell due while orgami was closed, up to seven days back, is listed at the next start as missed.
`notifications.missed_days` sets another number of days.

With `notifications.snooze = ["10min", "1h", "1d"]`, the message and the list also have **Remind Me Again
In…**, as has the bell of each line. The reminder leaves the list, and comes back after that time as a new
one would, also if orgami was closed meanwhile. It does not come back if its date has changed or the entry is
done. Nothing of this is written in your files: orgami keeps two times and a number in its own `state.toml`.

With `notifications.quiet_hours = "22:00-07:00"`, no message and no notification comes in these hours. The
status bar and the list still have what is due, and what is left of it is announced when they end.

### Notifications of the system

Each reminder is also shown once as a notification of the system, unless you turn off **Show reminders as
notifications of the system too** in **Preferences… > Reminders > Notifications**. A click on it brings the
window to the front and goes to the entry; the reminder stays in the list until you dismiss it. More than
three at once are one notification, which opens the list (`notifications.most_at_once`). They go when you quit.
The same page can turn off their sound, or have them say only that something is due, without a title.

- **macOS on Apple Silicon**: macOS asks you first. orgami lets it ask only when you choose **Ask for
  Permission** in the message of the window, or turn the preference on. You can change your answer in
  System Settings > Notifications.
- **Windows, and Linux with a tray**: they are shown at the icon of orgami, so they need that
  [icon](#in-the-menu-bar-or-the-tray). For a minute after one, a double click on the icon goes to the
  entry too.
- **Elsewhere** there are none. The preference says why.

Without a rule, and during a dry run, there are none either.

## In the menu bar or the tray

While orgami runs, its item shows the agenda of today: what is not done yet, 15 entries at most. It is
in the menu bar of macOS, and in the tray (the notification area) of Windows and Linux. Choosing an
entry brings the window to the front and goes to the entry. **New Entry…** opens the capture sheet,
**Show orgami** the window. **Preferences… > Reminders > Menu bar** chooses which entries are there and
how many, or puts one of your views there instead. The item goes when you close the window or quit. To do
without it, turn off
**Show orgami in the menu bar** in **Preferences… > Reminders > Menu bar**; on Windows and Linux it is called
**Show orgami in the tray of the system**.

On Windows a click with the right button on the icon opens its menu, and Windows may put the icon among
those that are hidden, behind the arrow beside the clock. On Linux the desktop decides; one without a
tray, such as GNOME without an extension, has no icon.

On macOS you can also give a shortcut there that opens the capture sheet from any application, such as
`Ctrl-Alt-Cmd-N`. There is none at first. orgami cannot detect that another application uses the same
keys: if nothing happens, or both answer, choose others. The key is the one that has the letter on the
current keyboard layout; after a change of layout, start orgami again.

On Windows and Linux there is no such shortcut: the field cannot be filled in, and a value that
`preferences.toml` already has is kept and not used. **New Entry…** in the menu of the icon does the same.

If the system refuses one of the two, orgami says so once and works without it.

## Preferences

**File > Preferences…** (`Cmd-,`) opens a window with every setting of orgami. At the left are its categories,
from Files to Shortcuts, with their pages. At the right is the page, in sections. Each setting has its name, an
explanation and a control. The tip of the name gives the key in the
[file of the preferences](configuration.md) and the variable of Org that it stands for, if there is one.

- **A change applies at once**, and is written to the file. The few settings for which that is not so say
  "Applies at the next start": the language, the page on which orgami opens, and the shortcuts.
- **Use the default** is the button with the curved arrow at the end of a line. It is there only if the file sets
  the key, so it also marks what you have changed. It takes the key out of the file.
- **Search** (`Cmd-F`) looks in the names, the explanations, the choices, the titles of the pages, the keys and
  the variables of Org: `week`, `week_start` and `org-agenda-start-on-weekday` all find the first day of the week.
  Capital letters and accents do not count, and each word that you type must be there. What you have entered
  yourself is not searched. Enter opens the first result, at its place on its page. Down goes into the list.
  Escape goes back to the page where you were.
- **Changed settings only**, the button beside the search, leaves only what the file sets, in the pages and in the
  results.
- **A value that is refused** is not written: the line says why, and keeps what you typed.

You can edit the file by hand while the window is open: the window follows. If the file has an error, the window
shows where it is in place of the pages, and changes nothing until the file is corrected. The Org files are
read-only meanwhile.

## Notices

**View > Show Notices**, or a click on their number in the status bar, lists what deserves a look:
refused changes, files that cannot be read or changed, problems of the preferences, and findings in the
files such as unknown tags, duplicate identifiers or words that look like states. Each kind has an
explanation. Enter goes to the place.

## With the keyboard and a screen reader

- The lists, the calendar, the inspector and the sheets can be used without a pointer.
- The menu of the selected entry opens with Shift-F10, or with the menu key of keyboards that have one.
- In the note editor Tab belongs to the text. Control-Tab leaves it.
- A screen reader is told the name and the content of the fields, the place in a list, the lines of the
  note editor, why an entry cannot be moved, and the overdue dates in words.

## Not in this version yet

- Dragging a selected text in the note editor. Cut and paste.
- Images in the `webp` format, and animated ones.
- Emptying the trash: see [Backups, undo and recovery](backups-undo-recovery.md#the-trash).
