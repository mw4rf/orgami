# Changelog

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
