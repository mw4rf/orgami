# Safety

orgami works on your only copy of your files. This page says how it avoids harming them, what the
messages mean, and which risks remain.

## One gate

Every change to an Org file, from any part of the application, goes through one single place. There
is no other way to write. A change is a list of small replacements, never the whole file produced
again from what is on the screen.

Before anything is written:

1. The file is read again from the disk. What the window shows is never used as the source.
2. The entry is found again. If it changed since you acted, or if it cannot be told apart from
   another one, the change stops.
3. The new text is made and read again as Org text. The gate then checks that
   - only the places that were announced have changed;
   - every other entry is there, unchanged and in the same order;
   - the titles, dates, drawers and properties differ as announced, and in no other way;
   - the text can be written in UTF-8, with the line endings of the file.
4. Signs that Emacs has unsaved changes are looked for: see [Living with Emacs](emacs.md).
5. The old content is stored as a backup, and the change is recorded in a journal. Without a
   backup, there is no write.
6. The new content goes into a temporary file beside the original.
7. The original is looked at one last time. If another program changed it, the change stops.

Then the temporary file takes the place of the original in one step. A crash leaves the old file or
the new one, never a half of each. The file is read again to confirm the result.

## The Journal and the notes of the days

- **Looking creates nothing.** A day without a note shows what its note would begin with, and nothing is on the
  disk. A click in it, or a space alone, makes nothing either.
- **The note is made by the first character** that you type, by an entry that you add, by a first property, or by
  a task that you move there. It is made from its template, then changed like any file.
- **Its folder too**, if it is missing in a folder of notes that exists. orgami asks first; the sheet of **Carry
  Over** says it.
- **Undo leaves both.** It takes back what was written after the note was made. The note itself stays, and so does the
  folder, as orgami deletes no Org file. If the change is refused after the folder was made, an empty folder is
  left.
- **Nothing moves when a day begins.** Open tasks of earlier notes move only when you choose **Carry Over** or
  **To the Note of Today**.

**Carry Over** changes several files: for each note, the tasks are first written in the note of today, then removed
from the old one. All is checked before the first write, and one task that cannot be moved stops the whole. If
the disk or a crash stops it in between, the tasks of one note may be in both files, never in none; those of the
notes that follow have not moved. orgami tells it at the next start: see
[After a crash](backups-undo-recovery.md#after-a-crash).

`./og apply … carry-over`, on the [command line](command-line.md), makes the note of today but no folder: if
that is missing, the command is refused and nothing is written.

## Files that are renamed, moved or put away

This is the only other thing that orgami does to an Org file, and only when you ask for it. Not one byte of
the file changes. The same journal records it, the file is compared with what you were shown, and a name
that is taken is refused: no file is replaced.

- The links that follow the file are ordinary changes. Each goes through the gate, and the whole is one step
  for Undo.
- To another disk, the file is copied, read back and compared before the original goes.
- A folder is not moved while a change that was cut short is still open for a file in it. Look at that file,
  then choose **I Have Checked It**: see [After a crash](backups-undo-recovery.md#after-a-crash).
- On Windows, for folders, and on disks without hard links, the name is looked at and then taken. A file that
  another program makes under that name in the instant between would be replaced.
- orgami deletes no Org file. **Move to Trash** puts it, or a whole folder, in a folder of orgami, which nothing empties: see
  [The trash](backups-undo-recovery.md#the-trash).

## When a change is refused

A refusal means that the file is as it was. orgami never tries again by itself. Look at the entry as
it is now, and make the change again if you still want it.

| Message | What it means for you |
|---|---|
| "Another program changed the file at the same moment. It is shown as it is now: make the change again if you still want it." | Emacs, git or a synchronised folder wrote first. Nothing was overwritten |
| "Another program has changed this entry. It is shown as it is now: make the change again if you still want it." | The same, for the entry that you had selected |
| "The entry is no longer there. The file may have been changed by another program." | It was moved, renamed or removed elsewhere |
| "Several entries look the same: which one is meant is not certain." | Two entries have the same title, place and text. Make them differ, or give one an ID |
| "Several entries have the same identifier: which one is meant is not certain." | An entry was copied with its `:ID:`. Remove the ID of the copy |
| "This file is read-only in orgami." | See the reasons below |
| "The preferences have an error. Files are read-only until it is corrected." | Correct `preferences.toml`; the message on the page gives the line |
| "The backups or the journal cannot be written, and orgami never edits without them." | The disk may be full, or the folder of orgami write-protected |
| "Another orgami is open and is the one that writes" | Close one of the two |
| "A synchronisation is running, and git may be changing the files." | Wait until it has ended |
| "The line of the dates holds a text that would be lost." | Emacs would delete that text. Edit the line in Emacs first |
| "Org would read this title as something else, such as a state, a priority or tags." | Choose another wording |
| "A line of the note would be read by Org as a drawer, a block or a keyword." | Change that line of the note |
| "There is already a file with this name." | A file was to be renamed, moved or put back. Choose another name, or move the other file first |
| "The new place is on another disk, and orgami moves only files there, one at a time." | Move the files of the folder one by one, or the folder without orgami |
| "It is one of the open folders, or one of them is in it." | A folder that you opened as a whole keeps its name. Rename it without orgami, then choose it again |
| "The note editor has text that is not saved. Save it first" | Save, then rename, move or put away |
| "An entry below this one is not done yet." and the two like it | Your preferences make [a task wait](using.md#lists-files-and-the-inspector) |
| "A safety check refused the result, which is a defect of orgami" | The gate caught a mistake of the application. Your file is safe; please report it |

Close the message, or make the change again: the message goes when the entry is changed after all. At
most three messages are shown; the others wait in **View > Show Notices**. If only your own setting
stands in the way, such as `emacs.lock_files = "refuse"`, the message has a button **Write Anyway**.
If you had typed a note for the change, the note is asked for again with its text.

## Several entries at once

- **State, dates, tags, priority, properties.** The entries that cannot be changed are named before
  anything is written, and you choose whether to change the others. If a write is refused later, that
  entry is left out and the rest is written: "2 of 5 entries were changed". The message can select
  those that are left.
- **Moving, archiving, promoting, deleting.** One entry that cannot be changed refuses the whole. If
  the disk or another program stops the command between two files, the message says which files are
  done, which are not, and whether Undo takes back what was done.

A move between two files writes the copy first and removes the original after. If it stops there, the
entry is in both files, never in none.

## When a change is made with a remark

"inbox.org was changed, with a remark" means that the change was written, and that something
deserves your attention. Most often Emacs has unsaved changes to the same file.

"inbox.org: the change is not confirmed" means that the file was replaced, or may have been, and
that the last check failed. The message says what the file holds now. The backup was made before, and
Undo may not know this change: use the backup.

## Files that cannot be changed

The sidebar marks them "read-only", and the status bar says "Some files cannot be
written". Each reason has its message:

| Message | What to do |
|---|---|
| "Its text is not valid UTF-8" | Save it as UTF-8 in Emacs: `C-x RET f utf-8 RET`, then `C-x C-s` |
| "It is larger than the limit of the preferences" | Raise `workspace.max_file_size_kb`, or divide the file |
| "It is an archive: only the archive command writes to it." | Nothing: archives are meant to be read |
| "It is a link to a file outside the chosen folders" | Add the folder of the real file, if it should be editable |
| "The file or its folder is write-protected." | Change its permissions |
| "Its lines end with a lone carriage return, which Org does not understand." | Convert the line endings in Emacs |
| "It could not be read" | The message has the answer of the system |
| "orgami could not prove that it reads this file without loss." | A defect of orgami. Please report it |

## The dry run

With `safety.dry_run = true`, changes are planned and checked as usual, and nothing is written: no
Org file, no backup, no record of the change. A sheet shows the lines that would change, and whether
something would have stood in the way. If a command changes several files, each has its page: "Change
2 of 3".

Undo, Sync, Export Calendar and Export Report refuse to run, and no version is made or exchanged by itself. In the note editor your text stays
unsaved, and leaving asks what to do with it. The preferences themselves are still written, or you
could not turn the dry run off.

The [calendar and the reminders of the system](calendars.md#what-macos-asks) are not read. A calendar by address is
fetched and shown, but its copy on the disk is not changed.

## What is fetched from the network

orgami itself fetches one thing: the calendars whose addresses you name in `calendar.subscription`. Without one, it
makes no request. It sends the request for that address and nothing of your files, and keeps the last copy in
[its own folder](calendars.md#what-is-kept-on-the-disk), never among your Org files. Git and the links that you open
are the work of other programs.

## What was changed

**View > Show Last Change** shows the last write of this session line by line, with its file and its
time. An undo counts as a write.

**Help > Copy Diagnostics** puts a report on the clipboard, for a message about a problem: versions,
which settings differ from the defaults, counts, the last refusals and the last lines of the log. It
has no text, title or path of your files. Nothing is sent: you decide where to paste it.

## What risk remains

- **The last instant.** Between the last look at the file and its replacement, another program
  could write. That time is very short, but it is not zero. What the other program wrote is then
  overwritten, and is not in the backups: they hold what orgami had read.
- **Unsaved changes in Emacs.** orgami cannot see the text that is only in Emacs. It sees that
  there is some, and by default warns you after it has written.
- **Power cuts.** The file, its folder and the backup are flushed to the disk. On a network volume
  the system may promise less than orgami asks for.
- **Attributes.** The replaced file is a new file under the same name. Its permissions are kept.
  Hard links, access control lists and extended attributes are not. Its creation date is kept where
  the system allows it: on macOS and Windows, but not on Linux. If it cannot be kept, the file is
  written all the same.
- **Meaning.** The gate proves that only the announced places changed. It cannot know that you
  meant another entry. That is what undo and the backups are for.

Keep a copy of your files that does not depend on orgami, as for any important data.

## Not in this version yet

- A command that was stopped by force between two files is told at the next start, and not finished.
- Folders of cloud services have not been examined: see [Limitations](limitations.md#risks-that-remain).
