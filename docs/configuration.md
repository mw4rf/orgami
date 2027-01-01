# Configuration

The usual way to change a setting is the window **Preferences…** (`Cmd-,`). Every key of this page has a field
there, with an explanation of what it changes, and a search finds it by its name, by its key or by the Org
variable that it stands for: see [Preferences](using.md#preferences).

The window writes one text file, `preferences.toml`, in the folder of orgami
([where it is](getting-started.md#where-orgami-keeps-its-own-files)). It is in the format
[TOML](https://toml.io), and you can still edit it by hand. This page is its reference.

To have the same settings on another computer, do not copy the file by hand: **File > Export Settings…** writes it
with your palettes, your stylesheet, the pinned files and the arrangement of the window into one file, and **File >
Import Settings…** reads that file there, and lets you say where a folder is that has another place. See
[The settings file](settings-file.md).

- You need no file at all: every key has a default. Where a key stands for a variable of Org, the default is
  that of Org, but for [a few](#where-orgami-differs-from-org).
- For one Org file, its own lines win: `#+TODO:`, `#+TAGS:`, `#+STARTUP:`, `#+ARCHIVE:` and so on.
- The file is read again when it changes, and the window follows. `ui.language`, `ui.start_page` and
  `[shortcuts]` apply at the next start.
- A key that orgami does not know is ignored with a warning, and kept.
- A value that is not allowed is an error. orgami then sets the whole file aside without touching
  it, and Org files are read-only until the error is corrected.
- In a list of words to choose from, a word that orgami does not know, or that is there twice, is left out with a
  warning.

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
| `todo.repeat_to_state` | a keyword, `"previous"` or empty, `""` | The state of a repeating task once it is done and its dates have moved. Empty: the first one of its sequence. `"previous"`: the one it had. A property `REPEAT_TO_STATE` of the task wins, and a file without the keyword does as if this were empty |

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
| `priorities.default` | the same, `"B"` | The rank of an entry without a priority: when entries are sorted, and for the filter `prio:` of the [queries](#queries). Nothing is written in the entry |

The three priorities are all letters, or all numbers from 0 to 64, written as texts: `"1"`.

A **colour** is `red`, `orange`, `yellow`, `green`, `teal`, `blue`, `purple`, `pink`, `brown` or
`gray`, which follow the light and the dark appearance. Any colour of CSS, such as `"#2f7f5f"`, also
works, and is then the same in both.

## Records: `log`

| Key | Type and default | Effect |
|---|---|---|
| `log.done` | `"none"`, `"time"` or `"note"`, `"none"` | When a task is finished: nothing, the line `CLOSED:`, or the line and a note |
| `log.repeat` | the same, `"time"` | When a repeating task is done and its dates move |
| `log.reschedule` | the same, `"none"` | When a scheduled date is changed or removed |
| `log.redeadline` | the same, `"none"` | When a deadline is changed or removed |
| `log.into_drawer` | name, `""` | The drawer for these records, usually `"LOGBOOK"`. Empty: in the text of the entry |
| `log.clock_into_drawer` | true, false, a whole number or a name, `true` | Where clock times go. `true`: the drawer above, or `LOGBOOK`. `false`: the text of the entry. A number: that drawer once the entry has as many clock lines, its text before |
| `log.states_order_reversed` | true or false, `true` | The latest record comes first |
| `log.refile` | `"none"`, `"time"` or `"note"`, `"none"` | When an entry is moved with Refile |
| `log.clock_out_note` | true or false, `false` | A note is asked for when a clock stops |
| `log.done_with_time` | true or false, `true` | The line `CLOSED:` has the time of day. `false`: the date only |
| `log.keep_closed` | true or false, `false` | An entry whose state is removed keeps its line `CLOSED:`. One that is opened again loses it in any case |

The `#+STARTUP:` line of a file may say otherwise, with the words of Org such as `logrefile` or
`nolognoteclock-out`.

## Clocks and boxes: `clock`, `checkboxes`

| Key | Type and default | Effect |
|---|---|---|
| `clock.when_another_runs` | `"ask"`, `"stop"` or `"discard"`, `"ask"` | Starting a clock while another one runs. `"stop"`: the other one stops now, and its time is kept. `"discard"`: its line is removed, and its time is lost |
| `clock.remove_zero` | true or false, `false` | The line of a clock that ends at 0:00 is removed, with its drawer if nothing else is in it |
| `clock.rounding_minutes` | whole number from 0 to 60, `0` | Clock times are multiples of so many minutes: a start is the one before, an end the nearest one. `0`: they are not rounded |
| `clock.out_when_done` | true or false, `true` | A task that is done stops its clock |
| `clock.in_state` | keyword, `""` | Starting the clock of a task gives it this state, with what its change records. `""` changes no state. No clock starts in a file that does not have the keyword |
| `clock.out_state` | keyword, `""` | Stopping the clock of a task gives it this state. `""` changes no state. Nor does a clock that stops because its task is done, or that is discarded. In a file that does not have the keyword, the clock only stops |
| `clock.at_quit` | `"keep"` or `"ask"`, `"keep"` | What becomes of a clock that runs when orgami quits: it goes on, or orgami asks whether to stop it |
| `checkboxes.hierarchical` | true or false, `true` | A counter such as `[1/3]` counts the boxes directly below it. `false`: those of every level |

A counter of an entry whose property `COOKIE_DATA` has the word `recursive` counts the boxes of every
level in any case.

## Written text: `format`, `durations`, `ids`, `startup`

| Key | Type and default | Effect |
|---|---|---|
| `format.day_names` | language, `"en"` | The day names in the dates that orgami writes. See the warning below |
| `format.property_format` | text, `"%-10s %s"` | The layout of a property: `%s` for the name, then for the value |
| `format.blank_before_new_entry` | `"auto"`, `"always"` or `"never"`, `"auto"` | A blank line before a new entry, and before a new item of a list in the note editor. `"auto"` does as the entries, or the items, around it |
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

## Shown and typed dates: `dates`

Nothing here changes how a date is written in a file: Org has one form for that.

| Key | Type and default | Effect |
|---|---|---|
| `dates.format` | `"text"`, `"iso"` or `"numeric"`, `"text"` | How orgami shows a date: 6 March 2024, 2024-03-06, or 06/03/2024 with the day first |
| `dates.clock` | `"24h"` or `"12h"`, `"24h"` | How orgami shows a time of day: 14:30 or 2:30 PM. A time after midnight that belongs to the day before, such as 25:00, stays so |
| `dates.relative` | true or false, `true` | Today, Tomorrow, Friday or 3 days ago in place of the date |
| `dates.past_days_counted` | whole number from 0 to 365, `30` | Up to this number of days, a past day is "3 days ago"; before, its date. With 0, only yesterday has a name |
| `dates.prefer_future` | true or false, `true` | When you choose a date, a day typed without its month, or a month and a day without their year, is the next one from today on. `false`: that of this month, or of this year, even if it is past |
| `dates.start_on` | `"today"` or `"tomorrow"`, `"today"` | The day on which the choice of a date opens when there is none yet |
| `dates.shortcuts` | list of `"today"`, `"tomorrow"`, `"weekend"`, `"next-week"`, `"next-month"`, `[]` | Buttons of the choice of a date, in this order: today, tomorrow, the next day that begins a weekend (as `calendar.weekend_days` says; without such days, this one is not shown), the first day of the next week (as `agenda.week_start` says), the first day of the next month. `[]` shows none |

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
| `agenda.deadline_past_days` | whole number from 0 to 10000, `10000` | How many days after its date a deadline that is not met stays in the agenda of today. `0`: until the end of its day |
| `agenda.scheduled_past_days` | whole number from 0 to 10000, `10000` | How many days after its scheduled date an open task stays in the agenda of today. As in Org, its repeats further than that from the written date are listed no longer: they leave the lists of days, the calendar and the reminders |
| `agenda.future_repeats` | true, `"next"` or false, `true` | Which repeats after today are in the lists of days, the calendar and the dots of the small month: all, the next one, none. The date written in the file always is. The reminders keep every repeat |
| `agenda.skip_scheduled_if_deadline_is_shown` | false, true or `"not-today"`, `false` | Leave out the scheduled date of a task on a day that has its deadline: never, always, or only if the scheduled date is before today. In the lists of days, a deadline that is announced or late counts too; in the calendar only one that it shows. Habits stay, and the reminders keep both dates |
| `agenda.skip_deadline_warning_if_scheduled` | false, true, `"pre-scheduled"` or 0 to 10000, `false` | When the deadline of a task that has a scheduled date too is announced: as usual, never, from the scheduled date on, or that many days before it at most |
| `agenda.untimed_last` | true or false, `true` | Put the entries without a time after those with one, in a day of the lists and of the calendar; `false` puts them before. Habits stay last in the lists |
| `agenda.time_in_headline` | true or false, `true` | Take the time in the title for a date without a time, in the lists of days, the calendar and the reminders. With `false`, the lines of `%%(…)` dates have no time either |
| `agenda.under_way_minutes` | whole number from 1 to 1440, `30` | How long after its start an entry without an end is marked as under way in the agenda of the day of the layouts `"journal"` and `"planner"` |
| `agenda.diary_date_style` | `"american"`, `"european"` or `"iso"`, `"american"` | The order of day, month and year in the dates that Emacs computes, such as `%%(diary-cyclic 14 1 31 2026)`: month first, day first or year first. `org-anniversary` and `org-class` always have the year first |
| `agenda.inactive_timestamps` | true or false, `false` | List an entry on the days of its inactive dates too, such as `[2026-12-02 Wed]`, in the lists of days, in the calendar and in the Journal. What is [linked to a day](using.md#journal) has these dates in any case |
| `agenda.skip_scheduled_if_done` | true or false, `false` | Hide the scheduled date of finished tasks |
| `agenda.skip_deadline_if_done` | true or false, `false` | Hide the deadline of finished tasks |
| `agenda.skip_timestamp_if_done` | true or false, `false` | Hide the other dates of finished tasks |
| `agenda.dim_blocked` | true, false or `"hide"`, `true` | How lists and the calendar show the tasks that have to wait, if one of the two keys `todo.enforce_` is on: pale, like the others, or not at all. Those that wait only for a box are pale with `"hide"` too |
| `agenda.week_start` | day in English, `"monday"` | The first day of a week, in the calendar, in the small month, in the views and in `this-week` |
| `agenda.default_event_minutes` | whole number from 1 to 1440, `60` | The length of an event without an end, in the calendar. It is also written in your file as an end, when a task is dropped on the hours (`calendar.gestures.drop_adds_end`), and in the exported calendar |
| `agenda.color_by` | `"category"`, `"keyword"`, `"tag"`, `"priority"`, `"file"` or `"none"`, `"category"` | What gives an entry its colour in the calendar. By priority: red for the highest, then orange, blue, and teal for all the others |
| `agenda.category_color.<CATEGORY>` | colour, none | The colour of the entries of a category, if the calendar is coloured by category. The others have one that orgami picks |
| `agenda.log_mode` | list among `"closed"`, `"clock"`, `"state"`, `[]` | Records that the lists of days also show. The calendar shows none of them but the tasks that were closed, with **View > Closed Entries in the Calendar** |
| `agenda.default_span` | a span below, `"week"` | What the calendar shows at the start, as long as nothing was shown before. Without this key in the file, orgami starts with the first view. It does not count once `calendar.default_view` is in the file, nor in the layouts `"journal"` and `"planner"`, which open on today, unless `ui.start_page` is `"calendar"` |
| `agenda.day_start_hour` | whole number from 0 to 23, `7` | The hour at which the calendar opens. The hours before it are shaded |
| `agenda.day_end_hour` | whole number from 1 to 24, `20` | The hours from here on are shaded |
| `agenda.habit.preceding_days` | whole number from 0 to 366, `21` | How many days before today the graph of a habit shows |
| `agenda.habit.following_days` | whole number from 0 to 366, `7` | How many days the graph shows from today on, today included |
| `agenda.habit.only_for_today` | true or false, `true` | List habits on today only, not on the other days for which they are scheduled |
| `agenda.habit.show_all_today` | true or false, `false` | List every habit on today, also those that are not due yet |
| `agenda.habit.past_days` | whole number from 0 to 10000, absent | The same as `agenda.scheduled_past_days`, for the habits. Absent: that key counts for them too |
| `agenda.holiday[].name` | text, required | The name of a day that is shown each year in the calendar and in the lists of days |
| `agenda.holiday[].date` | month and day, none | The same date each year: `"12-25"` |
| `agenda.holiday[].float.month` | whole number from 1 to 12, required in `float` | A day of the week in this month |
| `agenda.holiday[].float.weekday` | day in English, required in `float` | Which day of the week |
| `agenda.holiday[].float.rank` | 1 to 5 or -1 to -5, required in `float` | Which one of the month: `1` is the first, `-1` the last |
| `agenda.holiday[].easter` | whole number from -366 to 366, none | Days after Easter Sunday; before it if negative |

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

A `period` is `closed:`, `sched:`, `dead:`, `date:`, `inactive:` or `clocked:`, then a
[date of the queries](#queries) other than `any` and `none`: `"closed:last-month"`. With `clocked:`, only the time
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
| `inactive:today`, `inactive:2026-12` | Any inactive date, such as `[2026-12-02 Wed]`, of the title, the text or the properties. Dates in a logbook count, but not clock lines nor closing dates (`closed:`) |
| `file:garden` | A file |

A date is a day, a month, a year, `today`, `+7d`, `this-week`, `last-month`, a range such as
`2026-12-01..2026-12-15`, `any` or `none`. Repetitions are not counted in queries: only the date
that is written. A computed date, such as `<%%(diary-float t 4 2)>`, is on each of its days. To sort
and to group, it is on the next of them, today included, or on the last one if all are past.

## Lists: `lists`

These keys are for the lists of entries: the views, the results of a search and the outline of a
file. Those about opening and about groups have no effect in an outline. The calendar and the pages
of the journal keep their own look.

| Key | Type and default | Effect |
|---|---|---|
| `lists.tags` | `"own"`, `"all"` or `"none"`, `"own"` | The tags that a row shows: those written on the entry, also those that it has from the entries above it and from its file, or none |
| `lists.show_category` | true or false, `true` | A row shows the category, where the title of the group does not say it |
| `lists.show_priority` | true or false, `true` | A row shows the priority |
| `lists.dates` | list, `["scheduled", "deadline", "closed"]` | Which of the three dates a row shows. Other dates, such as that of an appointment, stay |
| `lists.done_style` | `"dim"`, `"strike"` or `"plain"`, `"dim"` | The title of a finished task: pale, pale and struck through, or like any other |
| `lists.keyword_click` | `"menu"` or `"next"`, `"menu"` | A click on a state shows the states to choose from, or gives the next one at once |
| `lists.open_in` | `"editor"`, `"outline"` or `"inspector"`, `"editor"` | Where an entry opens from a view or from the results of a search: in the text of its file, in the outline of its file, or in the inspector |
| `lists.open_with` | `"double-click"` or `"click"`, `"double-click"` | What opens an entry with the pointer. `Enter` always does |
| `lists.default_sort` | list, `[]` | The order of the results of a search and of a block of a view that has no `sort`, in the same words. A block of the agenda keeps its order |
| `lists.soon_days` | whole number from 0 to 365, absent | From how many days ahead a deadline is coloured as near. Without it, `agenda.deadline_warning_days` |
| `lists.habit_graph` | true or false, `true` | The row of a habit shows its graph |
| `lists.sticky_titles` | true or false, `true` | The title of a group stays in sight above its rows |

## Search and commands: `search`, `command_palette`, `edit`

| Key | Type and default | Effect |
|---|---|---|
| `search.group_by` | as `group_by` of a [view](#views-view), `"none"` | How the results of a new search are divided |
| `search.kind` | `"all"`, `"agenda"`, `"tasks"`, `"notes"` or `"links"`, `"all"` | What a new search shows first on the search page of the layout `"journal"` |
| `search.preview` | true or false, `true` | That page shows the selected result under the list, if there is room |
| `search.case` | `"ignore"`, `"smart"` or `"exact"`, `"ignore"` | Whether capitals count in the words of a query: never, only in a word typed with a capital, or always. It holds for the views too, and for words only: `tag:`, `todo:` and the others keep their rules |
| `search.ignore_accents` | true or false, `false` | A word of a query finds the same word with other accents, or without any |
| `command_palette.rows` | whole number from 4 to 30, `10` | How many lines the Command Palette shows without scrolling, if the window is high enough |
| `command_palette.show` | list, `["actions", "views", "files", "entries"]` | What the Command Palette finds, in this order. What is left out is not searched. **Go to View…** and **Go to File…** always find theirs |
| `edit.undo_levels` | whole number from 20 to 10000, `200` | How many changes **Undo** can take back, one after the other. The backups of `safety` are kept whatever it is |
| `edit.confirm_delete` | `"always"`, `"with-children"` or `"never"`, `"always"` | When orgami asks before it deletes entries. `"with-children"`: if there are entries below, or if several are selected. **Undo** takes a deletion back in each case |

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
| `capture.asked_position` | `"first-child"`, `"last-child"` or `"by-date-desc"`, `"first-child"` | What is proposed when the position is `"ask"` |
| `capture.default_template` | name of a template, `""` | The template that a new form starts with. Empty: none |
| `capture.default_keyword` | word, `""` | The state of a new entry without a template. Empty: a plain heading |
| `capture.default_tags` | list of tags, `[]` | The tags of a new entry without a template |
| `capture.suggest` | `"recent"`, `"current-file"` or `"first-file"`, `"recent"` | The place that the form proposes: the last one, the file in sight, or always the first file |
| `capture.recent_count` | whole number from 0 to 20, `6` | How many of the last places the form offers. `0`: none. The others are not forgotten |
| `capture.after` | `"notice"`, `"show"` or `"nothing"`, `"notice"` | Once the entry is written: a notice, the window goes to its file, or nothing. An error is always told |
| `capture.keep_draft` | true or false, `true` | A form that is closed keeps what you typed for the next time |
| `capture.show_preview` | true or false, `true` | The form shows the lines that it adds to the file |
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

## Moving, archiving and notes: `refile`, `archive`, `attach`, `notes`

| Key | Type and default | Effect |
|---|---|---|
| `refile.targets[].scope` | `"workspace"`, required | Refile offers the headings of all the files |
| `refile.targets[].max_level` | whole number, required | How deep these headings go. Without any target, Refile offers the top headings of the same file |
| `refile.position` | `"last-child"` or `"first-child"`, `"last-child"` | Where a moved entry goes among those that are there: last or first |
| `refile.show_path` | `"file-and-path"`, `"path"` or `"title"`, `"file-and-path"` | What the list says of each heading, and what a search in it looks at: its file and the titles above it, these titles only, or its own title only |
| `refile.recent_count` | whole number from 0 to 20, `6` | How many of the headings chosen last come first in the list |
| `refile.done_headings` | true or false, `true` | Headings that are done are offered too |
| `refile.remember_recent` | true or false, `false` | The headings chosen last still come first after orgami was closed. They are kept in `state.toml`, never more than `refile.recent_count` |
| `archive.location` | text with `::`, `"%s_archive::"` | A file, `::` and a heading. `%s` is the name of the file of the entry |
| `archive.context` | list among `"time"`, `"file"`, `"olpath"`, `"olid"`, `"category"`, `"todo"`, `"itags"` and `"ltags"`, `["time", "file", "olpath", "category", "todo", "itags"]` | What an archived entry keeps in properties `ARCHIVE_…`, in this order: when it was archived, its file, the titles above it, the ID of the entry above it, its category, its state, the tags it inherited, its own tags. Empty: nothing |
| `archive.mark_done` | true or false, `false` | An archived entry that is not done gets the first finished state. An entry that repeats is then not archived, nor one whose archive has other states |
| `archive.inherited_tags` | `"never"`, `"same-file"` or `"always"`, `"same-file"` | When the tags that an entry inherits are written on it: `"same-file"` is when its archive is a heading of its own file |
| `archive.newest_first` | true or false, `false` | An archived entry comes before the others. With a heading or a date tree in `archive.location`, archiving is then refused |
| `archive.file_header` | true or false, `true` | A new archive file starts with a line that names the file of its entries |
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
| `notes.daily.entry` | text, `"* {HH}:{mm} {text}"` | The heading that Add to the Note of the Day… and the field under the note make. `{text}` is what you type; its level is that of its place. A keyword of the file that you type first, as in `TODO Call back`, is the keyword of the heading |
| `notes.daily.entry_under` | `"file"` or `"first-heading"`, `"file"` | Where it goes: at the end of the file, or last under the first heading |
| `notes.daily.tasks` | `"off"`, `"schedule"` or `"show"`, `"off"` | The day of an open task without a date in the note of a day: none, as in Emacs; the day of the note, for which it is scheduled when a command gives it its keyword; the day of the note, on which orgami lists it without writing anything |
| `notes.daily.preview_lines` | whole number from 1 to 20, `4` | How many lines of the note of a day are shown with the agenda of that day |
| `notes.daily.carry_over` | `"offer"` or `"off"`, `"offer"` | The open tasks without a date that are left in the notes of earlier days: today lists them and offers to move them to its note, or they are not looked for. Nothing moves by itself |
| `notes.daily.carry_over_days` | whole number from 1 to 3660, `30` | How many days before today have the notes in which these tasks are looked for |
| `notes.daily.properties` | list of names, `[]` | The properties that are shown at the head of a day, in this order, to be filled in there: their type gives each its editor. Each must be a `[[property]]`. With none, there is no such line |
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
The dates of a week, a month or a year are those of its first day. The templates also know `{EEEE}` (the name
of the day), `{d}` (its number, without a zero before it) and `{MMMM}` (the name of its month), in the
language of orgami when the note is made: `#+title: {EEEE} {d} {MMMM} {yyyy}`. `notes.daily.entry` knows them
too, but not `{id}`. In the templates, and in the file names for a week, there are also `{ww}`, the number of
the week, and `{xxxx}`, the year that it belongs to: 1 January 2027 is in week 53 of 2026. They follow
ISO 8601, where a week starts on Monday, whatever `agenda.week_start` says. A file name with `{ww}` must
have `{xxxx}` too. In a date tree, the note of a week is a heading such as `2026-W53` under its year. See
[Notes and the note of the day](using.md#notes-and-the-note-of-the-day).

## Links: `links`

| Key | Type and default | Effect |
|---|---|---|
| `links.file_paths` | `"relative"` or `"absolute"`, `"relative"` | How the path of a file is written in a new link: from the folder of the file that has the link, or whole, with `~` for your home. A link that is there keeps its own |
| `links.mentions` | true or false, `true` | Search the notes for the names of the note in sight that are not links, and list these places. Without it nothing is searched |
| `links.mentions_shown` | whole number from 1 to 200, `20` | How many of these places are listed at most |
| `links.shown` | whole number from 1 to 500, `50` | How many links to a note, or to those of a day, are listed at most |

## Reminders, git and export: `reminder`, `notifications`, `menu_bar`, `git`, `history`, `ical`, `report`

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
| `notifications.quiet_hours` | hours such as `"22:00-07:00"`, `""` | When no reminder is shown, neither by the system nor in the window. They may pass midnight. The reminders are in the list all the same, and those that still count are told together when these hours end. `""` for none |
| `notifications.snooze` | list of durations such as `"10min"`, `"1h"` or `"1d"`, `[]` | After how long a reminder can be shown again: with at least one, each reminder of the window has a button that offers them. No Org file is changed |
| `menu_bar.show` | list among `"scheduled"`, `"late"`, `"deadline"`, `"warning"`, `"timestamp"` and `"diary"`, `["scheduled", "late", "deadline", "warning", "timestamp", "diary"]` | Which entries of today the menu of the menu bar or the tray has. `"late"`: planned earlier or past the deadline, and not done. `"warning"`: with a deadline soon. `"diary"`: the lines `%%(…)`. The open tasks of the note of the day are always there |
| `menu_bar.items` | whole number from 1 to 40, `15` | How many entries the menu names at most. A last line says how many others there are |
| `menu_bar.title_length` | whole number from 20 to 200, `60` | How many characters of a title the menu shows |
| `menu_bar.view` | name of a view, `""` | The menu has the entries of this view in place of those of today, whatever `menu_bar.show` says. Empty: today. So is a name that no view has, with a warning |
| `git.enabled` | true or false, `false` | Make versions of your files and exchange them with a remote repository, [by themselves](git-and-export.md#by-themselves), and add the commands Sync and Show Sync Log. The other keys of `git` count only with it |
| `git.repository` | whole path, `"~/org"` | The top folder of the repository |
| `git.executable` | whole path or empty, `""` | The git to use, such as `"/opt/homebrew/bin/git"`. Empty: the first one of the search path |
| `git.environment` | `"shell"` or `"inherit"`, `"shell"` | Where git gets its search path and the agent of ssh from. `"shell"`: your login shell, as in a terminal. `"inherit"`: what orgami was started with. On Windows, both are the same |
| `git.commit` | `"auto"` or `"manual"`, `"auto"` | When a version is made of the files that changed. `"auto"`: by itself, once they are quiet and when you quit. `"manual"`: by Sync only |
| `git.commit_idle_minutes` | whole number from 1 to 120, `5` | How many minutes the files are quiet before a version is made by itself |
| `git.sync` | `"auto"` or `"manual"`, `"auto"` | When versions are received and sent. `"auto"`: at the start, from time to time and after each version. `"manual"`: by Sync only |
| `git.fetch_minutes` | 0 or a whole number from 5 to 1440, `15` | How many minutes there are between two looks at the remote. `0`: only at the start and after a version |
| `git.quit_seconds` | whole number from 0 to 60, `8` | How many seconds quitting waits for the last version to be sent. What was not sent leaves the next time |
| `git.pull` | true or false, `true` | Whether orgami receives at all, by itself or by Sync: with `git fetch`, then a merge of what came. Without it, a push is refused as long as the remote has commits that you do not have |
| `git.push` | true or false, `true` | Whether orgami sends at all, by itself or by Sync, with `git push`. Without it, the versions stay on this computer |
| `git.commit_message` | text, `"{summary}"` | The message of the commits. It can have `{summary}` for what changed, in numbers and never with a title, `{yyyy}`, `{MM}`, `{dd}`, `{HH}` and `{mm}` for the date and the time, `{count}` for the number of files and `{host}` for the name of this computer. `{{` and `}}` are braces |
| `history.backups` | true or false, `true` | The copies that orgami keeps before each change are among the versions of a note |
| `history.compare` | `"previous"` or `"now"`, `"previous"` | What a version is compared with to mark what changed: the version before it, or the note as it is now |
| `history.entry_versions` | whole number from 50 to 5000, `500` | How many versions of its file the history of an entry looks through at a time |
| `history.search_results` | whole number from 20 to 2000, `200` | After how many results a search in the old versions stops |
| `ical.enabled` | true or false, `false` | Add the command Export Calendar |
| `ical.output` | whole path, `"~/org/orgami.ics"` | The file that is written. It cannot be an Org file |
| `ical.include` | query, `"sched:any or dead:any"` | The entries that are exported |
| `ical.include_holidays` | true or false, `false` | Export the days of `agenda.holiday` too, for `ical.horizon_days` from today |
| `ical.dates` | list among `"scheduled"`, `"deadline"`, `"timestamp"` and `"diary"`, `["scheduled", "deadline", "timestamp", "diary"]` | Which dates of an entry become events. `"timestamp"`: the active dates in its title and text. `"diary"`: the lines `%%(…)` |
| `ical.scheduled_prefix` | text, `""` | What comes before the title of the event of a `SCHEDULED:` date, such as `"To do: "` |
| `ical.deadline_prefix` | text, `""` | The same for a `DEADLINE:` |
| `ical.categories` | list among `"tags"`, `"own-tags"`, `"category"` and `"keyword"`, `["tags"]` | What the categories of an event are, in this order. `"tags"`: the tags of the entry with those it inherits; `"own-tags"`: only those of its title |
| `ical.horizon_days` | whole number from 1 to 3660, `366` | How many days ahead an event is written for each date, where a calendar has no rule for the repeats. The holidays go as far |
| `ical.alarm_minutes` | whole number from 0 to 10080, `0` | How many minutes before its start each event with a time has an alarm in the calendar that reads the file. `0` for none. An event of a whole day has none |
| `ical.description` | true or false, `false` | Each event has the text of its entry. That text then leaves orgami: whoever reads the file can read it |
| `report.csv_separator` | `"comma"`, `"semicolon"` or `"tab"`, `"comma"` | What is between two columns of an exported report |
| `report.csv_byte_order_mark` | true or false, `false` | Begin an exported report with the mark by which Excel knows accented letters |
See [Git and calendar export](git-and-export.md) and [Reminders](using.md#reminders). Reminders are shown in
the window of orgami, while it runs, and as notifications of the system if `ui.notifications` is true.
Without a rule there are none.

## Calendar: `calendar`

| Key | Type and default | Effect |
|---|---|---|
| `calendar.system_events` | true or false, `false` | Show the [events of the calendar of the system](calendars.md#events) beside your entries. They are only read, and not during a dry run. The other calendars of this table do not need this key |
| `calendar.system_calendars` | list of names, `[]` | Only the events and the reminders of these calendars and lists, of every source. Empty: of all. `"Office/Home"` is the calendar Home of the account Office |
| `calendar.ics` | list of paths, `[]` | Show the events and the reminders of these [calendar files](calendars.md#calendar-files) too, on every system, whatever `system_events` says. A file, or a folder with `.ics` files. A path may start with `~/`, or at the folder of the preferences |
| `calendar.hidden_calendars` | list of names, `[]` | Never the events and the reminders of these calendars and lists, even if `system_calendars` has them. The names are written in the same way. The [panel Calendars](calendars.md#choose-what-is-shown) writes this key |
| `calendar.system_reminders` | true or false, `false` | Show the reminders of the system, those of the Reminders application of macOS, beside your entries. They are only read, and not during a dry run. They are not the [reminders of orgami](using.md#reminders), which `reminder` declares |
| `calendar.reminders.show_done` | true or false, `false` | Show the reminders of the system that are done too, struck through, on the day on which they were due |
| `calendar.reminders.late_days` | whole number from 0 to 3660, `30` | For how many days after it was due a reminder of the system that is not done is shown on today. `0`: never |
| `calendar.subscription[].url` | address, required | A calendar that is published at this address. It starts with `https://`, `webcal://` or `webcals://`, the last two being read as `https://`, or with `http://` if `allow_http` is true. It has no user name, no password and no part after a `#`, and no other item has the same one |
| `calendar.subscription[].name` | text, none | What the calendar is called. Without it: the name that the calendar gives itself, else the host of the address |
| `calendar.subscription[].color` | `"#rrggbb"`, none | The colour of its events. Without it: that of the calendar, else one that orgami chooses |
| `calendar.subscription[].refresh_minutes` | whole number from 5 to 10080, `60` | How often it is fetched again |
| `calendar.subscription[].allow_http` | true or false, `false` | Read an `http://` address, which is not encrypted: whoever is on the way can read the calendar and change it |
| `calendar.merge_duplicates` | true or false, `true` | Show once an event or a reminder of the same title at the same time that several calendars hold, with the names of those calendars. Two items of one calendar stay two. [What counts as the same](calendars.md#the-same-item-in-several-calendars) |
| `calendar.all_day_events` | true or false, `true` | Show the events that last whole days |
| `calendar.events_in_lists` | true or false, `true` | Show the events in the lists of days too, not only in the calendar. So do the days of `agenda.holiday` |
| `calendar.default_view` | `"day"`, `"days"`, `"week"`, `"month"`, `"year"` or `"list"`, `"week"` | What the calendar shows as long as nothing was shown before. If the key is in the file, a window without a past opens on the calendar with this view, but in the layouts `"journal"` and `"planner"`, and `agenda.default_span` does not count. `"days"` is the view of `calendar.days_count` |
| `calendar.reopen_at` | `"same-day"`, `"today"` or `"last"`, `"same-day"` | The date of the calendar when the window opens again. `"same-day"`: the one that was shown, but today if that was the today of another day. `"today"`: always today. `"last"`: always the one that was shown. The layouts `"journal"` and `"planner"` always open on today |
| `calendar.days_count` | whole number from 2 to 6, `3` | How many days the view of a few days has. Its command has this number in its name |
| `calendar.plan_query` | query, `"todo:active and sched:none"` | The entries that the column beside the calendar offers first, to be dragged to a date |
| `calendar.note_line` | true or false, `true` | Show the line of the note of the day, week, month or year in the calendar |
| `calendar.weekend_days` | list of `"monday"` to `"sunday"`, `["saturday", "sunday"]` | The days of the weekend, which the keys `shade_weekends` and `show_weekends` are about. `[]`: none |
| `calendar.shade_weekends` | true or false, `false` | A light tint on those days, in the views with hours, in the month, in the year and in the small month of the sidebar |
| `calendar.hours.open_at` | `"day-start"` or `"now"`, `"day-start"` | The hour at which a day or a week opens: `agenda.day_start_hour`, or the time that it is if today is shown |
| `calendar.hours.shade_outside` | true or false, `true` | Shade the hours before `agenda.day_start_hour` and from `agenda.day_end_hour` on |
| `calendar.hours.show_now` | true or false, `true` | Draw a line at the time that it is |
| `calendar.hours.lane_lines` | whole number from 1 to 20, `4` | How many lines the entries without a time take at most above the hours, where the days are columns. If there are more, the last line is a number that opens them all |
| `calendar.hours.deadlines` | `"lane"` or `"with-all-day"`, `"lane"` | Deadlines without a time have a lane of their own, or stand among the other entries without a time |
| `calendar.hours.max_columns` | whole number from 1 to 8, `8` | How many entries of the same time stand side by side. The others are behind a number |
| `calendar.hours.only_working_day` | true or false, `false` | Show only the hours from `agenda.day_start_hour` to `agenda.day_end_hour`. An entry that goes beyond is cut there, with an arrow. Those wholly outside are a number at the edge, which opens them. Nothing can be drawn or dropped beyond the edges |
| `calendar.week.style` | `"layout"`, `"columns"` or `"lines"`, `"layout"` | The days as columns or as lines. `"layout"`: as `ui.layout` has them, lines in `"journal"` and columns in the others |
| `calendar.week.starts_on` | `"week-start"` or `"today"`, `"week-start"` | The first day of the week that the calendar shows: that of `agenda.week_start`, or the day of the week that today is |
| `calendar.week.show_weekends` | true or false, `true` | `false`: the week leaves out the days of `calendar.weekend_days`. Their entries are in the view of a day, in the month and in the list. The view of a few days shows every day. If all seven days are days of the weekend, all are shown |
| `calendar.month.week_numbers` | true or false, `true` | Show the numbers of the weeks beside the month |
| `calendar.month.weeks` | `"six"` or `"needed"`, `"six"` | Six weeks for every month, or only those that have a day of it |
| `calendar.month.show_end_time` | true or false, `false` | Show when an entry ends, not only when it starts |
| `calendar.month.other_months` | `"pale"` or `"hidden"`, `"pale"` | The days before and after the month are pale, or left empty |
| `calendar.month.click_opens_day` | true or false, `true` | In the layout `"journal"`, a click on a day opens it under its week. Otherwise it only selects the day. Enter always opens it |
| `calendar.month.show_weekends` | true or false, `true` | `false`: the month has no column for the days of `calendar.weekend_days`. The numbers of the weeks stay. If all seven are, all are shown |
| `calendar.list.empty_days` | true or false, `false` | List the days without entry too |
| `calendar.list.days` | whole number from 7 to 365, `60` | How many days the list reads at once. It reads on as you scroll |
| `calendar.year.steps` | four whole numbers, each greater than the one before, `[1, 2, 4, 7]` | From how many entries on a day of the year gets each of its four tints |
| `calendar.year.click_opens` | `"day"`, `"week"` or `"month"`, `"day"` | What a click on a day of the year opens |
| `calendar.entries.done_look` | `"dim"`, `"strike"` or `"normal"`, `"dim"` | Finished entries are pale, struck through, or like the others |
| `calendar.entries.show` | list among `"time"` and `"keyword"`, `["time", "keyword"]` | What an entry shows beside its title |
| `calendar.gestures.drag_step_minutes` | 5, 10, 15, 20, 30 or 60, `15` | The step of the times that the mouse and the keys choose |
| `calendar.gestures.fine_step_minutes` | 1, 5, 10 or 15, `5` | The same with `Alt` held, for the mouse |
| `calendar.gestures.drag_entries` | true or false, `true` | Entries can be moved and lengthened with the mouse. The keys always can |
| `calendar.gestures.open_with` | `"double-click"` or `"click"`, `"double-click"` | What opens an entry of the calendar |
| `calendar.gestures.double_click_creates` | true or false, `true` | A double-click on an empty place starts an entry. Drawing a time with the mouse always does |
| `calendar.gestures.new_entry_with_end` | true or false, `false` | An entry started with a double-click among the hours has an end, after `agenda.default_event_minutes` |
| `calendar.gestures.drop_adds_end` | true or false, `true` | An entry without a time that is dropped on an hour gets an end, after `agenda.default_event_minutes` |

A **subscription** is a [calendar at an address](calendars.md#a-calendar-by-its-address). orgami knows none of its own, and only reads it:

```toml
[[calendar.subscription]]
url = "https://example.org/team.ics"
name = "Team"
color = "#3366cc"
```

Such an address often has a key in it, which opens the calendar to whoever knows it. It is in this file and
nowhere else: whoever gets the file gets the address. orgami never repeats it in a message about the file.

## Safety and Emacs: `safety`, `emacs`

| Key | Type and default | Effect |
|---|---|---|
| `safety.dry_run` | true or false, `false` | Check changes, tell about them, and write no Org file |
| `safety.backup_keep_days` | whole number, at least 1, `30` | A backup is kept at least that long |
| `safety.backup_keep_count` | whole number, at least 1, `200` | And at least that many are kept for each file |
| `emacs.lock_files` | `"warn"`, `"refuse"` or `"ignore"`, `"warn"` | What happens when Emacs has unsaved changes to the file: see [Living with Emacs](emacs.md) |

## Interface: `ui`

| Key | Type and default | Effect |
|---|---|---|
| `ui.theme` | `"system"`, `"light"` or `"dark"`, `"system"` | The appearance |
| `ui.language` | `"system"`, `"en"` or `"fr"`, `"system"` | The language of the interface, at the next start |
| `ui.palette` | text, `""` | The colours: `"garnet"` (ink on cream paper, one dark red), `"slate"` (grey and blue), `"azure"` (deep blue on white), `"lime"` (bright lime on a blue that is nearly black), `"violet"` (violet on the blue of the night), or the name of [a palette of yours](#a-palette-of-yours). Each has a light and a dark appearance, between which `ui.theme` chooses. Empty, those of the layout: `garnet` in the layout `"journal"`, `slate` in the others |
| `ui.layout` | `"journal"`, `"panes"`, `"focus"`, `"planner"` or `"strip"`, `"journal"` | How the window is arranged: one page at a time under three tabs, three panes, one column, the day with the entries to plan beside it, or a narrow window at the edge of the screen. A layout moves things; every command does the same in each. See [Layouts](using.md#layouts) |
| `ui.density` | `"comfortable"` or `"compact"`, `"comfortable"` | The height of rows |
| `ui.font_scale` | number above 0, `1.0` | The size of the text |
| `ui.fonts.interface` | `""`, `"system"`, `"serif"` or the name of a font, `""` | The font of the window. Empty, that of the layout: a font with serifs in the layout `"journal"`, the font of the system in the others |
| `ui.fonts.monospace` | name of a font, `""` | The font of code, tables, changes before a write and messages of git. Empty, the built-in one |
| `ui.fonts.editor` | name of a font, `""` | The font of the note editor. Empty, the built-in one. With a font whose letters do not all have the same width, tables and tags no longer line up |
| `ui.fonts.editor_scale` | number from 0.5 to 3, `1.0` | The size of the text of the note editor, compared with that of the window |
| `ui.fonts.editor_line_spacing` | number from 0 to 2, `0` | The space added between the lines of the note editor, compared with the size of its text |
| `ui.fonts.page_line_spacing` | number from 0 to 2, `0.25` | The same between the lines of a paragraph on a page |
| `ui.user_stylesheet` | file, `""` | A style sheet of yours, read after that of orgami. A path without `/` or `~/` in front starts at the folder of `preferences.toml`. A change of the file shows at once in the open windows; while the file is missing, orgami says so and goes on without it |
| `ui.menu_bar_item` | true or false, `true` | Show orgami in the menu bar, or in the tray of Windows and Linux, while it runs, with the agenda of today: see [Using orgami](using.md#in-the-menu-bar-or-the-tray) |
| `ui.notifications` | true or false, `true` | Show reminders as [notifications of the system](using.md#notifications-of-the-system) too, where it has them. Not during a dry run |
| `ui.global_capture_shortcut` | shortcut, `""` | A shortcut that opens the capture sheet from any application, such as `"Ctrl-Alt-Cmd-N"`: `Cmd` or `Ctrl` with a key, or a function key. On macOS only: elsewhere it is kept and not used |
| `ui.start_page` | `"layout"`, `"last"`, `"journal"`, `"calendar"` or `"first-view"`, `"layout"` | What the window shows when it opens: what the layout begins with (the day of today under the tabs and in the planner, what was shown last elsewhere), what was shown last in every layout, the day of today, the calendar around today, or the first view |
| `ui.tabs` | list among `"journal"`, `"agenda"` and `"wiki"`, at least one, `["journal", "agenda", "wiki"]` | The tabs of the layout `"journal"`, in this order. The page of a tab that is left out is still reached from the menu, a shortcut and the palette |
| `ui.header_views` | list among `"day"`, `"week"`, `"month"`, `"year"`, `"list"` and `"day-note"`, `["day", "week", "month", "year", "list", "day-note"]` | The views that have a button above the page, among those that the layout offers there. Empty, there is no button; the menu and the shortcuts have them all |
| `ui.status_items` | list among `"file"`, `"counts"`, `"clock"`, `"sync"`, `"text-state"` and `"zoom"`, `["file", "counts", "clock", "sync", "text-state", "zoom"]` | What the line under the page has: the file of the page, the numbers of files and entries, the running clock, the state of the synchronisation, whether the text is saved, the buttons of the zoom. A text that could not be saved, the dry run, files that cannot be written and problems of the preferences are always said |
| `ui.focus_width` | whole number from 400 to 2000, `760` | The width of the page in the layout `"focus"`, in pixels for a text of the usual size; it grows with `ui.font_scale` |
| `ui.notices_seconds` | whole number from 0 to 120, `8` | How long an information stays above the page. `0`: until you close it. Refusals, warnings and reminders stay in any case |
| `ui.sidebar.groups` | list among `"views"`, `"pinned"`, `"recent"`, `"files"`, `"notes"`, `"categories"`, `"tags"` and `"calendars"`, each at most once, `["views", "pinned", "recent", "files", "notes", "categories", "tags", "calendars"]` | The groups of the sidebar, in this order. One that is left out is not shown. `"calendars"`: the other calendars, while one of their sources is on |
| `ui.sidebar.notes` | `"tree"` or `"flat"`, `"tree"` | The notes of the sidebar in their folders, or all in one list |
| `ui.sidebar.show_counts` | true or false, `true` | Show the number of entries or notes at the end of a line of the sidebar |
| `ui.sidebar.recent_count` | whole number from 0 to 50, `10` | How many of the files opened last the sidebar and the Wiki show. A smaller number forgets no file; `0` shows none |
| `ui.sidebar.categories_order` | `"name"` or `"count"`, `"name"` | The order of the categories and of the tags: by name, or those of the most entries first |
| `ui.sidebar.side` | `"layout"`, `"left"` or `"right"`, `"layout"` | The side of the sidebar: the right in the layout `"journal"` and the left in the others, or always the same. In the layout `"panes"`, the inspector takes the other side |
| `ui.sidebar.month_marks` | list among `"entries"` and `"notes"`, `["entries", "notes"]` | What marks a day of the small month: its entries, its daily note |
| `ui.inspector.sections` | list among `"state"`, `"priority"`, `"tags"`, `"dates"`, `"properties"`, `"clock"`, `"links"`, `"log"`, `"place"` and `"source"`, `["state", "priority", "tags", "dates", "properties", "clock", "links", "log", "place", "source"]` | The parts of the inspector under the title of the entry, in this order. A command that needs one that is left out, such as Set State, brings it back for the entry |
| `ui.inspector.show_source` | true or false, `false` | Open the source of the entry in the inspector without a click |
| `ui.outline.show_text` | true or false, `false` | Show the first lines of the text under each entry of an outline. The command that shows and hides them applies until orgami is closed |
| `ui.outline.body_lines` | whole number from 1 to 20, `3` | How many lines of the text there are at most |
| `ui.menu.in_window` | true or false, `false` | On macOS, show the menus in the window instead of the menu bar at the top of the screen. On Windows and Linux they are always in the window: see [The menus](using.md#the-menus) |
| `ui.menu.form` | `"bar"` or `"button"`, `"bar"` | How the menus are when they are in the window: their names in a row at its top, or a single button at its top right that opens all of them |
| `ui.strip.side` | `"right"` or `"left"`, `"right"` | The edge of the screen where the narrow window is put |
| `ui.strip.on_top` | true or false, `false` | Keep the narrow window above the others |
| `ui.page.links_here` | true or false, `true` | List what links to a page at its foot, in the Journal and the Wiki |
| `ui.page.sections` | `"open"` or `"startup"`, `"open"` | How the sections of a page are when it is opened. `"startup"`: folded as the line `#+STARTUP:` of the file says, or else `startup.folded`. The text of a section that has others stays in sight where these are shown |
| `ui.page.facts` | list among `"state"`, `"priority"`, `"tags"` and `"dates"`, `["state", "priority", "tags", "dates"]` | What a page says of an entry with its title. One that is left out is not shown; their order does not change |
| `ui.page.keep_line_breaks` | true or false, `false` | End the lines of a paragraph where they end in the file. Without it a paragraph goes on to the edge of the page |
| `ui.page.text_width` | whole number from 0 to 200, `0` | How wide the text of a page is at most, in the middle, in ems: the size of its letters. `0`: all the width |
| `ui.journal.parts` | list among `"schedule"`, `"to-do"`, `"late"`, `"deadlines"`, `"under-way"`, `"earlier-notes"`, `"habits"`, `"done"`, `"system_reminders"` and the names of your own parts, each at most once and at least one, `["schedule", "to-do", "late", "deadlines", "under-way", "earlier-notes", "habits", "done"]` | What a day of the Journal lists, in this order. An entry is in the first part that takes it. Without `"done"` or `"earlier-notes"` nothing of these is listed; the entries of any other part that is left out go back to `"schedule"` if they have a time, else to `"to-do"`, and are not listed if that one is left out too. A part of your own that is left out is the last. `"system_reminders"`: the reminders of the system of the day, and on today those that are late; without it they come after `"to-do"`, and they are not listed while `calendar.events_in_lists` is false |
| `ui.journal.line_detail` | `"place"`, `"category"` or `"none"`, `"place"` | What is under the title of a line that has a time: the heading above the entry, or its category if there is none; always the category; or nothing |
| `ui.journal.under_way` | a query, `""` | The entries that are under way on today, whatever their dates, such as `"todo:STARTED"`. Without it these are what lasts several days and the entry whose clock runs |
| `ui.journal.scheduled_before_deadline` | `"under-way"` or `"late"`, `"under-way"` | Where an open entry is whose scheduled date is past and whose deadline is to come. The lists of days show it as late in both cases, as Org does |
| `ui.journal.done` | list among `"closed"`, `"clock"`, `"state"` and `"note"`, `["closed", "clock", "state", "note"]` | What the part `"done"` lists of a day: what was closed, what was clocked, the changes of state, the notes of a logbook. `[]`: no such part |
| `ui.journal.linked` | list among `"links"`, `"dates"`, `"mentions"` and `"changes"`, `["links", "dates", "mentions"]` | What is listed under the note as linked to the day: the links to the note, the inactive dates of the day, what names the note without a link. `"changes"` adds a list of its own, Changed that day: the notes changed and the entries done on that day, from the commits of the git repository that your files are in; a day without a commit has no such list. `[]`: neither list |
| `ui.journal.on_this_day` | true or false, `true` | List the notes of the same day of earlier years under the note |
| `ui.journal.stream_order` | `"newest-first"` or `"oldest-first"`, `"newest-first"` | The order of the days when their notes are read in a row, and of the notes that the search of the Journal finds |
| `ui.journal.section[].name` | text, required | A part of your own in the day. It is not the word of a part of orgami, and no two have the same |
| `ui.journal.section[].query` | a query, required | The entries that it lists |
| `ui.journal.section[].on` | `"today"` or `"every-day"`, `"today"` | The days that have this part |

This is a whole set-up of the Journal. It has two properties to fill in each day, a part for what you wait
for, which is there on every day, and the tasks that were left in the notes of the last two weeks:

```toml
[[property]]
key = "Mood"
type = "enum"
values = ["good", "fair", "poor"]

[[property]]
key = "Sleep"
type = "decimal"
label = "Hours of sleep"

[ui.journal]
parts = ["schedule", "to-do", "Waiting", "late", "deadlines", "under-way", "earlier-notes", "done"]
under_way = "todo:STARTED"
done = ["closed", "note"]
stream_order = "oldest-first"

[[ui.journal.section]]
name = "Waiting"
query = "todo:WAITING"
on = "every-day"

[notes.daily]
template = ["#+title: {EEEE} {d} {MMMM} {yyyy}"]
properties = ["Mood", "Sleep"]
carry_over = "offer"
carry_over_days = 14
```

`"habits"` is left out: the habits of the day are then in `"schedule"` or `"to-do"`. `STARTED` and `WAITING`
are keywords of this example: take those of your files. The values of a day are in the
[drawer of its note](emacs.md#the-properties-of-a-day).

A font that this computer does not have, or that orgami cannot draw, gives a warning, and the built-in one is
used in its place. The case of its name does not matter. Your own style sheet is read after these fonts and has
the last word.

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

## Note editor: `editor`

| Key | Type and default | Effect |
|---|---|---|
| `editor.keymap` | `"macos"`, `"emacs"` or `"vim"`, `"macos"` | The keys of the note editor: see [Keyboard](keyboard.md#the-note-editor) |
| `editor.inline_images` | `"file"`, `"always"` or `"never"`, `"file"` | Whether the note editor shows the images that a text links to when it opens. `"file"`: as the line `#+STARTUP:` of the file says, with `inlineimages` or `noinlineimages`; hidden without one |
| `editor.wrap` | true or false, `true` | Continue long lines below. Without it the text scrolls sideways |
| `editor.save_on_focus_loss` | true or false, `true` | Save what is typed when another window takes the keyboard. Without it only Save, and leaving the note, do |
| `editor.image_width` | whole number from 0 to 4000, `0` | The width of the images that the text gives none, never more than that of the text. `0`: their own |
| `editor.fold_drawers` | true or false, `true` | Fold the drawers, those of the properties included, when a text is opened |
| `editor.fold_blocks` | true or false, `false` | Fold the blocks `#+begin_…` when a text is opened |
| `editor.continue_lists` | true or false, `true` | Enter begins the next item in a list. Without it Enter only begins a line there; in a table it goes to the next row in any case |
| `editor.tab_indents_lists` | true or false, `true` | Tab and Shift-Tab move an item of a list, with those below it. Without it Tab writes what `editor.tab_writes` says there; in a table it goes to the next cell in any case |
| `editor.return_follows_link` | true or false, `false` | Enter on a link goes where it leads, but in a table. In the Vim keys, while text is typed |
| `editor.click_follows_link` | true or false, `false` | A click on a link goes where it leads. Without it, a click with Cmd (Ctrl on Windows and Linux) does |
| `editor.click_checks_boxes` | true or false, `true` | A click on the box of an item checks it, or empties it |
| `editor.paste_address_as_link` | true or false, `true` | An address of the web that is pasted over words makes them a link. Without it, it takes their place |
| `editor.tab_writes` | `"tab"` or `"spaces"`, `"tab"` | What the key Tab writes where it does nothing else: a tab, or spaces up to the next multiple of eight columns |
| `editor.caret_blink` | true or false, `true` | Let the caret blink. It never does where the system asks for less motion |
| `editor.caret` | `"bar"` or `"block"`, `"bar"` | The shape of the caret. The Vim keys keep that of their modes |
| `editor.highlight_code` | true or false, `true` | Colour the code in the blocks `#+begin_src` |
| `editor.fade_done_headlines` | true or false, `true` | Show the headings of finished tasks fainter |
| `editor.level_colors` | true or false, `true` | Give each level of headings its colour |
| `editor.search_case` | `"smart"`, `"ignore"` or `"exact"`, `"smart"` | Whether capital letters count in the searches of the Emacs and Vim keys. `"smart"`: only if what is searched has one |
| `editor.kills_to_clipboard` | true or false, `true` | What the Emacs and Vim keys cut or copy goes on the clipboard too, and they paste what is there. Without it the two are apart |
| `editor.text_width` | whole number from 0 to 400, `0` | How many characters wide the text is at most, in the middle of the note editor. `0`: all the width. The file is not changed. Without `editor.wrap` it has no effect |
| `editor.highlight_current_line` | true or false, `false` | Give the line of the caret another background, while the editor has the keyboard and nothing is selected |
| `editor.line_numbers` | `"off"`, `"absolute"` or `"relative"`, `"off"` | Number the lines in the margin, as they are numbered in the file, also where only an entry of it is shown. `"relative"`: how far each line is from that of the caret, which shows its own number |
| `editor.auto_pair` | true or false, `false` | An opening `(`, `[`, `{` or `"` brings the closing one, or goes around what is selected; the closing one that is typed is then passed over, and Backspace between the two deletes both. Nothing is added before a letter, a digit or the same character, nor for `"` after a letter or a digit or to end a quotation. In the Vim keys, while text is typed |
| `editor.hide_leading_stars` | true or false, `false` | Show only the last star of a heading. The others keep their place in the text |
| `editor.enter_on_empty_item` | `"newline"` or `"end-list"`, `"newline"` | What Enter does in an item of a list without text. `"end-list"`: it goes out one level, and at the first level it goes and the list ends. Without `editor.continue_lists` it has no effect |
| `editor.autosave_seconds` | whole number from 0 to 600, `0` | Save a note this many seconds after the last change. `0`: only when the note or the window is left, or with Save |

## Notices and shortcuts: `diagnostics`, `shortcuts`

| Key | Type and default | Effect |
|---|---|---|
| `diagnostics.not_keywords` | list of words, `[]` | Words in capitals that must not be reported as unknown keywords, such as acronyms |
| `diagnostics.off` | list of kinds, `[]` | The kinds of notices that are not looked for: `"setup-file-ignored"`, `"probable-keyword"`, `"invalid-property"`, `"duplicate-id"`, `"unknown-tag"`, `"planning-in-body"`, `"planning-letter-case"`, `"priority-letter-case"`, `"day-name-mismatch"`, `"diary-expression"`, `"unreadable-habit"`, `"tag-expression"`, `"group-contains-itself"`. The problems of the preferences, and what orgami refused, always show |
| `shortcuts.<ACTION>` | shortcut | The shortcut of a command. An empty text removes it. The names are in [Keyboard](keyboard.md) |

## The Org variables they stand for

If you have set one of these variables in Emacs, give the same value to the key. Otherwise the two may write
the same change in two different ways, or show the same file differently. The search of the window finds a
setting by the name of its variable too.

| Org variable | Key |
|---|---|
| `org-directory`, `org-agenda-files` | `workspace.roots`, `workspace.area` |
| `org-todo-keywords` | `todo.sequence`; `key`, `log_enter` and `log_leave` of `todo.keyword` |
| `org-todo-keyword-faces` | `color` of `todo.keyword` |
| `org-enforce-todo-dependencies`, `org-enforce-todo-checkbox-dependencies` | `todo.enforce_dependencies`, `todo.enforce_checkbox_dependencies` |
| `org-todo-repeat-to-state` | `todo.repeat_to_state`; `t` is `"previous"` |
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
| `org-log-refile` | `log.refile` |
| `org-log-note-clock-out` | `log.clock_out_note` |
| `org-log-done-with-time` | `log.done_with_time` |
| `org-closed-keep-when-no-todo` | `log.keep_closed` |
| `org-clock-out-remove-zero-time-clocks` | `clock.remove_zero` |
| `org-clock-rounding-minutes` | `clock.rounding_minutes` |
| `org-clock-out-when-done` | `clock.out_when_done` |
| `org-clock-in-switch-to-state` | `clock.in_state`, for a keyword |
| `org-clock-out-switch-to-state` | `clock.out_state`, for a keyword |
| `org-clock-ask-before-exiting` | `clock.at_quit` |
| `org-checkbox-hierarchical-statistics` | `checkboxes.hierarchical` |
| `org-property-format` | `format.property_format` |
| `org-adapt-indentation` | `format.adapt_indentation` |
| `org-blank-before-new-entry` | `format.blank_before_new_entry`, one value for headings and for items of lists |
| `org-list-indent-offset` | `format.list_indent_offset` |
| `org-duration-format` | `format.duration_display`: `"h:mm"` is `h:mm`, `"d h:mm"` is `(("d") (special . h:mm))`, `"decimal"` is `(("h") (special . 2))`. For what is shown only |
| `org-duration-units` | `durations.hours_per_day` for `d`, `durations.days_per_week` for `w` |
| `org-id-link-to-org-use-id` | `ids.link_with_id` |
| `org-startup-folded` | `startup.folded`; `ui.page.sections`, which has the pages follow it if it is `"startup"` |
| `org-global-properties`, `org-use-property-inheritance` | `property`, one by one |
| `org-deadline-warning-days` | `agenda.deadline_warning_days` |
| `org-agenda-skip-scheduled-if-done`, `org-agenda-skip-deadline-if-done`, `org-agenda-skip-timestamp-if-done` | `agenda.skip_scheduled_if_done`, `agenda.skip_deadline_if_done`, `agenda.skip_timestamp_if_done` |
| `org-scheduled-past-days`, `org-deadline-past-days` | `agenda.scheduled_past_days`, `agenda.deadline_past_days` |
| `org-habit-scheduled-past-days` | `agenda.habit.past_days` |
| `org-agenda-show-future-repeats` | `agenda.future_repeats`; `next` is `"next"` |
| `org-agenda-skip-scheduled-if-deadline-is-shown` | `agenda.skip_scheduled_if_deadline_is_shown`; `not-today` is `"not-today"`, and `repeated-after-deadline` has no equivalent |
| `org-agenda-skip-deadline-prewarning-if-scheduled` | `agenda.skip_deadline_warning_if_scheduled`; `pre-scheduled` is `"pre-scheduled"`; where Org then gives an error, for a scheduled date `<%%(…)>`, the deadline is announced as usual |
| `org-agenda-sort-notime-is-late` | `agenda.untimed_last` |
| `org-agenda-search-headline-for-time` | `agenda.time_in_headline` |
| `org-agenda-include-inactive-timestamps` | `agenda.inactive_timestamps` |
| `calendar-date-style` | `agenda.diary_date_style` |
| `calendar-holidays` | `agenda.holiday`, one by one: none of the lists of Emacs is built in |
| `org-agenda-dim-blocked-tasks` | `agenda.dim_blocked`; `invisible` is `"hide"` |
| `org-agenda-start-on-weekday` | `agenda.week_start` |
| `org-agenda-weekend-days` | `calendar.weekend_days`; for the calendar, whose days it can tint or leave out |
| `org-agenda-timegrid-use-ampm` | `dates.clock`, for what orgami shows everywhere |
| `org-read-date-prefer-future` | `dates.prefer_future`; its value `time` has no equivalent |
| `org-agenda-span` | `agenda.default_span`, for the first start of the calendar only |
| `org-agenda-log-mode-items` | `agenda.log_mode` |
| `org-stuck-projects` | `projects`; the text is plain there, a regular expression in Org |
| `org-habit-preceding-days`, `org-habit-following-days` | `agenda.habit.preceding_days`, `agenda.habit.following_days` |
| `org-habit-show-habits-only-for-today`, `org-habit-show-all-today` | `agenda.habit.only_for_today`, `agenda.habit.show_all_today` |
| `org-agenda-custom-commands` | `view`, without the keys of the commands |
| `org-agenda-show-inherited-tags` | `lists.tags`: `"all"` for `t`, `"own"` for `nil` |
| `org-agenda-sorting-strategy` | `lists.default_sort`, for the lists that are not an agenda |
| `org-icalendar-use-scheduled`, `org-icalendar-use-deadline`, `org-icalendar-with-timestamps`, `org-icalendar-include-sexps` | `ical.dates` |
| `org-icalendar-scheduled-summary-prefix`, `org-icalendar-deadline-summary-prefix` | `ical.scheduled_prefix`, `ical.deadline_prefix` |
| `org-icalendar-categories` | `ical.categories`: `all-tags` is `"tags"`, `local-tags` is `"own-tags"`, `todo-state` is `"keyword"` |
| `org-icalendar-alarm-time` | `ical.alarm_minutes` |
| `org-icalendar-include-body` | `ical.description`: `t` is true and `nil` is false |
| `org-capture-templates` | `capture.template` |
| `org-refile-targets` | `refile.targets` |
| `org-reverse-note-order` | `refile.position`: `t` is `"first-child"` |
| `org-refile-use-outline-path` | `refile.show_path`: `nil` is `"title"`, `t` is `"path"`, `file` is `"file-and-path"` |
| `org-refile-target-verify-function` | `refile.done_headings`, for that condition only |
| `org-archive-location` | `archive.location` |
| `org-archive-save-context-info` | `archive.context` |
| `org-archive-mark-done` | `archive.mark_done` |
| `org-archive-subtree-add-inherited-tags` | `archive.inherited_tags`: `infile` is `"same-file"` |
| `org-archive-reversed-order` | `archive.newest_first` |
| `org-archive-file-header-format` | `archive.file_header`; the text itself is that of Org |
| `org-attach-id-dir` | `attach.directory` |
| `org-startup-with-link-previews` (`org-startup-with-inline-images`) | `editor.inline_images`, for images only |
| `org-image-actual-width` | `editor.image_width`; `0` is `t` |
| `org-cycle-hide-drawer-startup`, `org-cycle-hide-block-startup` (`org-hide-…`) | `editor.fold_drawers`, `editor.fold_blocks` |
| `org-return-follows-link` | `editor.return_follows_link` |
| `org-mouse-1-follows-link` | `editor.click_follows_link`, without a delay |
| `org-src-fontify-natively` | `editor.highlight_code` |
| `org-fontify-done-headline` | `editor.fade_done_headlines` |
| `org-hide-leading-stars` | `editor.hide_leading_stars` |
| `org-link-file-path-type` | `links.file_paths`; `adaptive`, the default of Org, has no value here |
| `org-roam-directory`, `org-roam-dailies-directory` | `notes.roots`, `notes.daily.directory`: see [Notes that Emacs makes too](emacs.md#notes-that-emacs-makes-too) |

These are variables and modes of Emacs itself, for what the note editor does. Their values are not written in
your files, but for `indent-tabs-mode`.

| Emacs variable or mode | Key |
|---|---|
| `truncate-lines` | `editor.wrap`, the other way round |
| `line-spacing` | `ui.fonts.editor_line_spacing`, compared with the size of the text |
| `cursor-type`, `blink-cursor-mode` | `editor.caret`, `editor.caret_blink` |
| `display-line-numbers`, `hl-line-mode` | `editor.line_numbers`, `editor.highlight_current_line` |
| `indent-tabs-mode` | `editor.tab_writes` |
| `electric-pair-mode` | `editor.auto_pair` |
| `case-fold-search` | `editor.search_case` |
| `select-enable-clipboard` | `editor.kills_to_clipboard` |

## Where orgami differs from Org

These keys have a default that is not that of Org, or do not do all that the variable does.

| Setting | In Org | In orgami |
|---|---|---|
| `links.file_paths` | `adaptive`: relative for a file in the folder of the link or below it, whole for the others | Relative for all, or whole for all. Emacs follows both |
| `format.duration_display` | `1d 2:05`: hours are turned into days | `26:05`. `"d h:mm"` shows what Org does. Only totals follow the key: a cell of a list keeps `h:mm` |
| `lists.tags` | The agenda shows inherited tags too | Only those written on the entry. `"all"` shows the others |
| `lists.default_sort` | Each kind of list has an order of its own, by priority and other things | The entries are in the order of the files, as long as neither the view nor this key says otherwise |
| `ical.scheduled_prefix`, `ical.deadline_prefix` | `S: ` and `DL: ` | None |
| `ical.categories` | The tags of the title, then the category | The tags, inherited ones included |
| `ical.alarm_minutes` | The property `APPT_WARNTIME` of an entry gives it an alarm of its own | Only the key: every event with a time has the same alarm (`TRIGGER:-PT15M` for 15). `APPT_WARNTIME` is not read |
| `ical.description` | `org-icalendar-include-body` is `t`: the text is exported | `false`: it is not, until you ask for it, since it leaves orgami with the file |
| `clock.in_state`, `clock.out_state` | A keyword or a Lisp function. If both the clock and the state ask for a note, that of the state is lost | A keyword only. Both notes are written. If the file does not have the keyword, no clock starts, and a clock that stops leaves the state as it is |
| `editor.click_follows_link` | A short click follows a link | A click puts the caret there, and `Cmd` with a click follows. If the key is on, there is no delay |
| `editor.auto_pair` | `electric-pair-mode` has rules of its own, which can be changed | Nothing is added before a letter, a digit or the same character. `[[` is closed too, for links; the marks of Org, such as `*` and `=`, are not |

**The agenda, the export and the reminders.** The keys of `agenda` that stand for a variable are for the lists
of days and the calendar. The two others follow `skip_scheduled_if_done` and its two neighbours, and
`diary_date_style`, but not all the rest:

- **Export Calendar** reads none of `scheduled_past_days`, `deadline_past_days`, `future_repeats`,
  `skip_scheduled_if_deadline_is_shown`, `skip_deadline_warning_if_scheduled`, `untimed_last`,
  `time_in_headline`, `inactive_timestamps` and `agenda.habit.past_days`, as the export of Org reads none of these variables.
- **The reminders** follow, of these, `scheduled_past_days`, `agenda.habit.past_days` and `time_in_headline`. They
  keep every repeat, and both the scheduled date and the deadline of a task, so that none is missed. An
  inactive date is never announced.
- In the calendar, a deadline that is only announced hides no scheduled date: the calendar shows no
  announcements. The lists of days do as Org does.

What the commands write in unusual texts is in
[Living with Emacs](emacs.md#where-orgami-does-something-else).

## The Org variables left at their default

These have no key. orgami does what Org does by default. If your Emacs has another value, the same
command gives another text there and here.

| Org variable | What orgami assumes |
|---|---|
| `org-log-note-headings` | The usual wording of the records |
| `org-track-ordered-property-with-tag` | `ORDERED` is a property only, without a tag |
| `org-provide-todo-statistics`, `org-hierarchical-todo-statistics` | Counters such as `[1/3]` count the direct children that have a keyword |
| `org-priority-start-cycle-with-default` | Raising an entry without priority starts from the default one |
| `org-id-method` | IDs are UUIDs |
| `org-odd-levels-only` | Every level is used |
| `org-datetree-add-timestamp` | The headings of a date tree have no timestamp |
| `org-extend-today-until` | A day ends at midnight |
