# CONFIG — Preferences and in-file settings

orgami is general-purpose (DEC-026). Out of the box it behaves like a fresh Org installation.
Everything a user needs beyond that is declared in the preferences: a TOML file (DEC-018)
in the application data directory, editable by hand and through the preferences window.

Configuration is declarative. No code is executed. What cannot be expressed here is a
feature request, not a hook.

Reading order for a given file: built-in defaults (Org's defaults), then preferences, then
the keyword lines of the file itself (`ORG-FORMAT.md` §7). The result is the file's
effective settings.

Unknown keys are kept when orgami rewrites the preferences file, and reported in
diagnostics. An invalid file is never overwritten: orgami starts with defaults, opens Org
files read-only and shows the error.

`examples/preferences.toml` is a complete sample: one user's heavily customised setup,
matching `examples/demo.org`. Nothing in it is known to the code.

## 1. Workspace

```toml
[workspace]
roots = ["~/org"]                   # directories scanned recursively
include = ["**/*.org"]
exclude = ["**/.*"]
archives = ["**/*.org_archive"]     # loaded read-only (DEC-029)
                                    # patterns are globs relative to a root; `**/` also matches
                                    # no directory; an excluded directory is not entered;
                                    # exclude wins over include and archives
max_file_size_kb = 4096             # larger files are read-only
watch = true                        # let the system tell of changes (DEC-024)

[[workspace.area]]                  # optional grouping in the sidebar
name = "Agenda"
paths = ["agenda/**"]
agenda = true                       # contributes to calendar and lists

[[workspace.area]]
name = "Notes"
paths = ["notes/**"]
agenda = false
```

Without areas, every file is an agenda file. A file that no area claims contributes to
lists; the first area that matches wins; an archive never contributes.

`workspace.roots` has no effect as a default: orgami opens a folder only if the file names
it (`~/org` is never opened by itself). `-Dorgami.data=<dir>` and `-Dorgami.workspace=<dir>`
replace the application data directory and the roots for one run; the latter is never
saved. Choosing a folder in the window replaces all `workspace.roots`; if the preferences
are invalid the file is not touched and the folder is open for that session only.

## 2. Keywords

Equivalent of `org-todo-keywords` and `org-todo-keyword-faces`. Several sequences are
allowed; `type = "type"` gives the semantics of Org's `type` sets.

```toml
[[todo.sequence]]                   # built-in default
type = "sequence"
active = ["TODO"]
done = ["DONE"]

[todo.keyword.TODO]
key = "t"                           # fast selection key
color = "red"
log_enter = "none"                  # "none" | "time" | "note"   (Org: ! and @)
log_leave = "none"                  # Org: the part after "/"
requires = []                       # properties asked for when entering this state
```

- A file with its own keyword lines (`#+TODO:`, `#+SEQ_TODO:`, `#+TYP_TODO:`) uses those
  lines only, all of them.
- `requires` only drives the interface: the state change and the property values are
  written as one transaction. A file edited elsewhere without those properties is displayed
  as found. A value that is blank, or inherited by a property without `inherit = true`,
  counts as missing. A property with `read_only = true` is not asked for and does not
  prevent the state. The state that an entry already has asks for nothing. A change of
  state made in the text of the note editor asks for nothing either.
- Words that look like keywords but are declared nowhere are reported by diagnostics, never
  altered.
- `todo.keyword.*.key`: the letter chooses the state while a menu of states is open. The
  keys of a file's own `#+TODO:` lines replace it.

```toml
[todo]
enforce_dependencies = false            # org-enforce-todo-dependencies (M10-T19)
enforce_checkbox_dependencies = false   # org-enforce-todo-checkbox-dependencies
```

With the first, a task cannot be finished while an entry below it is open, nor before the
entries that come first where the entry above has the property `ORDERED`; with the second,
while a box of its own text is open. `NOBLOCKING` exempts an entry. The refusal names the
reason and writes nothing.

## 3. Tags and priorities

Equivalent of `org-tag-alist`, `org-tag-persistent-alist`, `org-tags-exclude-from-inheritance`,
`org-tags-column`, `org-priority-*`.

```toml
[tags]
persistent = []                     # tags always offered
inherit = true                      # org-use-tag-inheritance
exclude_from_inheritance = []
column = -77                        # org-tags-column (Org's default); 0 = one space
group_search = true                 # org-group-tags: "tag:where" also finds the tags of the group (M10-T23)

[[tags.group]]                      # mutually exclusive set, Org's { a b }
exclusive = true
tags = ["@work", "@home"]
# parent = "where"                  # optional: the tag that stands for them, Org's { where : a b } (M10-T23)

[tags.key]                          # fast selection keys
"@work" = "w"

[tags.color]
"@work" = "blue"

[priorities]
highest = "A"
lowest = "C"
default = "B"
```

Tags outside the lists are accepted when read and offered with a notice when typed.
Adding a tag of an exclusive group (also `{ }` of `#+TAGS:`) takes the others of the group
off the entry's own tags; replacing all the tags does not apply the rule. `tags.key.<TAG>` is one
character: it adds or removes the tag while a list of tags is open; the letters of a
`#+TAGS:` line replace these in their file.

## 4. Logging

```toml
[log]
done = "none"                       # org-log-done: "none" | "time" | "note"
into_drawer = ""                    # org-log-into-drawer: "" = body, else drawer name
reschedule = "none"                 # org-log-reschedule
redeadline = "none"                 # org-log-redeadline
repeat = "time"                     # org-log-repeat
states_order_reversed = true        # org-log-states-order-reversed
clock_into_drawer = true            # org-clock-into-drawer: true = the drawer of into_drawer,
                                    # or LOGBOOK when that is ""; false = body; else a name
```

## 5. Formatting of written text

```toml
[format]
day_names = "en"                    # locale of day abbreviations in new timestamps
property_format = "%-10s %s"        # org-property-format
blank_before_new_entry = "auto"     # org-blank-before-new-entry: "auto" | "always" | "never"
adapt_indentation = false           # org-adapt-indentation
list_indent_offset = 0              # org-list-indent-offset

[ids]
ensure = "never"                    # "never" | "created" | "touched" | "file"  (DEC-028)
case = "lower"                      # "lower" | "upper"
link_with_id = false                # org-id-link-to-org-use-id: links to entries use id:

[startup]
folded = "showeverything"           # org-startup-folded; #+STARTUP: wins per file
```

`ids.ensure`:

| Value | Effect |
|---|---|
| `never` | orgami never adds an `:ID:` unless a command asks for it (Org's behaviour) |
| `created` | entries made by a command, added to the note of a day, or typed in the note editor (a heading that is new for certain at the save) |
| `touched` | also an entry whose text a command changes, in the same write and undo step; moving, promoting, refiling, archiving and deleting do not count |
| `file` | after a write, every heading of the file that lacks an ID gets one, in a second verified write that the same Undo takes back; overlapping writes are completed once, after the last; not after undo, redo or restore |

## 6. Typed properties

Properties are free text in Org. Declaring a type gives a property an editor in the
inspector, validation, a list column, and makes it usable in reports. Equivalent in spirit
to `org-global-properties` and `_ALL` lists, plus types.

```toml
[[property]]
key = "Effort"
label = "Effort"
type = "duration"                   # text | integer | decimal | duration | enum | date | url | uuid
inherit = false                     # org-use-property-inheritance, per property
read_only = false

[[property]]
key = "STATUS"
type = "enum"
values = ["draft", "review", "final"]
```

Values that do not match the declared type are displayed as text with a notice and are never
rewritten.

Rules settled at M2-T05: an undeclared property with a `NAME_ALL` list is an enumeration;
`NAME_ALL` wins over the values of the preferences, and `:ETC` leaves the list open. A
duration is written `H:MM`, never in days. An unchanged value keeps its text. `Effort` is a
duration and `LAST_REPEAT` a date without declaration.

As built (M7-T01): a uuid is never changed in the inspector. A date is typed as in the date
popover, without a time.

## 7. Agenda, queries and views

```toml
[agenda]
deadline_warning_days = 14          # org-deadline-warning-days; 0 disables warnings, cookies included; -5 means 5 days for every deadline, whatever its cookie
skip_scheduled_if_done = false      # org-agenda-skip-scheduled-if-done
skip_deadline_if_done = false       # org-agenda-skip-deadline-if-done
skip_timestamp_if_done = false      # org-agenda-skip-timestamp-if-done
color_by = "category"               # colour in the calendar: "category", "keyword" or "tag"
week_start = "monday"               # org-agenda-start-on-weekday
default_span = "week"               # org-agenda-span
day_start_hour = 7
day_end_hour = 20
default_event_minutes = 60          # displayed length of a time without range
log_mode = []                       # org-agenda-log-mode-items: "closed", "clock", "state"; [] = off
dim_blocked = true                  # org-agenda-dim-blocked-tasks: true, false or "hide" (M10-T19)
diary_date_style = "american"       # calendar-date-style: "american", "european" or "iso" (M10-T20)

  [[agenda.holiday]]                # none built in (DEC-026); exactly one of date, float, easter
  name = "Christmas Day"
  date = "12-25"

  [[agenda.holiday]]
  name = "Thanksgiving"
  float = { month = 11, weekday = "thursday", rank = 4 }   # rank -1 is the last

  [[agenda.holiday]]
  name = "Easter Monday"
  easter = 1                        # days after Easter Sunday, before it if negative
```

```toml
[agenda.habit]                      # org-habit (M10-T17)
preceding_days = 21                 # org-habit-preceding-days
following_days = 7                  # org-habit-following-days
only_for_today = true               # org-habit-show-habits-only-for-today
show_all_today = false              # org-habit-show-all-today

[projects]                          # org-stuck-projects (M10-T18)
match = "level:2 not todo:DONE"     # which entries are projects
next_keywords = ["TODO", "NEXT", "NEXTACTION"]   # "*": any open keyword of the file
next_tags = []                      # "*": any tag
next_text = ""                      # plain text, not a regular expression
```

A project goes on while a heading in it, its own included, has one of the next keywords,
one of the next tags, or the text; otherwise it is stuck. The built-in view Stuck Projects
lists them. The query language has `level:N` (also `<`, `<=`, `>`, `>=`), `project`,
`stuck` and `blocked`; these three words are reserved, and a text search for one of them
takes quotes. `dim_blocked` applies only while one of the two `todo.enforce_` keys is on;
`"hide"` leaves out the tasks that wait for an entry and keeps pale those that wait for a
box, as Org does. The defaults of `[agenda.habit]` are those of org-habit, which Org does
not load by default: an entry with `STYLE` `habit` is listed on today only.

`diary_date_style` is the order of day, month and year in the arguments of the `diary-`
forms that orgami reads (`ORG-FORMAT.md` §2); `org-anniversary` and `org-class` always have
the year first. A holiday is a line of its day in the calendars and the lists of days; it
belongs to no file and nothing can be done with it.

A **view** is the equivalent of an entry of `org-agenda-custom-commands`: a named page made
of one or more blocks. Each block is a query with presentation options. Views appear in the
sidebar; the built-in ones (Today, Upcoming, Deadlines, Stuck Projects) are defined the same way and can be
replaced. The `key` of a view is a text without space: it opens the view from Go to View… or the
palette, its characters typed in turn.

`default_span`: if the file sets it, a window with no remembered page starts with the
calendar on this span (**Provisional**, DEC-038). `fortnight` is shown as a month, a number
of days as the shortest period that holds them. Without the key the window starts with the
first view.

```toml
[[view]]
name = "Review"
key = "r"

  [[view.block]]
  title = "Waiting"
  query = "todo:WAIT"
  group_by = "category"             # day | month | category | keyword | tag | parent | file | none | property:KEY
  sort = ["priority", "scheduled"]
  columns = ["Effort"]              # typed properties shown as columns

  [[view.block]]
  title = "Effort by category"
  query = "not done"
  sum = "Effort"                    # aggregate a numeric or duration property
  group_by = "category"

  [[view.block]]
  title = "Time by category"
  query = "todo:any or todo:none"
  period = "clocked:this-month"     # only these days: closed: | sched: | dead: | date: | clocked:
  sum = "CLOCKSUM"                  # the time of the clock lines, not a property
  group_by = "category"
```

`agenda = "week"` in a block shows the agenda instead of a list: `"day"`, `"week"`,
`"fortnight"`, `"month"`, `"year"` around today, or a number of days from today. `query` is
then optional and leaves items out. The built-in views are data of this same form (Today:
`agenda = "day"`; Upcoming: `agenda = 14`, grouped by day; Deadlines: `dead:any and not
done`), and a user view of the same name replaces one. `sort` takes `priority`,
`scheduled`, `deadline`, `closed`, `title`, `category`, `keyword` or a declared property;
`-` in front reverses it, and what has no value comes last. `group_by = "day"` uses the
dates that the query asks for, then the scheduled date, the deadline and any other active
timestamp. `sum` adds the values written in the entries themselves, never inherited ones
(each child would count the value again); values that do not match the type are counted
apart, and an entry with several tags counts once in the total. `sum = "CLOCKSUM"`, in any
letter case, adds the time of the entry's own clock lines instead of a property (Org
reserves the name). `period` takes a date of the query language (`closed:`, `sched:`,
`dead:`, `date:`) or `clocked:`, with its days, except `any` and `none`; it holds together
with `query`. With `clocked:` only the entries with time in the period are listed and only
that time counts; otherwise the period chooses the entries and all their time counts. A
period that cannot be read lists nothing and says why. In the window another period can be
chosen for the session; the preferences are not changed.

Saving a search adds a `[[view]]` at the end of the file and changes nothing else. It is
refused if the file has errors or if `view` is written as an inline array.

Query language: `UI.md` §4.

## 8. Capture templates

Equivalent of `org-capture-templates`, in structured form. A template pre-fills the capture
dialog; the insertion itself is operation F11.

```toml
[capture]
position = "first-child"            # default: "first-child" | "last-child" | "by-date-desc" | "ask"

[[capture.template]]
name = "Task"
key = "t"
target = { file = "inbox.org" }                       # top level of a file
keyword = "TODO"
tags = []
scheduled = "none"                  # "none" | "today" | "ask"
deadline = "none"
properties = {}
body = ""

[[capture.template]]
name = "Meeting"
key = "m"
target = { file = "work.org", outline = ["Meetings"] } # under a heading path
keyword = "TODO"
tags = ["meeting"]
scheduled = "ask"
position = "by-date-desc"           # overrides the default for this template

[[capture.template]]
name = "Journal entry"
key = "j"
target = { datetree = "journal.org" }                 # Org date tree
```

Other targets: `{ selected = true }` (under the selected entry), `{ ask = true }`. A date
tree may stand under a heading: `{ datetree = "journal.org", outline = ["Log"] }`. `body` is
literal text in v1 (no placeholder is replaced; DEC-038); tabs in it become spaces, as in
Emacs.
`by-date-desc` places the new entry among open siblings from the latest date to the
earliest, before the first closed one. The date is the first active one: scheduled,
deadline, then those of the title and the text; times do not count. Entries without date
come first. Equal dates, and entries without date among themselves, keep insertion order.
Siblings that are not sorted stay as they are.
A key may have several characters; if it is also the start of another one, Enter takes it.
A date that is asked for starts as today, as in Org; an empty field is no date. "New entry
under the selection" replaces the target of any template.

## 9. Refile and archive

```toml
[refile]
targets = [{ scope = "workspace", max_level = 3 }]    # org-refile-targets

[archive]
location = "%s_archive::"           # org-archive-location; #+ARCHIVE: wins per file
```

The `targets` line above is an example. The built-in default is Org's: no target list,
which means the top-level headings of the entry's own file.

## 10. Notes and daily notes

```toml
[notes]
roots = ["notes"]                   # relative to a workspace root
new_note_template = ["#+title: {title}"]
file_id = true                      # file-level :ID: for links (org-roam style)

[notes.daily]
mode = "file-per-day"               # "file-per-day" | "datetree" | "off"
directory = "journal"
file_name = "{yyyy}-{MM}-{dd}.org"
template = ["#+title: {yyyy}-{MM}-{dd}"]
datetree_file = "journal.org"       # when mode = "datetree"
```

Rules (M8-T07):

- Placeholders are `{title}`, `{yyyy}`, `{MM}`, `{dd}`; `{title}` only in
  `new_note_template`. `{{` and `}}` are braces. Any other word in braces is an error of the
  preferences. `directory` and `datetree_file` have no placeholders.
- The title of a note is its `#+title:`, else its file name without extension, as in Emacs.
  Notes are listed by title, ignoring letter case and accents.
- The file of a new note is its title in lower case, without the accents of Latin letters,
  with one hyphen for whatever is not a letter or a digit, 100 bytes at most, `note` if
  nothing remains. A name that is taken, whatever the letter case, gets `-2`, `-3`…
- `file_id` applies to daily files too. A template that is empty or starts with a headline
  has no place for the identifier of the file, and is refused with `file_id = true`.
- An existing daily note is looked for in every workspace root; a new one goes into the
  first. Folders of `notes.roots` outside the workspace are ignored. A missing folder is
  created only after a question.
- A link without `id:` is written as Emacs does: `#custom-id` if there is one, then
  `*Title`, then an identifier that is there.

Second wave (DEC-040; daily notes and note names shared with Emacs):

```toml
[notes]
file_name = "{slug}.org"            # {slug} {yyyy} {MM} {dd} {HH} {mm} {ss}; no folder; a taken name gets -2, -3…
slug_separator = "-"                # "-" | "_" (with "_", the rule of org-roam)
# new_note_template: {title} {yyyy} {MM} {dd} {HH} {mm} {now} {id}

[notes.daily]
also_named = []                     # other names of a file that exists; never given to a new one
entry = "* {HH}:{mm} {text}"        # Add to Today's Note…; also {yyyy} {MM} {dd} {now}
entry_under = "file"                # "file" | "first-heading"

[notes.weekly]                      # [notes.monthly] and [notes.yearly] have the same keys
mode = "off"                        # "file" | "datetree" | "off"
directory = "journal"
file_name = "{xxxx}-W{ww}.org"      # monthly "{yyyy}-{MM}.org", yearly "{yyyy}.org"
template = ["#+title: {xxxx}-W{ww}"] # monthly {yyyy}-{MM}, yearly {yyyy}
datetree_file = "journal.org"
also_named = []
```

- `{now}` is Org's inactive timestamp and `{id}` a new identifier; both are for templates.
  If a template gives an `:ID:`, `file_id` adds none.
- The dates of a period are those of its first day. Weeks are ISO 8601 (from Monday)
  whatever `agenda.week_start` says: `{ww}` is the week and `{xxxx}` its year, and a name
  with `{ww}` must have `{xxxx}`.
- If a day or period has two files, the one of `file_name` is shown and the other is told,
  never merged or renamed.
- With `slug_separator = "_"` the slug is made as `org-roam-node-slug` makes it, except
  that orgami still cuts it at 100 bytes and calls it `note` when nothing remains.
- The recipes for org-roam dailies, org-journal and org-roam notes are in `docs/emacs.md`.

As built (M10-T15):

```toml
[attach]
directory = "data"                  # org-attach-id-dir, relative to the folder of the file
open_extensions = []                # more attached files that the system may open (SAFETY §10)

[editor]
inline_images = "file"              # "file" (as #+STARTUP: says, hidden otherwise) | "always" | "never"
```

As built (M10-T03, M10-T05):

```toml
[notes.daily]
tasks = "off"                       # "off" | "schedule" | "show": the tasks written in the note of a day

[[notes.kind]]                      # none by default
name = "Meeting"
directory = "meetings"              # below the notes folder
file_name = "{yyyy}{MM}{dd}-{slug}.org"   # optional: notes.file_name otherwise
template = ["#+title: {title}", "", "* Present", "", "* Decisions"]   # optional: notes.new_note_template otherwise
```

`tasks = "schedule"` gives a task made in the note of a day (Add to Today's Note, Capture
Here, the cycle of states in the editor) a `SCHEDULED` date of that day, written as
`org-schedule` writes it; `"show"` writes nothing and lists the open tasks of the note
that have no planning date on that day. A kind of note is a folder, a pattern for the
name and a template; New Note… and Link to a Note… offer them.

## 11. Reminders, synchronisation, export, safety, interface

```toml
[[reminder]]                        # notifications while orgami is running (DEC-033)
query = "sched:any or dead:any"
before = ["1d", "1h"]               # lead times for timed entries
all_day_at = "09:00"                # time of day for date-only entries

[git]                               # manual "Sync" command (DEC-036)
enabled = false
repository = "~/org"
commit_message = "update"

[ical]                              # export to orgami's own file
enabled = false
output = "~/org/orgami.ics"
include = "sched:any or dead:any"
include_holidays = false            # the days of [[agenda.holiday]] too (M10-T20)

[safety]
backup_keep_days = 30               # a backup goes only when both limits allow it;
backup_keep_count = 200             # the count is per file; the newest always stays
dry_run = false                     # show diffs, write nothing

[emacs]
lock_files = "warn"                 # "warn" | "refuse" | "ignore"   (DEC-030)

[ui]
theme = "system"                    # "system" | "light" | "dark"
user_stylesheet = ""                # optional CSS file loaded after the theme
language = "system"                 # "system" | "fr" | "en"
density = "comfortable"             # "comfortable" | "compact"
palette = ""                        # "" (that of the layout) | "garnet" | "slate" | "azure" | "lime" | "violet" | a name   (DEC-045)
layout = "journal"                  # "journal" | "panes" | "focus" | "planner" | "strip"   (DEC-044, DEC-045)
font_scale = 1.0
menu_bar_item = true
notifications = true                # reminders as notifications of the system too (DEC-033)
global_capture_shortcut = ""        # empty = none

[editor]
keymap = "macos"                    # "macos" | "emacs" | "vim"   (DEC-032)

[shortcuts]                         # action name -> key; overrides defaults of UI.md §12
"capture" = "Cmd-N"
```

`git.repository` is the top directory of the working tree. "Sync" adds and commits only the
files that the workspace loads from it, archives included; every other change is left as it
is, staged or not. The branch must already follow a branch of a remote. How diverged
histories are joined is the user's own configuration of git (`pull.rebase`, `pull.ff`); see
the pending point of DEC-036. `ical.output` is created, or replaced when it is a file that
orgami made (it starts with orgami's mark); any other file there is left alone and the
export is refused, as is the name of an Org file or of a file of the workspace.
`git.repository` and `ical.output` are whole paths (`/…` or `~/…`); the command refuses
another one. With `safety.dry_run`, Sync and Export Calendar are refused. The calendar is
written only by its command.

The file is read again when it changes. `language` and `[shortcuts]` apply at the next
start, and the status bar says so; the rest applies at once (M5-T02).

A relative `user_stylesheet` starts at the folder of this file; a missing file is a warning
and the window opens without it. The file is followed as a palette of `themes/` is
(M12-T11): a change shows without a restart, and a file that goes missing is left out
until it is back. `ui.notifications` applies at once; without a `[[reminder]]` rule, and in a dry run, it has no
effect. `workspace.watch` only makes changes show sooner: orgami looks every 2 seconds with or
without it; it has no effect on Windows, and turning it off and on again also retries the
notifications of changes of macOS if they had ended orgami. `menu_bar_item` and `global_capture_shortcut` apply at once
(M7-T09). The shortcut is written as in `[shortcuts]` and needs `Cmd` or `Ctrl` unless its
key is a function key; another one is refused with a notice. A conflict with another
program cannot be detected. Where the system has no such part (UI.md §13), the field is
disabled with a hint and a value in the file gives a note.

```toml
[ui.sidebar]
groups = ["views", "pinned", "recent", "files", "notes", "categories", "tags"]
notes = "tree"                      # "tree" | "flat"
```

```toml
[ui.strip]
side = "right"                      # "right" | "left": the edge of the screen
on_top = false                      # keep the strip above the other windows
```

`ui.layout` arranges the window (`UI.md` §3, M11, M12): the journal layout (`journal`, the
default since DEC-045), three panes (`panes`), one column (`focus`), the
day with the entries to plan beside it (`planner`), or a narrow window at the edge of the
screen (`strip`). It applies at once and changes no command. `[ui.strip]` is used by the
strip only: `side` places it the first time and after a screen is gone; `on_top` applies
at once. The frame of the strip and the widths of the panes are state, not preferences.

`ui.palette` names the colours (`UI.md` §3, Palettes): empty, it is `garnet` in the journal
layout and `slate` in the others; a name that is not built in is the file
`themes/<name>.css` beside this file. It applies at once.

`groups` gives the groups of the sidebar and their order; one that is left out is not
shown, and each is named at most once (M10-T08). `notes` shows the notes in their folders
or all in one list (M10-T06). The order inside Notes and Files, what is pinned and what
was opened last are state, not preferences (`ARCHITECTURE.md` §9).

```toml
[calendar]
system_events = false               # show the events of other calendars, read-only
system_calendars = []               # only the calendars with these names; empty means all
ics = []                            # .ics files and folders of them, only read
```

`system_events` shows the events of the system calendar (macOS, in the packaged
application); the system asks for permission when it is turned on, never at a start.
`ics` names iCalendar files, and folders whose own `.ics` files are read (not
recursive), on every system. `~/` is the home directory; a relative path starts at the
folder of the preferences; an address is refused. It needs `system_events = true`;
`system_calendars` filters these too, by `X-WR-CALNAME`, else the file's name (the
folder's name for a file named after its only event).

## 12. Org variable equivalents

Each row names the preference that stands for an Org variable, with Org's default. Since
the second wave every key of this file is used; a key that the system at hand cannot
serve is reported by a note. Where a preference affects written text, the
behaviour is checked against the oracle.

| Org variable | Preference |
|---|---|
| `org-directory`, `org-agenda-files` | `workspace.roots`, `workspace.area` |
| `org-todo-keywords` | `todo.sequence`, `todo.keyword.*.key`, `log_enter`, `log_leave` |
| `org-todo-keyword-faces` | `todo.keyword.*.color` |
| `org-tag-alist`, `org-tag-persistent-alist` | `tags.persistent`, `tags.group`, `tags.key` |
| `org-group-tags` | `tags.group_search` |
| `org-attach-id-dir` | `attach.directory` |
| `org-startup-with-link-previews` (`org-startup-with-inline-images`) | `editor.inline_images`, images only |
| `org-use-tag-inheritance`, `org-tags-exclude-from-inheritance` | `tags.inherit`, `tags.exclude_from_inheritance` |
| `org-tags-column` | `tags.column` |
| `org-priority-highest`, `-lowest`, `-default` | `priorities.*` |
| `org-log-done`, `org-log-into-drawer`, `org-log-reschedule`, `org-log-redeadline`, `org-log-repeat`, `org-log-states-order-reversed` | `log.*` |
| `org-clock-into-drawer` | `log.clock_into_drawer` |
| `org-property-format`, `org-adapt-indentation`, `org-blank-before-new-entry`, `org-list-indent-offset` | `format.*` |
| `org-id-method`, `org-id-link-to-org-use-id` | `ids.*` (UUID only in v1) |
| `org-startup-folded` | `startup.folded` |
| `org-global-properties`, `org-use-property-inheritance` | `property` entries |
| `org-deadline-warning-days`, `org-agenda-skip-*-if-done`, `org-agenda-start-on-weekday`, `org-agenda-span` | `agenda.*` |
| `calendar-date-style` | `agenda.diary_date_style` |
| `org-enforce-todo-dependencies`, `org-enforce-todo-checkbox-dependencies` | `todo.enforce_dependencies`, `todo.enforce_checkbox_dependencies` |
| `org-agenda-dim-blocked-tasks` | `agenda.dim_blocked`; `invisible` is `"hide"` |
| `org-stuck-projects` | `projects` |
| `org-habit-preceding-days`, `org-habit-following-days`, `org-habit-show-habits-only-for-today`, `org-habit-show-all-today` | `agenda.habit.*` |
| `org-track-ordered-property-with-tag` | none: `ORDERED` is a property only |
| `calendar-holidays` | `agenda.holiday`, one by one; none of Emacs's lists is built in |
| `org-agenda-custom-commands` | `view` |
| `org-capture-templates` | `capture.template` |
| `org-refile-targets` | `refile.targets` |
| `org-archive-location` | `archive.location` |
| `org-roam-directory`, dailies directory (variables of the Org-roam package, not of Org: the oracle's dump records them as absent) | `notes.*` |

Variables without an equivalent in v1 are listed in the user documentation with the
behaviour orgami assumes (Org's default). A user whose Emacs differs on such a variable is
told so by the documentation, not surprised by the files.

## 13. Diagnostics derived from settings

| Diagnostic | Trigger |
|---|---|
| Probable undeclared keyword | First word of a headline in capitals, at least three letters, repeated in the workspace, not a keyword. An acronym that starts several headings is reported too (three in the demo file): the diagnostic is information only, and `not_keywords` dismisses a word |
| Unknown tag | Tag of a headline or of `#+FILETAGS:` absent from the persistent list and from `#+TAGS:`; nothing is reported when no tag list exists at all, and `ARCHIVE` is exempt |
| Setup file ignored | A `#+SETUPFILE:` line (`ORG-FORMAT.md` §7) |
| Invalid typed property | Value not matching its declared type |
| Duplicate ID | Same `:ID:` on two entries, or on an entry and a file |
| Day name mismatch | Day abbreviation that is not the configured locale's name for that date, keyword lines included (information only) |
| Planning-shaped line in body | `ORG-FORMAT.md` §3, in any letter case |
| Planning word not in capitals | A date of a planning line whose word, or the first word of the line, is not in capitals: Emacs's agenda does not show it, its commands read it |
| Priority not in capitals | A cookie such as `[#a]`: Emacs's agenda sorts the entry as if it had none |
| Unknown preference key | Key not recognised by this version |
| Habit not read | An entry with `STYLE` `habit` that org-habit refuses: no scheduled repeater, a repeater shorter than a day, a limit not longer than the repeater, a date computed by a diary expression. Emacs stops the whole agenda there; orgami lists the entry as a plain one (information only) |
| Pattern in a group of tags | A `{regex}` member of a group in a `#+TAGS:` line: kept as it is, and a search for the group does not find the tags it matches; Emacs finds them (information only) |
| Group that contains itself | A group of tags that contains itself, directly or through another: its tags are taken one by one |
| Date not computed | A `%%(…)` line or a `<%%(…)>` timestamp whose expression is outside the closed list of `ORG-FORMAT.md` §2: Emacs shows it on some days, orgami on none (information only) |

```toml
[diagnostics]
not_keywords = []                   # words in capitals that are not task keywords, e.g. acronyms
```

Each diagnostic has a file, a span with line and column, a kind and an explanation key
(M2-T11). An invalid glob or a relative workspace root is an error of the preferences, placed
in the TOML, not a diagnostic of a file. Diagnostics never modify files.

## 14. Value rules settled when the reader was written (M2-T01)

- Severity: an error is a value that cannot be represented, or that would make orgami write
  something other than what the file says; everything else is a warning. After an error the
  defaults apply and the file is never rewritten.
- Built-in keywords are Org's `TODO | DONE`, with no shortcut key and no colour; the keys and
  colours shown in §2 are examples.
- A sequence must name its `done` states (Emacs would otherwise turn the last active state
  into a done state); `active` may be missing.
- `clock_into_drawer`: `true`, `false`, or a drawer name.
- Lead-time units are `min`, `h`, `d`, `w` (in Org `m` means month). `week_start` takes one
  of the seven day names. A refile `scope` is `workspace`.
- A reminder announces the dates that the agenda lists on their own day: scheduled,
  deadline, active timestamps and their repeats, and the first day of a range. Done entries
  follow `agenda.skip_*_if_done`; add `and not done` to a query to leave them out. A date
  with a time, also one read in the headline, is due at each lead time of `before`, or at
  the time itself if `before` is empty. A date without time is due that day at
  `all_day_at`, and also at `all_day_at` of the earlier day for each lead time in days or
  weeks (`3d`, `1w`); lead times in minutes or hours do not apply to it, not even `24h`
  (DEC-038 item 42). In the query of a reminder, `today` is the day on which the reminder is
  due. Reminders that would announce the same date of an entry at the same minute are one,
  named after the first rule and its first such lead time. A rule whose query is invalid
  gives none and is reported; the others apply.
- Defaults where the sections above are silent: an area has `agenda = true`, a tag group is
  exclusive, a property has `type = "text"`, a view block has `group_by = "none"`, an
  all-day reminder fires at `09:00`, there is no reminder rule and no keyword in a template.
- Errors beyond the type of each key: an iCalendar output ending in `.org` or
  `.org_archive`; a backup limit below 1; a keyword or a property declared twice (properties
  compare without case); a shortcut key longer than one character; no workspace root.
- `day_names` other than `en` need locale data that the runtime image lacks
  (`jdk.localedata`): without it, operations that write a date refuse
  (`DAY_NAMES_MISSING`), and a warning says so when the preferences are read. The sample
  preferences use `en`. Adding the locale data to the image is not done.
- `color` is red, orange, yellow, green, teal, blue, purple, pink, brown or gray (synonyms:
  grey, gold, amber, cyan, turquoise, violet, magenta), which follow the light and dark
  appearance, or any CSS colour, which does not. Anything else gives the default.
