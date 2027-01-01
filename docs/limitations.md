# Limitations

What orgami does not do, on purpose or not yet, and the risks that you should know.

## On purpose

- **No code is run.** orgami does not run Emacs Lisp, source blocks, macros, or the formulas of
  tables. Of the dates that Emacs computes, such as `<%%(diary-float t 1 1)>`, seven functions are
  read without running anything: `diary-anniversary`, `diary-block`, `diary-cyclic`, `diary-date`,
  `diary-float`, `org-anniversary` and `org-class`. A date that uses any other function, or that has
  code among its arguments, is on no day.
- **Nothing is exported to HTML or PDF.** Use Emacs.
- **`#+SETUPFILE:` is not followed.** The settings in such a file are not seen. Put them in the
  preferences or in the Org file.
- **No tidying.** There is no command to sort entries, align all tags or indent a file again. Each
  would change text that you did not touch.
- **No Org file is ever deleted**, not even by an undo. orgami renames, moves and puts away files when you
  ask for it. What you put away is in its [trash](backups-undo-recovery.md#the-trash), which it never
  empties.
- **Some links do not follow a file** that is renamed or moved: `#+INCLUDE:` and `#+SETUPFILE:` lines,
  links through an abbreviation of `#+LINK:` and those in such a line, the few that cannot have the new
  path where they are written, such as in a property `CUSTOM_ID`, and those in files that cannot be
  written. In a line of text, a path in code (`src_sh{…}`, `call_…(…)`), in a formula, an export snippet, a
  citation or an expression of the diary follows only if nothing else there changes: not to a name with a
  blank if it has no brackets, nor to one with a `}`, a `$` or an `@@` that would end the place. orgami names the files before it goes on. All others follow wherever Emacs opens them, in
  properties, keyword lines and comments too. In code, in examples and in the lines `#+ATTR_…:` and
  `#+NAME:` of an element, Emacs opens no link: there, nothing changes and nothing is said.
- **A computed date cannot be moved.** Change it in the text.
- **Archives are read-only** and left out of the agenda. Only the command Archive adds to them.
- **One orgami writes at a time.** A second one can read.

## Known limits

- The day names in dates are written in English only. See
  [day names](configuration.md#written-text-format-durations-ids-startup).
- Files that are not in UTF-8, or larger than 4 MB, are read-only. `workspace.max_file_size_kb` moves the
  second limit.
- A file with `#+STARTUP: odd` can be read; changes that would add or move a heading there are
  refused.
- Some texts written in an unusual way are refused rather than changed. See
  [Living with Emacs](emacs.md#where-orgami-does-something-else).
- Undo is forgotten when orgami quits. See
  [Backups, undo and recovery](backups-undo-recovery.md).
- Creating a file cannot be undone: orgami never deletes an Org file. Move it to the trash instead.
- A note of a day that was made for what you typed, for a property or for **Carry Over** stays when you undo, as
  its template made it. So does a folder that was made for it.
- On the page of a day without a note, the first character makes the note. An input method that composes its text,
  as for Japanese, does not work on that pale page itself: click in it first, then type.
- In **All**, the days one under another do not show the images that their text links to.
- The line of the properties of a day is on the page of one day only, not in **All** nor in the Agenda.
- A folder is moved within one disk only, and the folders that you opened as a whole cannot be renamed.
- A file that gets its first link to a renamed or moved file just before the change is made, by another
  program or while orgami asks you to agree, keeps the old path.
- A link that goes through a symbolic link follows a renamed or moved file only if that symbolic link is
  in the workspace and not excluded by the preferences.
- Backups that were made before a file was renamed are kept under its old name, and **Show Backups** does not
  list them for the new one.
- Nothing is renamed, moved or put away while the note editor has text that is not saved.
- Tags are not renamed in archives, nor in the preferences. A member of a group of tags that is a
  regular expression finds nothing.
- The filter of an outline does not find archived and commented entries.
- If a file mixes the line endings of Unix and of Windows, both are kept, but some changes are refused.
- Lines of 100,000 characters or more make the note editor slow.
- A change of several hundred entries at once can take a few seconds.
- On Windows, on network volumes and in some synchronised folders, changes of other programs show
  after about two seconds, not at once. So do those in a folder that is reached through a link. If
  the notifications of macOS ever ended orgami, those of Java are used until its next version, or
  until you turn `workspace.watch` off and on again.
- On macOS, a file can be bound to a program of its own, as the Finder does with "Open with" in the
  information window of one file. If you follow the link to such an attached file, the system opens it in
  that program, whatever its extension. orgami does not see this: look at the file in the Finder first if
  you do not trust where it comes from.
- The [settings file](settings-file.md#limits) carries your settings to another computer, with these limits:
  - what the system allowed orgami, such as the calendar or the notifications, is asked again on each computer;
  - a shortcut to capture from any application has no effect where the system has none, nor a font that is not
    installed;
  - the place of the window is not carried, and the size of the narrow window has an effect only where that layout
    was used before;
  - a path that the preferences leave at its default does not follow a folder that you choose, such as that of
    `git.repository` with `git.enabled = true`: write the key before you export, or set it afterwards;
  - nor does a whole path in a key that counts from the folder of your files, such as the folder of a kind of notes
    or the target of a capture template;
  - nor does a path that the preferences write in another way than the folder, such as `~/org/orgami.ics` beside a
    folder written `/Users/you/org`;
  - in a path under a folder that you choose, `\` is read as a separator, even if it is part of a name;
  - a stylesheet outside the folder of orgami is written beside the preferences only if nothing is at its old place
    on the other computer, and a palette that is a symbolic link is replaced where the link leads;
  - a folder written for another kind of system, such as `C:\Users\me\org` on a Mac, must be given its place before
    the import;
  - preferences with the line ends of Windows keep them, and show each as `\r` in the file.
- In a reminder, an entry without an ID is known by its place and title. If you rename it, its reminder
  goes from the list.

## Risks that remain

They are explained in [Safety](safety.md#what-risk-remains):

- another program can write in the very short time between the last check and the replacement of the
  file;
- text that is unsaved in Emacs can conflict with a change made here, and the default is to warn,
  not to refuse;
- on network volumes, the system may not keep the last write through a power cut;
- on Windows, a power cut just after a change can bring back the previous content of the file
  (never a damaged one), and a file that another program holds open cannot be changed until it is
  closed there;
- on Windows, a new file is refused if its whole path has more than 259 characters, as many programs
  there, Emacs among them, could not open it; a file that is there already is not concerned;
- on Windows, a link such as `[[c:/notes/x.org]]`, without `file:` before it, is not taken for a file,
  and a path that starts with `~\` is not understood: write `file:c:/notes/x.org` and `~/`;
- on a FAT or exFAT volume, files have no access rights of their own: whoever can use the volume
  can read them, backups included;
- links and special attributes of a file are not all kept.

Three more:

- **Folders that a service synchronises**, such as Dropbox or iCloud Drive. If two machines change
  the same file, the service decides what becomes of them, often with a second "conflicted" file.
  orgami does not see that as a conflict. orgami has not been examined with such folders yet: keep
  another copy of your files if you use one.
- **A forced stop in the middle of a command.** If orgami is stopped between two files of one command,
  the next start says which command it was, which files were changed and which were not. It does not
  finish the command. An entry that moves can then be in both files, and so can a file that moves to
  another disk.
- **Settings that differ from Emacs.** If `preferences.toml` and your Emacs do not say the same,
  both write valid Org text, but not the same text.

- **The item in the menu bar and the shortcut to capture from any application** are new and have not been
  tried on many systems. What there is depends on the system:

  | System | The item | The shortcut |
  |---|---|---|
  | macOS on Apple Silicon | in the menu bar | yes |
  | macOS on Intel | none | none |
  | Windows | in the notification area; not tried yet | none |
  | Linux with a tray | in the tray; not tried yet | none |
  | Linux without one, such as GNOME without an extension | none | none |

  orgami does not know whether another application uses the same shortcut, and looks for its key once:
  after a change of keyboard layout, start orgami again.

  Both call the system directly, and a fault there can end orgami at once. orgami notes in its own folder
  that it is about to try one of them, and takes the note back when it worked. If the note is still there
  at the next start, that one stays off, and a message says so with a button **Try Again**. Your
  preference is not changed, and a new version of orgami tries again by itself. After a forced stop in
  the first seconds the message may come without a fault. In a dry run, which writes nothing, both are
  off, and no message says so.

- **The events and the reminders of the system** are new too. They need macOS on Apple Silicon and the
  packaged application: started from its source folder with `./og run`, orgami says that they cannot be
  shown. The same note keeps a fault there from ending orgami twice: what it was reading then stays off until
  you choose **Try Again**, or until a new version. They are off in a dry run. An event that lies at
  the hour when the clocks go back is shown by the clock on the wall, and may look shorter than it is.

  This part was written without being run by its authors: no test may read the calendar of whoever runs it, so the
  tests use an invented one. It is checked by hand on a Mac, with
  [Check the Calendars](calendars.md#if-something-is-missing). If something is missing, that report says where.

- **The reminders of the system** have the day and the time that they are written with. If a reminder was set for
  another time zone, its time is not converted. One that repeats is shown once, on the date that
  the system gives for it, not on those after.

- **Calendars by address.** orgami trusts the authorities that the Java inside it knows, not the certificates that
  you or your company added to the keychain: a server with such a certificate is refused. A name of a server with
  letters outside English is read by an older rule (IDNA 2003), and a few names then lead elsewhere than in a browser:
  use the form that starts with `xn--`. orgami has no account and no password, so it cannot read a calendar for which
  one has to sign in.

- **The same item in several calendars** is found by its title and its times only. Two events that are alike in one
  calendar are never joined. What a click shows of an item that several calendars hold says what it is, an event of
  the system or of a file, after the first of them.

- **The notifications of the system** for reminders are new and have not been tried yet. There are none on
  macOS on Intel, on a desktop without a tray, nor when orgami is started from its source folder on macOS
  with `./og run`. On macOS the application is not signed by a registered developer, and macOS may refuse
  its notifications for that reason: the preferences then say so. On Windows and Linux the system does
  not take a notification back when you dismiss the reminder. The same note as above keeps a fault from
  ending orgami twice. They only come while orgami runs. Reminders are always in the window as well.

- **What a calendar file or a calendar by address says** is not all understood. Daily, weekly, monthly and
  yearly repeats are followed, with their interval, count, end, days of the week, days of the month and
  months, exceptions, extra dates and changed occurrences. An event with any other repeat (`BYSETPOS`,
  `BYWEEKNO`, `BYYEARDAY`, every hour, several rules) is shown its first time only, and counted in the
  preferences. A change of "this and all following" moves only the one it names. The time zone is taken
  by its usual name (`Europe/Paris`), else as the file defines it, which is what Outlook does. One that is
  neither known nor defined in a way orgami understands counts as that of your computer, and is counted.
  More than 20 MB are not read. A task of such a calendar that repeats is shown once.

## Not in this version yet

- **Undo after a restart.** The backups remain.
- **Synchronisation with an online calendar.** There is an [export](git-and-export.md#export-calendar),
  and [other calendars](calendars.md) can be shown. Nothing is written to them.
- **Dragging text in the note editor.**
- **Emptying the trash** in the window.
- **Images** in the format `webp`, and animated ones.
- **Automatic updates.**
- **A tested version for Windows and Linux.** There are [installers and an archive to
  try](installing.md), without a signature.
