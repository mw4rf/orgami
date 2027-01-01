# Changelog

## Unreleased

orgami has a new window: a journal, an agenda and a wiki under three tabs. The former window stays, as the
layout Three Panes. No command writes anything else in your files than before.

It also shows the history of your notes and, with git, exchanges your files between two computers by itself.
**If you already have `git.enabled = true`, something changes with this update:** orgami now makes versions by
itself, and receives and sends them by itself. Before, it did so only when you used Sync. To keep that, set:

```toml
[git]
commit = "manual"
sync = "manual"
```

With `git.enabled = false`, the default, no version is made and nothing is exchanged, as before.

There are also about 200 new settings, and a new window to find them. Each of them keeps what orgami did before
until you change it, but for `git.commit` and `git.sync`, which are `"auto"` at first.

### What is new

- **The Journal layout.** One page at a time under three tabs: the journal of a day with its lines and its note,
  the agenda, and a wiki of the notes. It is the layout at first (`ui.layout = "journal"`).
- **A day in the Journal.** The day is listed in parts: its hours, what is to do, late, near its deadline, under way
  and done, the habits, and parts of your own (`ui.journal`).
  - The note is written beside it. A heading with a state has its box, `[[` offers notes, headings and days, buttons
    above the text make a task, a box or a link, and **Add an entry…** adds a line with the time.
  - A line opens in its place, with its text, its boxes and what can be done with it. **To Today** schedules for today
    what is late, in one change.
  - Open tasks left in the notes of the last 30 days are listed, and **Carry Over** moves them to the note of today.
    Nothing moves by itself (`notes.daily.carry_over`).
  - The schedule can be shown as hours, where a task is dropped to give it a time.
  - Values that you fill in each day, such as how you slept, stand above the note as Org properties
    (`notes.daily.properties`).
  - Under the note are the links to the day, the places that name its date, and the notes of the same day of earlier
    years.
- **Weeks, months, years and all days.** A week, a month and a year have their figures, the totals of the properties
  of their days, their note, and the notes of their days. **All** shows every day one under another, and the search
  has the kind Journal.
- **From day to day.** **Go to Date…** understands `tomorrow` or `+3d`, a small month opens beside the week, and
  **Back** and **Forward** return to what you saw before. A click on a date in a page goes to that day.
- **Pages.** An entry or a note is shown as a text to read, whose boxes can be checked and whose links can be
  followed. It is written where it is read: a click in the text puts the caret there, and the page saves by
  itself. What is written is the Org text, and the file keeps its lines.
- **The week by lines.** A line for each day, with the hours from left to right, and under it a panel with the
  text, the tasks and the linked pages of what is selected, and a button that goes from these pages to the Wiki.
- **The month** opens a day in place, with its lines in the parts of the Journal, its note and the linked pages. An
  entry of several days is one bar. The panel under the week lists the day in the same way.
- **Wiki.** The notes with a field to find one, and the page of one with what links to it and what mentions it.
  Previous and Next go through the notes that were read. A note of a day that has only its date for a title is
  listed as "Journal of 12 January".
- **Links by name.** `[[Plan of the garden]]` leads to the note with this title or file name when nothing has the
  name in its own file. Renaming a note does not change such links.
- **Notes that do not exist yet.** Following a link to one offers to create it.
- **Search page.** The results by day with a preview, whose pencil opens the result ready to be written, and the
  kinds of results to choose from. A tag can be typed as `:garden:`
  and a period in words, such as `next week`.
- **Versions by themselves.** With `git.enabled`, a version is made when your files have been quiet for five minutes,
  at the start and when you quit. Versions are received and sent at the start, every fifteen minutes and after each
  new one. The status bar says where they stand. See [Versions](docs/versions.md).
- **The history of a note.** Show History (`Cmd-Y`) shows a note as it was, from git and from the backups, with what
  was added, removed and changed marked. A whole note, an entry or a passage can be brought back, and undone. Without
  git it has the backups.
- **The history of an entry**, in the inspector, and the age of the text, in the margin.
- **Changes.** A page with the notes that changed since the last exchange, today or in another period; a mark on
  those that another computer changed; and a list of what changed on a day, in the Journal (`ui.journal.linked`).
- **Deleted Notes…** makes a note again that git still has. The search page has the kind **Past**, for words in old
  versions.
- **Mark This Version…** gives a name to the folder as it is now.
- **Two computers that changed the same note.** Their versions are joined entry by entry. Only where both changed
  the same entry do you choose: mine, theirs or both. No mark of a conflict is written in a file.
- **Other calendars.** The reminders of macOS, and calendars by their address, can be shown beside your entries, as the
  events of macOS and calendar files are. They are only read, and off at first. See
  [Other calendars](docs/calendars.md).
  - A panel lists every calendar with a box to show or hide it: in the sidebar, in the header and with **Calendars…**
  - The reminders of macOS are in the calendar, in the lists and in the Journal, and the page System Reminders has all
    that are not done.
  - The last copy of a calendar by address is shown without a network.
  - An event or a reminder that several calendars hold is shown once, with the names of all of them
    (`calendar.merge_duplicates`).
  - A click on an event also shows its notes, its address and its account.
  - **Check the Calendars** says what works and what does not, in a report without any title, name or address.
- **Git that is easier to set up.** Check the Connection says what an exchange lacks, and Create a Repository Here…
  makes a first repository. orgami finds git and the agent of ssh as your terminal does, and the questions of ssh come
  in the window. Nothing that you type there is kept.
- **Colours.** Five palettes, each light and dark, and those that you write yourself in the folder `themes`
  (`ui.palette`).
- **An icon.** A bird of folded paper: in the Finder and the Dock on macOS, and on Windows and Linux in the menu of
  the system, on the windows and in the tray.
- **The menus in the window.** On macOS they can be in the window as on Windows and Linux, instead of the top of the
  screen (`ui.menu.in_window`, off at first). On every system, those of the window are a bar in the style of orgami,
  or a single button at the right that opens all of them (`ui.menu.form`). See [The menus](docs/using.md#the-menus).
- **The settings file.** **File > Export Settings…** writes all your settings into one text file, and **File >
  Import Settings…** reads it on another computer: the preferences as you wrote them, your palettes, your
  stylesheet, the pinned files and the arrangement of the window. Before anything changes, orgami shows which settings
  would, and asks where a folder is that has another place there. **Restore Settings Before Last Import** takes it
  back. No Org file is in it or is touched by it. It names your folders and the addresses of your calendars: keep it to
  yourself. In a terminal there is `./og settings`. See [The settings file](docs/settings-file.md).
- **Preferences.** A new window: fourteen categories, an explanation under every setting, a search by name, by key
  or by the Org variable, a button at each setting that brings its default back, and "Changed settings only".
  Every key of `preferences.toml` has a field there. See [Preferences](docs/using.md#preferences).

New settings, by area. [Configuration](docs/configuration.md) has all of them:

- **Text and dates.** The fonts of the window, the pages, the editor and code, and the space between lines
  (`ui.fonts`); how dates are shown, and the hours on 12 or 24 (`dates`).
- **Window.** The first page, the tabs, the buttons of the views, what the line at the bottom says; the side of the
  sidebar and what its small month marks; the sections of the inspector; the parts of a day in the Journal.
- **Lists, search and capture.** How a finished task looks, what a row shows, what a click does, the order of a
  list (`lists`); the group and the kind of a new search (`search`); the first template, state and tags of a new
  entry, and what happens after it (`capture`).
- **Org text.** Where a moved or archived entry goes and what an archived one keeps (`refile`, `archive`), more
  of what Org records (`log`), clocks (`clock`), and durations in days of your own length (`durations`).
- **Calendar.** The first day of the view of a week, its number of days, the hours that are open, the size of an
  hour, the numbers of the weeks, how many entries a day of the month has, what a click and a drag do and in
  steps of how many minutes (`calendar.gestures`). The weekend can be shaded or left out.
- **Other calendars.** The reminders of the system (`calendar.system_reminders`, `calendar.reminders`), the calendars by
  address (`calendar.subscription`), and the same item once (`calendar.merge_duplicates`).
- **Agenda.** How long late tasks stay, repeats to come, entries without a time first or last, what the colours
  of the calendar stand for (`agenda.color_by`).
- **Note editor.** Line numbers, the line of the caret, the width of the text, wrapping, the caret, brackets that
  close themselves, saving after some seconds, clicks that follow links (`editor`); what the pages and the
  mentions show (`ui.page`, `links`).
- **Reminders, menu bar, Git and exports.** The sound, the title and the number of notifications
  (`notifications`); what the menu bar lists (`menu_bar`); Sync without its pull or its push; the dates and the
  categories of the exported calendar (`ical`); the separator of the CSV files (`report`).
- **Every day.** Quiet hours without reminders, and a reminder that comes back later (`notifications`); one-click
  days where a date is chosen (`dates.shortcuts`); capitals and accents in a search (`search`); an alarm and
  the text of the entries in the exported calendar (`ical`); the states that a clock gives when it starts and
  stops, and a question when you quit with one running (`clock`); the recent headings kept after quitting
  (`refile.remember_recent`).

### Changed

- The window opens on the journal of today, in the Journal layout. **View > Layout > Three Panes**, or
  `ui.layout = "panes"`, brings the former window back, with its colours and its note editor.
- On Windows and Linux, the row of the menus has the colours and the letters of the window.
- With `git.enabled`, versions are made and exchanged by themselves, unless `git.commit` and `git.sync` are
  `"manual"`.
- Quitting makes a last version and can take up to eight seconds longer, while it is sent (`git.quit_seconds`). `0`
  sends nothing when you quit.
- A link by name that led nowhere can now lead to a note, in every layout, and counts among the links to it.
- A change of your own style sheet (`ui.user_stylesheet`) shows at once, without a restart.
- **View > Zoom In**, **Zoom Out** and **Reset Zoom** change the size of the hours of the calendar, in every
  layout, and the size is kept.

### Corrected

- With the sidebar at the right, dragging its edge made it wider when it should have become narrower, and the
  other way round.
- In the small month, a click on a day of the month before or after went to another date than that of the day.

## 1.1.0

orgami becomes a notebook as well: a page for each day, notes in folders, files that can be renamed and moved
with their links, and more of Org's own agenda. Every new preference has the default of Org, or changes
nothing until you set it, but for what is listed under "Changed". It comes on top of everything of 1.0.0,
which was never given out by itself.

### What is new

- **Note of the day.** A page with the note of one day and the agenda of that day beside it (`Cmd-6`). Writing
  in it makes the note. The small month marks the days that have one. A task without a date in the note of a
  day can belong to that day (`notes.daily.tasks`).
- **Kinds of notes.** Each with its folder, its file name and its first lines (`notes.kind`).
- **Sidebar.** Notes in their folders, files that you pin, the ten opened last, an order by title, by file
  name, by last change or by creation, and the groups that you choose (`ui.sidebar`).
- **Files.** New Note Here, New Folder, Rename, Move to Folder, Move to Trash, Trash and Show in the File
  Manager. The links to a file and those in it follow it, wherever Emacs opens a link, and one Undo takes all
  of it back. A folder goes to the trash and comes back whole.
- **Dragging.** Files and folders onto a folder, entries onto a file (Refile to File), pinned files among
  themselves.
- **Links.** The places that name an entry or a file without a link, each with a button to link it; a map of
  the links; Go to… (`Cmd-P`) for a file, a note or an entry by its name.
- **Images and attachments.** Images under their line in the note editor, with their `:width`; `attachment:`
  links, and documents that the system opens (`attach.open_extensions`).
- **Time blocks.** A list beside the calendar, whose entries are dropped on an hour.
- **Habits**, with the graph of org-habit (`agenda.habit`).
- **Projects and tasks that wait.** The view Stuck Projects (`projects`), and tasks that wait for others or for
  their boxes, off by default (`todo.enforce_dependencies`, `todo.enforce_checkbox_dependencies`).
- **Anniversaries, computed dates and holidays.** Seven functions of the Emacs diary are read without running
  any code; holidays are declared in `agenda.holiday`.
- **Outline.** A filter by state, tag or text for the outline of a file (`Cmd-Shift-L`).
- **Tags and keywords.** Rename, merge or remove a tag, and rename a keyword, in all files as one step for
  Undo. Groups of tags are shown as a tree and searched as in Org. The filter of the sidebar takes all of
  several tags, any of them, or leaves some out.
- **Command line.** `./og apply` has `rename-file`, `trash-file`, `rename-tag`, `remove-tag`, `rename-keyword` and
  `toggle-ordered`; `./og fuzz` has the target `diary`.

### Changed

- orgami now renames, moves and puts away Org files, when you ask for it. It still deletes none: a file, or a
  whole folder, that you put away is in a trash of its own, which it never empties.
- Dates such as `%%(diary-float t 4 2)` were counted and shown on no day. Seven functions are now read, and
  their days are in the agenda, the calendar, the queries and the calendar export.
- A task with `STYLE: habit` is listed on today only, as in org-habit, and no longer on the days to come.
  `agenda.habit.only_for_today = false` brings that back.
- Open Today's Note goes to the page of the day. It no longer makes the note until you write.
- A file that orgami saves keeps the time at which it was first made, on macOS and Windows. It used to get the
  time of the save.
- What orgami cannot end by itself after a crash is told until you say, on the page of the problems, that you
  have checked it. It used to be told at every start for ever.
- Notes are in their folders in the sidebar, which also has the groups Pinned and Recent.
  `ui.sidebar.notes = "flat"` and `ui.sidebar.groups` bring the former sidebar back.
- Searching for a tag that is the parent of a group also finds the tags of the group, as in Org.
  `tags.group_search = false` ends that.
- The plain words `blocked`, `project` and `stuck` are now filters of the queries. Put them between quotes to
  search for them in the text.
- There is a fourth view, Stuck Projects. A view of yours with that name replaces it.
- An `attachment:` link, which did nothing, opens its file.
- In the calendar export, a plain date that stands after a computed one in the same entry gets a new
  identifier once. A calendar that has read the former file may show that event as a new one.

### Not in this version

- Undo after a restart, `#+SETUPFILE:`, formulas of tables, running code blocks, exporting to HTML or PDF,
  synchronising with an online calendar, dragging text in the editor, and automatic updates.
- Any other function of the Emacs diary.
- Emptying the trash from the window. Images in the `webp` format, and animated ones.

### Known limits

- Lines `#+INCLUDE:` and `#+SETUPFILE:`, links through an abbreviation, and links in files that cannot be
  written do not follow a file. They are named first.
- A link in a formula or in code that would not keep its form does not follow a file either; it is named too.
- The backups made before a file was renamed stay under its old name. A folder copied to another disk gets new
  times.
- On macOS, a file that the Finder was told to open with a program of its own is opened in that program,
  whatever its extension.
- Creating a file cannot be undone. Move it to the trash.
- Tags and keywords are not renamed in archives.
- The dragging, the map, the images and the page of the day were tested without a screen only.

## 1.0.0

The first version of orgami: calendar, tasks and notes on top of a folder of Emacs Org files. It is
made on macOS with Apple Silicon and built for Windows and Linux too, where nobody has used it on
a desktop yet (see `docs/installing.md`). The files stay plain `.org` files that Emacs and orgami can edit side by
side. orgami does not need Emacs, starts with the defaults of Org, and takes your keywords, tags,
properties, views and templates from its own preferences. In English and French.

### What it does

- **Files and safety.** Any Org file opens; what orgami does not understand is shown as text and
  kept as it is. A change touches only the lines it is about, is checked before it is written, and
  has a backup first. Changes made by other programs appear by themselves, and a file that changed
  meanwhile is never overwritten blindly. Undo and redo, a list of refused changes, comparison with
  a backup and its restoration, and a dry-run mode that shows every change and writes nothing.
- **Lists and agenda.** Today, upcoming entries, and your own views with filters, groups, sorting
  and columns; the outline of each file; search with a query language, and searches kept as views;
  a palette of all commands (`Cmd-K`), which also finds views, files and entries by name.
- **Calendar.** Day, three days, week, month, year and a continuous list. Entries are moved with
  the pointer or the keyboard, resized in the time grid, and created by drawing on an empty slot,
  also with the keyboard. The dots of the small month follow the filter.
  Deadlines have their warning period; repeats and closed entries can be seen.
  The events of the calendar of the system can be shown beside the entries, read-only
  (`calendar.system_events`, off by default; on macOS, in the packaged application). So can those of
  iCalendar files (`calendar.ics`), on every system.
- **Layouts.** Four ways to arrange the window (`ui.layout`, or View > Layout): three panes, one column
  to read and write, the calendar beside the tasks to plan, and a narrow window at the edge of the
  screen. Outside the three panes, the sidebar and the inspector open over the page.
- **Capture.** A sheet with your templates (`Cmd-N`) that shows the lines before they are written.
- **Inspector and several entries.** State, priority, tags, dates, properties and logbook of an
  entry; refile, archive, move, promote and delete. Most commands also take several entries, as one
  step for Undo. One command moves the unfinished entries of past days to today.
- **Note editor.** Org text with styles and folding, lists with checkboxes, and tables; key maps
  for macOS, Emacs and Vim. If the text also changed in the file, you compare and choose.
- **Links and notes.** Insert and follow links, with the abbreviations of `#+LINK:`. See
  what links to an entry or a file, create notes, and keep a daily note, shown above the list of
  its day and above the calendar. Weeks, months and years can have a note too, and a line is added
  to the note of a day in one gesture. The daily notes and notes of org-roam and org-journal can be
  shared with Emacs.
- **Properties and reports.** Properties with a type, as columns and fields; states that ask for
  the properties they require; clocking; totals by group and period, copied or exported as CSV.
- **Git synchronisation.** One command pulls, commits the files of the workspace and pushes, with
  the `git` of the system (2.26 or later). It never forces and never resolves a conflict for you.
- **Calendar export.** One command writes an iCalendar file for other calendar applications.
- **Reminders.** Shown in the window while orgami runs, with a list of those you missed, and as
  notifications of the system (`ui.notifications`): on macOS with Apple Silicon, and at the icon in the
  tray of Windows and Linux. The notifications have not been tried yet.
- **Menu bar.** An item with the agenda of today and a new entry, and a shortcut of your choice that
  opens the capture sheet from any application. Both can be turned off. The item is made for the tray
  of Windows and Linux too, where it has not been tried yet; the shortcut is for macOS only.
- **Preferences.** A window for the settings and one readable file, `preferences.toml`, that keeps
  your comments; light and dark themes; keyboard shortcuts of your own.
- **Command line.** Run from the source folder: `./og corpus` reports on a folder without changing
  it or showing its text; `./og apply` makes one change, as a dry run unless told to write.
- **Accessibility.** Everything can be done from the keyboard. Fields, choices and dates say what
  they hold to a screen reader, and texts and focus rings have enough contrast in both themes.
  It has not been tried with VoiceOver itself yet.

### Corrected with the layouts

These reach every layout, the three panes too.

- A hidden sidebar no longer takes what is dropped near the left edge of the window.
- The menu above the entries beside the calendar has no frame, like the other quiet buttons.
- A list that has the keyboard shows it, also when no entry is selected or when it is empty.
- The entries beside the calendar take a third of the page at first, and the width that you give them
  is remembered. So is that of the list beside the note of a day, which goes under the note in a
  narrow page.
- The choice of views leaves the header before the title is cut.
- The line of the present hour no longer crosses the title of an entry.

### Not in this version

- Undo after a restart. The backups remain.
- `#+SETUPFILE:` and diary expressions. They are kept as they are.
- Formulas of tables: they are neither computed nor changed.
- Running code blocks, exporting to HTML or PDF, and synchronising with an online calendar.
- Dragging text in the editor.
- Automatic updates.
- Signed packages for Linux and Windows. There are installers (`.deb`, `.rpm`, `.msi`) and an archive
  to unpack; nobody has installed them on a desktop yet.
- Several kinds of notes, each with its own template and folder.

### Known limits

- Cloud folders have not been examined yet. Keep a copy of your files elsewhere if you use one.
- If a file mixes both kinds of line ending (Unix and Windows), they are kept, but some changes are
  refused and a drawer with Windows endings may not be recognised.
- Lines of about 100,000 characters or more make the editor slow.
- A change of several hundred entries at once can take a few seconds.
- If orgami is stopped by force between two files of one command, the next start says which
  command it was, which files were changed and which were not. It does not finish or undo it.
  When an entry moves between files, its copy is written before the original is removed, so it
  may then be in both: the two files are named.
- Archives, files that are not valid UTF-8, and files over 4 MB are read-only. The preference
  `workspace.max_file_size_kb` moves that last limit.
- Creating a file cannot be undone: orgami never deletes an Org file.
