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
`dead:`, `date:`, `inactive:`) or `clocked:`, with its days, except `any` and `none`; it holds together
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

[git]                               # "Sync" (DEC-036); automatic versions and more keys: §17 (DEC-050)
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
groups = ["views", "pinned", "recent", "files", "notes", "categories", "tags", "calendars"]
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

Since M13 (DEC-046) this table is no longer the whole list: every field of the Preferences
window names the Org variable that its key stands for, the search finds a setting by that
variable, and `docs/configuration.md` ("The Org variables they stand for") lists them all,
held against the catalogue in both directions by `DocumentedOrgVariablesTest`. The keys
of §15 give their variable in a comment. `org-agenda-log-mode-items` is `agenda.log_mode`;
`org-scheduled-past-days` and `org-deadline-past-days` are keys of `[agenda]` (§15.9).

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

## 15. Keys added by M13 (DEC-046)

Every key below has its default equal to what orgami did before M13, a field in the
Preferences window with an explanation in English and French, a line in
`every-key.toml` and a row in `docs/configuration.md`. A wrong value follows §14: an error
if it cannot be represented, else a warning and the default. In a list of words, an unknown
word or a word named twice is a warning and is ignored; the rest applies.

### 15.1 Dates and type (M13-T05)

```toml
[dates]                       # how dates are shown and typed; never how they are written
format = "text"               # "text" | "iso" | "numeric" (day first)
clock = "24h"                 # "24h" | "12h"; org-agenda-timegrid-use-ampm, for every shown hour
relative = true               # Today, Tomorrow, Friday, 3 days ago
past_days_counted = 30        # 0 to 365; before, the date
prefer_future = true          # org-read-date-prefer-future (its value `time` has no equivalent)
start_on = "today"            # "today" | "tomorrow": first day proposed without a date

[ui.fonts]
interface = ""                # "" the layout's | "system" | "serif" | a family
monospace = ""                # "" built in | a family: code, tables, changes, git messages
editor = ""                   # "" built in | a family
editor_scale = 1.0            # 0.5 to 3, relative to the window
editor_line_spacing = 0       # 0 to 2 em; line-spacing
page_line_spacing = 0.25      # 0 to 2 em
```

- No key of `[dates]` changes a byte of an Org file. With `iso` and `numeric` the name of
  the day stays in full titles; titles of months and weeks stay in words. A time from 24:00
  on is always shown on 24 hours; the date typed in the capture sheet and the end of a clock
  keep the 24-hour notation.
- A family that is missing, or that JavaFX cannot draw, gives a warning at its key and the
  built-in face. The case of its name does not matter. The user's stylesheet is read after
  the fonts. A proportional face in the editor is allowed: tables and tags no longer line up.

### 15.2 Lists, search, commands, capture (M13-T06)

```toml
[lists]
tags = "own"                    # own | all | none      org-agenda-show-inherited-tags
show_category = true
show_priority = true
dates = ["scheduled", "deadline", "closed"]
done_style = "dim"              # dim | strike | plain
keyword_click = "menu"          # menu | next
open_in = "editor"              # editor | outline | inspector
open_with = "double-click"      # double-click | click
default_sort = []               # words of view.block.sort   org-agenda-sorting-strategy
# soon_days = 14                # 0-365; absent: agenda.deadline_warning_days
habit_graph = true
sticky_titles = true

[search]
group_by = "none"               # as view.block.group_by
kind = "all"                    # all | agenda | tasks | notes | links
preview = true

[command_palette]
rows = 10                       # 4-30
show = ["actions", "views", "files", "entries"]   # in this order

[edit]
undo_levels = 200               # 20-10000
confirm_delete = "always"       # always | with-children | never

[capture]
default_template = ""           # name of a template
default_keyword = ""
default_tags = []
suggest = "recent"              # recent | current-file | first-file
recent_count = 6                # 0-20
asked_position = "first-child"  # first-child | last-child | by-date-desc
after = "notice"                # notice | show | nothing
keep_draft = true
show_preview = true
```

- `lists.default_sort` applies to a block that names no `sort` and is not an agenda block,
  and to search results. The calendar and the pages of the journal keep their own look. In
  an outline a double click always opens the entry in the editor.
- `search.kind` and `search.preview` matter in the layout `journal` only.
- `command_palette.show` may not be empty or name a group twice. "Go to View…" and "Go to
  File…" ignore it. A change counts the next time the palette opens.
- A lower `edit.undo_levels` forgets the oldest steps at once; the store's journal and
  backups are untouched.
- An unknown `capture.default_template` is a warning, and the form is blank. A
  `capture.default_keyword` unknown to the target file is refused, as for a template.
  `capture.after` never hides a problem. The state file keeps 20 recent places, whatever
  `capture.recent_count` is.

### 15.3 Window, sidebar, inspector (M13-T07)

```toml
[ui]
start_page = "layout"          # "layout" | "last" | "journal" | "calendar" | "first-view"; at the next start
tabs = ["journal", "agenda", "wiki"]   # of the layout "journal", in this order; at least one
header_views = ["day", "week", "month", "year", "list", "day-note"]   # buttons above the page
status_items = ["file", "counts", "clock", "sync", "text-state", "zoom"]   # line under the page
focus_width = 760              # 400 to 2000 pixels, for a text of the usual size
notices_seconds = 8            # 0 to 120; 0: until closed

[ui.sidebar]
show_counts = true
recent_count = 10              # 0 to 50; fewer in sight forgets none
categories_order = "name"      # "name" | "count"; of the tags too
side = "layout"                # "layout" | "left" | "right"
month_marks = ["entries", "notes"]

[ui.inspector]
sections = ["state", "priority", "tags", "dates", "properties", "clock", "links", "log", "place", "source"]
show_source = false

[ui.outline]
show_text = false
body_lines = 3                 # 1 to 20
```

- An empty list shows nothing, except `tabs = []`, which is an error; if `tabs` has only
  unknown words, the default applies. `header_views` can only take away buttons that the
  layout has there. Pages without a tab or a button stay in the menus, the shortcuts and the
  palette.
- What the status bar says of safety, of the preferences and of notices is not an item: it
  always shows. So do a text that could not be saved, and "loading" or "no workspace".
- `start_page = "last"` applies in every layout, and only then are the pages of the tabs
  Journal and Wiki remembered as the last page. `start_page = "calendar"` opens the view
  shown last, else that of `calendar.default_view` if the file has it, else the span of the
  agenda.
- `focus_width` is multiplied by `font_scale`. `notices_seconds` concerns information only;
  warnings, refusals and reminders wait.
- With `side = "right"` and three panes, the inspector goes to the left. As a drawer it
  always comes from the right.
- A command that needs a part of the inspector that is left out (such as Set State) shows it
  for that entry only. The title and the remarks always show. The command that shows the
  texts of an outline wins until the preference changes. The empty palette keeps its own
  limit of 10 recent files.

### 15.4 Org text: archive, refile, logging, clock (M13-T08)

```toml
[todo]
repeat_to_state = ""                # org-todo-repeat-to-state: "" = first of the sequence, "previous", or a keyword

[log]
clock_into_drawer = true            # also a whole number: the drawer only from that many clock lines
refile = "none"                     # org-log-refile: "none" | "time" | "note"
clock_out_note = false              # org-log-note-clock-out
done_with_time = true               # org-log-done-with-time
keep_closed = false                 # org-closed-keep-when-no-todo

[clock]
when_another_runs = "ask"           # "ask" | "stop" | "discard"
remove_zero = false                 # org-clock-out-remove-zero-time-clocks
rounding_minutes = 0                # org-clock-rounding-minutes, 0 to 60
out_when_done = true                # org-clock-out-when-done

[checkboxes]
hierarchical = true                 # org-checkbox-hierarchical-statistics

[refile]
position = "last-child"             # org-reverse-note-order: "last-child" | "first-child"
show_path = "file-and-path"         # org-refile-use-outline-path: or "path" | "title"
recent_count = 6                    # 0 to 20
done_headings = true                # org-refile-target-verify-function, for that condition only

[archive]
context = ["time", "file", "olpath", "category", "todo", "itags"]  # org-archive-save-context-info; also "olid", "ltags"
mark_done = false                   # org-archive-mark-done
inherited_tags = "same-file"        # org-archive-subtree-add-inherited-tags: "never" | "same-file" | "always"
newest_first = false                # org-archive-reversed-order
file_header = true                  # org-archive-file-header-format
```

- The property `REPEAT_TO_STATE` wins over `repeat_to_state`. A file without that keyword
  uses the first state of its sequence; an unknown keyword is a warning.
- `#+STARTUP:` wins over `log.refile` and `log.clock_out_note`.
- `newest_first` with a heading or a date tree in the location refuses to archive.
  `mark_done` refuses a repeating entry, and an archive file that has other keywords.
- Entries refiled together keep their order. A start is rounded down and an end to the
  nearest multiple; a start already on a multiple goes back one step, as in Emacs.
- `clock.when_another_runs = "discard"` loses the counted time of the other clock without a
  question; Undo restores it.
- Every key of this section that changes bytes is compared with Emacs by oracle cases
  (`archive-*`, `refile-*`, `clock-*`, `todo-*`, `repeat-to-state-*`, `checkbox-*`); the two
  known deviations are in `FIDELITY.md`.

### 15.5 Calendar (M13-T09)

```toml
[calendar]
default_view = "week"        # day | days | week | month | year | list
reopen_at = "same-day"       # same-day | today | last
days_count = 3               # 2 to 6: the view "days"
events_in_lists = true
plan_query = "todo:active and sched:none"
note_line = true
hidden_calendars = []        # names; wins over system_calendars
all_day_events = true

[calendar.entries]
done_look = "dim"            # dim | strike | normal
show = ["time", "keyword"]

[calendar.hours]
open_at = "day-start"        # day-start | now
shade_outside = true
show_now = true
lane_lines = 4               # 1 to 20, days as columns only
deadlines = "lane"           # lane | with-all-day
max_columns = 8              # 1 to 8

[calendar.week]
style = "layout"             # layout | columns | lines
starts_on = "week-start"     # week-start | today

[calendar.month]
week_numbers = true
weeks = "six"                # six | needed
show_end_time = false
other_months = "pale"        # pale | hidden
click_opens_day = true       # journal layout

[calendar.list]
empty_days = false
days = 60                    # 7 to 365, on each side

[calendar.year]
steps = [1, 2, 4, 7]         # four rising whole numbers
click_opens = "day"          # day | week | month

[calendar.gestures]
drag_step_minutes = 15       # 5 | 10 | 15 | 20 | 30 | 60
fine_step_minutes = 5        # 1 | 5 | 10 | 15, mouse with Alt
drag_entries = true
open_with = "double-click"   # double-click | click
double_click_creates = true
new_entry_with_end = false
drop_adds_end = true
```

- `calendar.default_view` in the file wins over `agenda.default_span` for a panes window
  without a past; in the layout `journal` it is the first view of the tab Agenda; the
  layout `planner` always opens on today by day. `calendar.reopen_at` concerns the panes
  layout only.
- `calendar.gestures.*` choose which date a command is given, never how it is written. Ends
  added by a gesture last `agenda.default_event_minutes`. With `drag_entries = false`,
  Alt+arrows and dropping from the side column still work; with
  `double_click_creates = false`, drawing a time and Shift+arrows still create an entry.
- `calendar.events_in_lists = false` also takes the days of `agenda.holiday` out of the
  lists. A week in lines always puts deadlines with the whole days. `lane_lines` counts the
  "+N" line. `entries.show` does not concern the list view's own time column, the "+N" menu
  nor what screen readers say.

### 15.6 Editor, pages, links (M13-T11)

```toml
[editor]
wrap = true                         # truncate-lines, the other way round
save_on_focus_loss = true
image_width = 0                     # 0-4000; 0: their own (org-image-actual-width)
fold_drawers = true                 # org-cycle-hide-drawer-startup
fold_blocks = false                 # org-cycle-hide-block-startup
continue_lists = true
tab_indents_lists = true
tab_writes = "tab"                  # "tab" | "spaces" (indent-tabs-mode)
return_follows_link = false         # org-return-follows-link
click_follows_link = false          # org-mouse-1-follows-link
click_checks_boxes = true
paste_address_as_link = true
caret = "bar"                       # "bar" | "block" (cursor-type)
caret_blink = true                  # blink-cursor-mode
highlight_code = true               # org-src-fontify-natively
fade_done_headlines = true          # org-fontify-done-headline
level_colors = true
search_case = "smart"               # "smart" | "ignore" | "exact" (case-fold-search)
kills_to_clipboard = true           # select-enable-clipboard

[links]
file_paths = "relative"             # "relative" | "absolute" (org-link-file-path-type)
mentions = true
mentions_shown = 20                 # 1-200
shown = 50                          # 1-500

[ui.page]
links_here = true
sections = "open"                   # "open" | "startup" (#+STARTUP:, else startup.folded)
facts = ["state", "priority", "tags", "dates"]
keep_line_breaks = false

[ui.journal]
parts = ["schedule", "to-do"]       # in this order, each once, at least one
line_detail = "place"               # "place" | "category" | "none"
```

- `save_on_focus_loss = false` only removes the save when another window takes the
  keyboard. Save and the leaving of a note keep all their checks.
- In a table, Enter and Tab do what they do there whatever the values. The modes of the Vim
  keys keep their own carets. Folding applies when a text is opened; the `#+STARTUP:` words
  `hidedrawers`, `hideblocks` and their opposites are not read.
- `links.file_paths` is for new links only; links that orgami rewrites after a move keep
  their own style. Org's `adaptive` has no value; the default is `relative` (a known
  difference). `tab_writes = "spaces"` goes to the next multiple of eight columns.
- A width written with an image in the file comes before `image_width`, and an image is
  never wider than the text. `return_follows_link`: Enter at the very end of a link breaks
  the line, as in Org. `ui.page.sections = "startup"` applies once per page while orgami
  runs. `ui.journal.*` concerns the column of the Journal, not the day band of the Agenda.

- The page that is written in its place (M12) looks like the page to read, so it follows the
  preferences of the page: `ui.page.text_width`, `ui.page.keep_line_breaks` and
  `ui.fonts.page_line_spacing`. A paragraph is filled on both unless `keep_line_breaks` is
  true; then each line ends where it does in the file, and `\\` is shown. The file is the
  same either way.
- Of `[editor]` the written page follows what concerns the caret, the keys and saving:
  `caret`, `caret_blink`, `highlight_current_line` (the whole paragraph when it is filled),
  `click_follows_link`, `return_follows_link`, `continue_lists`, `tab_indents_lists`,
  `tab_writes`, `paste_address_as_link`, `save_on_focus_loss` and `autosave_seconds` (0: the
  page still saves after its own pause of 2 s). `inline_images` and `image_width` apply too.
- These have no effect there, being for the text of the file: `wrap`, `text_width`,
  `line_numbers`, `fold_drawers`, `fold_blocks`, `hide_leading_stars`, `click_checks_boxes`
  (a box always answers a click), the colours of `highlight_code`, `level_colors` and
  `fade_done_headlines`, and `ui.fonts.editor`, `editor_scale` and `editor_line_spacing`.
- The names of the notes of days follow `dates.format`; the bars of the month follow the
  hidden weekend, the number of weeks and `calendar.gestures`; the links of the panel of the
  Agenda, of the band of a day and of the preview of a search follow `links.shown`. A bar
  over several days shows only its start time, whatever `calendar.month.show_end_time` says.

### 15.7 Notifications, menu bar, Git, iCalendar, diagnostics, reports (M13-T12)

```toml
[workspace]
poll_seconds = 2                    # 1-60: between two looks for changed files
verify_minutes = 5                  # 1-60: between two complete comparisons

[format]
duration_display = "h:mm"           # "h:mm" | "d h:mm" | "decimal": totals shown, never written

[durations]                         # how d and w are read in a duration
hours_per_day = 24                  # 1-24
days_per_week = 7                   # 1-7

[[reminder]]
whole_days = true                   # dates without a time too
dates = ["scheduled", "deadline", "timestamp"]

[notifications]
show_title = true                   # false: "something is due", no title, date or file name
sound = true                        # macOS only
banner = true                       # the message in the window
missed_days = 7                     # 0-30
most_at_once = 3                    # 1-10; more are one notification

[menu_bar]
show = ["scheduled", "late", "deadline", "warning", "timestamp", "diary"]
items = 15                          # 1-40
title_length = 60                   # 20-200
view = ""                           # name of a view instead of today

[git]
pull = true
push = true
commit_message = "update"           # {yyyy} {MM} {dd} {HH} {mm} {count} {host}; {{ }} are braces

[ical]
dates = ["scheduled", "deadline", "timestamp", "diary"]
scheduled_prefix = ""
deadline_prefix = ""
categories = ["tags"]               # "tags" | "own-tags" | "category" | "keyword", in this order
horizon_days = 366                  # 1-3660

[report]
csv_separator = "comma"             # "comma" | "semicolon" | "tab"
csv_byte_order_mark = false

[diagnostics]
off = []                            # kinds by their stable names, e.g. "unknown-tag"
```

- `ui.notifications` turns the notifications of the system on or off; `[notifications]`
  says what they and the window's message do.
- The periods of `[workspace]` apply to Org files only. The preferences file and calendar
  files are still looked at every two seconds. A write always reads the file again first.
- `m` and `y` keep Org's length (30 days, 365.25 days of 24 hours) whatever `[durations]`
  says. With other units than Org's, `2d` typed in a property is written as `2d`. Cells of
  a list keep `h:mm`; only totals follow `format.duration_display` (Org's own default turns
  hours into days: a known difference).
- `git.pull = false` or `git.push = false` skips that step only. No step is forced, and
  refusals stay; the status then says that steps were left out.
- An unknown view in `menu_bar.view` and an unknown kind in `diagnostics.off` are warnings.
  With `menu_bar.view`, `menu_bar.show` does not count. `diagnostics.off` never hides
  problems of the preferences or refusals of the store.
- The iCalendar keys were established with one batch run of Emacs; no oracle case is
  committed for them (`ox-icalendar` is not loaded by the oracle). Org's own defaults differ:
  prefixes `S: ` and `DL: `, categories `(local-tags category)`.

### 15.8 New behaviours of the editor (M13-T14)

```toml
[editor]
text_width = 0                      # characters, 0-400; 0: the whole width; no effect without wrap
highlight_current_line = false
line_numbers = "off"                # "off" | "absolute" | "relative": the numbers of the lines of the file
auto_pair = false                   # ( [ { " bring the closing one
hide_leading_stars = false          # org-hide-leading-stars
enter_on_empty_item = "newline"     # "newline" | "end-list"; only with continue_lists
autosave_seconds = 0                # 0-600 after the last change; 0: off

[ui.page]
text_width = 0                      # ems, 0-200; 0: the whole width
```

- `text_width`, `line_numbers`, `highlight_current_line` and `hide_leading_stars` change
  only what is drawn, never the file. All eight apply at once.
- `autosave_seconds` saves through the same gate as leaving the note, whatever
  `save_on_focus_loss` says; a refused text is not tried again until it changes; nothing is
  saved while an input method composes, a save runs, or a sheet or the date question is open.
- The line of the caret is its whole paragraph; it has no background without the focus or
  with a selection. The numbers are drawn, not text: they are never copied. In a narrow
  window the side space goes first, then the lines get shorter.
- `auto_pair`: no pair before a letter, a digit or the same character; no `"` after a
  letter or a digit; in Vim in insert mode only. The second bracket of `[[` is paired, for
  links (Emacs' conservative rule would not). Org's markers (`*`, `/`, `=`, `~`) are not
  paired.
- `enter_on_empty_item = "end-list"` takes an empty item one level out, and at the first
  level removes it and ends the list; an empty item with text or items under it keeps a
  plain new line. The `#+STARTUP:` words `hidestars` and `showstars` are not read.

### 15.9 Agenda (M13-T10)

```toml
[agenda]
scheduled_past_days = 10000                  # org-scheduled-past-days, 0 to 10000
deadline_past_days = 10000                   # org-deadline-past-days, 0 to 10000
future_repeats = true                        # org-agenda-show-future-repeats: true, "next" or false
skip_scheduled_if_deadline_is_shown = false  # false, true or "not-today"
skip_deadline_warning_if_scheduled = false   # org-agenda-skip-deadline-prewarning-if-scheduled: false, true, "pre-scheduled" or days
untimed_last = true                          # org-agenda-sort-notime-is-late
time_in_headline = true                      # org-agenda-search-headline-for-time
under_way_minutes = 30                       # 1 to 1440
color_by = "category"                        # "category", "keyword", "tag", "priority", "file" or "none"

  [agenda.category_color]                    # as tags.color
  # Garden = "green"

  [agenda.habit]
  # past_days = 30                           # org-habit-scheduled-past-days; absent: scheduled_past_days

[notes.daily]
preview_lines = 4                            # 1 to 20
```

- The keys that stand for an Org variable hold for the lists of days, the calendar and its
  dots, each compared with Emacs by agenda dumps (`oracle/cases/agenda/runs.el`). The
  iCalendar export reads none of them, as `ox-icalendar` reads none of those variables.
- Reminders follow only `scheduled_past_days`, `agenda.habit.past_days` and
  `time_in_headline`: they keep every repeat and both dates whatever `future_repeats` and
  `skip_scheduled_if_deadline_is_shown` say, so that no real reminder is lost.
- In the calendar and its dots, a deadline that is only announced hides no scheduled date
  (the calendar shows no warnings); the lists of days follow Org exactly.
- `"pre-scheduled"` with a computed scheduled date `<%%(…)>`: Org raises an error; orgami
  announces the deadline as usual. Org's value `repeated-after-deadline` has no equivalent.
- With `color_by = "priority"` the highest is red, then orange, blue, and teal for all the
  others; an entry without a priority has no colour. `agenda.category_color` takes the
  colours of `tags.color`.
- `calendar.default_view`, once in the file, wins over `agenda.default_span`; the layouts
  `journal` and `planner` open on today and use neither at the start.

### 15.10 Weekends and the working day of the calendar (M13-T13)

```toml
[calendar]
weekend_days = ["saturday", "sunday"] # "monday" … "sunday"; [] = none (org-agenda-weekend-days)
shade_weekends = false                # light tint on those days: hours, month, year, small month

[calendar.hours]
only_working_day = false              # only agenda.day_start_hour to agenda.day_end_hour

[calendar.week]
show_weekends = true                  # false: the week leaves out weekend_days

[calendar.month]
show_weekends = true                  # false: the month has no column for weekend_days
```

- If all seven days are weekend days, `show_weekends = false` hides nothing. The view of a
  few days never leaves out a day. The list view has no shade.
- Entries on a hidden day stay reachable in the day view and the list, and in the month if
  the month shows weekends. Previous and next still move by seven days, and the title names
  the whole week. A date on a hidden day keeps its week on screen, with nothing selected.
  The keys pass over hidden days; no entry can be dropped on one.
- With `calendar.month.weeks = "needed"`, a week whose only days of the month are hidden is
  dropped.
- With `only_working_day`, the hours stretch to fill the height; an entry that begins
  earlier or ends later is cut at the edge with a mark, and those wholly outside are counted
  at that edge ("2 earlier", "1 later"); an entry already beyond an edge can come back but
  goes no further out. The line of now is not drawn outside the shown hours.
- The shade is no new token of the theme (a user palette that lacks a token is refused as a
  whole): the yellow of the theme at a low opacity. None of these keys writes to an Org file.

### 15.11 New behaviours elsewhere (M13-T15)

```toml
[dates]
shortcuts = []            # "today" | "tomorrow" | "weekend" | "next-week" | "next-month": buttons, in this order

[search]
case = "ignore"           # "ignore" | "smart" | "exact": capitals in the words of a query, views included
ignore_accents = false

[notifications]
quiet_hours = ""          # "22:00-07:00", may pass midnight; "" for none
snooze = []               # as reminder.before: ["10min", "1h", "1d"]

[ical]
alarm_minutes = 0         # 0-10080; only events with a time
description = false       # true: the text of the entries leaves orgami in the exported file

[clock]
in_state = ""             # keyword given when a clock starts
out_state = ""            # keyword given when a clock stops
at_quit = "keep"          # "keep" | "ask"

[refile]
remember_recent = false   # keeps the last headings in state.toml
```

- `search.*`: only the words of a query follow them; `tag:`, `todo:` and `prop:` keep their
  rules. `smart` counts capitals in the words typed with one. They count for every query:
  views, reminders and the calendar as well, so they are "for the files" in the session.
- `dates.shortcuts`: a shortcut chooses the day; the user still confirms, and can add a time.
  `"weekend"` is the next day after today that is one of `calendar.weekend_days` and follows
  a day that is not; its button is hidden when no day or every day is a weekend day.
- `quiet_hours`: what comes during them is listed and kept, and announced at their end (one
  notification for all only above `most_at_once`); a banner that was open goes away and
  comes back. A text that cannot be read is a warning, and no quiet hours apply.
- `snooze`: the banner and each line of the list of reminders put a reminder off; what
  waits is kept in `state.toml` (`[reminders] waiting`) as a digest and two instants, with
  nothing readable of the entry. Nothing is written to an Org file.
- `clock.in_state`: if the file does not have the keyword, the clock does not start.
  `clock.out_state`: if it does not, the clock stops and the state stays; it does not apply
  when finishing the task stops the clock, or when the clock is discarded. Both are compared
  with Emacs (`clock-*-switch-state*`); where the clock and the state both ask for a note,
  orgami keeps both and Emacs loses the record of the state. A clock that gives a state
  does not ask for the properties that the keyword requires.
- `clock.at_quit = "ask"`: closing the main window counts as quitting.
- `ical.alarm_minutes` writes `TRIGGER:-PT15M` before `END:VEVENT` (Org:
  `TRIGGER:-P0DT0H15M0S` after the categories, and `APPT_WARNTIME` for one entry, which
  orgami does not read). `ical.description` is false by default, for the privacy of the
  text, where `org-icalendar-include-body` is `t`; the text is written as typed, without
  records, clock lines, comments, keyword lines, export blocks and diary lines. Neither is
  compared with the oracle (loading `ox-icalendar` changes other dumps).

## 16. Keys added by M14 (DEC-049)

The journal of a day (`UI.md` §3, `M14.md`). Each key has its field on the page Journal of
the Preferences window. None stands for an Org variable but `agenda.inactive_timestamps`.

```toml
[ui.journal]
parts = ["schedule", "to-do", "late", "deadlines", "under-way", "earlier-notes", "habits", "done"]
                                    # in this order, each once, at least one; the name of a
                                    # [[ui.journal.section]] is a part too (M13 had the first two)
under_way = ""                      # a query (§7): its entries are under Under way, on today
scheduled_before_deadline = "under-way"   # "under-way" | "late": open, scheduled in the past, deadline to come
done = ["closed", "clock", "state", "note"]   # what Done lists; [] leaves the part out
linked = ["links", "dates", "mentions"]       # what Linked to this day lists; [] leaves it out
on_this_day = true                  # the notes of the same day of earlier years
stream_order = "newest-first"       # "newest-first" | "oldest-first": the days in a row

  [[ui.journal.section]]            # none built in (DEC-026)
  name = "Waiting"                  # shown as the name of the part
  query = "todo:WAITING"            # a query (§7)
  on = "today"                      # "today" | "every-day"

[notes.daily]
carry_over = "offer"                # "offer" | "off": the open tasks left in the notes of earlier days
carry_over_days = 30                # 1 to 3660: how far back they are looked for
properties = []                     # names of [[property]] (§6) shown at the head of a day

[agenda]
inactive_timestamps = false         # org-agenda-include-inactive-timestamps
```

- `parts`: Late, Deadlines ahead, Under way and Earlier notes are listed on today only, as
  Org lists what is late on today. An entry stands in one part: the first of the list that
  takes it. A part with nothing is not shown. Whatever the list says, the lists of days of
  the other layouts and the calendars are unchanged.
  As built (M14-T02): a built-in part that `parts` does not name gives its lines back to
  Schedule (with a time) or To do, as the list of the day has them: removing `"late"`
  moves the late tasks to To do, it does not hide them. If neither is named they are not
  shown. Habits take their entries from the other parts wherever they stand; Done lists
  an entry whether or not another part has it, and takes none. Within its part an entry
  has a line for each of its dates of the day, as in the agenda. A query of a section or
  of `under_way` that cannot be evaluated (a view word without its settings) is told on
  the page, and its part is absent. With `"done"` in `parts`, `agenda.log_mode` adds
  nothing to the Journal.
- `under_way` is empty by default: Org has no state for work in progress. A user whose
  keywords have one writes it here (`todo:STARTED`). Ranges of several days and the entry
  whose clock runs are under way without it. Done entries that the query finds are left
  out unless the query names a state.
- `scheduled_before_deadline = "under-way"` concerns the Journal only: in the lists of
  days such an entry stays a late scheduled entry, as in Org.
- `done`: `closed`, `clock` and `state` are the items of Org's log mode
  (`agenda.log_mode` still says what the lists and the calendars show); `note` adds the
  notes of a logbook taken that day.
- `linked`: `links` are the links to the note of the day, `dates` the entries elsewhere
  whose text has an inactive date of the day, `mentions` what names the note without a
  link (`links.mentions` must allow it).
- A section of the user needs a name and a query that parses; a name that is one of the
  built-in words, or used twice, is an error. A section that `parts` does not name is
  listed after the others.
- `carry_over` never moves anything by itself: `"offer"` shows the part Earlier notes and
  its action. The move is a refile to the place where `notes.daily.entry_under` puts an
  added entry.
- `properties` names typed properties; a name that §6 does not declare is an error. The
  value of a day is in the drawer of its file, or of its heading in a date tree.
  As built (M14-T16): a property is shown with the `label` of its `[[property]]`;
  `read_only` and the type uuid are shown without an editor.
- `ui.journal.stream_order` also orders the notes found under the search kind Journal
  (M14-T20).
- `./og apply … carry-over` is an explicit command and does not read `carry_over`; it
  creates no folder (M14-T20).
- As built (M14-T15): `carry_over = "off"` removes the part and disables the command.
  A missing folder of today's note under a notes root that exists is created with the
  note; without the root, neither the part nor the command is offered.
- New placeholders of `notes.daily.template`, `notes.daily.entry` and the templates of
  the periods: `{EEEE}` (the name of the weekday), `{MMMM}` (the name of the month),
  `{d}` (the day without a zero) and `{ww}` with `{xxxx}` (the ISO week). The names are
  written in the language of the dates of the interface when the text is made, and are
  not changed afterwards. They are not allowed in `file_name`.
- `agenda.inactive_timestamps`, as in Org, also lists on a day the entries that have an
  inactive date of that day. The part Linked to this day does not depend on it.
  As built (M14-T03, oracle `agenda/inactive-*.org`): such a date is on the day it is
  written for: its repeater adds none, and a range is on each of its days. It is listed
  wherever an active one would be (title, text, lists, tables, drawers, property values),
  not before the first heading, in blocks, comments or archived entries. Planning lines
  are never listed so; a clock line with an end is, as a range, and the lines of a
  logbook are, also beside those of the log mode. The reminders and the iCalendar export
  do not read the key. An inactive date cannot be moved in a calendar. Seen with the
  cases: the dates of a habit are sorted by the urgency of the habit, with the key or
  without.
  In the Journal (M14-T02) an inactive date comes after everything else: it takes its
  entry from no part and adds no line to an entry that stands in a part for another
  reason; an entry that nothing else puts on the day is placed as by an active date. The
  date of a line that Done lists (a stopped clock, a change of state, a note of a logbook,
  `CLOSED`) is in no other part. The count of the day is the same with the key or without.

As built (M14-T01):

- A keyword of the file typed first in an entry, with text after it, is the keyword of
  the entry and takes the place of that of the pattern `notes.daily.entry` (M14-T10).
- `notes.daily.entry` does not take `{id}`. The names of `{EEEE}` and `{MMMM}` are written
  as within a sentence (in French without a capital).
- In `done` and `linked` an unknown or repeated word is a warning and is left out, as in
  the other lists of M13; so is a repeated name in `properties`. A part that is unknown or
  named twice, an empty `parts`, a section without a name or a query, a name that is taken
  and a query that does not parse are errors, told at their line and column.
- The Preferences window changes `ui.journal.parts` and `notes.daily.properties` with the
  section or the typed property that it renames or removes.
- `org-agenda-include-inactive-timestamps` is a `defvar` in Org, not an option of
  Customize. Export Calendar and the reminders do not read `inactive_timestamps`.

## 17. Keys added by M15 (DEC-050)

Versions (`UI.md` §15, `M15.md`). Each key has its field on the pages Git and History of
the category Sync and export of the Preferences window. None stands for an Org variable.

```toml
[git]
enabled = false                     # as before; everything below counts once it is set
executable = ""                     # "" = the git of the search path; else a whole path
environment = "shell"               # "shell" | "inherit": where PATH and the agent of ssh come from
commit = "auto"                     # "auto" | "manual": versions made by themselves
commit_idle_minutes = 5             # 1-120: the quiet time before a version is made
sync = "auto"                       # "auto" | "manual": received and sent by themselves
fetch_minutes = 15                  # 0 (at start and after a commit only) | 5-1440
quit_seconds = 8                    # 0-60: how long quitting waits for the send
commit_message = "{summary}"        # was "update"; {summary} is counts, never a title

[history]
backups = true                      # the backups of the vault among the versions of a note
compare = "previous"                # "previous" | "now": what a version is compared with
entry_versions = 500                # 50-5000: how far the history of an entry looks at once
search_results = 200                # 20-2000: where a search in the past stops

[ui.journal]
linked = ["links", "dates", "mentions"]   # "changes" adds Changed that day (M15-T19)
```

- `environment = "shell"`: once per run orgami starts the login shell of the user without
  a terminal and keeps from its environment `PATH`, `SSH_AUTH_SOCK`, `SSH_AGENT_PID`,
  `GIT_SSH`, `GIT_SSH_COMMAND`, `GIT_ASKPASS`, `SSH_ASKPASS`, `GIT_CONFIG_GLOBAL`,
  `XDG_CONFIG_HOME` and `GNUPGHOME`, nothing else. A shell that fails leaves the
  environment as it was, and Check the Connection says so. On Windows the two values are
  the same.
- `commit = "auto"`: the files of the workspace that changed, by orgami or by another
  program, are committed when they have been quiet for `commit_idle_minutes`, and at
  quit. Only files of the workspace are added, as Sync does. With `"manual"` only the
  commands Sync and Mark This Version commit.
- `sync = "auto"`: a receive at start, every `fetch_minutes` and when the window gets the
  focus after that long; a send after each commit. `git.pull = false` and
  `git.push = false` (§15.7) still leave their step out. After a failure of the network
  the next try waits longer, up to fifteen minutes.
- `commit_message`: `{summary}` is made of counts of operations and files, in English;
  the placeholders of §15.7 stay. A subject that the template did not make is a named
  version (M15-T20).
- With `safety.dry_run` nothing is committed, received or sent, and every restoring is
  rehearsed.
- The history is read whenever `git.enabled` is set and the folder is in a repository;
  without a repository the bar of a note lists the backups of the vault alone.

As built (M15-T21, T16, T20):

- `git.executable` and `git.environment` hold for every run of git: Sync, what runs by
  itself, Check the Connection, Make a Repository Here and the reading of versions. The
  login shell is asked once, and again only when one of the two keys changes. The
  reading of a history asks it too, so with `environment = "shell"` the first history
  read starts the shell even where `git.enabled` is false.
- `commit` and `sync` are `"auto"` unless the file says otherwise: who already had
  `git.enabled = true` gets versions and exchanges made by themselves with this
  release. `CHANGELOG.md` says it first.
- A run that no user asked for (the checks of a start, the training) starts neither git
  nor the shell, whatever the preferences say: git is then as with `enabled = false`.
- `quit_seconds` bounds the send at quit; the end of the application itself may wait up
  to 75 s for what git has begun.
- A subject that `commit_message` could have become is not a name, nor is the subject
  that git gives to a merge. A version marked in orgami says so in its commit and stands
  in the bar of every note; a commit made by hand is named in the notes that it touched
  and in Go to Named Version… (M15-T20b).
- `state.toml` keeps whether the age of the text is shown (`[last] text_age`), and what
  another machine brought (`[changes]`), as identifiers of commits only.

## 18. The menus in the window (OFF-03, DEC-051)

```toml
[ui.menu]
in_window = false         # macOS: the menus in the window, not in the menu bar of the system
form = "bar"              # "bar" | "button": how they are in the window
```

- Both apply at once. `in_window` has no effect on Windows and Linux, where the menus are
  always in the window: its field is disabled there with the reason.
- `form` has no effect on macOS while `in_window` is false; its explanation says so.

## 19. Keys added by M16 (DEC-052, DEC-053)

Other calendars (`UI.md` §16, `M16.md`). Each key has its field on the page Other
calendars of the category Calendar of the Preferences window. None stands for an Org
variable. All are off or empty by default but `merge_duplicates`, which changes nothing
while no source is on; with the defaults the window is as it was before M16.

```toml
[calendar]
system_events = false               # as before: the events of the calendar of the system
system_reminders = false            # the reminders of the system (macOS)
ics = []                            # as before, but read whatever system_events says
system_calendars = []               # as before: only these; an item is a name or "account/name"
hidden_calendars = []               # as before: never these; the panel Calendars writes it
merge_duplicates = true             # an item that several calendars hold is shown once (DEC-053)

  [calendar.reminders]
  show_done = false                 # also those that are done, struck, on the day they were due
  late_days = 30                    # 0 to 3660: how long one that is not done stays on today; 0: never

  [[calendar.subscription]]         # none built in (DEC-026)
  url = "https://example.org/team.ics"   # https; webcal and webcals are read as https
  name = "Team"                     # optional: else the name the calendar gives itself, else the host
  color = "#3366cc"                 # optional: else the calendar's own, else one by its order
  refresh_minutes = 60              # 5 to 10080: how often it is fetched again
  allow_http = false                # an http address is read only with true

[ui.journal]
parts = [..., "system_reminders"]   # a part more (§16): the reminders of the system of the day

[ui.sidebar]
groups = [..., "calendars"]         # a group more, at the end by default; shown while a source is on
```

- Each source is on its own: `system_events`, `system_reminders`, `ics` and the
  subscriptions do not need one another (DEC-052 changes §11 here).
- `system_events` and `system_reminders`: the system asks for the permission when the key
  is turned on in the window, or when the user asks, never at a start. They are two
  permissions and two questions. In a dry run neither is read. On a system without such a
  calendar the field is disabled and says what to use instead.
- The reminders of the system are also the `VTODO` of the files of `ics` and of the
  subscriptions, on every system, whatever `system_reminders` says.
- `late_days`: on today only, as Org lists what is late on today.
- `merge_duplicates`: the events of the same title, start and end, and the reminders of
  the same title, day and time due, that several of the calendars shown hold are one item,
  which names all its calendars (DEC-053; `UI.md` §16). Two items of one calendar stay
  two. Nothing is merged with an entry.
- `url`: told at its line and column when it is not a whole address, has another scheme,
  is `http` without `allow_http = true`, carries a user name or a password, or is there
  twice. A problem names the row and never repeats the address. The address is in this
  file and nowhere else (`SAFETY.md` §10): whoever shares the file shares the address.
- `name` and `color` of a subscription come before those that its file gives. `color` is
  `#rrggbb`.
- `refresh_minutes`: also fetched at the command Refresh Calendars and when the machine
  wakes up; after a failure sooner, then at this rhythm (`M16.md`, T04).
- `system_calendars` and `hidden_calendars` apply to every source and to events and
  reminders alike; hidden wins. An item with a `/` stands for the calendar of that name
  in the account before the `/`; files and subscriptions have no account.
- `parts`: the word is `system_reminders`, not `reminders`, which a part of the user's own
  may already have as its name (M16-T01 found it). Without `"system_reminders"` in the list, the part stands after To do; it is shown
  while `calendar.events_in_lists` is true and a source gives reminders.
- State, not preferences: View > Show Other Calendars (the key that Show System Events
  had).

## 20. The settings file (DEC-054, M17)

Not a key: a file that carries every setting from one computer to another (`M17.md`,
`UI.md` §17). File > Export Settings writes it at a place the user chooses; File > Import
Settings reads one, shows what would change, and replaces the settings of this computer
part by part. It is TOML and UTF-8, so that it can be read, compared and mended by hand;
its default name is `orgami-settings.toml`.

```toml
# orgami settings file. Write it with File > Export Settings, read it with File > Import Settings.

[orgami_settings]                   # the mark of a settings file
format = 1                          # a higher number is refused: made by a newer orgami
orgami = "1.1.0"                    # the version that wrote it; information only
exported = "2027-01-01T10:15:00Z"   # information only
system = "macos"                    # "macos" | "linux" | "windows"; information only; absent from `./og settings export`

[preferences]                       # preferences.toml as it is written, character for character
text = '''
[workspace]
roots = ["~/org"]
'''

[[palette]]                         # themes/<name>.css of the application directory
name = "mine"
text = '''
.root { -og-accent: #7a1f3d; }
'''

[stylesheet]                        # the file that ui.user_stylesheet names
name = "own.css"                    # its file name
text = '''
.entry-title { -fx-font-weight: bold; }
'''

[places]                            # places.toml: the pinned files, in their order
pinned = ["editor ~/org/notes/ideas.org"]

[arrangement.window]                # a closed list of the keys of state.toml, under their names
width = 1280.0

[arrangement.sidebar]
shown = true
groups = ["section:VIEWS"]
```

- **What it holds.** The preferences; the palettes of `themes/`; the stylesheet; the
  pinned files; the arrangement of the window: its size (not its place), the panes and
  their widths, the groups and the orders of the sidebar, the zooms of the calendar, what
  is shown (closed entries, the age of the text, other calendars) and the Journal's own
  arrangement. Each part is there only if the computer had it.
- **What it never holds.** An Org file or anything of one; backups, the journal of the
  writes, logs; the copies of calendars by address; the last view and the recent files
  and places; what another machine brought; the instant of the reminders; the answers of
  the system to orgami's questions (calendar, reminders, notifications), which each
  computer gives itself.
- **Texts are exact.** A text is written between `'''` when that gives it back character
  for character, and with escapes otherwise, on the same lines when it has several
  (`"""`), so that preferences with the line ends of Windows can still be mended by
  hand. The preferences keep their
  comments, their order and the keys that this orgami does not know.
- **Whoever has the file has what the preferences name**: the folders, the projects and
  the addresses of calendars (§19), which may carry a key. It is to be kept as
  `preferences.toml` is.
- **Reading.** A file is refused as a whole, with the reason and where it has one its
  line and column, when it is larger than 8 MiB, is not UTF-8 or not TOML, has no
  `[orgami_settings]`, names a format above 1, holds a part of the wrong type, more than
  100 palettes, a palette or a stylesheet larger than 1 MiB, a name of a palette or of a stylesheet that is
  not a plain file name every system takes, or preferences with an error. Tables and
  keys that the format does not know are left out and counted.
- **Writing.** An import writes only in the application directory: `preferences.toml`,
  `themes/<name>.css`, the stylesheet beside the preferences, `places.toml`, `state.toml`,
  and first of all a copy of the settings in force, `imports/<instant>.toml`, itself a
  settings file (the newest five are kept). Restore Settings Before Last Import reads
  the newest copy. An import is refused while the `preferences.toml` of this computer
  has errors.
- **Paths.** The paths of the preferences are carried as written. A pinned file, or a
  folder opened in the sidebar (a text `<word>:<whole path>` of `sidebar.groups`), that
  is in a folder of `workspace.roots` begins as that folder is written there (the
  innermost one counts); any other under the home is written with `~/`. At an import,
  each folder of `workspace.roots` that is not on this computer can be pointed to its
  place here, and every path under it (the keys below, the pinned files and the folders
  opened in the sidebar) is rewritten with it; nothing else of the text changes. A
  path follows by its text: one that the preferences write in another way than the
  folder (`~/org/x` under a folder written `/Users/x/org`) does not. The keys that hold a path of the file system: `workspace.roots`,
  `archive.location` (its file, when it is a whole path), `git.repository`,
  `git.executable`, `ical.output`, `calendar.ics`, `ui.user_stylesheet` (a test walks
  `every-key.toml` and fails on a path that is in no list). An address is not a path: it
  is carried as written. A folder written for another system (`C:\…` on macOS) is an
  error of the preferences here: it must be pointed to its place before the import.
  Not rebased: a default that the file does not write, and a whole path in a key that
  is relative to the workspace.
- **A restore** puts back each part as the copy holds it; a part that the copy does not
  hold is put back to nothing: preferences as an empty file, no pinned file, the
  default arrangement.
- **The stylesheet.** One named by a relative name is written at that name. One named
  by a whole path is written beside the preferences, and named there, only when nothing
  is at that path on this computer.
- **A part is replaced whole**, with two limits: a palette of this computer that the
  file does not hold stays (an import removes no file), and so a restore leaves the
  palettes that an import brought. The arrangement is replaced whole: a key of its list
  that the file does not hold returns to its default.
- **What applies when.** The preferences, the palettes and the stylesheet at once, as
  after a change by hand (`ui.language` and `[shortcuts]` at the next start, §11); the
  pinned files and the arrangement at the next start.
- **From a terminal**: `./og settings check|export|import` (`docs/command-line.md`),
  which reports in numbers.
