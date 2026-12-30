# Git and calendar export

Both are off by default. Neither ever runs by itself.

## Sync

**File > Sync** brings in the changes of a remote git repository, then commits and
pushes yours. It is there once you set:

```toml
[git]
enabled = true
repository = "~/org"
commit_message = "update"
```

`repository` is the top folder of the repository, as a whole path. git 2.26 or later must be
installed, and the branch must already follow a branch of the remote. Test it once in a terminal:
if `git pull` and `git push` work there without a question, Sync can work.

### What it runs

In this order. It stops at the first step that fails.

| Step | What happens |
|---|---|
| status | git tells the state of the repository. orgami refuses here what a sync could make worse |
| pull | `git pull`, which merges or rebases as your git configuration says |
| add | `git add`, for the changed files that orgami reads in your folder, archives included |
| commit | `git commit` of these same files, with your message |
| push | `git push` |

Other changed files of the repository are left as they are, even if you had already added them. The
log says how many there are. If nothing has changed, nothing is committed.

No change can be made in orgami while Sync runs. **File > Show Sync Log** shows the last runs, step by step, with what git said.

### What it never does

- It never resolves a conflict.
- It never forces a push, and refuses to run if your git configuration forces every push.
- It never changes the configuration of git, and never asks for a password.

### When it stops

The status bar says why, and the log says what to do. The usual cases:

| Message | What to do |
|---|---|
| "both sides changed the same lines" | A conflict. Nothing was committed or pushed. The files named in the log hold both versions, between `<<<<<<<` and `>>>>>>>`. Keep what you want in Emacs, then conclude in a terminal: `git status` says how |
| "a merge or a rebase is not concluded" | The same, from an earlier time. `git status` says how to conclude it |
| "changes that are not committed are in the way" | The remote changed a file that you changed too. Commit by hand with `git add` and `git commit`, then sync again |
| "both sides have new commits" | Tell git once how to join them: `git config pull.rebase false` to merge, or `true` to rebase |
| "the remote has newer commits" | Somebody pushed in the meantime. Sync again |
| "the branch follows no branch of the remote" | Push it once by hand: `git push -u origin` and the name of the branch |
| "the folder is only a part of a repository" | Give the top folder of the repository in the preferences |
| "the remote refused the identification" | Do `git pull` once in a terminal, or set up a credential helper or an SSH agent |
| "git was not found" | Install git; on Windows, start orgami again afterwards. On a Mac, an application started from the Finder looks in the folders of the system only, not in those of your terminal |
| "git took too long" | A step has one minute, or three if it uses the network. Do it in a terminal to see what it waits for |

## Export Calendar

**File > Export Calendar** writes the dates of your entries into one
iCalendar file, which other calendar applications can read or subscribe to. It is there once you
set:

```toml
[ical]
enabled = true
output = "~/Calendars/org.ics"
include = "sched:any or dead:any"
```

The file is written only when you use the command. Use it again after changes.

### What is in it

- The scheduled dates, the deadlines and the other active dates of the entries that `include`
  finds. `include` is a [query](configuration.md#queries).
- The title of the entry, without its links and marks, and its tags. Not its text, its notes or its
  properties.
- Finished tasks too, unless `agenda.skip_scheduled_if_done` and the like leave them out. Add
  `and not done` to the query to leave out all of them.
- Repeating dates, as a rule or as single events for a year.
- An event without an end lasts `agenda.default_event_minutes`. A deadline has no length.
- Times have no time zone: 14:00 is 14:00 wherever the calendar is read.

Not in it: closing dates, inactive dates, clock times, archived entries, and reminders. Dates that
only Emacs can compute (`<%%(…)>`) are left out, and counted in the message.

### What it does not overwrite

orgami makes the file, or replaces a calendar file that it made itself. Any other file with that
name is left alone, and the export is refused. The same goes for the name of an Org file, for a link
and for a folder that does not exist. There is no backup of this file.

## Under a dry run

With `safety.dry_run = true` both commands refuse, and nothing is run or written: "Not synchronised:
this is a dry run", "Calendar not exported: this is a dry run".

## Export a report

A view that adds something up can be copied as text or saved as a CSV file: see
[Reports](using.md#reports). That is also done only when you ask for it.

## Not in this version yet

- Synchronisation with an online calendar. Other applications can only read the exported file.
- Reminders in the exported calendar. orgami shows its own [reminders](using.md#reminders) in its window.
