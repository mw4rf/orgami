# Backups, undo and recovery

There are three ways back, from the quickest to the surest: undo, the backups of orgami, and your
own copies.

## Undo

**Edit > Undo** (`Cmd-Z`) takes back your last change to an Org file, whichever file it
was in. **Redo** (`Cmd-Shift-Z`) makes it again.

- One command is one step, also if it changed several entries or files.
- An undo is a new change. It goes through the same checks as any other.
- The last 200 changes can be undone, as long as orgami runs and the same folder is open. After a
  restart the list is empty.
- If the file has changed since, the undo is refused: "The file has changed since. Undoing would
  lose what was written after." This includes a change made by Emacs.
- Under a dry run nothing can be undone.
- A change that created a file cannot be undone: orgami deletes no Org file. Delete it yourself.
- What Emacs changed cannot be undone here.
- A change that orgami could not confirm may have no undo. Its backup is there.
- While you type in the note editor, Undo is that of the text and never reaches the file. Once you are
  out of the editor, it takes back the last save.

## Backups

Before each change, orgami stores the file as it is: the whole of it, byte for byte.

**Where.** In the folder `backups` of orgami, `~/Library/Application Support/orgami/backups` on
macOS (for the other systems, see
[where orgami keeps its own files](getting-started.md#where-orgami-keeps-its-own-files)). Each Org file has its own folder there. The name of that folder is a code computed from the
path of the file. Inside, each backup is named like this:

```
00000042-20261202T091500000Z-5321-9f86d0…0a08.bak
```

These are a number that always grows, the date and time (UTC), the size in bytes, and a checksum of
the content.

**How long.** A backup is removed only if it is older than 30 days *and* at least 200 newer ones of
the same file exist. The keys are `safety.backup_keep_days` and `safety.backup_keep_count`. The
newest backup of a file is never removed.

**What is not there.** Changes made by Emacs or by another program have no backup of their own. But
each backup has everything that was in the file at that moment, whoever wrote it. The calendar file
of Export Calendar has no backup, since it can be made again.

### Restore a file in the window

1. Show the file, or select one of its entries, and choose **View > Show Backups**. The newest is
   first, each with its time, its size and, if the journal still knows it, the change that it was made
   for.
2. Select a backup. The sheet shows what restoring it would change in the file as it is now.
3. Choose **Restore This Backup**.

The whole file gets the text of the backup, so what was changed since is taken back too. A restoration
is a change like any other: it makes a backup first, and can be undone. It is refused if the file
has changed since the sheet compared it; the sheet then compares again. If only your own setting about
Emacs refuses, there is a button **Restore Anyway**.

Under a dry run nothing is restored. During a sync, a restoration is refused. A backup that is
damaged is refused. A file that is no longer there is not made again: restore it by hand.

### Restore a file by hand

This works without orgami. You need the Terminal only. The example restores `~/org/inbox.org`.

1. Save or close the file in Emacs, and quit orgami.
2. Find the folder of its backups. The path must be the real one: whole, and without symbolic links.

   ```sh
   file="$(realpath ~/org/inbox.org)"
   vault="$HOME/Library/Application Support/orgami/backups"
   folder="$vault/$(printf %s "$file" | shasum -a 256 | cut -d ' ' -f 1)"
   ls -l "$folder"
   ```

3. Choose a backup. The last of the list is the file as it was just before the last change. Look at
   what differs from the present file:

   ```sh
   diff "$folder/NAME.bak" "$file"
   ```

4. Keep the present file, then put the backup in its place:

   ```sh
   cp "$file" ~/Desktop/inbox-before-restore.txt
   cp "$folder/NAME.bak" "$file"
   ```

5. Start orgami again. In Emacs, read the file again with `M-x revert-buffer`.

If you do not find the folder, search all the backups for some words of the lost text:

```sh
grep -rl "words of the text" "$vault"
```

## The journal

The folder `journal` records each change: when it began, whether it ended, and the text that would
take it back. orgami needs it after a crash. You do not have to read it. It is cleaned with the
backups: parts older than `backup_keep_days` go, and the oldest ones when it reaches 64 MB.

The journal and the backups hold text of your files. orgami never sends them anywhere.

## After a crash

A crash, or a power cut, leaves the old file or the new one, never a half of each. At the next
start, orgami compares its journal with the files, and tells you only if there is something to know,
on the page "Something needs your attention":

| Message | What to do |
|---|---|
| "The last change was not made" | The file is as it was. Make the change again |
| "A file changed while it was being written" | orgami stopped during a write, and another program has changed the file since. Look at the file; the backup is there if you need it |
| "The last write is not confirmed" | The file cannot be read now, for example because its disk is not connected. It is not edited until it can |
| "A text is in two files" | A move stopped between the two files. Nothing is lost: delete the copy that you do not want, in Emacs |
| "A clock was stopped, and the next one was not started" | Start the clock again if you want it |
| "A backup file could not be checked" | Your Org files are not affected |

orgami never repairs an Org file by itself at the start.

## Not in this version yet

- Undo after a restart. Use the backups.
- Making a file again that is missing, from the window. Do it by hand, as above.
