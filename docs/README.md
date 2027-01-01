# orgami: user documentation

orgami is a desktop application for tasks, dates and notes kept in Emacs Org-mode files. The
files stay plain `.org` files in your own folder. Nothing is imported or moved, and there is no
database to keep in step with them.

- It reads a folder of Org files and shows them as lists, outlines and a calendar.
- It edits entries and their text, and adds new ones.
- It keeps notes too: one for each day if you like, in folders, with links between them.
- It changes a file only when you ask for a change, and only the lines that change concerns.
- It keeps a copy of a file before each change it makes to it.
- It is made to work beside Emacs, on the same files, at the same time.
- Without settings, it behaves like a new installation of Org.
- Everything beyond that is declared in one text file, `preferences.toml`.

These pages describe version 1.1.0, for macOS on Apple Silicon. On Windows and Linux it is
[a trial](installing.md). What a page touches on and this
version does not have is at the end of that page, under "Not in this version yet"; the whole list is
in [Limitations](limitations.md#not-in-this-version-yet). The interface is in English and in French;
these pages use the English names. Pictures are to come.

| Page | What it answers |
|---|---|
| [Getting started](getting-started.md) | The first start, step by step, and how to go back |
| [Installing on Windows and Linux](installing.md) | What to unpack and what to start |
| [Using the window](using.md) | Journal, agenda, wiki, search, layouts, colours, sidebar, files, tags, calendar, note editor, links, notes, reports, reminders |
| [Other calendars](calendars.md) | The calendar and the reminders of the system, calendars by address, calendar files, and how to check them |
| [Configuration](configuration.md) | Every key of the preferences, and the Org variables they stand for |
| [The settings file](settings-file.md) | All your settings in one file, to set up another computer |
| [Adapting orgami](adapting.md) | One complete example, from a way of working to the preferences |
| [Living with Emacs](emacs.md) | Emacs and orgami on the same files, and where the two differ |
| [Safety](safety.md) | What is checked before a file is written, and what a refusal means |
| [Backups, undo and recovery](backups-undo-recovery.md) | How to get an earlier text or a file back |
| [Versions](versions.md) | The history of a note, what changed, bringing something back, two computers |
| [Git and calendar export](git-and-export.md) | The commands Sync and Export Calendar |
| [Keyboard](keyboard.md) | Commands, shortcuts, and the keys of lists, calendar and editor |
| [Command line](command-line.md) | What a source checkout offers in a terminal |
| [Limitations](limitations.md) | What orgami does not do, and the risks that remain |
