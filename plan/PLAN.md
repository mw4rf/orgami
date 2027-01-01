# PLAN — orgami

Status: plan approved for implementation start (milestone M0). Date: 2026-12-28.
Revision 2: project named, scope and configuration model refined with the owner.

## 1. Vision

orgami is a complete, general-purpose Org system with the ergonomics of a modern calendar
and notes application. It shows a full calendar, task lists and notes on top of a directory
of Emacs Org-mode files. The files stay plain `.org` files, edited by Emacs and by orgami at
the same time, forever. orgami reads and writes Org syntax the way Emacs does: TODO keywords,
priorities, tags, planning lines, property drawers, logbooks, IDs, categories, links, lists,
tables. It does not need Emacs to run.

The reference for the look and the interaction model is NotePlan on macOS: a calm, spacious
window with a sidebar, a calendar, lists, a daily note and a note editor. Since DEC-045 the
default window is the journal layout (`UI.md` §3): the journal of a day, an agenda and a
wiki under three tabs. Since DEC-049 the Journal is a daily journal: the note of the day
at the heart of the page, and beside it everything that concerns the day.

orgami is **not** tailored to any workflow. Like Emacs, it ships with Org's own defaults and
lets each user declare keywords, tags, properties, views, capture templates, reminders and
shortcuts. Whatever a particular user needs (a profession's vocabulary, a billing routine)
is expressed in that user's preferences, never in the code (DEC-026).

`plan/examples/demo.org` is an anonymised demonstration file supplied by the owner, and
`plan/examples/preferences.toml` the configuration that goes with it. Together they show a
real, heavily customised setup that orgami must handle through configuration alone.
`plan/examples/DEMO-NOTES.md` lists the constructs the file contains.

## 2. Product principles

1. **The files are the database.** No import, no export, no hidden store. Deleting orgami
   loses nothing. (The settings file of DEC-054 carries orgami's own settings, never the
   user's entries.)
2. **Zero corruption.** The engine is built so that a write either produces exactly the
   intended change or does not happen (`SAFETY.md`).
3. **Indistinguishable from Emacs.** A line written by orgami is the line Emacs would have
   written for the same command with the same settings (`FIDELITY.md`).
4. **Tolerant reader.** Any file opens. What is not understood is displayed as text and
   preserved byte for byte (`ORG-FORMAT.md`).
5. **General-purpose and fully configurable.** Built-in defaults are Org's defaults.
   Everything else is declarative configuration (`CONFIG.md`). No user code is executed.
6. **Configuration in the preferences.** Settings come from orgami's preferences file and
   from the files themselves (`#+TODO:` and similar lines), never from the Emacs
   configuration.

## 3. Scope of version 1 (DEC-010)

| Area | Content |
|---|---|
| Core | Lossless Org reader, safe writer, workspace of many files, live reload |
| Configuration | Keywords, tags, priorities, logging, typed properties, composed views, capture templates, reminders, shortcuts, themes |
| Tasks | Lists and composed views, editing, capture with templates, refile, archive, search |
| Calendar | Day, multi-day, week, month and year views, drag and drop, deadlines with warning period |
| Properties and reports | Typed properties as columns and editors; reports that aggregate numeric properties; clocking |
| Sync and export | Git pull/commit/push through the system `git`, manual in version 1 and by itself since DEC-050; iCalendar export to its own file |
| Presence | Reminders as system notifications and a menu-bar item, while orgami is running |
| Notes | Org text editor: highlighting, folding, lists and checkboxes, tables without formulas, code-block highlighting, links; three key maps |
| Linked notes | ID links, backlinks, notes directory, configurable daily notes |
| Notebook (DEC-043, version 1.1) | A page for each day; notes in folders with order, pins and recent notes; rename, move and trash of files with links that follow; mentions, images, a map of the links; habits, stuck projects, dependencies, a closed list of diary dates, sparse tree; rename and merge of tags, tag hierarchy, rename of a keyword |
| Layouts (DEC-044, DEC-045) | The journal layout by default: the journal of a day, an agenda, a wiki, a search page; by choice the three panes, one column, a planner of the day, or a narrow strip at the edge of the screen. Palettes of colours |
| Preferences (DEC-046) | Every aspect a preference, each with a title and an explanation; a Preferences window with a search field, a tree of categories and titled sections |
| Daily journal (DEC-049) | The Journal as the journal of a day: the note of the day written at the heart of the page; beside it the day in parts (schedule, to do, late, deadlines ahead, under way, earlier notes, habits, done, the user's own); links to a day and what is linked to it; the same day of earlier years; carrying over; properties of a day; hours with time blocks; the days in a row; pages for the week, the month and the year |
| Versions (DEC-050) | git as the memory of the notes, through the system `git`: the history of a note read in the note (a bar of time, the note as it was, changes marked in its text and said in the words of Org); restoring a version, an entry, a passage or a deleted note through the gate; the history of an entry, the changes of the folder, a search in the past; versions made and exchanged by themselves; a merge rehearsed first, and a choice for each note that two machines changed |
| Other calendars (DEC-052) | Beside the entries and only read: the events of the system calendar and the reminders of the system (macOS, through EventKit), calendar files, and calendars fetched from an address (`.ics` over https) with a copy kept for when there is no network; a panel that lists the calendars with their colours, a page for the reminders of the system, a check that reports in numbers |
| Settings file (DEC-054) | Every setting in one TOML text file, to set up another computer: the preferences as written, the palettes and the stylesheet, the pinned files, the arrangement of the window; an import that is looked at first, points missing folders to their place, writes only in orgami's own folder and can be taken back |
| Delivery | macOS application for Apple Silicon: bundled runtime, AOT cache, signed app image |

The workspace covers the whole Org directory of a user: agenda files of any kind, notes and
journal.

## 4. Non-goals of version 1

- Babel execution, export back-ends (HTML, LaTeX, PDF), table formulas, column view.
- Evaluating any Emacs Lisp, diary sexps included; scripting or plug-ins. A closed list of
  diary forms that are plain data is read without evaluation (DEC-043, M10-T20).
- Reading the Emacs configuration.
- Mobile, web, multi-user editing, a server; a background agent after the window closes.
- CalDAV, Exchange or Google calendar synchronisation, accounts and passwords of a
  calendar service, writing to any other calendar; integration with third-party business
  software. Reading a published `.ics` file at an address is not one of them (DEC-052).
- A GraalVM native image. The door stays open (DEC-002, `PACKAGING.md` §8).

Unsupported constructs are still preserved and shown as text.

## 5. Technology summary

| Topic | Choice | Decision |
|---|---|---|
| Language and runtime | Java 25 (LTS), `--release 25` | DEC-001 |
| UI toolkit | JavaFX, UI built in code, CSS themes | DEC-001, DEC-011 |
| Build | Gradle Wrapper, Kotlin DSL, version catalog | DEC-001 |
| Distribution | `jlink` runtime + `jpackage` app image + AOT cache | DEC-002 |
| First platform | macOS on Apple Silicon; Linux and Windows later | DEC-003 |
| Parser | In-house, lossless, zero dependency | DEC-006 |
| Writes | Minimal text splices through a verification gate | DEC-007, DEC-008 |
| Calendar components | In-house | DEC-012 |
| UI libraries | Third-party JavaFX libraries allowed under policy | DEC-013 |
| Emacs fidelity | Emacs batch oracle on the newest Emacs and the Org it ships | DEC-014 |
| Hosting and checks | GitHub; local gate `./og check`, no hosted CI | DEC-031 |

## 6. Document map

| File | Purpose | Normative |
|---|---|---|
| `PLAN.md` | This overview | yes |
| `DECISIONS.md` | Decision log, pending decisions | yes |
| `SAFETY.md` | Data-integrity contract and write gate | yes, highest |
| `ORG-FORMAT.md` | Org syntax read by orgami, text model | yes |
| `FIDELITY.md` | Write operations, each mapped to an Emacs command | yes |
| `ARCHITECTURE.md` | Modules, layering, threading, data flow | yes |
| `CONFIG.md` | Preferences file, Org variable equivalents, in-file settings | yes |
| `UI.md` | Views, components, interaction, theming | yes |
| `PACKAGING.md` | Runtime image, installer, AOT cache, signing | yes |
| `DEPENDENCIES.md` | Dependency policy, candidates, records | yes |
| `TESTING.md` | Test strategy, oracle, fuzzing, UI tests | yes |
| `GLOSSARY.md` | Vocabulary | informative |
| `ROADMAP.md` | Milestones and their order | yes |
| `M0.md` … `M17.md` | Tasks with acceptance criteria | yes |
| `examples/demo.org` | Anonymised demonstration file | fixture |
| `examples/DEMO-NOTES.md` | Inventory of constructs in the demo file | informative |
| `examples/preferences.toml` | Sample user configuration matching the demo file | fixture |

When two documents disagree, the order of precedence is: `SAFETY.md`, `DECISIONS.md`,
`FIDELITY.md`, `ORG-FORMAT.md`, the other documents, the milestone files. Report the
contradiction; do not pick silently.

## 7. Markers used in the plan

- **Verify**: a statement about Emacs or a tool that has not been established. It must be
  resolved with the oracle or a spike before dependent code is written.
- **Pending**: a decision that belongs to the owner.
- **Provisional**: a number (budget, target) to be confirmed by measurement at the cited task.

## 8. Method

Milestones are executed in order. Inside a milestone, tasks are ordered by dependency; tasks
with no dependency between them may run in parallel on separate branches. The lead (Fable,
latest generation) assigns tasks to implementers (Opus, latest generation) and reviews every
change (DEC-015, `AGENTS.md` §3).

There is no hosted continuous integration (DEC-031). The local gate `./og check` is
authoritative: the lead runs it on a clean checkout before accepting any change. Tasks that
build or run the macOS application are executed on a Mac.

Every milestone ends with a demo scenario executed on the packaged application from M5 on,
and on the command-line tool before that.

## 9. Still open

| Item | Needed by | Used for |
|---|---|---|
| Licence (DEC-022) | Before any public distribution | Licence file, dependency review |
| Bundle identifier | M0-T03 | macOS bundle metadata; a build property until then |
| Non-UI dependencies (DEC-018 reader) | M0-T04 | Dependency records, decided by the owner on the lead's proposal |
