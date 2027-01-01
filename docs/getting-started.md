# Getting started

You need the application (on Windows and Linux, see [Installing](installing.md)) and a folder of Org
files. The files can be files that Emacs already
edits. This page assumes that you use the default settings of Org; if you do not, read
[Configuration](configuration.md) before you make changes.

## The first start

1. Open orgami. The window says "No folder yet". orgami does not look for files
   by itself: not in `~/org`, nor anywhere else.
2. Before you choose a folder, turn the dry run on. Choose **File > Preferences…** (`Cmd-,`),
   then the page **Safety > Backups and dry run**, and check **Dry run: show changes and write nothing**. The
   status bar then says "Dry run: nothing is written".
3. Choose **File > Choose Folder…** (`Cmd-O`) and pick your folder.
4. orgami reads the files and shows a first page: how many files and entries it found, words that
   look like task keywords but are not declared, and the tags in use. Nothing has been changed.
5. Click **Show My Entries**.

The folder is remembered. The next start opens it at once.

If you already use orgami on another computer, you need not set everything again: see
[Moving to another computer](#moving-to-another-computer).

## What is read

- Every file whose name ends in `.org`, in the folder and in the folders inside it.
- Archives, whose names end in `.org_archive`. They are read-only.
- Not the files and folders whose name starts with a dot.
- A file larger than 4096 KB is read, but cannot be changed in orgami.

The keys `include`, `exclude`, `archives` and `max_file_size_kb` of
[Configuration](configuration.md#folders-workspace) change these rules. orgami notices files that
you or another program add, change or remove: at once if the system tells it, and otherwise within
about two seconds.

## A first session under the dry run

Do what you would do on a normal day: mark a task done, give it a date, write a new entry. With the
dry run on, each change goes through the same checks as a real one. Then a sheet shows the lines
that would change, and the file is left alone. The sheet of a new entry shows the lines that it would
add before you confirm. Text that you type in a page is not saved by itself.

The dry run is about your Org files. The preferences are still written. Undo, Sync, Export Calendar
and Export Report refuse to run.

When you trust what you see, uncheck the dry run. It takes effect at once. Then read
[Using the window](using.md) for what each part of it does, beginning with its three tabs: Journal, Agenda and
Wiki.

## What is never done without being asked

- No Org file is written at the start, when a folder is opened, or when a file is read.
- No identifier (`:ID:`) is added, unless you set `ids.ensure`.
- Nothing is sorted, aligned or tidied outside the entry that you change.
- No Org file is renamed, moved or put away. When you ask for it, a file that you put away goes to a
  [trash](backups-undo-recovery.md#the-trash) that orgami never empties: orgami deletes no Org file.
- No network is used by orgami itself, unless you name a [calendar by its address](calendars.md#a-calendar-by-its-address): it is then fetched from there. With `git.enabled`, orgami starts git, by itself and by Sync (see [Versions](versions.md)), and a web or mail link that you open goes to
  your browser or mail program.

## Where orgami keeps its own files

Everything is in one folder:

| System | Folder |
|---|---|
| macOS | `~/Library/Application Support/orgami` |
| Windows | `%APPDATA%\orgami` |
| Linux | `$XDG_DATA_HOME/orgami`, or `~/.local/share/orgami` if that variable is not set |

| Inside | What it is |
|---|---|
| `preferences.toml` | Your preferences. It is made when the first setting is saved |
| `backups/` | Copies of your files as they were before each change |
| `journal/` | What was changed, with the text of the changes |
| `trash/` | The files that you moved to the trash, whole |
| `calendars/` | The last copy of each [calendar by address](calendars.md#what-is-kept-on-the-disk). It goes with the subscription, and can be fetched again |
| `state.toml` | The size of the window and of its parts, the zoom of the calendar, what was shown last, and which exchanges with another machine have notes that you have not opened yet. It can be deleted: the window is then as at first |
| `places.toml` | The files that you pinned, and those that you opened last |
| `themes/` | The palettes that you wrote, if there are any |
| `imports/` | Your settings as they were before each of the last five imports, if there were any |
| `logs/` | What the application did, without any text of your files |

`backups/`, `journal/` and `trash/` hold text of your files. Treat them as you treat the files. `calendars/` holds the
text of those calendars, and `preferences.toml` their addresses, which often have a key in them.

[The window **Preferences…**](using.md#preferences) edits `preferences.toml`, and so can any text editor: orgami
reads the file again when it changes. The language, the first page and the shortcuts change at the next start,
the rest at once.

If the file has an error, orgami does not touch it and says on which line the error is. Until it is
corrected, the Org files are read-only.

## Moving to another computer

Copy your Org folder, or clone its git repository. Then carry your settings in one file: **File > Export
Settings…** on the first computer, **File > Import Settings…** on the second, where the first start offers it
too. Before anything changes, orgami shows what would, and asks where a folder is if it is not at the same
place. The steps are in [The settings file](settings-file.md#moving-to-another-computer).

## How to go back

Your files are ordinary Org files at every moment, so there is nothing to export.

- To stop using orgami, quit it and go on with Emacs.
- To undo a change of this session, use **Edit > Undo** (`Cmd-Z`).
- To get an older text back, use **View > Show Backups**:
  [Backups, undo and recovery](backups-undo-recovery.md).
- To remove every trace, delete the application and the folder named above. That deletes the
  backups too, and what is in the trash.

## Not in this version yet

- The first page names words that look like keywords; it cannot declare them for you. Add them in
  the preferences.
- orgami does not update itself. Get a new version where you got this one.
