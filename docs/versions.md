# Versions

A version is a text of your files as it was at one moment. orgami shows the versions of a note, marks what
changed between two of them, and brings back a whole note, an entry or a passage. They come from two places:

- **git**, if your files are in a repository. orgami makes versions there, and exchanges them with your other
  computers, once you set `git.enabled = true`. Versions made by you in a terminal count too.
- **The backups of orgami**, one before each change that it makes. They are there without git, on this computer
  only. `history.backups = false` leaves them out of the history.

orgami reads versions without changing anything: looking at the past never writes in a file. To turn git on, see
[Git](git-and-export.md#sync).

## When a version is made

With `git.enabled = true`, orgami makes one by itself:

- when your files have been quiet for five minutes (`git.commit_idle_minutes`);
- at the start, if something changed while orgami was closed;
- when you quit.

**File > Sync** makes one at once. So does **File > Mark This Version…**, which also gives it a name: a few words of
yours, such as "Before the move". The whole folder is kept as it is then. A text that is still being typed is saved
first.

The message of a version made by itself has numbers and no title, such as `1 state, 2 notes edited`
(`git.commit_message`).

## The history of a note

**View > Show History** (`Cmd-Y`; `Ctrl-Shift-Y` on Windows and Linux) shows a bar above the note, with a line of
time. Each mark on the line is a version: the oldest at the left, now at the right.

- **A mark** shows that version in the place of the note. The bar says when it was made, where it comes from, and
  in numbers what changed in it: "1 task done", "2 passages changed".
- **The origin** is "this machine", the name of another author, what orgami did, such as "orgami: Mark Done", or
  "changed outside orgami or before the journal".
- **A lozenge** is a version that has a name.
- **Back to Now**, or Escape, shows the note as it is now. Escape again hides the bar.

A version of the past is for reading: the line above the text says from when it is. You can select and copy in it,
and follow its links. Commands that write are refused there, except those that
[restore](#bring-something-back). The text that you were writing is not touched: it comes back as you left it,
with the caret in its place.

With the keyboard on the line of time:

| Key | Effect |
|---|---|
| Left, Right | An older version, a newer one |
| Home, End | The oldest version, now |
| `N`, `P` | The next change, the previous one |
| `C` | Hide the changes, or show them |
| `F` | Fold the lines without a change, or show them all |
| `O` | Open the removed entry at the caret, or close it |
| Escape | Back to now, then hide the history |

**View > Go to Named Version…** lists the versions that have a name, and opens the note as it was at one of them. A
version marked in orgami is in the history of every note. A commit that you made by hand, with your own message,
is named in the history of the notes that it changed, and is in the list.

### What the marks mean

In a past version, what changed since the version before it is marked:

| Mark | Meaning |
|---|---|
| Text with a tint and a line under it | Added |
| Text struck through, with a sign before it | Removed. It is shown, and is not part of the text. A removed entry is one line, which opens |
| Full bar in the margin | Added lines |
| Hollow bar in the margin | Changed lines |
| Wedge in the margin | Something was removed here |
| Words at the end of a heading | What changed in the entry: "TODO → DONE", "Deadline 12 → 15 Dec", "+garden", "New", "Moved from Shed" |

**Compared with** chooses what the version is compared with: the version before, the note as it is now, or another
version. `history.compare` says which one at first. Compared with now, the marks tell what has to change in the
note of now to become this version.

If there is no room for a button in the bar, it is in the menu **More Actions** at its end.

### What changed in the note as it is now

**View > Show Changes Since…** marks the note while you write in it: since the last exchange with another computer,
since yesterday, or since a date. Here only the margin and the headings have marks, and removed text is not shown.
**Next Change** and **Previous Change** go from one to the other.

**Show Age of the Text**, in the View menu and in the bar of the history, writes in the margin how old each part of
the text is: "today", "3 days", "5 weeks". What is not in a version yet is "not committed yet". It is for the note as
it is now, and needs git. It stays on until you turn it off.

## Bring something back

Each of these is a change like any other: it makes a backup first, goes through the same [checks](safety.md), and one
Undo takes it back.

- **A whole note.** Show the version, then **Restore…** in the bar or **View > Restore This Version…**. A sheet counts
  what comes back, what goes and what changes. Nothing is written before you press **Restore**.
- **An entry.** Put the caret in the entry of the past version, then **Entry > Restore This Entry**. An entry that is
  still in the note is replaced. One that is gone comes back in its place, or at the end of the note if what contained
  it is gone too.
- **A passage.** In a past version that is compared with the version before it, put the caret beside the removed text,
  then **View > Take Back This Passage**. The text goes into the note as it is now. If the lines around its place have
  changed, orgami does not guess: it offers to copy the passage.

What orgami does not restore:

- A version that does not end with a line break. The message says so; copy what you need from it.
- An entry or a passage whose `ID` another note has now: an identifier would be there twice. For a whole note or a
  deleted one this is said and not refused, and you remove one of the two afterwards.
- Anything during a synchronisation or a dry run.

## The history of an entry

**Entry > Show History of the Entry** lists in the inspector what happened to one entry, the newest first: made, moved,
state, dates, title, tags, text changed. A line opens the note at that version, with the entry in sight.

- An entry with an `ID` is followed into the file that it came from. Without one, its history starts in the file where
  it is.
- orgami looks through 500 versions of the file at a time (`history.entry_versions`). **Look Further Back** goes on.
- It needs git: the backups are not read here. A change of a property or of the log alone makes no line.

## What changed in the folder

**View > Show Changes** is a page with the notes that changed in a period: since the last exchange, today, yesterday,
the last seven days, or since a date. The button is also above the page of the Wiki. Under each note are its counts and
the titles of the entries that were done, added or moved. It is there with `git.enabled = true`.

- Enter or a click opens the note with what changed in the period marked.
- "Since the last exchange" runs until now, so your own later changes are in it too.
- A note that was deleted shows its last text, and the way to [bring it back](#deleted-notes).

**When another computer brought something**, a message says how many notes changed, with **Show Changes**. Each of these
notes has a mark in the sidebar, in the Wiki and on this page until you open it.

**Changed that day** is a list under the note of a day, in the Journal: the notes that changed and the entries that
were done on that day. It is off at first. To have it, add `"changes"` to `ui.journal.linked`:

```toml
[ui.journal]
linked = ["links", "dates", "mentions", "changes"]
```

## Deleted notes

**File > Deleted Notes…** lists the notes that git has and the folder has no more, the last one deleted first, with the
text of each. **Restore** makes the file again in its place. If a file has its name by now, or if its folder is gone,
orgami says so and writes nothing. Undo does not take the file away again: move it to the trash.

A file that you put in the trash of orgami is in [the trash](backups-undo-recovery.md#the-trash) too. A note that was
never in a version is only there.

## Search the past

On the [search page](using.md#search), **Past** looks for words in every version that git has, also in notes that are
gone. Each result says when the words came or went, **Added** or **Removed**, and opens the note at that version.

Its limits:

- It looks for your words together, as you type them, on one line. Filters are not understood here.
- It stops after 200 results (`history.search_results`) or ten seconds, and says so. More words make it find older ones.
- It knows what git knows: not the backups, and not a file that git ignores.
- Capitals and accents count as on the rest of the page. To ignore accents makes it slower.
- It is in the Journal layout only.

## Two computers

Set up git on both, with the same remote repository. Then each one sends its versions and receives those of the other:
at the start, every fifteen minutes (`git.fetch_minutes`) and after each new version. What comes is shown without a
restart. [Git and calendar export](git-and-export.md#by-themselves) has the details.

**When both changed the same note**, orgami joins the two entry by entry. An entry changed here and another one changed
there ask nothing. Only if both changed the same part of the same entry does the status bar say **Needs your choice**.

A click there, or **File > Choose Between Two Versions…**, opens a sheet with both texts of each such entry and their
changes marked. For each you choose:

| Choice | Key | What is kept |
|---|---|---|
| Mine | `M` | The text of this computer |
| Theirs | `T` | The text of the other one |
| Both | `B` | Both, one after the other, where that is possible |
| Keep, Delete | `K`, `D` | For a note that one side deleted and the other changed |

**Merge** then writes the notes and sends them. Until you press it, no file changes. **Later**, or Escape, leaves
everything as it is: versions are still made here, and nothing is received or sent meanwhile.

The sheet shows what was known when the exchange stopped. If the other computer has sent more since, orgami sees it when
you press Merge: it shows the new texts, keeps the choices that still hold, and you press Merge again.

orgami never writes the marks of a conflict (`<<<<<<<`) in a file.

## The status bar

| It says | It means |
|---|---|
| Up to date | The last version is the same here and on the remote |
| 1 version to send | It is made, and not sent yet |
| 1 version to receive | The remote has one that is not here yet |
| Synchronising | git is at work |
| No network | The remote does not answer. Versions are made here, and orgami tries again by itself |
| On this computer only | The repository has no remote, so nothing is exchanged |
| Needs your choice | Both sides changed the same notes |
| Git is not ready | Something has to be settled. A click says what |

Changes of the last minutes are not counted: they are in no version yet.

Quitting makes a last version and waits up to eight seconds (`git.quit_seconds`) for it to be sent. What was not sent
leaves at the next start. What came during that time is marked at the next start, without a message.

## When the connection does not work

**File > Check the Connection**, also on the page Git of the Preferences, looks at each thing that an exchange needs, in
order: git, the settings of your terminal, the repository, its branch, the remote. It says what holds and what to do
about what does not. It changes nothing.

**Questions of ssh.** When ssh or git needs a passphrase, a password, or your agreement to trust a host, its question
comes in the window. The words are those of ssh. What you type goes to ssh and is kept nowhere: not in a file, not in
the log. If you have a program for that (`SSH_ASKPASS` or `GIT_ASKPASS`), that one asks instead. An agent of ssh saves
you the question.

If your folder has no repository, **File > Create a Repository Here…** makes one with a first version of your files. It
stays on this computer: a remote is added in a terminal.

## What orgami never does to a repository

- It never changes, removes or reorders a version that is made.
- It never forces a push, and never pushes over the versions of others.
- It never rebases, and never changes branch.
- It never changes the configuration of git, and never adds a remote.
- It never commits a file that is not one of your Org files, and leaves what you had staged as it is.
- It never merges a repository where you have a merge or a rebase under way.
- It never writes the marks of a conflict.
- It never keeps a password, and never puts a title or a text of yours in its log or in the message of a version made
  by itself.

## Turn it off

| To have | Set |
|---|---|
| No git at all: no version is made, no exchange, no Sync | `git.enabled = false`, as at first |
| Versions only when you ask with Sync | `git.commit = "manual"` |
| Exchanges only when you ask with Sync | `git.sync = "manual"` |
| No backups among the versions | `history.backups = false` |

With git off, a note in a repository still has its history: orgami then only reads it.

## Try it first

What depends on your own remote cannot be tested for you. Before you rely on it:

1. Use **Check the Connection** until every line holds.
2. Change a note on one computer, and see it arrive on the other.
3. If your key has a passphrase, see that the question comes, and that the exchange goes on after your answer.

Git is tried on macOS. On Windows and Linux it is part of [the trial](installing.md).

## Not in this version yet

- Search in the past outside the Journal layout.
- The history of a file that git ignores. Only its backups are there.
- Versions signed with a key, when two sides are joined.
