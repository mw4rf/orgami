# Using the window

This page goes through the window part by part. All commands are in the menus and in the Command
Palette (`Cmd-K`), which also says why a command is not available. Their shortcuts are in
[Keyboard](keyboard.md).

## Lists, files and the inspector

- **The sidebar** has your views, your files, your notes, the categories and the tags.
- **A list** shows entries. Click an entry to see it in the inspector, on the other side.
- **A file** is shown as an outline that you can fold.
- **Search** (`Cmd-F`) takes words and [filters](configuration.md#queries). A search can be saved as a
  view.
- **The Command Palette** (`Cmd-K`) also goes to a view, a file or an entry by its name: see
  [Going somewhere by its name](#going-somewhere-by-its-name).
- **The inspector** changes the state, the priority, the tags, the dates and the properties. It also
  shows the records and clock times of the entry, and what links to it.

If a state needs values that the entry does not have (`requires` in the preferences), a sheet asks for
them, and shows the lines to be written. Giving up writes nothing.

Enter, a double click or `Cmd-E` opens an entry, with the entries under it, in the
[note editor](#the-note-editor).

**Dates** can be typed: `2026-12-02`, `today`, `fri`, `15`, `+3d`, `14:00`, `14:00-15:30`, or a day and
a time together. `++2d` counts from the date that the entry has. What orgami does not understand is
refused, never guessed.

**Moving entries.** The Entry menu has **Refile…** (under another heading), **Archive**, **Move Up**,
**Move Down**, **Promote**, **Demote** and **Delete Entry…**. Each takes along what is under the entry.
Refile offers the headings of `refile.targets`; without this key, the top headings of the same file.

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

## Layouts

A layout says how the window is arranged. It moves things and takes nothing away: the lists, the
calendar, the note editor and the sheets are the same in each.

| Layout | For | What you see |
|---|---|---|
| **Three Panes** | Everything at hand | The sidebar, the page and the inspector side by side. The layout at first |
| **Focus** | Reading and writing | One column in the middle of the window. A calendar with hours or weeks takes the whole width |
| **Planner** | Planning a day | The calendar, and beside it the open tasks that have no date yet, to be dragged onto it |
| **Strip** | orgami beside another application | A narrow window at the edge of the screen |

Choose one in **View > Layout**, in the Command Palette (type `layout`), or in **Preferences… >
Interface**. The window changes at once and stays on the page that it shows, and the next start has the
same layout. The preference is [`ui.layout`](configuration.md).

**Drawers.** In Focus, Planner and Strip, the sidebar and the inspector are not beside the page but over
it, when you ask for them. The two buttons at the ends of the header open them, and so do
**View > Show or Hide Sidebar** (`Cmd-Alt-S`) and **Show or Hide Inspector** (`Cmd-Alt-I`). One is open at
a time. Escape, a click beside the drawer, or the same button closes it, and the keyboard is back where
it was. Choosing something in the sidebar closes it too. The inspector stays open while you change an
entry. In the strip a drawer takes the whole width of the window.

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
| Show Day, Show Three Days, Show Week | The hours, and above them the deadlines and what has no time |
| Show Month | Six weeks |
| Show Year | Twelve months, darker where there is more. A click opens the day |
| Show List | A continuous list, day by day |

All of them share one date. **Previous**, **Next** and **Go to Today** move it, and so does the small
month in the sidebar. **Show Last List** goes back to the list that you left.

- **Move an entry**: drag it to another time or day. Times go by 15 minutes, or by 5 with `Alt`.
- **Change its length**: drag its end.
- **Make one**: draw on an empty place, or double-click. The sheet of a new entry opens with that date.
  With the keyboard, `Shift-Down` draws a range among the hours. Enter opens the sheet.
- **Escape** gives up. An entry that cannot be moved says why.

Only the date that is written can be moved, not its repeats. The colours follow the category, the state
or the tag, as `agenda.color_by` says. **View > Closed Entries in the Calendar** also shows what is
finished, on the day it was closed.

A dot in the small month marks each day that has something in the calendar. The dots follow the filter of
the sidebar and the closed entries.

Except in the year, the line above the calendar is the note of the day you are on: its first words, and a
button that opens it or makes it. If you have notes of periods, the line also has a link to the note of the
week, in the month to that of the month, and in the year to that of the year. The day has all three when
there is room. Closing a note goes back to the calendar.

The next start shows the last view again.

### Events of the system

With `calendar.system_events = true`, in **Preferences… > Agenda and views**, the calendar also shows the
events of the calendar application of your system, and so do Today, the list of a day and
Upcoming, above the entries of the day. Your own views have them in the blocks with `agenda`: under
their day with `group_by = "day"`, else at the top with their date. The month and the hours have them
too; the year does not, as it counts your entries.

They are hatched and have an outline: they are not entries. A click shows the title, the time, the
place and the calendar. They cannot be selected in a list, moved, changed or opened in the editor, and no
command applies to them. **View > Show System Events** hides them for a while, and is remembered.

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
system_events = true
ics = ["~/calendars/home", "~/work.ics"]
```

- A folder stands for the `.ics` files directly in it, not for those of its folders: name each of them.
- orgami looks for changes every two seconds, and never writes to these files.
- It fetches nothing: an address such as `https://…` is refused. Let another program download the file.
- A calendar has the name that its file gives, else that of the file. In a folder with one file for each
  event, it has the name of the folder. `calendar.system_calendars` selects by these names.
- The file of **Export Calendar** is left out: its events are your entries.
- The same calendar in the system and in a file is shown twice. Choose one, or select by name.
- A notice names the files that cannot be read. Under the preference, a line counts the events whose
  repeats or time zone orgami does not understand: see [Limitations](limitations.md).

The events are never written: not into your files, the calendar export, the log or the diagnostics.

## The note editor

It edits the Org text itself: an entry with what is under it, the text of one entry, or a whole file.
Titles, dates, links, lists, tables and code have their styles. Drawers are folded at first.

- **Save** with `Cmd-S`. The text is also saved when you go to another application, and when you leave
  the editor. Under a dry run it is never saved by itself.
- **Close** or Escape goes back to where you were. With the Vim keys, Escape belongs to the editor.
- **If the text cannot be saved**, the message gives the line. Your text stays in the editor.
- **If the file changed meanwhile**, you choose: keep both, compare, or give up your text.
- **Lists**: Enter goes on with the list, Tab and Shift-Tab change the level, `Cmd-Shift-U` checks a box.
  Shift-Enter makes a plain new line; that is the way out of a list.
- **Tables**: Tab and Enter go from cell to cell and align the columns. The Format menu adds and removes
  rows and columns. Formulas are kept, never computed.

The properties that a state requires are not asked for when you change the state in this text.

## Links

**Insert Link…** (`Cmd-L`) looks for an entry or a file by its title. **Open Link** (`Cmd-Shift-O`)
follows the link at the caret.

- A link to an entry or to a file of your folders opens it in orgami.
- Only `http`, `https` and `mailto` links leave orgami. The address that was opened is then shown under
  the text.
- Nothing else is opened, and the code in a link is never run.
- Abbreviations that `#+LINK:` lines of the same file define are followed, as in Emacs, unless they
  run a function.
- If no file has the name in the link, but one differs from it only by capitals or by the form of
  its accents, orgami opens that one and says so. If there are several, it opens none.

With `ids.link_with_id = true`, a link uses the ID of the entry, and the entry gets one if it has none.
Without it, orgami uses the title, as Org does. The inspector lists the places that link to the selected
entry, or to the file.

## Notes and the note of the day

A note is an Org file in one of the folders of `notes.roots`. **New Note…** asks for a title and makes
the file. If you have declared kinds of notes with `notes.kind`, it also asks for the kind, which gives the
note its folder, its name and its first lines. **Link to a Note…** puts a link to a note in the text, and can make the note. No existing file
is ever replaced.

**Open Today's Note** opens the note of the day, or makes it. The list of a day shows the note of that
day above the entries, unless `notes.daily.mode` is `"off"`.

**Add to Today's Note…** asks for a line and puts it in the note of the day as a heading with the time.
**Add…** above the list of a day, or above the calendar, does the same for that day. The note is made
first if there is none.

A task that you write in the note of a day without a date is on no day, as in Emacs. With
`notes.daily.tasks = "schedule"`, the commands that make it a task also schedule it for the day of the
note. With `"show"`, orgami lists it on that day as long as it is open and has no date, and writes
nothing: Emacs does not list it.

The week, the month and the year can have a note too: turn them on with `notes.weekly.mode`,
`notes.monthly.mode` and `notes.yearly.mode`. **Open This Week's Note** and the two commands after it open
them or make them, and so do the links under the note of a day. Weeks start on Monday and have their ISO
number. These notes are listed with the others.

To share your notes with org-roam or org-journal, see
[Notes that Emacs makes too](emacs.md#notes-that-emacs-makes-too).

If the folder of the notes does not exist, orgami asks before it makes it.

## Reports

A block of a view that has `sum` adds up a property, or the clocked time with `sum = "CLOCKSUM"`, for
each group. If the block has a `period`, its title offers other periods, for this session only.

**File > Copy Report** puts the totals on the clipboard. **File > Export Report…** saves them as a CSV
file. These commands are there while such a view is in the preferences. An export never replaces an Org
file, and is refused under a dry run.

## Reminders

With a `[[reminder]]` rule in the preferences, orgami tells you about an entry before its date. It does so
in its own window, while it runs: a message, and the number of reminders in the status bar. **View > Show
Reminders** lists them. Enter goes to the entry, Delete dismisses the reminder. The Org files are not
touched.

What fell due while orgami was closed, up to seven days back, is listed at the next start as missed.

### Notifications of the system

Each reminder is also shown once as a notification of the system, unless you turn off **Show reminders as
notifications of the system too** in **Preferences… > Reminders and exchange**. A click on it brings the
window to the front and goes to the entry; the reminder stays in the list until you dismiss it. More than
three at once are one notification, which opens the list. They go when you quit.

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
**Show orgami** the window. The item goes when you close the window or quit. To do without it, turn off
**Show orgami in the menu bar** in **Preferences… > Interface**; on Windows and Linux it is called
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
- Notifications of the system.
