# ROADMAP

Eighteen milestones, executed in order (DEC-027); the last eight were added after version
1.0.0 (DEC-043, DEC-044, DEC-045, DEC-046, DEC-049, DEC-050, DEC-052, DEC-054). Each has its own file with tasks, acceptance
criteria, a demo scenario and exit criteria. The first four produce no window: they build
the engine that makes the interface safe to write.

| Milestone | Title | Result | Tasks |
|---|---|---|---|
| M0 | Foundations and spikes | Repository, build, local gate, oracle harness; open technical choices settled by prototypes | 13 |
| M1 | Lossless core | `org-core`: every file parses, every byte is preserved | 12 |
| M2 | Semantics and settings | Preferences, effective settings, indices, agenda engine, queries, views, diagnostics | 12 |
| M3 | Safe store | Workspace, transactions, gate, atomic replace, journal, backups, recovery | 13 |
| M4 | Operations | The write operations of `FIDELITY.md`, archive included, proven against the Emacs oracle | 13 |
| M5 | Application shell and lists | Window, navigation, lists and views, inspector, capture with templates, search, preferences | 14 |
| M6 | Calendar | Day, week, month and year views with drag and drop | 11 |
| M7 | Properties, reports, sync, presence | Typed properties, reports, clocking, manual Git, iCalendar, reminders, menu-bar item | 11 |
| M8 | Notes and linked notes | Org editor with lists, tables, code blocks, three key maps; links, backlinks, daily notes | 13 |
| M9 | Packaging and release | App image with AOT cache, safety release criteria, documentation | 12 |
| M10 | A notebook with a calendar | Day page, notes in folders, file operations, mentions, images, map, habits, projects, dependencies, diary dates, sparse tree, upkeep of tags and keywords | 26 |
| M11 | Layouts | The window by choice as one column, as a planner of the day, or as a narrow strip; the owner's rule for the interface | 4 |
| M12 | The journal layout | A new default interface: the journal of a day, an agenda by lines, a month that opens a day, a wiki, a search page; palettes of colours | 15 |
| M13 | Preferences | Every aspect a preference, each explained; the Preferences window with a search field, a tree of categories and titled sections | 16 |
| M14 | The journal of a day | The Journal as a daily journal: the note of the day at the heart, the day in parts beside it, links to a day, carrying over, properties of a day, hours, the days in a row, pages for the week, the month and the year | 20 |
| M15 | Versions | git as the memory of the notes: the bar of time in the page, changes marked in the note, restoring a version, an entry or a passage, the history of an entry, the changes of the folder, deleted notes, a search in the past; versions and exchanges by themselves, a rehearsed merge and a choice for each note | 24 |
| M16 | Other calendars | The events and the reminders of the system, calendars by address, all only read; a panel that lists the calendars with their colours, a page for the reminders of the system, a check that reports in numbers; an item of several calendars shown once | 19 |
| M17 | The settings file | Every setting in one TOML file: exported, looked at before it is imported on another computer, folders pointed to their place there, and an import that can be taken back | 7 |

Total: 255 tasks.

## Dependencies between milestones

```
M0 -> M1 -> M2 -> M4 -> M5 -> M6 -> M7 -> M8 -> M9 -> M10
        \-> M3 -/
```

- M2 and M3 both depend on M1 only and may proceed in parallel.
- M4 needs M2 (settings) and M3 (gate, coordinator).
- M6, M7 and M8 each depend on M5 only; the order between them is the owner's (DEC-027).
- M11 depends on M5, M6 and on M10-T04 only; it may be worked while M10 goes on (DEC-044).
- M12 depends on M11 (the arrangement of the window, the drawers) and on M10 (the page of
  a day, the notes).
- M13 depends on M12: its keys reach every part of the window.
- M14 depends on M13 (its keys are delivered as M13 delivers a key) and on M12 (the page
  written in place).
- M15 depends on M7 (the runner of git), M3 (the vault), M12 (the page written in place)
  and M13 (its keys); only M15-T19 needs M14. Its engine may be worked while M13 and M14
  go on.
- M16 depends on M6 (T12: the events of the system and of files, which it extends), M7
  (the iCalendar code), M13 (its keys) and, for M16-T10 only, M14 (the parts of a day).
- M17 depends on M13 (the Preferences window and the titles of the keys), M12 (palettes)
  and M3 (the files of the application directory). It needs nothing of M14, M15 and M16
  and may be worked beside M16.
- Packaging is exercised from M0 (spike) and at the end of every milestone from M5 on; M9
  finalises it.

## First usable versions

- End of M4: a command-line tool that reads a directory and applies any operation in dry run
  or for real, with the full safety machinery.
- End of M5: a daily-usable task manager.
- End of M6: the calendar; the product as first envisioned.
- End of M8: the complete Org system with notes.
- End of M10: the notebook: a page for each day, notes in folders, and the agenda views
  of Org that were missing.
- End of M11: the same window in four layouts.
- End of M12: the journal layout, the default; the former interface by choice.
- End of M13: every aspect is a preference, found by a search and explained.
- End of M14: the Journal is a daily journal: a note for each day at the heart of the
  page, and everything that concerns the day beside it.
- End of M15: the notes have a memory: every note can be read as it was and brought
  back, and two machines stay in step by themselves.
- End of M16: the calendars of the system, its reminders and calendars by address are
  shown beside the entries, and are only read.
- End of M17: a second computer is set up like the first from one file.

## Gates between milestones

A milestone closes when the lead has checked its exit criteria and the owner has seen the
demo scenario. Before M4 closes, the owner runs `./og corpus` on a real directory and
confirms the report. Before any build is used on real files, the owner works on a copy and
has `global-auto-revert-mode` enabled in Emacs.

At the start of each milestone the lead checks whether Emacs or Org has moved (DEC-014).

## Risks tracked across milestones

| Risk | Where it is addressed |
|---|---|
| Emacs behaviour assumed instead of observed | Oracle from M0-T09; every **Verify** closed by a case |
| No hosted CI: a broken change could be accepted | Local gate and lead review (DEC-031); pre-push hook (M0-T01) |
| JavaFX version and title-bar API status | M0-T02, DEC-025 |
| Menu-bar item, notifications and global shortcut from JavaFX | M0-T12, DEC-033; M7-T08, M7-T09 |
| Note editor component maturity, modal key map | M0-T07, DEC-023; M8 sized after the spike |
| Atomic replace in cloud-synchronised folders | M3-T06 |
| AOT cache benefit | M0-T03, M9-T02, M9-T04 |
| Custom calendar performance | M0-T05, M6-T11 |
| The macOS calendar code was never executed; no agent may run it | M16-T06 (names checked before use), M16-T15 (a report in numbers from the owner's first run) |
| Use-case leakage into the code | DEC-026; test M7-T11; review checklist |
