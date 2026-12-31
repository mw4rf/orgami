# Emacs oracle

Emacs executes the Org commands that orgami reproduces, and its output is committed as the
expected result (`plan/TESTING.md` §4, DEC-014).

- `./og oracle` regenerates everything with Emacs in a temporary directory and compares it with
  the committed files.
- `./og oracle --update` replaces the committed files. Review the difference before committing.
- `./og check` compares the Java code with the committed files. It needs no Emacs.

| Path | Content |
|---|---|
| `cases/<name>/` | one case of the operations family, see "Adding a case" |
| `cases/syntax/` | the syntax family: the headlines Emacs sees, see "Syntax family" |
| `cases/agenda/` | the agenda family: what entries mean and what the agenda lists, see "Agenda family" |
| `cases/links/` | the links family: where links lead, see "Links family" |
| `cases/tasks/` | the tasks family: which projects are stuck and which tasks have to wait, see "Tasks family" |
| `cases/attachments/` | the attachments family: attached files and shown images, see "Attachments family" |
| `cases/groups/` | the groups family: what a search for a tag finds where tags stand for others, see "Groups family" |
| `cases/versions.txt` | the build that produced the expectations |
| `org-defaults.txt` | Org's default value of each variable of `plan/CONFIG.md` §12 |
| `profiles/` | preferences under which cases run |
| `lisp/`, `run.sh` | the harness; its own tests run at the start of every `./og oracle` |

## Which Emacs

The first `emacs` on `PATH`, on macOS and Linux alike, with the Org it ships. The harness installs
nothing and does not look for other copies; the first line of `emacs --version` tells which one
you get. It needs Emacs 29 or later (`--init-directory`); only the build recorded in
`versions.txt` has been tried.

| Variable | Effect |
|---|---|
| `ORGAMI_EMACS` | another Emacs, a name or a path |
| `ORGAMI_ORACLE_JOBS` | number of Emacs processes at once, instead of one per processor, 8 at most |
| `ORGAMI_ORG_LISP` | the `lisp` directory of another Org, the one that holds `org.el`. In a source checkout, run Org's own `make autoloads` first. |

On macOS an application bundle that is not on `PATH` is reached through its executable:

```
ORGAMI_EMACS=/Applications/Emacs.app/Contents/MacOS/Emacs ./og oracle
```

## Results

| Message | Meaning | Exit status |
|---|---|---|
| `no difference` | same files, same build | 0 |
| `VERSION MISMATCH` alone | same files from another build: a warning | 0 |
| `EXPECTATION DIFFERENCE`, `MISSING`, `OBSOLETE` | Emacs no longer produces the committed file | 1 |
| both | the change may come from Emacs or Org: an upgrade to review (DEC-014) | 1 |
| wrong usage | | 2 |
| Emacs is missing or failed | nothing was compared | 3 |

A mismatch alone does not fail because the build date and the system configuration differ on every
other machine, while the text Emacs writes should not.

`versions.txt` records the Emacs version, build time (UTC), repository revision (`nil` when the
build does not know it), system configuration, and Org's version string without its installation
path. Every `--update` regenerates all cases, so the record holds for all of them.

## Adding a case

`cases/INDEX.md` lists every case with the operation of `plan/FIDELITY.md` it belongs to and what it
settles. `./og check` fails when the list and the directories differ.

1. Create `cases/<operation>-<what>/`; the name uses `a-z`, `0-9` and hyphens. `syntax`,
   `agenda`, `links`, `tasks`, `attachments` and `groups` are taken.
2. Write `input.org`. Synthetic text only, never real data, not even shortened (DEC-017). Write
   unusual bytes with `printf`.
3. Write `case.el`, one property list, read as data and never evaluated:

   ```elisp
   (:time "2024-02-29 14:05"             ; frozen time, UTC, seconds optional
    :target "Water the café plants"      ; title of the headline, which must be unique
    :command org-todo
    :arguments ("DONE")
    :settings "log.done = \"time\""      ; optional TOML, on top of each profile
    :profiles (org-defaults sample-preferences))
   ```

4. Add the row to `cases/INDEX.md`.
5. Run `./og oracle --update` and read what Emacs wrote.

`expected.org` is the result under the first profile. Another profile gets
`expected.<profile>.org` only when its result differs.

A case may have other files, see "Cases with several files".

Profiles are the files of `profiles/`, plus `sample-preferences`, which is
`fixtures/demo/preferences.toml`.

### Keys of a case

| Key | Value |
|---|---|
| `:time` | frozen time |
| `:target` | title of the headline on which the command is called, without keyword, priority, `COMMENT` or tags; `nil` for the start of the file |
| `:settings` | TOML on top of each profile |
| `:variables` | list of `(variable value)`: Org variables that no preference sets, read as data. A variable with a preference goes in `:settings`. |
| `:profiles` | profiles to run |
| `:ids` | identifiers that `org-id` creates, in turn; all must be used |
| `:unchanged` | `t` when the finding is that the command writes nothing, in any file; without it, a result equal to the input under any profile is an error |
| `:steps` | several commands in a row, see below |

Keys of a command, beside those above or in a step:

| Key | Value |
|---|---|
| `:file` | file in which the command is called; `input.org` by default |
| `:command` | an Emacs command |
| `:arguments` | its arguments. Without this key the command is called interactively, as from its key, and asks its questions. |
| `:prefix` | prefix argument: a number, or `(4)` for `C-u` |
| `:at` | place of the cursor: text of the entry, found once, with one bar where the cursor is, such as `"<2024-02-2\|9 Thu"` |
| `:input` | keys typed at the prompts, in the notation of `kbd`: `"S-<right> RET"` |
| `:note` | text typed in the note buffer, stored with `C-c C-c`; the symbol `cancel` cancels it |
| `:type` | text inserted where the command leaves the cursor, such as the title of a new heading |
| `:fails` | the message, in full, of the error by which the command refuses; what it wrote before is the result |

`:steps` holds one list per command, run in the same buffer. A step has the keys of a command, and may
change `:time` and `:target`:

```elisp
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("DONE"))
         (:command org-todo :arguments ("TODO") :time "2024-03-01 09:00"))
 :profiles (org-defaults sample-preferences))
```

A case stops with an error when a prompt asks for more keys than `:input` has or leaves some, when a
note is asked for without `:note` or the reverse, and when an identifier is missing or left over.

These commands are not Emacs's own:

| Command | What it does |
|---|---|
| `orgami-oracle-id-get-create-everywhere` | calls `org-id-get-create` on every entry, as the hook that `ids.ensure = "file"` reproduces |
| `orgami-oracle-rename-keyword-everywhere` | writes another task keyword on every entry that has one, calls `org-align-tags` there, and changes the word in the lines `#+TODO:`, `#+SEQ_TODO:` and `#+TYP_TODO:` |
| `orgami-oracle-rename-tag-everywhere` | calls `org-set-tags` on every entry that has a tag itself, with another tag in its place; an entry that has both keeps the other one |
| `orgami-oracle-remove-tag-everywhere` | does the same without the tag |
| `orgami-oracle-refile` | calls `org-refile` with a target given by name: a file, then the titles that lead to the heading, or none for the top level of the file. `org-refile` takes a position in a buffer. |

### Cases with several files

`input.org` is always there. The other files of a case are in directories of the case:

| Path | Content |
|---|---|
| `files/` | the other files given to Emacs, such as `files/target.org` |
| `expected/` | every file but `input.org` after the commands, under the first profile, those that the commands created and those that did not change included |
| `expected.<profile>/` | the files whose text differs under another profile |

Emacs sees them side by side in `~/oracle/`, which is also `org-directory`. A file of `expected/` that
is not in `files/` was created by the commands. All modified files are saved at the end.

Org writes the path of a file in some texts. `~` stays as Org writes it; the absolute path of the
throwaway home is replaced by `/home/oracle`, so `input.org` reads `/home/oracle/oracle/input.org`
(`archive-new-file`).

### Capture templates

A `[[capture.template]]` of the settings (`plan/CONFIG.md` §8) becomes an entry of
`org-capture-templates`, called with `:command org-capture :arguments (nil "<key>")`:

| Preference | Template of Org |
|---|---|
| `target = { file }` | `(file "…")` |
| `target = { file, outline }` | `(file+olp "…" "…")` |
| `target = { datetree }`, with an optional `outline` | `(file+olp+datetree "…" "…")`; `plan/CONFIG.md` has no `outline` there |
| `target = { selected = true }` | the entry at the cursor: `(function org-back-to-heading)` |
| `position` | `first-child`: `:prepend t`; `last-child`: nothing |
| title | asked for: `%^{Title}` |
| `scheduled`, `deadline` | `today`: `%t`; `ask`: a prompt for a date. `DEADLINE` first when both are there |
| `keyword`, `tags`, `properties`, `body` | the text itself; a percent sign has no special meaning |

The entry is stored at once (`:immediate-finish`), as when the user changes nothing in the capture
buffer. Org has no equivalent of `by-date-desc`, `ask` and `{ ask = true }`: such a template is left
out, and `org-capture` does not know its key. `[refile] targets` becomes `org-refile-targets`.

### Names of the gestures

Org writes different text for the same date depending on how it was given. The texts of the
`schedule-` and `deadline-` cases start with one of these words:

| Word | Call | Old time of day |
|---|---|---|
| Date given | the date is an argument of `org-schedule` or `org-deadline` | lost unless the new date has one |
| Prompt | keys typed at the prompt, which proposes the old date and time | kept unless another is typed |
| Removal | prefix argument `(4)` | |

## Syntax family

Emacs lists the headlines of every Org file of `fixtures/` and of `cases/syntax/`, called sources.
The dump of `cases/syntax/tags.org` is `cases/syntax/tags.org.headlines`; the dump of
`fixtures/demo/demo.org` is `cases/syntax/fixtures/demo/demo.org.headlines`.

To add a syntax case:

1. Write `cases/syntax/<name>.org`, synthetic like every case, with titles that say what each
   headline shows. Write unusual bytes with `printf`. A fixture needs no copy: it is a source.
2. A source is read under `org-defaults`. If it needs another profile, add a line to
   `cases/syntax/profiles.txt`. Prefer `#+TODO:` in the file when only the keywords matter.
3. Run `./og oracle --update` and read the dump.

In Java, `SyntaxSource.all()` gives the sources and `SyntaxSource.dump()` a `SyntaxDump`.

### Format of a dump

UTF-8, one `name: value` per line. The header is followed by one block per headline, in document
order, each after a blank line. Fields come in this order; a field that Emacs does not find is
absent, and an empty value is written `name:`.

```
# Written by ./og oracle --update. Do not edit.
source: example.org
profile: org-defaults
active: TODO
done: DONE

headline: 2
line: 5
keyword: TODO
priority: A
title: Water the plants
tags: :garden:home:
SCHEDULED: <2024-02-29 Thu>
properties: ID Effort
element: planning 6-6
element: property-drawer 7-10
element: paragraph 11-12
object: link 11:5-11:33 bracket file garden.org::*Roses
object: bold 11:25-11:30
```

| Field | Value |
|---|---|
| `active`, `done` | keywords in force in the file, `#+TODO:` lines included |
| `headline` | level |
| `line` | line number in the file, from 1 |
| `keyword`, `priority` | absent when there is none |
| `comment` | `yes` when the title starts with `COMMENT` |
| `title` | always present; without the parts above |
| `tags` | tags of the line itself, never inherited ones |
| `CLOSED`, `DEADLINE`, `SCHEDULED` | raw timestamp, in this order whatever the order in the file |
| `properties` | keys of the property drawer as written; empty for an empty drawer, absent without drawer |
| `components-<field>` | see below |
| `element` | type, first and last line of an element, a container before its contents |
| `object` | type, first and last character of an object; see below |

`\\` stands for a backslash and `\uXXXX` for a control character or an unusual or invisible space.
Values of properties are never dumped. `element` and `object` lines are written for every source but
`fixtures/demo/`, which stands for a real file; those before the first headline follow the header.

### Objects

The objects of a title come before the first `element` line; those of a paragraph or of a verse
block follow its line. An object comes before those inside it. A place is `line:column`, both from
1; a column counts characters, so an emoji is one, and the byte order mark none. The last character
is included, the blanks after the object are not.

A link has three more values: its form (`bracket`, `angle` or `plain`), its type and its path as
`org-element` gives them. A file has `file+<program>` as its type when it names one, and `::` and the
search after its path. A link of form `plain` and type `radio` is an occurrence of a radio target.
Objects elsewhere, such as in a table cell or in the term of a list item, are not dumped.

### Vocabulary

`cases/syntax/vocabulary.txt` holds what the parser takes from tables of Emacs:

| Name | Values |
|---|---|
| `word`, `space`, `letter` | ranges of code points of `[[:word:]]`, `[[:space:]]`, `[[:alpha:]]` in Org mode |
| `before-letter` | word characters after which an ASCII letter does not start another word |
| `link-type` | types of links known when Org starts |
| `entity` | names of `org-entities` |

### Two readers in Org

The fields come from `org-element`, Org's parser: it reads headline, planning line and drawer
alike, and the tag, agenda and mapping functions of Org use it. Commands that show or edit a
headline (`org-get-heading`, `org-edit-headline`) match `org-complex-heading-regexp` instead, which
`org-heading-components` exposes. Where that reader gives another value, a `components-<field>` line
records it, empty when it finds nothing. In this Org the two differ on:

- a priority cookie that is not directly after the keyword or the stars and followed by a space:
  the parser takes it as the priority and drops the text before it from the title; the other reader
  leaves everything in the title (`priority-cookies.org`);
- `COMMENT`, which the other reader leaves in the title;
- a carriage return left at the end of a line in a file with mixed line endings
  (`mixed-line-endings.org`).

### Letter case

Dumps are made with `case-fold-search` at t, its default in a buffer: orgami reads what Emacs reads
without configuration (`plan/ORG-FORMAT.md` V-07). `letter-case.org` holds each word in another case
than its own. Only two readings of the parser depend on the value of the caller; for the others it
binds the variable itself. The tests of the harness called `letter-case` establish this table.

| Text | Under t | Under nil |
|---|---|---|
| `[#a]` | priority `a`, of value 97 | title text |
| `scheduled:`, `deadline:`, `closed:` as items of the headline | `CLOSED`, whatever the word | nothing |
| the planning line itself | a planning line | the same |
| TODO keyword, `COMMENT`, tag `ARCHIVE` | capitals only | the same |
| `clock:`, `:properties:`, `:end:`, `#+begin_`, `#+end_`, names of blocks, keyword lines, `#+tblfm:`, `[FN:` at the start of a line | any case | the same |

Folding makes no other character equal to an ASCII letter: neither the long s nor the Kelvin sign.

The readers of Org disagree on `deadline: <2024-02-29 Thu>` below a headline:

| Reader | Reads |
|---|---|
| parser, headline (`:closed`, `:deadline`, `:scheduled`) | `CLOSED` |
| parser, planning element | no item |
| `org-entry-get`, `org-get-deadline-time`, `org-deadline` | a deadline, which the command replaces |
| agenda | nothing, not even a plain timestamp |

The agenda also ignores every other item of a line whose first word is not in capitals. When the
first word is in capitals, it ignores only the items that are not.

The dumps give the first one, which orgami does not follow: it keeps the kind of the word, as the
commands do, and marks it as not written in capitals, so that its agenda can leave it out. The
comparison in `OracleHeadlineTest` maps one reading to the other. The agenda binds nil, so `[#a]` counts there as the default priority,
while `org-get-priority` called from elsewhere, as in `priorities.org.entries`, gives -30000.

## Agenda family

Four dumps say what Org understands beyond syntax. `*.entries` gives the state, category, priority,
tags and properties of each entry; `*.agenda` gives what the agenda lists for some days; `*.habits`
gives the consistency graph of each habit; `*.ical` gives what the export to iCalendar writes for each
date of the diary. The agenda runs with `org-habit` loaded. The
sources are the Org files of `fixtures/` and of `cases/agenda/`; the dumps of a fixture are in
`cases/agenda/fixtures/`. Entries are named by line number: no title or body text is dumped.

To add a source:

1. Write `cases/agenda/<name>.org`, synthetic, with titles that say what each headline shows. Its
   entries are dumped under `org-defaults` without more.
2. For another profile, settings or an agenda, add a run to `cases/agenda/runs.el`. It is data,
   never evaluated. A run without `:now` dumps the entries, a run with `:now` the agenda, and
   one that also has `:habits t` the habits, or `:ical t` the export; those take no `:first`, `:days`,
   `:zone` or `:log`.

   ```elisp
   (:source "scheduled.org"
    :name "skip-done"                      ; optional: tells the runs of a source apart
    :profile org-defaults
    :settings "agenda.skip_scheduled_if_done = true" ; optional TOML, on top of the profile
    :now "2024-02-14 10:00"                ; frozen time; "today" comes from it
    :first "2024-02-10" :days 14
    :zone "CET-1CEST,M3.5.0,M10.5.0/3"     ; optional POSIX rule, UTC by default
    :log (closed))                         ; optional: log mode; closed, clock, state
   ```

   `:properties ("Owner" "Effort")` replaces, for a run of the entries, the properties to dump; by
   default they are those that the settings declare inheritable.
3. Run `./og oracle --update` and read the dump: `scheduled.org.skip-done.agenda`.

In Java, `AgendaRun.all()` gives the runs, `entriesDump()` an `EntriesDump` and `agendaDump()` an
`AgendaDump`. A run without its dump fails `./og check`.

The settings of `plan/CONFIG.md` that only matter here are translated by
`orgami-oracle-agenda-settings` (`lisp/orgami-oracle-agenda.el`), so that the operations family is
not affected.

### Format of the entries

Same syntax and escapes as the syntax family.

```
source: example.org
profile: org-defaults
setting: org-priority-lowest 69
active: TODO WAIT
done: DONE
sequence: sequence TODO WAIT | DONE
log: WAIT note time
file-tags: :garden:
offered-tags: { @work(w) @home(h) }

entry: 7
keyword: WAIT
state: active
category: house
priority: 3000
tags: :plants:
inherited-tags: :garden:
property: Owner 3 anna
```

| Field | Value |
|---|---|
| `setting` | each Org variable of the settings whose value in this file is not Org's default, in Lisp notation: the profile, the run and the lines of the file together. Keywords have their own fields |
| `active`, `done` | keywords in force, in Org's order; a keyword of two sequences may be repeated |
| `sequence` | `sequence` or `type`, active keywords, bar, done keywords; without a bar in the file, the last keyword is after it. `done` decides, not this line: see `todo-only-active.org` and `todo-several-lines.org` |
| `log` | keyword, what is recorded on entering, on leaving: `none`, `time` or `note` |
| `file-tags`, `offered-tags` | `#+FILETAGS:` as read; tags offered, in the notation of `#+TAGS:` |
| `entry` | line of the headline |
| `state` | `active` or `done`, with a keyword only |
| `priority` | the number Org sorts by: 1000 × (lowest − priority), where A is 65 |
| `tags`, `inherited-tags` | own tags; tags of the file then of the ancestors, without the own ones |
| `archived`, `commented` | `yes` when the entry or an ancestor is |
| `property` | name, line of the headline that holds it (0: the file), value. Inheritance applies only if declared. Values are left out for fixtures |

### Format of the agenda

```
source: example.org
profile: org-defaults
now: 2024-02-14 10:00
zone: UTC
offsets: +0000 +0000
first: 2024-02-10
days: 14

day: 2024-02-14
item: scheduled-reminder entry=1 line=2 date=2024-02-12 days=2 keyword=TODO state=active
item: timestamp entry=5 line=6 date=2024-02-14 time=10:00 minutes=90
```

`setting` lines follow the header, as above. `offsets` gives the offsets from UTC that Emacs computes
for the first and the last day, which show that the zone is in force. Days without items are left out; items are in the
order of the agenda, under Org's default sorting. They are read from the text properties of the
agenda buffer, not from its text.

| Kind | Listed because of |
|---|---|
| `scheduled`, `deadline` | the date itself, or a repeat after today |
| `scheduled-reminder` | today: scheduled earlier |
| `deadline-warning`, `deadline-overdue` | today: before, after the deadline |
| `timestamp` | a timestamp that is not in the planning line, or the repeat of an active one |
| `range` | a day between two timestamps joined by `--` |
| `closed`, `clock`, `state` | log mode: `CLOSED: [`, `CLOCK: [`, `- State "DONE" … [` |
| `sexp` | a `%%(…)` line; the line `text:` after the item is what Emacs shows, without the time of day |

| Value | Meaning |
|---|---|
| `entry`, `line` | line of the headline, line of the timestamp |
| `date` | date written in the timestamp, even when the day is a repeat; digits that make no date give the one they overflow to |
| `days` | distance from today of a reminder, a warning or an overdue deadline |
| `part` | which day of a range of several days |
| `time`, `minutes` | time of day and length; see `timestamps.org` and `title-times.org` for a time in the title. The hour may be 24 or more |
| `keyword`, `state` | as in the entries |
| `diary=yes` | the date comes from a diary sexp; orgami reads those of a closed list and evaluates none (`plan/PLAN.md` §4) |
| `habit=yes` | Org lists the entry as a habit, with its graph. A habit that Org refuses would stop the whole agenda, so the sources of the agenda have none |
| `inactive=yes` | the timestamp, or the first one of the range, is inactive: listed because the run asks for `agenda.inactive_timestamps` |

Not dumped: titles, the text of the line, its category, tags and priority (join with the entries on
`entry`), the time grid, and the other blocks of the agenda (TODO lists, searches).

### Format of the export to iCalendar

```
source: example.org
profile: org-defaults
now: 2024-02-14 10:00
include-sexps: t
enumeration-days: 14

expression: %%(diary-float t 4 2) Second Thursday
vevent:
ical: SUMMARY:Second Thursday
ical: RRULE:FREQ=MONTHLY;BYDAY=2TH
ical: DTSTART;VALUE=DATE:20230112

expression: %%(diary-date 2 30 t) No such day
error
```

`include-sexps` and `enumeration-days` are the defaults of `org-icalendar-include-sexps` and
`diary-icalendar-export-sexp-enumeration-days`. Each expression has the lines of its events, unfolded, as
`ox-icalendar` writes them, without `UID`, `DTSTAMP`, `DESCRIPTION`, `CATEGORIES`, `COMMENT` and `END`. An
`EXDATE` equal to `DTSTART` means that Org has found no day. `error` means that Emacs fails: the export
of the whole file then fails too. The orgami export follows the days of the agenda where the two differ;
`DiaryExportTest` lists the expressions.

### Format of the habits

```
source: example.org
profile: org-defaults
now: 2024-02-14 10:00

habit: 7
scheduled: 2024-02-13
repeater: .+ 2
limit: 4 2024-02-15
done: 2024-02-09 2024-02-11
urgency: 1010
faces: cccccccccccccccccCcCRRaooooo-
marks: ................*.*..!.......

habit: 15
refused: no-repeater
```

| Field | Value |
|---|---|
| `habit` | line of the headline of an entry whose `STYLE` is `habit` for the agenda |
| `refused` | `org-habit-parse-todo` or the agenda gives an error: `another-style`, `not-scheduled`, `no-repeater`, `invalid-duration`, `short-repeater` (less than a day), `short-limit` (not longer than the repeater) |
| `scheduled` | the first date of `SCHEDULED:` |
| `repeater` | its type and its days |
| `limit` | days of the second part, `.+2d/4d`, and the last day that they give; absent without one |
| `done` | the days that Org reads in the notes of the entry: as many as the graph has days, at most |
| `urgency` | the number by which the agenda sorts habits |
| `faces` | one letter for each day of the graph: `c` clear, `r` ready, `a` alert, `o` overdue; in lower case for the pale face, `-` for the last character of Org, which has none |
| `marks` | the character of the day: `*` done, `!` today, `.` neither |

### Reproducibility

All runs share one Emacs process. Each starts from Org's initial settings, sets its own clock and
zone, and gives the same dump as when it runs alone.

## Links family

Each directory of `cases/links/` is a small workspace. Its dump, `<name>.links`, says where
`org-open-at-point` goes from each link of its files. The dump `demo.links` is that of
`fixtures/demo/`, read under `sample-preferences`; the others are read under `org-defaults`.

| Workspace | What it settles |
|---|---|
| `fuzzy` | `[[text]]`: the order of target, name and title (`order.org`), which targets count (`targets.org`), which names count (`names.org`) |
| `headings` | `[[*Title]]`: what is ignored in a title, letter case, blanks, duplicates |
| `custom-ids` | `[[#name]]`: letter case, duplicates, several lines in one drawer |
| `files` | `file:` paths, each form of search after `::`, line numbers, missing files |
| `ids` | `id:` of an entry and of a file, duplicates, letter case, search after `::` |
| `mentions` | where Org reads a link that takes the place of a word (`places.org`, one entry for each place): not in a LaTeX fragment or environment, source code or a call in a line, an export snippet, a citation, or an expression of the diary. A link that is not in the dump is not read. `MentionsDumpTest` takes the links away and looks for the words. |
| `delimiters` | links on a line that opens or closes a block alone, which is text for Org |

One more workspace, `places`, settles where a text that looks like a link is one: in properties, keyword
lines, comments, blocks, captions and so on. Its dump is `places.places`, which `LinkPlacesTest` reads. It
has a block for everything that looks like a link to a file or is in two brackets, whether Org sees a link
there or not:

```
place: places.org 5:34 file:other.org
opens: other.org 1:1 headline There
```

`offers: entry` means that there is no link for Org: in an entry it then lists those of the entry to choose
from, and the harness stops there. A code block would be evaluated, which the harness refuses (`fails`).

To add a case, write links in a file of a workspace, or a new directory with Org files; then run
`./og oracle --update` and read the dump. What is below the directory `outside/` of a workspace is
given to Emacs but is not in the workspace. In Java, `LinksDump` reads a dump, and `LinksDumpTest`
compares every link of every dump.

### Format

Same syntax and escapes as the syntax family; one block per link, in the order of the files.

```
workspace: example
profile: org-defaults
file: example.org
file: other.org

link: example.org 3:7 bracket file other.org::*Walk
opens: other.org 12:1 headline Walk

link: example.org 4:1 bracket fuzzy nowhere
asks: create
fails: No match for fuzzy expression: nowhere
```

| Field | Value |
|---|---|
| `file` | a file of the workspace, in the order in which identifiers are read |
| `link` | file, place, then form, type and path, as in an `object: link` line |
| `asks` | `create`: Emacs proposes to create a heading, and the harness declines |
| `opens` | file and place of the cursor, then what is there: `headline`, `target` or `name` with its text, `start` of the file, or `text`. Instead of a place: `new-file`, an empty buffer for a file that does not exist; `directory`; `unmoved`, the cursor stays on the link; `occur` and the number of matches of a regular expression, shown as a sparse tree |
| `fails` | the message of the error |
| `system` | `yes`: Emacs would start a program of the system |
| `external` | `yes`: a link of another type, which the harness does not open |

`demo.links` has no text of the file: no path, no title, no message beyond its first words, and
`another` for any other file.

### How links are opened

- `org-link-search-must-match-exact-headline` has its default value, `query-to-create`: a search that
  fails proposes to create a heading, and never falls back on the text of the body.
- Each link is opened as the first one of a session: no buffer is open, and `org-id-locations` has just
  been made from the files of the workspace, in the order of their paths. Of two files with the same
  identifier Emacs takes the one it read first, so in a session the answer depends on the agenda files
  and on what was open (harness test `links-of-two-files-with-one-identifier`).
- Files open in the same window (`org-link-frame-setup`), not in another one.
- The functions that would start a program are replaced, a file outside the throwaway home is refused,
  and the run fails if a link changed or created a file.

## Tasks family

Two dumps say what Org makes of the tasks of a file as a whole. `*.stuck` lists the projects of
`org-agenda-list-stuck-projects`, in the order of the agenda; `*.blocked` says for each headline
whether `org-todo` refuses to complete it. Entries are named by line number. The sources are the
Org files of `cases/tasks/`; `runs.el` gives the runs, and is data, never evaluated:

```elisp
(:source "projects.org"
 :name "tags"          ; optional: tells the runs of a source apart
 :dump stuck           ; or blocked
 :settings "projects.next_keywords = []\nprojects.next_tags = [\"next\"]")
```

The query of `projects.match` has another language than Org's matchers. A run can only use one that
`orgami-oracle-tasks-matchers` (`lisp/orgami-oracle-tasks.el`) translates: add the pair there.

| Field | Value |
|---|---|
| `setting` | a variable that the run changes, and its value |
| `entry` | the line of the headline |
| `refused` | `entry` or `checkbox`: Org refuses to complete it, because of what. Missing for an entry that is done: nothing completes it |
| `blocked` | `yes`: `org-entry-blocked-p` |
| `listed` | `plain`, `dimmed` or `hidden`: how a list of open tasks shows it. Missing if the list has no such entry |
| `fails` | the message of the error, instead of the entries |

Org asks its two functions in the order in which the variables were set, and stops at the first
refusal. The harness sets them so that other entries come before checkboxes.

In Java, `TasksDump` of the engine tests reads the dumps, one for each run.

## Attachments family

Each directory of `cases/attachments/` is a small workspace with its other files: Org looks for them.
The images are empty, as Emacs has no display in batch mode and makes none: the harness notes what
Org asks for. The dump of a workspace, `<name>.attachments`, is read under `org-defaults`.

| Workspace | What it settles |
|---|---|
| `folders` | which file `attachment:` means: `DIR`, `ATTACH_DIR` and `ID`, inheritance, folders that do not exist, the layouts of `org-attach-id-to-path-function-list` |
| `images` | which links are shown as images (`links.org`), how wide (`widths.org`), and the options of `#+STARTUP:` |

To add a case, write links in a file of a workspace, with the files that they name; then run
`./og oracle --update` and read the dump. In Java, `AttachmentsDump` reads a dump, and
`AttachmentsDumpTest` compares every link of every dump.

Same syntax as the syntax family. The dump starts with the default values of the options concerned;
then there is a block for each file and one for each of its links.

| Field | Value |
|---|---|
| `file` | a file of the workspace |
| `images` | `shown` or `hidden`: whether Org shows them when the file is opened |
| `link` | place, then form, type and path, as in an `object: link` line |
| `attached` | what `org-attach-expand` gives, relative to the folder of the file |
| `inherited` | the same with `org-use-property-inheritance` set to t, if it is another one |
| `store` | the same with `org-attach-id-dir` set to `store`, if it is another one |
| `image` | the file that `org-link-preview-region` shows for the link |
| `width` | the width that it asks for when `org-image-actual-width` is nil, if it is not that of the image: in pixels, or in columns of a text of 80. With the default value, t, Org reads no width |

## Groups family

`*.matches` says what `+TAG` finds in the tags view of the agenda, for every tag that the files
offer or that an entry has. The sources are the Org files of `cases/groups/`; `runs.el` gives the
runs, and is data, never evaluated:

```elisp
(:name "several-files"                          ; the name of the dump
 :sources ("groups.org" "second.org")           ; the agenda files
 :settings "tags.group_search = false")         ; optional
```

`tags.group` of the preferences becomes `org-tag-persistent-alist`, with `parent` before
`:grouptags`.

| Field | Value |
|---|---|
| `setting` | a variable that the run changes, and its value |
| `group` | a file, and one of its groups as `org-tag-groups-alist` has it, the parent first |
| `tag`, `finds` | the tag that is searched for, and the entries, by file and line |
| `fails` | the message of the error, instead of the entries |

What the dumps establish:

- A parent finds its own tag and the tags below it, at any depth; a tag may have several parents.
- The groups of the preferences and of all the agenda files add up, also under the same parent.
- The search for a parent takes no account of letter case, neither in its name nor in what it
  finds, and looks for whole words, of which `#` is no part: `work : lab` finds `lab#1`, and the
  member `#hash` is found by its own name alone. Any other tag is compared as written.
- A group inside the brackets of another one ends it: the outer one is no group.
- A group that goes on in the next line makes the tags view fail, whatever is searched for.
- A group that contains itself, and `{…}` among the tags, work in Emacs; orgami does otherwise
  (`TagGroupsTest`).

In Java, `GroupsDump` of the engine tests reads the dumps, one for each run.

## Beside an edited file

What Emacs leaves next to a file it edits, for `plan/SAFETY.md` §7. The tests of the harness called
`beside` establish it with the default options, in batch mode. "Source" marks what batch mode cannot
show: it was read in the sources of Emacs, not observed. The Lisp files are those of the installed
build; the C files, which it does not ship, are those of Homebrew's Git copy at revision
`5d0939c7a1ab`, committed 39 minutes before the build. That the build comes from it is inferred.

| Fact | Found by |
|---|---|
| The lock of `f.org` is `.#f.org`, a link that leads nowhere and holds `USER@HOST.PID:BOOT`. It is beside the real file, also when the file is visited through a link. | `beside-lock` |
| It exists from the first change of the buffer until the buffer is saved, killed or marked unmodified. Visiting takes no lock. | `beside-lock` |
| On a file system without links it is a regular file with the same content. Emacs reads both forms alike. | writing: source, `create_lock_file` in `filelock.c`; reading: `beside-lock-of-another` |
| `lock-file-name-transforms`, nil by default, puts locks elsewhere; `create-lockfiles` at nil makes none. | source, `make-lock-file-name` in `files.el`, `lock_file` in `filelock.c` |
| The auto-save file is `#f.org#`, beside the name visited: beside the link, not the real file. A save deletes it, killing the buffer does not. | `beside-auto-save` |
| It is written after 300 events or 30 seconds of rest. | source, `read_char` in `keyboard.c`; in batch mode visiting does not turn auto-saving on, so the test does, and calls `do-auto-save` |
| `recover-file` refuses an auto-save file that is not strictly more recent than the file. Visiting proposes it under the same condition. | `beside-auto-save`; visiting: source, `after-find-file` in `files.el` |
| The first save of a session renames the file to `f.org~` and writes a new file. For a moment no file has the name. | `beside-saves` |
| Later saves write into the same file, which is empty or incomplete meanwhile. So does the first one when `backup-inhibited` is set, as for a file under version control. | `beside-saves`; incomplete: source, `write_region` in `fileio.c`; version control: source, `vc-refresh-state` in `vc-hooks.el` |
| With `file-precious-flag`, nil by default, every save renames a new file over the old one. | `beside-saves` |
| When another program replaced the file, Emacs asks before it saves a changed buffer, and at the first change of an unchanged one. It keeps its lock. | `beside-replaced-file` |

What Emacs makes of a lock it did not take, the machine being `oracle.invalid`
(`beside-lock-of-another`):

| Lock | Emacs |
|---|---|
| another machine, whatever the process | alive: asks before the first change |
| this machine, process that runs, start time of the machine absent or right to one second | alive |
| this machine, process that runs, another start time | abandoned: takes the lock without a question |
| this machine, no such process | abandoned |
| any other content | goes on without a lock and says nothing |
| empty regular file | deletes it |

The host is what follows the last `@`, the process what follows the last `.`; U+F022 may stand for the
colon. The host is the name that `gethostname` gives, where a dash replaces spaces, tabs (source,
`init_system_name` in `sysdep.c`) and `@` (source, `lock_file_1` in `filelock.c`).

## Adding a setting

Fill in the row of the variable in `orgami-oracle-settings` (`lisp/orgami-oracle-settings.el`):
Org variable, converter, preference keys. The same table produces `org-defaults.txt`. A variable
without a converter is only dumped. Such a setting is ignored when it comes from a profile, and
refused when a case names it in `:settings`.

Emacs reads the preferences itself, with a small strict TOML reader (`lisp/orgami-oracle-toml.el`):
the build has no TOML library yet (DEC-018), a generated settings file would be one more thing to
keep in step, and a reader independent of the application cannot share its mistakes. It stops on
any syntax it does not know.

## What keeps the result reproducible

- **Isolation.** Emacs starts with `-Q --batch` and an empty environment, in a temporary directory
  that is also its home. It works on copies and is never given the path of the repository. It
  refuses to run if `~` or its own directory is elsewhere.
- **Environment.** Locale `en_US.UTF-8`, zone UTC, fixed user and host names; the locale of
  times is `C` and messages keep plain quotes (`text-quoting-style`). The locale was `C` until
  M4-T02: under it Emacs counts one column for a combining mark, which no user's session
  does, and tags after a decomposed accent were aligned too far. Switching changed one
  expectation among 823 cases (`tags-width-combining`) and no dump.
- **Day names.** Emacs takes them from the locale of the system: in a session under a French locale it
  writes `ven.`. The harness fixes them to the English abbreviations of the `C` locale, so the
  results do not depend on the locales installed. No case covers names in another language as output;
  some have them in the input.
- **Clock.** Org reads the time through Emacs primitives, either `current-time` or a nil time
  argument. The harness redefines both. Native-compiled Lisp sees such a redefinition only through
  trampolines that Emacs compiles at run time, which needs a C tool chain; without them it reads
  the real time, silently. So trampolines are off and Org is loaded as byte code. Before each case
  the harness checks that the usual ways of reading the clock give the time of the case.
- **Log records.** Org writes them from `post-command-hook`, which batch mode never runs; the
  harness runs it after each command, also after an error, as the command loop does.
- **Prompts.** Keys are typed as in a keyboard macro. During the command `noninteractive` is nil, so
  that questions are asked as in a session.
- **Alignment of tags.** The buffer is fontified before each command, as on screen: Org aligns tags
  to the displayed column, and the hidden part of a link takes no room.
- **Output.** The result is the file after `save-buffer`. Without any configuration
  `require-final-newline` is nil, but Org mode, like every text mode, sets it to
  `mode-require-final-newline`, t by default: saving adds a final newline to a text that has none.
  Nothing else is added: no save hook is active. A command that changes nothing leaves the buffer
  unmodified, so nothing is written, and a missing final newline stays missing.
- **Parallel runs.** Cases run in up to eight Emacs processes at once, each with its own home.

Known limits: Lisp preloaded in Emacs stays native, so a preloaded function that reads the clock
itself would see the real time; widths of characters are those of a terminal, and a graphical Emacs
may draw a joined emoji narrower; `case.el` cannot hold a carriage return, so a headline that ends
with one cannot be a target.
