# Git and calendar export

Both are off by default. Neither ever runs by itself.

## Sync

**File > Sync** commits your changes, brings in those of a remote git repository, and pushes
yours. It is there once you set:

```toml
[git]
enabled = true
repository = "~/org"
commit_message = "update"
```

`repository` is the top folder of the repository, as a whole path. git 2.27 or later must be
installed (2.38 or later to join two sides that both have new commits), and the branch must already follow a branch of the remote. Test it once in a terminal:
if `git fetch` and `git push` work there without a question, Sync can work.

### What it runs

In this order. It stops at the first step that fails.

| Step | What happens |
|---|---|
| status | git tells the state of the repository. orgami refuses here what a sync could make worse |
| add | `git add`, for the changed files that orgami reads in your folder, archives included |
| commit | `git commit` of these same files, with your message |
| receive | `git fetch` |
| trial merge | if both sides have new commits, git joins them without touching a file |
| merge | your files change to the finished result, in one move that git refuses as a whole if a file is in the way. orgami always merges, whatever `pull.rebase` says |
| push | `git push`. If somebody pushed in the meantime, orgami receives and merges again, three times at most |

Other changed files of the repository are left as they are, even if you had already added them. The
log says how many there are. If nothing has changed, nothing is committed.

`git.pull = false` leaves out the receiving and the merge, `git.push = false` the push. They change
nothing else: a push that the remote refuses is still refused.

No change can be made in orgami while Sync runs. **File > Show Sync Log** shows the last runs, step by step, with what git said.

### What it never does

- It never writes the marks of a conflict into your files. If git cannot join two versions of a file,
  nothing is merged and your files stay as they were.
- It never pushes over the commits of others.
- It never forces a push, and refuses to run if your git configuration forces every push.
- It never changes the configuration of git, and never keeps a password. When ssh or git needs a passphrase, a
  password or your agreement to trust a new host, orgami shows their question in its window, unless you have a
  program of your own for that (`SSH_ASKPASS` or `GIT_ASKPASS`).
- It never deletes a file of `.git` that is not its own, with one exception on Windows. Its own are
  `orgami-merge-index` and `orgami-merge-target`, which it needs while it merges. If `git add` or `git commit` takes
  too long, or you quit in the meantime, orgami can only stop git by force there, and git leaves its
  file `index.lock`. orgami then removes that file, and the log says so. A lock that was there before,
  or that has changed since, is left.

### When it stops

The status bar says why, and the log says what to do. The usual cases:

| Message | What to do |
|---|---|
| "both sides changed the same notes" | A conflict. Your changes are committed here, nothing was merged or pushed, and your files are as they were. The log names the files. `git merge` in a terminal joins the two sides and lets you choose; then sync again |
| "both sides changed names of files…" | The same, for files that were renamed on both sides |
| "files are in conflict" | A merge that was begun outside orgami. The files named in the log hold both versions, between `<<<<<<<` and `>>>>>>>`. Keep what you want, then conclude in a terminal: `git status` says how |
| "a merge or a rebase is not concluded" | It was begun outside orgami. `git status` says how to conclude it |
| "changes that are not committed are in the way" | The remote changed a file that you changed too and that is not one of your notes. Commit it by hand with `git add` and `git commit`, then sync again |
| "this git is too old…" | Both sides have new commits, and git is older than 2.38. Install a newer one, or do `git merge` in a terminal |
| "another program holds files…" | With `emacs.lock_files = "refuse"`: Emacs has unsaved changes to a file that would change. Save there, then sync again |
| "a merge was cut short…" | Git was stopped while it changed your files. Look at those that the log names: `git restore` brings back the last version of one. Then sync again |
| "the remote has newer commits" | Somebody pushed in the meantime. Sync again |
| "the branch follows no branch of the remote" | Push it once by hand: `git push -u origin` and the name of the branch |
| "the folder is only a part of a repository" | Give the top folder of the repository in the preferences |
| "the remote refused the identification" | Do `git fetch` once in a terminal, or set up a credential helper or an SSH agent |
| "git was not found" | Install git; on Windows, start orgami again afterwards. On a Mac, an application started from the Finder looks in the folders of the system only, not in those of your terminal |
| "git took too long" | A step has one minute, or three if it uses the network. Do it in a terminal to see what it waits for. On Windows, git then leaves the file `.git/index.lock`: orgami removes it, or the log says why not |
| "another git works on the repository" | Wait until it has ended. If no git is running, one that was stopped has left a file whose name ends in `.lock` in `.git`: remove it |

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
- The title of the entry, without its links and marks, and its tags. Not its notes or its properties.
- Its text only with `ical.description = true`. **What you wrote below your headings then leaves orgami**
  with this file, and any application, service or person that receives the file can read it. The records of
  the entry, its clock times, its comments and what stands below other headings are not in it.
- An alarm so many minutes before each event that has a time, with `ical.alarm_minutes`. Days without a
  time have none.
- Finished tasks too, unless `agenda.skip_scheduled_if_done` and the like leave them out. Add
  `and not done` to the query to leave out all of them.
- Repeating dates, as a rule or as single events for a year (`ical.horizon_days`).
- An event without an end lasts `agenda.default_event_minutes`. A deadline has no length.
- Times have no time zone: 14:00 is 14:00 wherever the calendar is read.

- Dates that are computed, such as `<%%(diary-float t 4 2)>`, on the days on which orgami shows them:
  as a rule where one has exactly these days, else as single events for as long.
- The holidays of the preferences, for as long, if `ical.include_holidays` is true.

`ical.dates`, `ical.categories` and the prefixes choose what of this is written: see
**Preferences… > Sync and export > Calendar export**.

Not in it: closing dates, inactive dates, clock times, archived entries, and the rules of your reminders. The computed
dates that [orgami does not read](limitations.md#on-purpose) are left out, and counted in the message.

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
- The rules of your [reminders](using.md#reminders) in the exported calendar. It has one alarm for all
  events, `ical.alarm_minutes`.
