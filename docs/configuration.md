# Configuration

The preferences are one text file, `preferences.toml`, in the folder of orgami
([where it is](getting-started.md#where-orgami-keeps-its-own-files)). It is written in
[TOML](https://toml.io). The window **Preferences…** (`Cmd-,`) edits the same file,
so you can use either, or both.

- You need no file at all: every key has a default, and the defaults are those of Org.
- For one Org file, its own lines win: `#+TODO:`, `#+TAGS:`, `#+STARTUP:`, `#+ARCHIVE:` and so on.
- The file is read again when it changes. `ui.language` and `[shortcuts]` apply at the next start.
- A key that orgami does not know is ignored with a warning, and kept.
- A value that is not allowed is an error. orgami then sets the whole file aside without touching
  it, and Org files are read-only until the error is corrected.

## How to read the tables

`[]` after a name means that there can be several, each in its own table with double brackets.
`<WORD>`, `<TAG>`, `<KEY>` and `<ACTION>` stand for a name of yours. So `workspace.area[].name` is
written like this:

```toml
[[workspace.area]]
name = "Garden"
paths = ["garden/**"]
```

## Folders: `workspace`

| Key | Type and default | Effect |
|---|---|---|
| `workspace.roots` | list of folders, `["~/org"]` | The folders that are read, with those inside them. Whole paths, or paths that start with `~/`. The default is never opened: orgami waits until the file names a folder. **Choose Folder…** replaces the whole list |
| `workspace.include` | list of patterns, `["**/*.org"]` | The files that are read. Patterns are relative to a folder; `**/` also stands for no folder at all |
| `workspace.exclude` | list of patterns, `["**/.*"]` | The files and folders left out. It wins over the other two lists |
| `workspace.archives` | list of patterns, `["**/*.org_archive"]` | The files read as archives. They are read-only and never appear in the agenda |
| `workspace.max_file_size_kb` | whole number, `4096` | A larger file is read-only |
| `workspace.watch` | true or false, `true` | The system tells orgami of changes, which then show at once. With or without it, orgami looks as often as `workspace.poll_seconds` says. Without effect on Windows |
| `workspace.poll_seconds` | whole number from 1 to 60, `2` | How many seconds are between two looks for files that another program has changed |
| `workspace.verify_minutes` | whole number from 1 to 60, `5` | How many minutes are between two complete comparisons of the files with what orgami has read. They find the rare change that a look misses, one that keeps the size and the time of the file. A change waits longer to show with a larger number, and nothing else changes: before each write, orgami reads the file again |
| `workspace.area[].name` | text, required | The name of a group of files in the sidebar |
| `workspace.area[].paths` | list of patterns, required | Its files. The first area that matches a file has it |
| `workspace.area[].agenda` | true or false, `true` | Whether its files count for the views, the dates and the calendar export |

Without areas, all files count for the agenda. So does a file that no area claims.

On Windows, write a path between single quotes, as in `roots = ['C:\Users\me\org']`, or with slashes:
between double quotes, TOML reads a backslash as the start of a special character. `~/` is the
folder of your account there too.

## Keywords: `todo`

| Key | Type and default | Effect |
|---|---|---|
| `todo.sequence[].type` | `"sequence"` or `"type"`, `"sequence"` | `"type"` is for kinds of tasks, as `#+TYP_TODO:`: after any of them comes a finished state |
| `todo.sequence[].active` | list of words, `[]` | The open states, in order |
| `todo.sequence[].done` | list of words, required | The finished states |
| `todo.keyword.<WORD>.color` | colour, none | The colour of the keyword |
| `todo.keyword.<WORD>.log_enter` | `"none"`, `"time"` or `"note"`, `"none"` | What is recorded when a task enters this state, as Org's `!` and `@` |
| `todo.keyword.<WORD>.log_leave` | the same, `"none"` | What is recorded when it leaves this state, if the next one records nothing |
| `todo.keyword.<WORD>.key` | one character, none | The letter that chooses this state while the list of states is open |
| `todo.keyword.<WORD>.requires` | list of properties, `[]` | Properties that must have a value when a task enters this state. orgami asks for those that are missing. Properties with `read_only` are not asked for |
| `todo.enforce_dependencies` | true or false, `false` | A task cannot be finished while an entry below it is open, nor before the entries that come first where the entry above them has the property `ORDERED` |
| `todo.enforce_checkbox_dependencies` | true or false, `false` | A task cannot be finished while a box in its own text is not checked |

Without any sequence there are `TODO` and `DONE`. A word can be in one sequence only. A file with
its own keyword lines uses those only.

An entry with the property `NOBLOCKING` never has to wait. The command **Do Entries Below in Order, or
Not** adds and removes `ORDERED`.

## Tags and priorities: `tags`, `priorities`

| Key | Type and default | Effect |
|---|---|---|
| `tags.persistent` | list of tags, `[]` | Tags that are always offered |
| `tags.inherit` | true or false, `true` | Entries also have the tags of those above them |
| `tags.exclude_from_inheritance` | list of tags, `[]` | Tags that are never inherited |
| `tags.column` | whole number, `-77` | Where tags are written on the line. Negative: they end at that column. `0`: one space after the title |
| `tags.group_search` | true or false, `true` | A search for the parent of a group also finds the tags of the group. `false`: it finds the parent alone |
| `tags.group[].parent` | a tag; none | The tag that stands for the others, as `where` in Org's `{ where : a b }`. It may be one of the tags of another group. A group that contains itself is reported, and its tags are taken one by one |
| `tags.group[].tags` | list of tags, required | Tags that go together. They are offered too |
| `tags.group[].exclusive` | true or false, `true` | An entry has at most one of them: adding one takes the others off |
| `tags.key.<TAG>` | one character, none | The letter that adds or removes this tag while a list of tags is open: in the inspector, for several entries, and in the menu of a row. The letters of a `#+TAGS:` line, as in `work(w)`, replace these in their file |
| `tags.color.<TAG>` | colour, none | The colour of the tag |
| `priorities.highest` | capital letter or number, `"A"` | The highest priority |
| `priorities.lowest` | the same, `"C"` | The lowest one |
| `priorities.default` | the same, `"B"` | The one of an entry without priority |

The three priorities are all letters, or all numbers from 0 to 64, written as texts: `"1"`.

A **colour** is `red`, `orange`, `yellow`, `green`, `teal`, `blue`, `purple`, `pink`, `brown` or
`gray`, which follow the light and the dark appearance. Any colour of CSS, such as `"#2f7f5f"`, also
works, and is then the same in both.

## Records: `log`

| Key | Type and default | Effect |
|---|---|---|
| `log.done` | `"none"`, `"time"` or `"note"`, `"none"` | When a task is finished: nothing, the line `CLOSED:`, or the line and a note |
| `log.repeat` | the same, `"time"` | When a repeating task is done and its dates move |
| `log.reschedule` | the same, `"none"` | When a scheduled date changes |
| `log.redeadline` | the same, `"none"` | When a deadline changes |
| `log.into_drawer` | name, `""` | The drawer for these records, usually `"LOGBOOK"`. Empty: in the text of the entry |
| `log.clock_into_drawer` | true, false or a name, `true` | Where clock times go. `true`: the drawer above, or `LOGBOOK`. `false`: the text of the entry |
| `log.states_order_reversed` | true or false, `true` | The latest record comes first |

## Written text: `format`, `durations`, `ids`, `startup`

| Key | Type and default | Effect |
|---|---|---|
| `format.day_names` | language, `"en"` | The day names in the dates that orgami writes. See the warning below |
| `format.property_format` | text, `"%-10s %s"` | The layout of a property: `%s` for the name, then for the value |
| `format.blank_before_new_entry` | `"auto"`, `"always"` or `"never"`, `"auto"` | A blank line before a new entry. `"auto"` does as the entries around it |
| `format.adapt_indentation` | true or false, `false` | Indent dates, properties and records under their title |
| `format.list_indent_offset` | whole number, `0` | More indentation for nested lists, in the note editor |
| `format.duration_display` | `"h:mm"`, `"d h:mm"` or `"decimal"`, `"h:mm"` | How a total of time is shown, in lists, reports and beside a running clock: `26:05`, `1d 2:05` or `26.08h`. Nothing that is written in a file has this form |
| `durations.hours_per_day` | whole number from 1 to 24, `24` | How many hours the `d` of a duration such as `2d` counts, and the days of `"d h:mm"`. `8` is for days of work |
| `durations.days_per_week` | whole number from 1 to 7, `7` | How many of these days the `w` of a duration counts. A month is always 30 days of 24 hours, and a year 365.25, as in Org |
| `ids.ensure` | `"never"`, `"created"`, `"touched"` or `"file"`, `"never"` | `"never"`: no `:ID:` is added. `"created"`: an entry made with **New Entry…**, added to the note of a day or typed in the note editor gets one. `"touched"`: an entry whose text orgami changes gets one too. `"file"`: every entry of a file gets one when orgami writes to the file. See below |
| `ids.case` | `"lower"` or `"upper"`, `"lower"` | The letters of a new ID |
| `ids.link_with_id` | true or false, `false` | Links to entries use their ID, and an entry without one gets it |
| `startup.folded` | `"showeverything"` and the words below, `"showeverything"` | How the outline of a file opens |

With `"created"` and `"touched"` the ID is part of the change. With `"file"` it is a second write,
right after the first. Edit > Undo takes both back at once. Moving, promoting, refiling or archiving
an entry does not change its text: `"touched"` gives it no ID. An entry typed in the note editor is
one whose title was not there when the text was last saved.

The words of `startup.folded` are those of `#+STARTUP:`: `overview`, `content`, `show2levels` to
`show5levels`, `showall`, `showeverything`, `fold` and `nofold`. A file with its own line follows
that line.

**Day names.** The application has the English names only. With another language, every change that
writes a date is refused: "The day names of the language of the preferences are not available."
The preferences get a warning too. Keep `"en"`, even if your Emacs writes other names: Org reads both.

## Typed properties: `property`

In Org, a property is free text. A type gives it an editor and a check in the inspector, and a
column and a total in the views.

| Key | Type and default | Effect |
|---|---|---|
| `property[].key` | name, required | The name in the files. Letter case does not count |
| `property[].label` | text, the name | The name that is shown |
| `property[].type` | a type below, `"text"` | What a value looks like |
| `property[].values` | list of texts | The values of the type `"enum"`: required there, not allowed elsewhere |
| `property[].inherit` | true or false, `false` | Entries have the value of those above them |
| `property[].read_only` | true or false, `false` | The inspector shows it and does not edit it |

| Type | Example of a value |
|---|---|
| `"text"` | any text of one line |
| `"integer"` | 12 |
| `"decimal"` | 12.50 |
| `"duration"` | 1:30 |
| `"enum"` | one of `values` |
| `"date"` | 2026-12-02 |
| `"url"` | https://example.org |
| `"uuid"` | an identifier of 36 characters |

A value that does not match its type stays as it is in the file. `Effort` is a duration without
being declared. A property with a list `NAME_ALL` in the file is an `"enum"`.

## Agenda: `agenda`

| Key | Type and default | Effect |
|---|---|---|
| `agenda.deadline_warning_days` | whole number, `14` | How many days before it a deadline is announced. `0`: never. `-5`: five days for all, whatever a deadline says itself |
| `agenda.diary_date_style` | `"american"`, `"european"` or `"iso"`, `"american"` | The order of day, month and year in the dates that Emacs computes, such as `%%(diary-cyclic 14 1 31 2026)`: month first, day first or year first. `org-anniversary` and `org-class` always have the year first |
| `agenda.skip_scheduled_if_done` | true or false, `false` | Hide the scheduled date of finished tasks |
| `agenda.skip_deadline_if_done` | true or false, `false` | Hide the deadline of finished tasks |
| `agenda.skip_timestamp_if_done` | true or false, `false` | Hide the other dates of finished tasks |
| `agenda.dim_blocked` | true, false or `"hide"`, `true` | How lists and the calendar show the tasks that have to wait, if one of the two keys `todo.enforce_` is on: pale, like the others, or not at all. Those that wait only for a box are pale with `"hide"` too |
| `agenda.week_start` | day in English, `"monday"` | The first day of a week, in the small calendar, in the views and in `this-week` |
| `agenda.default_event_minutes` | 1 to 1440, `60` | The length of an event without an end, in the calendar and its export |
| `agenda.color_by` | `"category"`, `"keyword"` or `"tag"`, `"category"` | What gives an entry its colour in the calendar |
| `agenda.log_mode` | list of `"closed"`, `"clock"`, `"state"`, `[]` | Records that the agenda also shows |
| `agenda.default_span` | a span below, `"week"` | What the calendar shows at the start, as long as nothing was shown before. Without this key in the file, orgami starts with the first view |
| `agenda.day_start_hour` | 0 to 23, `7` | The hour at which the calendar opens. The hours before it are shaded |
| `agenda.day_end_hour` | 1 to 24, `20` | The hours from here on are shaded |
| `agenda.habit.preceding_days` | 0 to 366, `21` | How many days before today the graph of a habit shows |
| `agenda.habit.following_days` | 0 to 366, `7` | How many days the graph shows from today on, today included |
| `agenda.habit.only_for_today` | true or false, `true` | List habits on today only, not on the other days for which they are scheduled |
| `agenda.habit.show_all_today` | true or false, `false` | List every habit on today, also those that are not due yet |
| `agenda.holiday[].name` | text, required | The name of a day that is shown each year in the calendar and in the lists of days |
| `agenda.holiday[].date` | month and day, none | The same date each year: `"12-25"` |
| `agenda.holiday[].float.month` | 1 to 12, required in `float` | A day of the week in this month |
| `agenda.holiday[].float.weekday` | day in English, required in `float` | Which day of the week |
| `agenda.holiday[].float.rank` | 1 to 5 or -1 to -5, required in `float` | Which one of the month: `1` is the first, `-1` the last |
| `agenda.holiday[].easter` | -366 to 366, none | Days after Easter Sunday; before it if negative |

A **span** is `"day"`, `"week"`, `"fortnight"`, `"month"`, `"year"`, or a number of days from today. The
calendar has no view of a fortnight: it takes the shortest view that is long enough, here the month.

A **holiday** has a name and exactly one of `date`, `float` and `easter`. orgami knows none of its own:

```toml
[[agenda.holiday]]
name = "Christmas Day"
date = "12-25"

[[agenda.holiday]]
name = "Thanksgiving"
float = { month = 11, weekday = "thursday", rank = 4 }

[[agenda.holiday]]
name = "Easter Monday"
easter = 1
```

## Views: `view`

A view is a page of the sidebar, made of one or more lists called blocks. Four come with orgami:
Today, Upcoming, Deadlines and [Stuck Projects](#projects-projects). A view of yours with one of
these English names replaces it.

| Key | Type and default | Effect |
|---|---|---|
| `view[].name` | text, required | The name in the sidebar |
| `view[].key` | text without space, none | Opens the view: type it in **Go to View…** (`Cmd-Shift-G`) or in the Command Palette. Its characters are typed one after the other |
| `view[].block[].title` | text, `""` | The title above the list |
| `view[].block[].query` | query, required without `agenda` | Which entries are listed |
| `view[].block[].agenda` | a span, none | Show the agenda of these days. `query` then only leaves entries out |
| `view[].block[].group_by` | see below, `"none"` | How the list is divided |
| `view[].block[].sort` | list, `[]` | `priority`, `scheduled`, `deadline`, `closed`, `title`, `category`, `keyword` or a declared property. A `-` in front reverses |
| `view[].block[].columns` | list of properties, `[]` | Declared properties, shown as columns |
| `view[].block[].sum` | property, none | Add up a property of type integer, decimal or duration, or `"CLOCKSUM"`: the clocked time |
| `view[].block[].period` | see below, none | Only the entries of these days |

`group_by` is `"day"`, `"month"`, `"category"`, `"keyword"`, `"tag"`, `"parent"`, `"file"`,
`"none"`, or `"property:"` and the name of a declared property.

A total uses the values written in the entries themselves, not inherited ones. Values that are
missing or cannot be read are counted beside it.

A `period` is `closed:`, `sched:`, `dead:`, `date:` or `clocked:`, then a [date of the
queries](#queries) other than `any` and `none`: `"closed:last-month"`. With `clocked:`, only the time
clocked in the period counts:

```toml
[[view]]
name = "Time spent"

  [[view.block]]
  title = "By category"
  query = "todo:any or todo:none"
  period = "clocked:this-month"
  sum = "CLOCKSUM"
  group_by = "category"
```

### Queries

The same language serves the views, the search field and the calendar export. A plain word is
searched in titles and texts, whatever its letter case. Conditions side by side must all hold, as
with `and`. `or`, `not` and parentheses work as usual. Put quotes around a value with a space.

| Filter | Finds |
|---|---|
| `todo:WAIT`, `todo:any`, `todo:none`, `todo:active`, `todo:done` | A state |
| `done` | Finished tasks |
| `project`, `stuck` | A [project](#projects-projects), and a project without a next action |
| `blocked` | An open task that has to wait, if `todo.enforce_dependencies` or `todo.enforce_checkbox_dependencies` is on |
| `tag:garden` | A tag, inherited ones included. If the tag is the parent of a group, in the preferences or in a `#+TAGS:` line of a file that is listed, the tags of the group too, at any depth and whatever their letter case (`tags.group_search`) |
| `cat:Home` | A category |
| `prio:A`, `prio:>=B` | A priority |
| `level:2`, `level:<3`, `level:>=2` | The level of a heading, `1` for those that are under no other. In a file with `#+STARTUP: odd`, they count 1, 2, 3 as in Org |
| `prop:Effort>=1:30`, `prop:Place~shed` | A property, with `=`, `!=`, `<`, `<=`, `>`, `>=`, or `~` for "contains" |
| `sched:today`, `dead:<+7d`, `closed:this-week` | A scheduled date, a deadline, a closing date |
| `date:2026-12` | Any active date |
| `file:garden` | A file |

A date is a day, a month, a year, `today`, `+7d`, `this-week`, `last-month`, a range such as
`2026-12-01..2026-12-15`, `any` or `none`. Repetitions are not counted in queries: only the date
that is written. A computed date, such as `<%%(diary-float t 4 2)>`, is on each of its days. To sort
and to group, it is on the next of them, today included, or on the last one if all are past.

## Projects: `projects`

| Key | Type and default | Effect |
|---|---|---|
| `projects.match` | query, `"level:2 not todo:DONE"` | Which entries are projects. `project` and `stuck` have no meaning here |
| `projects.next_keywords` | list of words, `["TODO", "NEXT", "NEXTACTION"]` | A project goes on while a heading in it, its own included, has one of these states. `"*"`: any open state of the file |
| `projects.next_tags` | list of tags, `[]` | The same for the tags written on the heading. `"*"`: any tag |
| `projects.next_text` | text, `""` | The same for a text anywhere in the project. It is plain text, and capital letters matter |

A project without any of these is stuck: the view **Stuck Projects** lists it, and `stuck` finds it in
the queries. The headings are searched at every depth, archived and commented ones too. With
nothing in the three `next_` keys, no project is stuck and the view says so.

## New entries: `capture`

| Key | Type and default | Effect |
|---|---|---|
| `capture.position` | see below, `"first-child"` | Where a new entry goes among those of its place |
| `capture.template[].name` | text, required | The name in the list of templates |
| `capture.template[].key` | text without space, none | Type it in the list of templates to choose this one |
| `capture.template[].target.file` | path | A file, relative to a folder that is open |
| `capture.template[].target.datetree` | path | The same, at today's date in a date tree |
| `capture.template[].target.outline` | list of titles, `[]` | The headings that lead to the place, for `file` and `datetree` |
| `capture.template[].target.selected` | `true` | Under the selected entry |
| `capture.template[].target.ask` | `true` | You choose each time |
| `capture.template[].keyword` | word, none | The state. Without it, a plain heading |
| `capture.template[].tags` | list of tags, `[]` | The tags |
| `capture.template[].scheduled` | `"none"`, `"today"` or `"ask"`, `"none"` | The scheduled date. `"ask"` proposes today |
| `capture.template[].deadline` | the same, `"none"` | The deadline |
| `capture.template[].properties.<KEY>` | text, none | A property of the new entry |
| `capture.template[].body` | text, `""` | The text under the title, taken as it is. No placeholder is replaced |
| `capture.template[].position` | as `capture.position`, that one | The place, for this template |

`target` is required. It has exactly one of `file`, `datetree`, `selected` and `ask`:
`target = { file = "inbox.org", outline = ["Home"] }`. The headings must exist: orgami does not
create a heading that may be a mistyped name.

A position is `"first-child"`, `"last-child"`, `"by-date-desc"` or `"ask"`. With `"by-date-desc"` the
new entry goes among the open ones, from the latest date to the earliest; entries without a date
come first.

## Moving, archiving and notes: `refile`, `archive`, `notes`

| Key | Type and default | Effect |
|---|---|---|
| `refile.targets[].scope` | `"workspace"`, required | Refile offers the headings of all the files |
| `refile.targets[].max_level` | whole number, required | How deep these headings go. Without any target, Refile offers the top headings of the same file |
| `archive.location` | text with `::`, `"%s_archive::"` | A file, `::` and a heading. `%s` is the name of the file of the entry |
| `attach.directory` | folder, `"data"` | Where the files are that `attachment:` links name, for an entry with an ID and no `DIR` property. Relative to the folder of the file of the entry |
| `attach.open_extensions` | list of extensions, `[]` | Attached files that orgami may have the system open, beside documents. See below |
| `notes.roots` | list of folders, `["notes"]` | The folders of notes, relative to a folder that is open. Empty: no notes |
| `notes.new_note_template` | list of lines, `["#+title: {title}"]` | The first lines of a new note. `{title}`, `{yyyy}`, `{MM}`, `{dd}`, `{HH}`, `{mm}`, `{now}` and `{id}` are replaced |
| `notes.file_id` | true or false, `true` | A new note has an ID, unless its template gives one |
| `notes.file_name` | text, `"{slug}.org"` | The name of the file of a new note. `{slug}` is its title made a name; `{yyyy}`, `{MM}`, `{dd}`, `{HH}`, `{mm}` and `{ss}` are its time. A name that is taken gets a number |
| `notes.slug_separator` | `"-"` or `"_"`, `"-"` | What is between the words of `{slug}`. With `"_"` the slug is made as org-roam makes it |
| `notes.kind[].name` | text, required | A kind of notes of your own: **New Note…** asks which kind, and Note is what you have without them |
| `notes.kind[].directory` | folder, `""` | Where its notes are, below the folder of notes. Never outside it. Empty: that folder itself |
| `notes.kind[].file_name` | text, that of `notes.file_name` | The names of these files, with the same words in braces |
| `notes.kind[].template` | list of lines, that of `notes.new_note_template` | Their first lines, with the same words in braces |
| `notes.daily.mode` | `"file-per-day"`, `"datetree"` or `"off"`, `"file-per-day"` | The note of a day: a file, a heading in a date tree, or none |
| `notes.daily.directory` | folder, `"journal"` | The folder of these files |
| `notes.daily.file_name` | text, `"{yyyy}-{MM}-{dd}.org"` | The names of these files |
| `notes.daily.template` | list of lines, `["#+title: {yyyy}-{MM}-{dd}"]` | Their first lines |
| `notes.daily.datetree_file` | file, `"journal.org"` | The file, for `"datetree"` |
| `notes.daily.also_named` | list of texts, `[]` | Other names that a file which is there may have. A new file never gets one |
| `notes.daily.entry` | text, `"* {HH}:{mm} {text}"` | The heading that Add to Today’s Note… makes. `{text}` is what you type; its level is that of its place |
| `notes.daily.entry_under` | `"file"` or `"first-heading"`, `"file"` | Where it goes: at the end of the file, or last under the first heading |
| `notes.daily.tasks` | `"off"`, `"schedule"` or `"show"`, `"off"` | The day of an open task without a date in the note of a day: none, as in Emacs; the day of the note, for which it is scheduled when a command gives it its keyword; the day of the note, on which orgami lists it without writing anything |
| `notes.weekly.mode` | `"file"`, `"datetree"` or `"off"`, `"off"` | The note of a week: a file, a heading in a date tree, or none |
| `notes.weekly.directory` | folder, `"journal"` | The folder of these files |
| `notes.weekly.file_name` | text, `"{xxxx}-W{ww}.org"` | The names of these files |
| `notes.weekly.template` | list of lines, `["#+title: {xxxx}-W{ww}"]` | Their first lines |
| `notes.weekly.datetree_file` | file, `"journal.org"` | The file, for `"datetree"` |
| `notes.weekly.also_named` | list of texts, `[]` | Other names that a file which is there may have |
| `notes.monthly.mode` | `"file"`, `"datetree"` or `"off"`, `"off"` | The note of a month: a file, a heading in a date tree, or none |
| `notes.monthly.directory` | folder, `"journal"` | The folder of these files |
| `notes.monthly.file_name` | text, `"{yyyy}-{MM}.org"` | The names of these files |
| `notes.monthly.template` | list of lines, `["#+title: {yyyy}-{MM}"]` | Their first lines |
| `notes.monthly.datetree_file` | file, `"journal.org"` | The file, for `"datetree"` |
| `notes.monthly.also_named` | list of texts, `[]` | Other names that a file which is there may have |
| `notes.yearly.mode` | `"file"`, `"datetree"` or `"off"`, `"off"` | The note of a year: a file, a heading in a date tree, or none |
| `notes.yearly.directory` | folder, `"journal"` | The folder of these files |
| `notes.yearly.file_name` | text, `"{yyyy}.org"` | The names of these files |
| `notes.yearly.template` | list of lines, `["#+title: {yyyy}"]` | Their first lines |
| `notes.yearly.datetree_file` | file, `"journal.org"` | The file, for `"datetree"` |
| `notes.yearly.also_named` | list of texts, `[]` | Other names that a file which is there may have |

**Attached files.** A file opened by the system is handed to another program, which orgami does not
control. So orgami asks the system to open only documents of your folders, by their extension:
`pdf`, `txt`, `md`, `csv`, `tsv`, `log`, `rtf`, `png`, `jpg`, `jpeg`, `gif`, `bmp`, `tif`, `tiff`,
`webp`, `heic`, `odt`, `ods`, `odp`, `docx`, `xlsx`, `pptx`, `epub`, `mp3`, `m4a`, `wav`, `flac`,
`ogg`, `mp4`, `m4v`, `mov`, `mkv`, `webm`, `ics`, `vcf` and `eml`. `attach.open_extensions` adds
others, in lower case and without the dot, such as `["html", "zip"]`: add only those of files that you
trust. The extensions of programs and scripts, such as `exe`, `command`, `sh` or `docm`, cannot be
added: that is an error of the preferences, and orgami never opens these files.

orgami makes only files whose name Windows, macOS and Linux all take, as your files may go from one to
the other. A name cannot have `< > : " / \ | ? *` or a control character, end with a dot or a space, have
more than 255 bytes (an accented letter counts for two or more), or be a word that Windows reserves, with
or without an extension: `CON`, `PRN`, `AUX`, `NUL`, `COM0` to `COM9`, `LPT0` to `LPT9`, `CONIN$`, `CONOUT$`.

- A name made from a title is adapted: the note "Con" is `con_.org`.
- A name that you write in the preferences is not changed: `file_name` (with its folders),
  `datetree_file`, `archive.location`, `ical.output`, and the `file` and `datetree` of a capture template.
  You get a warning that says what is wrong, and the preferences apply. A file that is there is used under any name, and a new file of
  that name is refused; but a new archive is made, as Emacs does, where the system takes its name.

A line `#+ARCHIVE:` in a file wins over `archive.location`. A template that is empty, or starts with a
heading, has no place for the ID of the file: with `notes.file_id = true` such a note is refused, unless
the template has an `:ID:` of its own. In `notes.kind[].template` this is an error of the
preferences at once.

The templates of notes for a day, a week, a month or a year know `{yyyy}`, `{MM}`, `{dd}`, `{HH}`, `{mm}`,
`{now}` (the time, as Org writes it) and `{id}` (a new identifier); their file names know the first three.
The dates of a week, a month or a year are those of its first day. For a week there are also `{ww}`, its
number, and `{xxxx}`, the year that the week belongs to: 1 January 2027 is in week 53 of 2026. They follow
ISO 8601, where a week starts on Monday, whatever `agenda.week_start` says. A file name with `{ww}` must
have `{xxxx}` too. In a date tree, the note of a week is a heading such as `2026-W53` under its year. See
[Notes and the note of the day](using.md#notes-and-the-note-of-the-day).

## Reminders, git and calendar: `reminder`, `notifications`, `menu_bar`, `git`, `ical`, `report`, `calendar`

| Key | Type and default | Effect |
|---|---|---|
| `reminder[].query` | query, required | The entries to be reminded of |
| `reminder[].before` | list such as `["1d", "2h"]`, `[]` | How long before: `min`, `h`, `d` or `w`. Empty: at the time itself |
| `reminder[].all_day_at` | time, `"09:00"` | When, for a date without time. Only the `d` and `w` of `before` count for it |
| `reminder[].whole_days` | true or false, `true` | Announce dates without time too |
| `reminder[].dates` | list among `"scheduled"`, `"deadline"` and `"timestamp"`, `["scheduled", "deadline", "timestamp"]` | Which dates of an entry are announced. `"timestamp"`: the active dates in its title and text |
| `notifications.show_title` | true or false, `true` | A notification of the system has the title and the date of the entry. `false`: it says only that something is due; the window still names it |
| `notifications.sound` | true or false, `true` | A notification makes the sound of the system. On macOS only: elsewhere the system decides |
| `notifications.banner` | true or false, `true` | A new reminder opens a banner in the window. Without it, the status bar still says how many there are |
| `notifications.missed_days` | whole number from 0 to 30, `7` | At the start, list what fell due while orgami was closed, up to so many days back. `0`: nothing |
| `notifications.most_at_once` | whole number from 1 to 10, `3` | When more reminders than that fall due together, one notification of the system stands for all |
| `menu_bar.show` | list among `"scheduled"`, `"late"`, `"deadline"`, `"warning"`, `"timestamp"` and `"diary"`, `["scheduled", "late", "deadline", "warning", "timestamp", "diary"]` | Which entries of today the menu of the menu bar or the tray has. `"late"`: planned earlier or past the deadline, and not done. `"warning"`: with a deadline soon. `"diary"`: the lines `%%(…)`. The open tasks of the note of the day are always there |
| `menu_bar.items` | whole number from 1 to 40, `15` | How many entries the menu names at most. A last line says how many others there are |
| `menu_bar.title_length` | whole number from 20 to 200, `60` | How many characters of a title the menu shows |
| `menu_bar.view` | name of a view, `""` | The menu has the entries of this view in place of those of today, whatever `menu_bar.show` says. Empty: today. So is a name that no view has, with a warning |
| `git.enabled` | true or false, `false` | Add the commands Sync and Show Sync Log |
| `git.repository` | whole path, `"~/org"` | The top folder of the repository |
| `git.pull` | true or false, `true` | A synchronisation begins with `git pull`. Without it, a push is refused as long as the remote has commits that you do not have |
| `git.push` | true or false, `true` | It ends with `git push`. Without it, the commits stay on this computer |
| `git.commit_message` | text, `"update"` | The message of the commits. It can have `{yyyy}`, `{MM}`, `{dd}`, `{HH}` and `{mm}` for the date and the time, `{count}` for the number of files and `{host}` for the name of this computer. `{{` and `}}` are braces |
| `ical.enabled` | true or false, `false` | Add the command Export Calendar |
| `ical.output` | whole path, `"~/org/orgami.ics"` | The file that is written. It cannot be an Org file |
| `ical.include` | query, `"sched:any or dead:any"` | The entries that are exported |
| `ical.include_holidays` | true or false, `false` | Export the days of `agenda.holiday` too, for `ical.horizon_days` from today |
| `ical.dates` | list among `"scheduled"`, `"deadline"`, `"timestamp"` and `"diary"`, `["scheduled", "deadline", "timestamp", "diary"]` | Which dates of an entry become events. `"timestamp"`: the active dates in its title and text. `"diary"`: the lines `%%(…)` |
| `ical.scheduled_prefix` | text, `""` | What comes before the title of the event of a `SCHEDULED:` date, such as `"To do: "` |
| `ical.deadline_prefix` | text, `""` | The same for a `DEADLINE:` |
| `ical.categories` | list among `"tags"`, `"own-tags"`, `"category"` and `"keyword"`, `["tags"]` | What the categories of an event are, in this order. `"tags"`: the tags of the entry with those it inherits; `"own-tags"`: only those of its title |
| `ical.horizon_days` | whole number from 1 to 3660, `366` | How many days ahead an event is written for each date, where a calendar has no rule for the repeats. The holidays go as far |
| `report.csv_separator` | `"comma"`, `"semicolon"` or `"tab"`, `"comma"` | What is between two columns of an exported report |
| `report.csv_byte_order_mark` | true or false, `false` | Begin an exported report with the mark by which Excel knows accented letters |
| `calendar.system_events` | true or false, `false` | Show the [events of the calendar of the system](using.md#events-of-the-system) beside your entries. They are only read. During a dry run, only those of `calendar.ics` are |
| `calendar.system_calendars` | list of names, `[]` | Only the events of these calendars, of the system and of files. Empty: of all |
| `calendar.ics` | list of paths, `[]` | With `system_events`, also the events of these [calendar files](using.md#calendar-files), on every system. A file, or a folder with `.ics` files. A path may start with `~/`, or at the folder of the preferences |

See [Git and calendar export](git-and-export.md) and [Reminders](using.md#reminders). Reminders are shown in
the window of orgami, while it runs, and as notifications of the system if `ui.notifications` is true.
Without a rule there are none.

## Safety and Emacs: `safety`, `emacs`

| Key | Type and default | Effect |
|---|---|---|
| `safety.dry_run` | true or false, `false` | Check changes, tell about them, and write no Org file |
| `safety.backup_keep_days` | whole number, at least 1, `30` | A backup is kept at least that long |
| `safety.backup_keep_count` | whole number, at least 1, `200` | And at least that many are kept for each file |
| `emacs.lock_files` | `"warn"`, `"refuse"` or `"ignore"`, `"warn"` | What happens when Emacs has unsaved changes to the file: see [Living with Emacs](emacs.md) |

## Interface: `ui`, `editor`, `diagnostics`, `shortcuts`

| Key | Type and default | Effect |
|---|---|---|
| `ui.theme` | `"system"`, `"light"` or `"dark"`, `"system"` | The appearance |
| `ui.language` | `"system"`, `"en"` or `"fr"`, `"system"` | The language of the interface, at the next start |
| `ui.palette` | text, `""` | The colours: `"garnet"` (ink on cream paper, one dark red), `"slate"` (grey and blue), `"azure"` (deep blue on white), `"lime"` (bright lime on a blue that is nearly black), `"violet"` (violet on the blue of the night), or the name of [a palette of yours](#a-palette-of-yours). Each has a light and a dark appearance, between which `ui.theme` chooses. Empty, those of the layout: `garnet` in the layout `journal`, `slate` in the others |
| `ui.layout` | `"journal"`, `"panes"`, `"focus"`, `"planner"` or `"strip"`, `"journal"` | How the window is arranged: one page at a time under three tabs, three panes, one column, the day with the entries to plan beside it, or a narrow window at the edge of the screen. A layout moves things; every command does the same in each. See [Layouts](using.md#layouts) |
| `ui.density` | `"comfortable"` or `"compact"`, `"comfortable"` | The height of rows |
| `ui.font_scale` | number above 0, `1.0` | The size of the text |
| `ui.user_stylesheet` | file, `""` | A style sheet of yours, read after that of orgami. A path without `/` or `~/` in front starts at the folder of `preferences.toml`. A change of the file shows at once in the open windows; while the file is missing, orgami says so and goes on without it |
| `ui.menu_bar_item` | true or false, `true` | Show orgami in the menu bar, or in the tray of Windows and Linux, while it runs, with the agenda of today: see [Using orgami](using.md#in-the-menu-bar-or-the-tray) |
| `ui.notifications` | true or false, `true` | Show reminders as [notifications of the system](using.md#notifications-of-the-system) too, where it has them. Not during a dry run |
| `ui.global_capture_shortcut` | shortcut, `""` | A shortcut that opens the capture sheet from any application, such as `"Ctrl-Alt-Cmd-N"`: `Cmd` or `Ctrl` with a key, or a function key. On macOS only: elsewhere it is kept and not used |
| `ui.sidebar.groups` | list among `"views"`, `"pinned"`, `"recent"`, `"files"`, `"notes"`, `"categories"` and `"tags"`, each at most once; `["views", "pinned", "recent", "files", "notes", "categories", "tags"]` | The groups of the sidebar, in this order. One that is left out is not shown |
| `ui.sidebar.notes` | `"tree"` or `"flat"`, `"tree"` | The notes of the sidebar in their folders, or all in one list |
| `ui.strip.side` | `"right"` or `"left"`, `"right"` | The edge of the screen where the narrow window is put |
| `ui.strip.on_top` | true or false, `false` | Keep the narrow window above the others |
| `editor.keymap` | `"macos"`, `"emacs"` or `"vim"`, `"macos"` | The keys of the note editor: see [Keyboard](keyboard.md#the-note-editor) |
| `editor.inline_images` | `"file"`, `"always"` or `"never"`, `"file"` | Whether the note editor shows the images that a text links to when it opens. `"file"`: as the line `#+STARTUP:` of the file says, with `inlineimages` or `noinlineimages`; hidden without one |
| `diagnostics.not_keywords` | list of words, `[]` | Words in capitals that must not be reported as unknown keywords, such as acronyms |
| `diagnostics.off` | list of kinds, `[]` | The kinds of notices that are not looked for: `"setup-file-ignored"`, `"probable-keyword"`, `"invalid-property"`, `"duplicate-id"`, `"unknown-tag"`, `"planning-in-body"`, `"planning-letter-case"`, `"priority-letter-case"`, `"day-name-mismatch"`, `"diary-expression"`, `"unreadable-habit"`, `"tag-expression"`, `"group-contains-itself"`. The problems of the preferences, and what orgami refused, always show |
| `shortcuts.<ACTION>` | shortcut | The shortcut of a command. An empty text removes it. The names are in [Keyboard](keyboard.md) |

### A palette of yours

A palette is a CSS file in the folder `themes`, beside `preferences.toml`: `themes/moss.css` is the palette
`moss`, and `ui.palette = "moss"` applies it. The **Preferences…** window offers every file of the folder
beside the palettes of orgami. A file with the name of one of those, such as `garnet.css`, is not used.

The file gives a colour to each token of the table, once for the light appearance and once for the dark one.
A colour is one of CSS (`#2f6242`, `#1c241c29` where the last two digits say how opaque it is, `white`,
`rgb(47, 98, 66)`), or the name of another token, whose colour it then has. Whatever else is in the file is
left out: for anything but colours there is `ui.user_stylesheet`, which is read after the palette and has the
last word.

This is a whole palette, to copy and to change:

```css
.root {
  -og-window: #f3f5ee; -og-surface: #fdfdf9; -og-inspector: #f8f9f3;
  -og-hover: #e8ede0; -og-selected: #d5e3c6; -og-selected-inactive: #e2e6da;
  -og-control: white; -og-control-raised: white; -og-control-pressed: #d6ddca;
  -og-chip: #e9ede1; -og-block: #1c241c0a; -og-veil: #1c241c29;
  -og-text: #1c241c; -og-text-secondary: #4b564b; -og-text-faint: #5b665b;
  -og-text-disabled: #98a398; -og-text-on-accent: white;
  -og-line: #d9dfd0; -og-line-strong: #adb8a5;
  -og-accent: #2f6242; -og-accent-pressed: #234a32; -og-accent-text: #2f6242;
  -og-focus: -og-accent-text; -og-focus-on-accent: #bfe3cb;
  -og-red: #b02c22; -og-orange: #984700; -og-yellow: #6d5300; -og-green: #2a6b2f;
  -og-teal: #0c626c; -og-blue: #2a59ad; -og-purple: #6d3fae;
  -og-pink: #9f2f69; -og-brown: #6d4d30; -og-gray: #565f56;
  -og-overdue: -og-red; -og-late: -og-orange; -og-soon: -og-orange;
  -og-notice: -og-orange; -og-open: -og-accent-text; -og-done: -og-gray;
  -og-habit-clear: -og-blue; -og-habit-ready: -og-green;
  -og-habit-alert: -og-yellow; -og-habit-overdue: -og-red;
  -og-habit-clear-pale: -og-blue; -og-habit-ready-pale: -og-green;
  -og-habit-alert-pale: -og-yellow; -og-habit-overdue-pale: -og-red;
  -og-base: #e6eadf;
}
@media (prefers-color-scheme: dark) {
  .root {
    -og-window: #161b16; -og-surface: #1b211b; -og-inspector: #161b16;
    -og-hover: #252d25; -og-selected: #2f4a36; -og-selected-inactive: #323b32;
    -og-control: #252d25; -og-control-raised: #4d594d; -og-control-pressed: #3c463c;
    -og-chip: #2c352c; -og-block: #ecf2ea0f; -og-veil: #00000080;
    -og-text: #ecf2ea; -og-text-secondary: #b7c2b5; -og-text-faint: #9eaa9c;
    -og-text-disabled: #657064; -og-text-on-accent: #161b16;
    -og-line: #2d362d; -og-line-strong: #4e5b4e;
    -og-accent: #8fd3a4; -og-accent-pressed: #74b98a; -og-accent-text: #8fd3a4;
    -og-focus: -og-accent-text; -og-focus-on-accent: #161b16;
    -og-red: #ff8f80; -og-orange: #f2a765; -og-yellow: #dfc35f; -og-green: #9ccf7c;
    -og-teal: #76c8ce; -og-blue: #a0bdf8; -og-purple: #cdaff4;
    -og-pink: #f29dc4; -og-brown: #d4ae8c; -og-gray: #b0bab0;
    -og-overdue: -og-red; -og-late: -og-orange; -og-soon: -og-orange;
    -og-notice: -og-orange; -og-open: -og-accent-text; -og-done: -og-gray;
    -og-habit-clear: -og-blue; -og-habit-ready: -og-green;
    -og-habit-alert: -og-yellow; -og-habit-overdue: -og-red;
    -og-habit-clear-pale: -og-blue; -og-habit-ready-pale: -og-green;
    -og-habit-alert-pale: -og-yellow; -og-habit-overdue-pale: -og-red;
    -og-base: #374237;
  }
}
```

It applies at once, and again a moment after each change of the file. If there is no such file, if it cannot be
read, or if a token has no colour, orgami says so among the notices, with the name of the file and of the first
token that lacks one, and shows the colours of the layout until that is corrected.

Text should have a contrast of 4.5 to 1 with what it is on, and the ring of the focus 3 to 1. orgami does not
check that in a palette of yours.

| Token | What it colours |
|---|---|
| `-og-window` | The window: its bars, the sidebar |
| `-og-surface` | What is read and written on: lists, pages, calendars |
| `-og-inspector` | The pane of the details |
| `-og-hover` | A row under the pointer; the band of a day opened in the month |
| `-og-selected` | What is selected, in the part of the window that has the keyboard |
| `-og-selected-inactive` | What is selected in another part |
| `-og-control` | Fields and buttons |
| `-og-control-raised` | The button that is chosen among several, such as the views |
| `-og-control-pressed` | A button while it is pressed |
| `-og-chip` | The ground of small labels |
| `-og-block` | Over the surface: the ground of blocks of code and quotations. Nearly transparent |
| `-og-veil` | Over what is behind a drawer. Half transparent |
| `-og-text` | The text |
| `-og-text-secondary` | Text that comes second: dates, places, hints |
| `-og-text-faint` | Text that steps back further |
| `-og-text-disabled` | What cannot be used now |
| `-og-text-on-accent` | Text on the accent |
| `-og-line` | Thin lines between things |
| `-og-line-strong` | Lines that must be seen: frames of fields, the line under a bar |
| `-og-accent` | The one strong colour, as a ground: today, the main button. A light tint of it is under the day of today in the calendar |
| `-og-accent-pressed` | The same while it is pressed |
| `-og-accent-text` | The accent as text and in icons: links, the tab that is open |
| `-og-focus` | The ring around what has the keyboard |
| `-og-focus-on-accent` | That ring on the accent |
| `-og-red` | These ten are the colours of keywords, tags and categories, as text and in icons, and of the headings in the note editor |
| `-og-orange` |  |
| `-og-yellow` |  |
| `-og-green` |  |
| `-og-teal` |  |
| `-og-blue` |  |
| `-og-purple` |  |
| `-og-pink` |  |
| `-og-brown` |  |
| `-og-gray` |  |
| `-og-overdue` | A date that is past, with work left |
| `-og-late` | What was planned for an earlier day |
| `-og-soon` | A deadline that comes near |
| `-og-notice` | A remark, a refusal |
| `-og-open` | A keyword without a colour of its own, not done |
| `-og-done` | The same, done |
| `-og-habit-clear` | The graph of a habit: a day on which it was too early |
| `-og-habit-ready` | A day on which it could be done |
| `-og-habit-alert` | The last day for it |
| `-og-habit-overdue` | A day on which it was late |
| `-og-habit-clear-pale` | The same four, paler, for the days to come and for past days on which nothing had to be done |
| `-og-habit-ready-pale` |  |
| `-og-habit-alert-pale` |  |
| `-og-habit-overdue-pale` |  |
| `-og-base` | What the parts without a colour of their own are derived from, such as scroll bars |

## The Org variables they stand for

If you have set one of these variables in Emacs, give the same value to the key. Otherwise Emacs
and orgami write the same change in two different ways.

| Org variable | Key |
|---|---|
| `org-directory`, `org-agenda-files` | `workspace.roots`, `workspace.area` |
| `org-todo-keywords` | `todo.sequence`; `key`, `log_enter` and `log_leave` of `todo.keyword` |
| `org-todo-keyword-faces` | `color` of `todo.keyword` |
| `org-enforce-todo-dependencies`, `org-enforce-todo-checkbox-dependencies` | `todo.enforce_dependencies`, `todo.enforce_checkbox_dependencies` |
| `org-tag-alist`, `org-tag-persistent-alist` | `tags.persistent`, `tags.group`, `tags.key` |
| `org-use-tag-inheritance` | `tags.inherit` |
| `org-tags-exclude-from-inheritance` | `tags.exclude_from_inheritance` |
| `org-group-tags` | `tags.group_search` |
| `org-tags-column` | `tags.column` |
| `org-priority-highest`, `org-priority-lowest`, `org-priority-default` | `priorities.highest`, `priorities.lowest`, `priorities.default` |
| `org-log-done` | `log.done` |
| `org-log-into-drawer` | `log.into_drawer` |
| `org-log-reschedule`, `org-log-redeadline` | `log.reschedule`, `log.redeadline` |
| `org-log-repeat` | `log.repeat` |
| `org-log-states-order-reversed` | `log.states_order_reversed` |
| `org-clock-into-drawer` | `log.clock_into_drawer` |
| `org-property-format` | `format.property_format` |
| `org-adapt-indentation` | `format.adapt_indentation` |
| `org-blank-before-new-entry` | `format.blank_before_new_entry`, for headings |
| `org-list-indent-offset` | `format.list_indent_offset` |
| `org-duration-format` | `format.duration_display`: `"h:mm"` is `h:mm`, `"d h:mm"` is `(("d") (special . h:mm))`, `"decimal"` is `(("h") (special . 2))`. For what is shown only |
| `org-duration-units` | `durations.hours_per_day` for `d`, `durations.days_per_week` for `w` |
| `org-id-link-to-org-use-id` | `ids.link_with_id` |
| `org-startup-folded` | `startup.folded` |
| `org-global-properties`, `org-use-property-inheritance` | `property`, one by one |
| `org-deadline-warning-days` | `agenda.deadline_warning_days` |
| `org-agenda-skip-scheduled-if-done`, `org-agenda-skip-deadline-if-done`, `org-agenda-skip-timestamp-if-done` | `agenda.skip_scheduled_if_done`, `agenda.skip_deadline_if_done`, `agenda.skip_timestamp_if_done` |
| `calendar-date-style` | `agenda.diary_date_style` |
| `calendar-holidays` | `agenda.holiday`, one by one: none of the lists of Emacs is built in |
| `org-agenda-dim-blocked-tasks` | `agenda.dim_blocked`; `invisible` is `"hide"` |
| `org-agenda-start-on-weekday` | `agenda.week_start` |
| `org-agenda-span` | `agenda.default_span`, for the first start of the calendar only |
| `org-agenda-log-mode-items` | `agenda.log_mode` |
| `org-stuck-projects` | `projects`; the text is plain there, a regular expression in Org |
| `org-habit-preceding-days`, `org-habit-following-days` | `agenda.habit.preceding_days`, `agenda.habit.following_days` |
| `org-habit-show-habits-only-for-today`, `org-habit-show-all-today` | `agenda.habit.only_for_today`, `agenda.habit.show_all_today` |
| `org-agenda-custom-commands` | `view`, without the keys of the commands |
| `org-icalendar-use-scheduled`, `org-icalendar-use-deadline`, `org-icalendar-with-timestamps`, `org-icalendar-include-sexps` | `ical.dates` |
| `org-icalendar-scheduled-summary-prefix`, `org-icalendar-deadline-summary-prefix` | `ical.scheduled_prefix`, `ical.deadline_prefix` |
| `org-icalendar-categories` | `ical.categories`: `all-tags` is `"tags"`, `local-tags` is `"own-tags"`, `todo-state` is `"keyword"` |
| `org-capture-templates` | `capture.template` |
| `org-refile-targets` | `refile.targets` |
| `org-archive-location` | `archive.location` |
| `org-attach-id-dir` | `attach.directory` |
| `org-startup-with-link-previews` (`org-startup-with-inline-images`) | `editor.inline_images`, for images only |

## The Org variables left at their default

These have no key. orgami does what Org does by default. If your Emacs has another value, the same
command gives another text there and here.

| Org variable | What orgami assumes |
|---|---|
| `org-log-note-headings` | The usual wording of the records |
| `org-closed-keep-when-no-todo` | When changes of state are recorded, a task that loses its state also loses `CLOSED:` |
| `org-todo-repeat-to-state` | A repeating task goes back to the first state, or to its property `REPEAT_TO_STATE` |
| `org-track-ordered-property-with-tag` | `ORDERED` is a property only, without a tag |
| `org-provide-todo-statistics`, `org-hierarchical-todo-statistics` | Counters such as `[1/3]` count the direct children that have a keyword |
| `org-checkbox-hierarchical-statistics` | The same for boxes |
| `org-priority-start-cycle-with-default` | Raising an entry without priority starts from the default one |
| `org-clock-out-when-done` | A task that is done stops its clock |
| `org-clock-rounding-minutes`, `org-clock-out-remove-zero-time-clocks` | Clock times are not rounded, and one of 0:00 is kept |
| `org-log-refile` | Refiling leaves no record, unless you ask for one in [`./og apply`](command-line.md) |
| `org-reverse-note-order` | A refiled entry goes last |
| `org-archive-mark-done`, `org-archive-reversed-order` | Archiving changes no state, and adds at the end |
| `org-archive-save-context-info` | All the properties `ARCHIVE_…` are added |
| `org-archive-subtree-add-inherited-tags`, `org-archive-file-header-format` | As Org has them |
| `org-id-method` | IDs are UUIDs |
| `org-odd-levels-only` | Every level is used |
| `org-datetree-add-timestamp` | The headings of a date tree have no timestamp |
| `org-scheduled-past-days`, `org-deadline-past-days` | An open task that is late stays in the agenda for 10,000 days |
| `org-extend-today-until` | A day ends at midnight |
