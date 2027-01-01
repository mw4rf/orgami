# The settings file

orgami can write all your settings into one file, and read that file on another computer. A second
computer is then set up like the first in one command, without going through the preferences again.

The file is a text in the format [TOML](https://toml.io), as `preferences.toml` is. Its name is
`orgami-settings.toml` unless you give it another. You can read it, compare it with an older one and
correct it in any text editor.

Three commands of the menu **File** are about it. They are also in **Preferences…**, on the page
**Settings file**: a button there closes the Preferences window, and the command goes on in the main window.

| Command | What it does |
|---|---|
| **Export Settings…** | Writes your settings to a file, at a place that you choose |
| **Import Settings…** | Reads such a file, shows what would change, and replaces your settings when you agree |
| **Restore Settings Before Last Import** | Puts back the settings that an import replaced. It is there once there was an import |

## What it holds

- **Your preferences**, as they are written in `preferences.toml`: with your comments, in your order, and
  with the keys that this version of orgami does not know.
- **Your palettes**, the files of the folder `themes`.
- **Your stylesheet**, the file that `ui.user_stylesheet` names.
- **The pinned files**, in their order: where they are, not what is in them. One in the folder of your files
  begins as that folder is written in the preferences; any other under your home folder begins with `~/`. The
  folders that you have opened in the sidebar are written in the same way.
- **The arrangement of the window**: its size, its panes and their widths, the groups and the orders of the
  sidebar, the zoom of the calendar, what is shown or hidden, and the parts of the Journal.

What you have not set is not in the file. An export leaves out a palette or a stylesheet that it cannot take,
such as one larger than 1 MB, and says so above the page.

## What it never holds

- An Org file, or anything that is written in one.
- The backups, the trash, the journal of what was changed, and the logs.
- A copy of a calendar that orgami gets from an address.
- What you opened last: the last page, the recent files and the recent places.
- The place of the window on the screen, as screens differ.
- What the system allowed orgami to do, such as to read your calendar or to show notifications. Each
  computer asks you again.

## Moving to another computer

1. **Bring your Org folder first.** Copy it, or clone its git repository. The settings file does not hold it.
2. On the first computer, choose **File > Export Settings…** and a place for the file. The line at the bottom
   of the window says what was written, in numbers.
3. **Carry the file** to the second computer: on a disk, or by any other way that you trust
   ([why](#keep-it-to-yourself)).
4. On the second computer, install orgami and choose **File > Import Settings…**. At a first start the same
   button is beside the one that opens a folder.
5. **Look at the review.** Nothing is changed yet. It shows:
   - where the file comes from: the version of orgami, the day and the system;
   - its parts, each with a box. Uncheck what you do not want: that part stays as it is on this computer;
   - how many settings change, and their titles as the Preferences window has them;
   - the folders of your files that are not on this computer, and how many other paths are not here;
   - what applies only when orgami is opened again.
6. **Choose the place of a missing folder**, with **Choose…** beside it. Every path under that folder follows:
   the git repository, the file of the calendar export, the location of the archives, the calendar files, the
   stylesheet and the pinned files. The folders that you have opened in the sidebar follow too, and are open
   there. Nothing else in your preferences changes. If the folder is at the same
   place on both computers, or at the same place under your home folder and written with `~/`, there is
   nothing to choose.
7. Press **Import**. **Cancel** and Escape leave everything as it was.

You can import while a folder is still missing: orgami then says that it does not find it, as it always does.
One case has to be settled first: a folder written for another kind of system, such as `C:\Users\me\org` on a
Mac. Choose its place before you import.

Each part that you import is **replaced as a whole**, not mixed with what was there. Only the palettes add up:
one with the same name is replaced, and your others stay.

## What applies when

| Part | When |
|---|---|
| Preferences, palettes, stylesheet | At once, as after a change that you make by hand. The language, the first page and the shortcuts apply at the next start, as always |
| Pinned files, arrangement of the window | When orgami is opened again. Until then the window stays as it is, and what you change in it does not replace what was imported |

## Taking an import back

Before an import writes anything, it keeps your settings as they are. To have them back, press **Undo** in the
message that follows the import, which stays until you close it, or choose **File > Restore Settings Before Last
Import** later, which says of which moment the settings are and asks before it puts them back. A restore can be
taken back too, with the same command.

The copies are in the folder `imports` of
[the folder of orgami](getting-started.md#where-orgami-keeps-its-own-files). The newest five are kept. Each one
is itself a settings file, so that you can import an older one with **Import Settings…**.

Two things a restore does not do:

- A palette or a stylesheet that the import added stays on the disk. It is no longer used.
- On a computer that had no preferences, `preferences.toml` is left as an empty file, and the folder that the
  import opened stays open until orgami is closed.

## Keep it to yourself

The settings file holds everything that your preferences name: your folders, your projects, your keywords, and
the addresses of your calendars. Such an address may carry a key, and whoever has it can read the calendar. Keep
the file as private as `preferences.toml`, delete it where you no longer need it, and do not put it in a public
place. The same goes for the copies in `imports`.

orgami never sends the file anywhere. It writes it where you say, and nothing more.

## What is checked

An import writes in the folder of orgami only. It writes **no Org file**, and nothing of the settings file is
run.

The file is checked before the review is shown. If anything in it is wrong, orgami refuses all of it, says why,
with the line and the column where it can, and changes nothing. The reasons:

- it cannot be read, or is larger than 8 MB;
- it is not text in UTF-8, or not TOML;
- it is not a settings file. A `preferences.toml` chosen by mistake is told as such;
- a newer orgami made it, in a format that this one does not know;
- a part of it is not of the right kind, such as a number where there should be a text;
- it has more than 100 palettes, or two with the same name;
- a palette or the stylesheet is larger than 1 MB;
- the name of a palette or of the stylesheet is not a plain file name that every system takes;
- the preferences in it have an error.

What this version does not know in the file is left out, and the review says how much that is.

**Preferences with errors are not exported either**, and no import replaces a `preferences.toml` that has
errors. Correct it first: the Preferences window shows where the errors are.

If another program changes `preferences.toml` between the review and **Import**, it is not replaced, and orgami
says so.

## From a terminal

With a checkout of the source code, `./og settings check`, `export` and `import` do the same and report in
numbers: see [Command line](command-line.md#og-settings-the-settings-in-one-file).

## What the file looks like

```toml
# orgami settings file. Write it with File > Export Settings, read it with File > Import Settings.

[orgami_settings]
format = 1
orgami = "1.1.0"
exported = "2027-01-01T10:15:00Z"
system = "macos"

[preferences]
text = '''
[workspace]
roots = ["~/org"]

[ui]
palette = "mine"
user_stylesheet = "own.css"
'''

[[palette]]
name = "mine"
text = '''
.root { -og-accent: #7a1f3d; }
'''

[stylesheet]
name = "own.css"
text = '''
.entry-title { -fx-font-weight: bold; }
'''

[places]
pinned = ["editor ~/org/notes/ideas.org"]

[arrangement.window]
width = 1280.0

[arrangement.sidebar]
shown = true
groups = ["section:VIEWS"]
```

You can edit it by hand. Only `[orgami_settings]` with its `format` is required. A part that you take out is not
imported, and stays as it is on the computer that reads the file. What stands between the two lines with `'''` is your
`preferences.toml`, a palette or your stylesheet, exactly as it is.

A text that cannot stand so, because it has `'''` in it or the line ends of Windows, is between `"""` instead. In
there, `\\` stands for one `\`, `\r` at the end of a line belongs to a line end of Windows, and `\"` is a
quotation mark. Keep them as they are where you do not change the line.

## Limits

- **The system asks again.** What it allowed orgami on one computer, such as the calendar or the notifications, has to
  be allowed on each.
- **What a system does not have stays without effect there**: a shortcut to capture from any application, or a font that
  is not installed.
- **The place of the window** is not carried. The size of the narrow window (`ui.layout = "strip"`) has an effect only
  on a computer where that layout was used before.
- **A path that the preferences do not write is not changed.** With `git.enabled = true` and no `git.repository`, for
  example, orgami uses the default of that key, wherever your folder is. Write the key before you export, or set it
  after the import.
- **A whole path in a key that counts from the folder of your files**, such as the folder of a kind of notes or the
  target of a capture template, does not follow a folder that you choose. Write such keys without the folder in front.
- **A path follows a folder by the way it is written.** If your preferences name the folder as `/Users/you/org` and
  another key as `~/org/orgami.ics`, that key does not follow the folder that you choose. Write both in the same way
  before you export, or set the key after the import. What orgami writes itself is written as the folder is.
- **In a path under a folder that you choose, `\` is read as a separator**, as on Windows, even if it is part of a name.
- **A stylesheet outside the folder of orgami**, named by its whole path, is written beside `preferences.toml` and named
  there, but only if nothing is at its old place on the second computer. If a file is there, orgami uses that one.
- **A palette that is a symbolic link** is replaced where the link leads.
- **Preferences with the line ends of Windows** keep them, and the settings file shows each as `\r`.
- **A folder that is written for another kind of system** must be given its place before the import.
- **Nothing is kept in step.** The file is a copy of one moment. Export again after you have changed your settings. Two
  computers exchange your notes, not your settings: see [Versions](versions.md).
- **An import takes whole parts.** For single settings of a file, edit the file before, or copy the lines that you want
  into your own `preferences.toml`.
- **There is no export without what is private.** To show your settings to somebody, copy the lines that you want to
  show.
