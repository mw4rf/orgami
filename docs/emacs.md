# Living with Emacs

orgami and Emacs can have the same files open at the same time. Neither knows what the other shows,
but both look at the file on the disk before they write. This page says what to set, and what you
will see.

## One setting to make in Emacs

```elisp
(global-auto-revert-mode 1)
```

With it, Emacs reads a file again when another program changes it, as long as the buffer has no
unsaved changes. Without it, Emacs shows the old text until you type in the buffer. It then asks
"changed on disk; really edit the buffer?".

Save often. A saved file is one that both programs agree on.

## What Emacs shows after orgami wrote

| The buffer in Emacs | What happens |
|---|---|
| Has no unsaved changes, with `global-auto-revert-mode` | It shows the new text within a few seconds |
| Has no unsaved changes, without it | It shows the old text. `M-x revert-buffer` reads the file again |
| Has unsaved changes | Emacs keeps them. When you save, it says that the file has changed since it was read, and asks. If you answer yes, the change of orgami is lost |

In the last case, answer no. Then compare with `M-x ediff-current-file`, and keep both changes. The
text that orgami wrote is on the disk until you save over it.

## What orgami shows after Emacs saved

It reads the file again by itself, within about two seconds of your saving it and mostly sooner. If you were changing the same entry,
orgami refuses its own change and shows the entry as it is now. If its text is open in the note editor or in a page
with changes of yours, you choose: keep both, compare, or take the text of the file. Nothing is
written until you have chosen.

## Lock files: `emacs.lock_files`

While a buffer has unsaved changes, Emacs keeps a small link beside the file, named `.#` and the
name of the file. orgami looks for it before each write.

| Value | What orgami does if Emacs has unsaved changes |
|---|---|
| `"warn"` (default) | It writes, and tells you: "inbox.org was changed, with a remark" |
| `"refuse"` | It does not write. The message has a button **Write Anyway**, for this change only |
| `"ignore"` | It does not look |

A lock left by an Emacs that is no longer running on this machine does not count. A lock from
another machine always counts, because orgami cannot ask that machine.

Choose `"refuse"` if you often leave buffers unsaved. orgami never makes, changes or removes a lock.
Emacs makes none when `create-lockfiles` is `nil`; orgami can then know nothing of your unsaved
changes.

## Auto-save files

Emacs also keeps unsaved text in a file named `#inbox.org#`. If that file is more recent than the
Org file, orgami adds a remark: "Emacs keeps changes that were not saved in a more recent file".
This is a remark even with `"refuse"`.

It can come from an Emacs that crashed. Deal with it before going on: `M-x recover-file` in Emacs
gives the text back. Once the Org file is written again, it is the more recent one, and Emacs no
longer offers to recover the other.

## What orgami writes, and what it never touches

It writes the Org files of your folders, when you change something, and its own files elsewhere. It
never makes, changes or deletes:

- lock files (`.#name`), auto-save files (`#name#`) and backup files of Emacs (`name~`);
- `.orgids`, the list of IDs of Emacs, which Emacs makes again by itself;
- archive files, unless you archive an entry.

For a moment, a file named `.orgami-` and ending in `.tmp` stands beside the Org file during a
write. Neither Emacs nor Org takes it for an Org file.

## The same text as Emacs

For each change, orgami writes what the command of Org writes, with the same settings: the place of
`CLOSED:`, the wording of the records, the alignment of the tags. This is tested against Org 9.8.7,
case by case. Two conditions:

- the preferences must say the same as your Emacs: see
  [the table of variables](configuration.md#the-org-variables-they-stand-for);
- hooks and functions of your own are not run. What your `org-after-todo-state-change-hook` or
  `before-save-hook` does is not done by orgami.

Like Emacs, orgami adds the line break that is missing at the end of a file when it changes that
file.

## An ID for every heading

Some give every heading an `:ID:` with a function in `before-save-hook` that calls
`org-id-get-create` on each. With `ids.ensure = "file"`, orgami does the same for the files that it
writes. Three things differ:

- Emacs does it before each save, as part of that save. orgami does it after its own change, in a second
  write. It checks this one as it does every other.
- One **Undo** in orgami takes back the change and the IDs together.
- orgami gives none to a file that it only reads. What you save in Emacs has its IDs from your hook, or
  gets them the next time that orgami changes that file.

An entry that has an ID keeps it, so the hook and the preference can be used together.

## Where orgami does something else

In unusual texts, some Org commands delete or move words around the place that they change. orgami
does not follow them there. Most often it refuses, and you make the change in Emacs, where you can
see its effect. These are the cases that you may meet.

**Dates**

- Removing a date removes it from the line of the dates only. Org also removes the words
  `SCHEDULED:` or `DEADLINE:` and their dates from the text below.
- If you typed other words on the line of the dates, a change that would lose them is refused.
- A line of the dates written in small letters (`scheduled:`) is read. Finishing such a task is
  refused: put the words in capitals first.
- A repeating date with hours but no time, such as `<2026-03-02 Mon +2h>`, cannot be completed.
- If a repeating task is ten repetitions late or more, orgami asks before it writes anything.

**Titles and properties**

- A title that Org would read as something else is refused: one that starts with a state or a
  priority, or ends in `:words:`.
- Deleting the last property is refused when the line below would then become the dates or the
  properties of the entry.
- An entry that has an ID keeps it, even if a second, empty `:ID:` line follows.

**Lists**

- "Turn into List Item or Text" and "Make a Box" start an item on a blank line. Emacs does nothing
  there (`org-toggle-item`).
- Both leave a heading, a table, a keyword line and a block as they are. Emacs makes items of their
  lines.

**Notes and records**

- A line of a note that looks like a drawer, a block, a keyword line or a clock is refused.
- A record goes into the real logbook, never into a `:LOGBOOK:` that is part of an example.

**Clocks**

- Clock lines that stand in the text stay there. Org collects them into the logbook at the next
  clock.
- Stopping a clock before its start is refused.
- `clock.in_state` and `clock.out_state` do what `org-clock-in-switch-to-state` and
  `org-clock-out-switch-to-state` do with a keyword; a Lisp function is not possible. If the file does not have
  the keyword, orgami does not start the clock, or stops it and leaves the state. When both the clock and the
  state ask for a note, orgami writes both; Emacs loses the one of the state.

**New entries**

- A template whose heading does not exist is refused. Org makes a new heading at the end of the
  file, which hides a spelling mistake.
- A folder that does not exist is not made, except that of your notes, and only after a question.
- `capture.position = "by-date-desc"` has no equivalent in Org.
- A new ID is in small letters by default. Emacs on macOS often writes capitals: see `ids.case`.

**Archiving and refiling**

- Only the counter of the real parent is brought up to date. In some places Org changes the counter
  of a neighbour.
- An entry that goes first at the top level goes before the first heading. Org can put it inside
  that heading.

**Tasks that wait, projects and habits**

- With `todo.enforce_dependencies`, a state that you type in the note editor is not refused. The commands
  are.
- Emacs takes the word `COMMENT` off a commented entry whose change it refuses. orgami changes nothing.
- `projects.next_text` is a plain text, where the last part of `org-stuck-projects` is a regular expression.
- A habit that org-habit cannot read stops the agenda in Emacs. orgami lists it as any task and says so in the
  notices.

**Computed dates**

- Seven functions are read, and no code is run: see
  [the list](using.md#anniversaries-computed-dates-and-holidays).
- In the calendar export, orgami writes the days that the agenda shows. For some of these dates the export of
  Org writes a rule with other days.

**Files, tags and keywords in all the files**

- Emacs has no command of its own for these. Each heading becomes what `org-set-tags` writes, and the
  lines `#+FILETAGS:`, `#+TAGS:` and `#+TODO:` keep their keys, groups and spaces.
- Renaming a keyword is no change of state: it logs nothing and moves no date.
- When a file is renamed, its links keep the form that they had. Emacs does not know that the file moved: a
  buffer that is open on it still has the old name. Close it, and open the file again.

**In the note editor**

- Formulas of tables are neither computed nor changed. A command that would have to change them is
  refused.
- If a file mixes the line endings of Unix and of Windows, a line that is moved takes the ending of the
  place where it goes. In Emacs the ending goes with the line.
- A link such as `[[Plan of the garden]]` that finds nothing in its own file leads to the
  [note with that name](using.md#links). Emacs looks in the file only.
- Links open entries, files of your folders, web pages and mail addresses, nothing else. The code of a
  link is never run. Attached files are opened by the system only if they are
  [documents](configuration.md#moving-archiving-and-notes-refile-archive-attach-notes).
- The key map `"emacs"` has the most used keys only: see [Keyboard](keyboard.md#emacs).

## Settings to say in both places

These parts of Org work in orgami too, and each has a preference with the default of Org:

| In Emacs | In orgami |
|---|---|
| `org-enforce-todo-dependencies`, `org-enforce-todo-checkbox-dependencies`, `org-agenda-dim-blocked-tasks` | `todo.enforce_dependencies`, `todo.enforce_checkbox_dependencies`, `agenda.dim_blocked` |
| `org-stuck-projects` | `projects` |
| `org-habit-preceding-days`, `org-habit-following-days`, `org-habit-show-habits-only-for-today`, `org-habit-show-all-today` | `agenda.habit` |
| `calendar-date-style` | `agenda.diary_date_style` |
| `org-group-tags` | `tags.group_search` |
| `org-attach-id-dir` | `attach.directory` |
| `org-startup-with-link-previews` | `editor.inline_images` |

**Habits.** Org does not load org-habit by itself: add `org-habit` to `org-modules`. orgami reads the property
`STYLE: habit` in any case. `agenda.habit.only_for_today` is `true`, as in org-habit, so a habit is shown on
today only, and not on the days to come, unless the preference says otherwise.

The whole list is in [Configuration](configuration.md#the-org-variables-they-stand-for).

## Notes that Emacs makes too

orgami can open, show and add to the notes that org-roam and org-journal make, and make new ones of the
same form. Put one of these blocks in `preferences.toml`, with your own folder, relative to a folder that
is open. orgami recognises the day of a note by the name of its file, never by its text.

A new file has exactly the lines of its `template`. `{id}` is a new identifier and `{now}` the time, as
Org writes it. A template that has an `:ID:` gets no second one.

### With org-roam dailies

One file for each day, with a property drawer first. Each line that you add is a heading at the end.

```toml
[notes.daily]
mode = "file-per-day"
directory = "daily"
file_name = "{yyyy}-{MM}-{dd}.org"
template = [
  ":PROPERTIES:",
  ":ID:       {id}",
  ":CREATED:  {now}",
  ":END:",
  "#+title: {yyyy}-{MM}-{dd}",
  "#+filetags: :journal:",
]
entry = "* {HH}:{mm} {text}"
entry_under = "file"
```

### With org-journal

One file for each day, which starts with a heading for the date. Each line that you add goes under it.

```toml
[notes.daily]
mode = "file-per-day"
directory = "journal"
file_name = "{yyyy}{MM}{dd}.org"
template = ["* {dd}/{MM}/{yyyy}", ":PROPERTIES:", ":ID:       {id}", ":END:"]
entry = "* {HH}:{mm} {text}"
entry_under = "first-heading"
```

**What is left open.** org-journal can move the open items of the last entry to a new day by itself. orgami
never does. The Journal of today lists the open tasks of the notes of the last days under **Earlier notes**, and
**Carry Over** moves them when you ask:

- it looks at the notes of the last 30 days, or as many as `notes.daily.carry_over_days` says, not at the last
  one only;
- it takes the open tasks, whatever their keyword, but none that has a `SCHEDULED` or a `DEADLINE`: the
  agenda has those on their days;
- each task goes with all that is under it, as with `org-refile`, to the place where `entry_under` puts an entry;
- one **Undo** brings them all back. The note of today, if it was made for them, stays.

If you let Emacs carry over too, set `carry_over = "off"`, so that only one of the two does it.

If your folder has files of both kinds, name the other kind in `also_named`, here
`also_named = ["{yyyy}-{MM}-{dd}.org"]`. When a day has two files, orgami shows the one of `file_name`
and tells you about the other. It never merges or renames them.

### With one file and a date tree

This is the tree that `org-capture` makes with a target `file+olp+datetree`: a heading for the year, one for the
month, one for the day.

```toml
[notes.daily]
mode = "datetree"
datetree_file = "journal.org"
```

The note of a day is then the text under its heading. The Journal shows and changes it like a file.

### With org-roam notes

The name of a new note has its time and its title, and the note has the head that org-roam gives it.

```toml
[notes]
roots = ["notes"]
file_name = "{yyyy}{MM}{dd}{HH}{mm}{ss}-{slug}.org"
slug_separator = "_"
new_note_template = [":PROPERTIES:", ":ID:       {id}", ":END:", "#+title: {title}"]
```

With `slug_separator = "_"`, orgami makes the slug as org-roam does: in lower case, without the usual
accents, with one `_` between the words. Two things differ. orgami cuts a slug that is longer than 100
bytes, and calls it `note` if nothing is left of the title.

If you have several templates in `org-roam-capture-templates`, declare each as a
[kind of note](configuration.md#moving-archiving-and-notes-refile-archive-attach-notes), with its folder, its
file name and its first lines:

```toml
[[notes.kind]]
name = "Reference"
directory = "reference"
file_name = "{slug}.org"
template = [":PROPERTIES:", ":ID:       {id}", ":END:", "#+title: {title}", "#+filetags: :reference:"]
```

## The days of the Journal, seen from Emacs

All that the Journal shows is in your Org files, in forms that Emacs reads. What follows was tried with
Org 9.8.7.

### The properties of a day

The values of `notes.daily.properties` are ordinary properties: in the drawer at the top of the file of the day,
or in that of the heading of the day in a date tree.

```org
:PROPERTIES:
:Mood:     good
:END:
#+title: 2027-02-03
```

`(org-entry-get (point-min) "Mood")` gives `"good"` in that file, and `(org-entry-get nil "Mood" t)` gives it
from any heading below. In a date tree, `(org-entry-get nil "Mood")` does with the cursor in the day.

### Links to a day

When you choose a day after `[[`, orgami writes the first of these that it can:

| What is written | When | In Emacs, `C-c C-o` |
|---|---|---|
| A link to the note, as **Link to Note…** makes it | The day has a note | Opens the note |
| `[[file:days/2027-02-09.org][…]]` | It has none yet, and each day has its file | Opens an empty buffer with that name. Nothing is on the disk until you save it, and the template of orgami is not in it |
| `[2027-02-09 Tue]` | It has none yet, in a date tree | Shows the agenda of that day |

In orgami, a click on any date that is written in a text goes to that day too. `[[2027-02-09]]`, typed by
hand, leads to the day in orgami only: Emacs looks for a heading with that name, and offers to make one.

### Inactive dates in the agenda

The agenda of Emacs leaves out the dates between square brackets. In orgami `agenda.inactive_timestamps = true`
lists them. In Emacs the variable is `org-agenda-include-inactive-timestamps`, which `M-x customize` does not know:

```elisp
(setq org-agenda-include-inactive-timestamps t)
```

It can also be set for one command of `org-agenda-custom-commands`. In an agenda that is open, `v [` shows
them until the next refresh. **Linked to this day**, under the note, has them whatever the preference says.

### Diary lines and holidays

orgami does not read the diary of Emacs, the file of `diary-file`, which `org-agenda-include-diary` adds to the
agenda. Put its lines in an Org file, where both programs read them:

```org
* Birthdays
%%(diary-anniversary 2 3 1993) Zelda is %d
%%(diary-float t 3 1) 18:00 Reading group
```

They must start at the beginning of the line, and use one of
[the seven functions](using.md#anniversaries-computed-dates-and-holidays) that orgami reads. In the Journal, a
line without a time is above the note of the day, after the holidays; one with a time is in **Schedule**.
The holidays are those of [`agenda.holiday`](configuration.md#agenda-agenda), and not those of
`calendar-holidays`.

## Not in this version yet

- `#+SETUPFILE:`. It is kept as it is.
- Diary expressions other than [the seven that orgami reads](limitations.md#on-purpose). They are kept
  as they are, and are on no day.
