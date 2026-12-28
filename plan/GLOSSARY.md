# GLOSSARY

| Term | Meaning |
|---|---|
| Agenda semantics | The rules by which Emacs decides what appears on a day: scheduled items carried forward while not done, deadlines shown during their warning period, plain timestamps on their date. |
| AOT cache | Ahead-of-time cache of the JDK (JEP 483, 514, 515): class loading, linking and profiles recorded in a training run and reused at startup. |
| App image | The application bundle produced by `jpackage`, containing launcher, runtime and application files. |
| Backup vault | Local store of the previous content of each file written by the application. |
| Category | Label of an entry, from `:CATEGORY:` up the tree or `#+CATEGORY:`; used for grouping and colour. |
| Containment | Property of a write: every changed byte lies inside the region the operation declared. |
| Cookie | Small bracketed marker: priority `[#A]`, statistics `[2/5]`, repeater `+1w`, warning `-3d`. |
| Done state | A keyword placed after `|` in a sequence. |
| Drawer | Block delimited by `:NAME:` and `:END:`. |
| Edit plan | Result of an operation: replacements, declared regions, expected structural delta. |
| Entry | A headline with its planning line, drawers, body and children. |
| Entry reference | Durable designation of an entry: its ID, or its outline path with a content hash. |
| Fingerprint | Size, modification time and SHA-256 of a file's bytes. |
| Gate | The component that verifies a planned write before the file is replaced. |
| Headline | The line starting with stars. |
| Inactive timestamp | Timestamp in square brackets; it does not create a calendar occurrence. |
| Journal | Append-only record of transactions with their inverse edits. |
| Keyword | TODO keyword: the state word after the stars. Also "keyword line" for `#+KEY: value`. |
| Lead | Fable, latest generation: chooses tasks, reviews, accepts. |
| Implementer | Opus agent, latest generation: writes code for one task. |
| Lock file | `.#name`, created by Emacs while a buffer has unsaved changes. |
| Logbook | Drawer receiving state changes, notes, rescheduling records and clock lines. |
| Occurrence | One appearance of an entry on a date in the calendar. |
| Oracle | Emacs in batch mode producing reference results. |
| Operation | One of the write actions defined in `FIDELITY.md`. |
| Planning line | The line under a headline carrying `SCHEDULED`, `DEADLINE`, `CLOSED`. |
| Property drawer | The `:PROPERTIES:` drawer directly under a headline or planning line. |
| Read-back | Re-reading a file after replacement to confirm its hash. |
| Repeater | `+N`, `++N` or `.+N` with a unit inside a timestamp. |
| Section | The body text of an entry before its first child. |
| Snapshot | Immutable view of a file or of the whole workspace at one instant. |
| Splice | Replacement of a range of text by another text. |
| Tiling | Children of a node cover it exactly, without gap or overlap. |
| Transaction | The read–plan–verify–replace sequence of one write. |
| Typed property | A property whose type is declared in preferences. |
| View | A named page made of blocks, each a query with presentation options; the equivalent of an Org custom agenda command. |
| Capture template | A preference entry pre-filling the capture dialog: target, keyword, tags, dates, properties. |
| Reminder | A rule producing system notifications before matching entries, while orgami runs. |
| Key map | One of the three editor key-binding profiles: macOS, Emacs, Vim. |
| Workspace | The set of Org files under the configured roots. |
| Zeroth section | Text before the first headline of a file. |
