# ARCHITECTURE — orgami

## 1. Modules

Gradle subprojects, each a Java module (JPMS). Dependencies point downwards only.

```
app        JavaFX user interface                       -> engine, store, org-core
engine     settings, operations, queries, services     -> store, org-core
store      workspace, safe I/O, journal, backups       -> org-core
org-core   text model, parser, tree, inline objects    -> (nothing)
cli        headless corpus and dry-run tool            -> engine, store, org-core
oracle     test-only: Emacs batch harness and cases    -> engine (tests)
checks     test-only: repository guards, architecture   -> (nothing)
           tests
```

`checks` has no production code and no `module-info`. Its tests receive the repository root
from the build and always run, because Gradle does not track the whole repository as an
input. Shared test data lives in the top-level `fixtures/` directory (`TESTING.md` §2).

| Module | JPMS name | May use | Must not use |
|---|---|---|---|
| `org-core` | `orgami.orgcore` | `java.base` | I/O, threads, clock, JavaFX, any library |
| `store` | `orgami.store` | `java.base`, logging | JavaFX, operations knowledge |
| `engine` | `orgami.engine` | `java.base`, logging, `java.net.http` in `calendars` only (M16), approved non-UI deps | JavaFX |
| `app` | `orgami.app` | JavaFX, approved UI libraries | file writes, parsing internals |
| `cli` | `orgami.cli` | as `engine` | JavaFX |

Architecture tests (`TESTING.md` §7) enforce the table: forbidden imports fail the build.

## 2. `org-core`

- `SourceText`: immutable decoded text with line index.
- `OrgParser.parse(SourceText, SyntaxSettings) -> Document`: total, deterministic.
  `SyntaxSettings` carries only what syntax needs: the set of TODO keywords (any valid name
  is a drawer name for Org, so drawer names are not settings). File-level `#+TODO:` lines
  are found by the caller in a first pass (M2-T02), then the document is parsed with the
  merged keyword set.
- Node types as sealed interfaces and records (`ORG-FORMAT.md` §1). Each node exposes its
  span and typed accessors (`Headline.keyword()`, `Planning.scheduled()`, …) returning spans
  and parsed values.
- `Timestamp`, `Repeater`, `Link`, `TagSet`, `PropertyLine` value types with parsing and
  formatting. Formatting functions exist only for fragments (a timestamp, a property line,
  a tag group); nothing formats a whole entry or document.
- `orgami.orgcore.edit`: `TextEdit(start, end, replacement)` and `EditPlan(edits, regions,
  expectedDelta)` with its inverse and composition. The expected delta is stated with
  `EntryOutline`: the digest of an entry without its hash, plus blocks, keyword lines and
  unbalanced delimiters; an operation starts from `DocumentOutline.of(document)`.
- `StructureDigest`: the comparable summary of a document used by the gate (headlines,
  planning, drawers, properties, per-entry text hashes).

## 3. `store`

- `Workspace`: the configured roots, include and exclude patterns, the set of files.
- `FileSnapshot`: path, fingerprint, `SourceText`, `Document`, writability and reason.
  Immutable. A new snapshot replaces the previous one atomically.
- `WorkspaceSnapshot`: immutable map of all file snapshots plus derived indices handed to
  it by the engine. This is what the UI reads.
- `WriteCoordinator`: the single writer (SAFETY S11). `submit(WriteRequest) ->
  CompletableFuture<WriteResult>`, `dryRun(WriteRequest) -> CompletableFuture<Preview>`,
  `create`, `submitPair`, `undo`, `undoPair`, `started`, `settle`, `shutDown`. A
  `WriteRequest` has a name, a file, a target (entry, whole file, new file) and an
  `Operation`: `plan(Base(file, text, entry)) -> Change(EditPlan) | NoChange | Refused(key)`,
  which must be pure (a pair plans its second member twice). `WritePolicy` may warn or
  refuse (DEC-030).
- `EntryRef` and its resolution (`SAFETY.md` §5): `capture`, `resolve(Document) -> Found |
  NOT_FOUND | DUPLICATE_ID | AMBIGUOUS_PATH | CONTENT_CHANGED`, `encode`, `parse`.
- `Gate`: checks G1 to G8 (`SAFETY.md` §4). No knowledge of individual operations.
- `FileOps`: the only interface that touches the file system (read, stat, real path, read link, is
  writable, list, create, create directory, append, set permissions, force, force directory,
  move inside a directory, delete). Each call is one step and nothing stays open between two
  calls; no call truncates or overwrites a file in place. Implementations: real, in-memory
  (with a model of what a power loss leaves), fault-injecting.
- `Journal`, `BackupVault`, `Recovery`.
- `ChangeDetector`: fingerprint polling, focus-triggered rescan, optional watcher
  (DEC-024). It only schedules reloads.
- `ExternalWriters`, `LockFiles`: Emacs locks and auto-save files, and what DEC-030 makes of
  them (`Assessment`, `WhenLocked`). `Recheck`: the comparison of S7.

## 4. `engine`

- `preferences`: the immutable model of `CONFIG.md`, its reader with positioned problems
  and its editor, which returns new text and never writes a file (M2-T01). `toml` is our
  own positioned tree behind `TomlSyntax`; `toml.tomlj` is the only package that names the
  library (DEP-012).
- `settings`: effective Org settings per file = preferences merged with in-file keywords
  (`CONFIG.md`); `SettingsReader.syntax(path, text)` is what `store` calls to parse a file.
- `properties`: typed values of properties (`CONFIG.md` §6).
- `query` (language, evaluation, grouping), `report` (totals), `view` (built-in and user
  views; the agenda comes in through `AgendaSource`).
- `operations`: one class per operation of `FIDELITY.md`, each a pure function returning an
  `EditPlan`.
- `write`: `OperationRequests` turns an operation into a `WriteRequest` for the coordinator;
  it plans on the text the coordinator read. The engine therefore requires `store`.
- `index`: the meaning of each entry (state, priority, own and inherited tags, category,
  properties), ID index, tag and keyword indices; rebuilt file by file. Links are not
  here but in `links`: `LinkIndex`, `LinkResolver`, `Backlinks`, `LinkWriter`,
  `LinkCompletion`.
- `agenda`: occurrence computation (scheduled, deadline with warning period, plain
  timestamps, repeaters, closed), day and range queries, list definitions.
- `search`: query language (keyword, tag, category, property, date, text) compiled to
  predicates over entries.
- `views`: composed views (blocks of queries) and reports aggregating numeric properties.
- `capture`: capture templates resolved into arguments of F11.
- `reminders`: pure computation of the notification schedule from reminder rules
  (`ReminderPlanner`, over `view.AgendaSource` and `ical.EntryIdentities`).
- `notes`: finds notes and plans new ones and the note of a day (`Notes`, `NoteWriter`),
  without I/O.
- `git` (M15): the runner of the system `git` (`GitProcess`, its environment, the closed
  list of commands), the read-only `Repository` and the check of the connection.
  `history` (M15): what is computed from versions, pure or over `git`: `Timeline`,
  `NoteChanges`, `EntryHistory`, `TextAge`, `FolderChanges`, `PastSearch`, `EntryMerge`.
- `sync`: Git runner (`GitSync`), one run at a time per repository, enclosed by
  `SyncListener.began` and `ended`; it writes no file itself. Since M15 also the rhythm
  of automatic versions (`Rhythm`) and the words of a commit (`CommitSummary`). `ical`: iCalendar export
  (`CalendarExport`, pure; `CalendarFile` over `orgami.store.ExportFile`).
- `diagnostics`: undeclared keywords, duplicate IDs, unknown tags, malformed timestamps,
  read-only reasons.
- `calendars` (M16): calendars by address. `Address`, `Fetch` and `HttpFetch` (the only
  place that names `java.net.http`: A10), `Subscriptions` (what was read last, the rhythm,
  the copy kept through `orgami.store.ApplicationFile`). `ical.ReadCalendar` reads the
  events and, since M16, the reminders (`VTODO`) of a file of another program.

## 5. `app`

- `shell`: application start, window, header, menus, status bar. `command`: registry of
  commands and shortcuts (a command stays disabled until an action is attached). `i18n`:
  texts and numbers, French and English. `theme`: stylesheet, icons, tints. `work`:
  background work in slots where the latest request wins and results arrive on the FX thread.
- `model`: immutable view models built in the background from the engine's results; no file
  access, no node.
- `views`: sidebar, lists, calendar views, inspector, editor, command palette, diagnostics,
  preferences.
- `controls`: custom controls (`UI.md` §7).
- `platform`: per-system services (paths, appearance, menu bar, menu-bar item, system
  notifications, global shortcut, open URL, reveal in Finder), each behind an interface
  with a no-op fallback (DEC-033).
- `editor.keys`: the editor key-map layer with its three profiles (DEC-032).

UI classes build their scene graph in code. No FXML, no reflection-based binding (DEC-002).

## 6. Threads

| Thread | Work |
|---|---|
| JavaFX Application Thread | Scene graph, input. Never parses, never does I/O. |
| Loader pool | Read and parse files; build snapshots and indices. |
| Write coordinator | One thread; executes transactions in order. |
| Change detector | Timer and watcher callbacks; schedules reloads. |
| Subprocess runner | Git, opening external links. |

Data crossing threads is immutable (records, persistent collections or defensive copies).
The UI receives a new `WorkspaceSnapshot` through a single hand-off and updates view models
by diffing against the previous one, so that selection and scroll survive reloads.

## 7. Data flow

Read path:

```
files -> FileOps.read -> decode (strict) -> parse -> FileSnapshot
      -> indices, agenda -> WorkspaceSnapshot -> view models -> views
```

Write path:

```
user action -> EntryRef + Operation -> WriteCoordinator
            -> transaction (SAFETY §3) -> new FileSnapshot
            -> WorkspaceSnapshot -> views update
```

The UI never predicts the result of a write. It shows a pending state on the affected row and
then renders what the new snapshot contains. An aborted write restores the row and shows the
reason.

External change path:

```
fingerprint differs -> reload file -> new snapshot -> views update
                    -> note editor compares its base hash (SAFETY §7)
```

## 8. Performance model

Whole-file reparse after each write is the design: files are small and the parser is linear.
**Provisional** budgets, to be confirmed by measurement at M1-T10 and M5-T12 on the reference
machine:

| Operation | Budget |
|---|---|
| Parse a 2,000-line file | under 10 ms once the code is compiled (M1-T10: 0.6 to 1.0 ms on a loaded M4 Pro; about 9 ns of CPU and 17 bytes allocated per byte of text, linear from 2,000 to 200,000 lines); the first parse of a process takes 26 to 82 ms |
| Load a workspace of 200 files, 200,000 lines | under 1.5 s, off the UI thread. **Not met cold** at M2-T12 (`:engine:bench`, busy machine, bytes in memory, one thread, down to the view Today): 1.0 s once compiled, 2.4 s cold at best, most of it JIT compilation. Next: diagnostics and agenda dates per file in parallel, diagnostics after the first screen. To measure again on a quiet machine. |
| Structured write, end to end | under 50 ms excluding durability flush |
| Frame time while scrolling lists and calendar | 16 ms |

Lists and the editor are virtualised. Calendar views render only visible days. Lists use
their own recycled flow (`AgendaListSkin`), not `ListView`: heights depend only on the kind
of line, so every position is known without a node; one node per visible line, hidden and
never removed; the title of the group stays at the top. M5-T05, headless and on the software
pipeline, FX-thread work only, 50,000 rows: median 0.4 to 1.0 ms and 95th percentile under
2 ms at 47 px per pulse; with the whole viewport replaced at each pulse, median 2.4 to
5.5 ms, 95th percentile up to 11 ms, 99th percentile and maximum sometimes over the budget
(cause not looked for). Only the bound of 20 row nodes is asserted. To measure on a lit
screen at M5-T12.

From M0-T05 (JavaFX 27.0.1.1; to review at each JavaFX upgrade):

- The time grid uses scene-graph nodes, one per visible entry, recycled while scrolling. A
  canvas was not faster in the measurements and would have to rebuild what nodes give for
  free: CSS styling, text ellipsis, hit-testing and accessibility (`UI.md` §7 and §11).
- A background corner radius is 0 or more than 4 px, after JavaFX has reduced it to half the
  node's smallest side: smaller radii are drawn as paths, several times slower.
- The viewport of a `ScrollPane` that holds many nodes has its image cache switched off;
  otherwise any change redraws the whole viewport.
- At 60 Hz a frame on time lasts about 16.7 ms give or take the timer, so a missed frame is
  an interval over 25 ms. The 16 ms budget above is read that way.
- Still unmeasured: pacing and GPU time on a lit display (owner, `M0.md` status of M0-T05).

## 9. Application data directory

Resolved by `platform` (macOS: `~/Library/Application Support/<AppName>/`):

```
preferences.toml
state.toml            window size and place, those of the window as a strip apart (`[strip]`, M11-T03), panes, the widths given to the entries beside the calendar and to the list of a day's note (`[entries_column]`, `[day_list]`, M11-T04), sidebar groups, the order of Notes and of Files, last view or file, last calendar view with its date and the day it was seen, whether the calendar shows closed entries, the zoom of the hours and that of the week by lines and the height of the panel of the Agenda (`[calendar] hours_zoom`, `lines_zoom`, `[agenda_panel] height`, M12-T08), recent capture places, the instant up to which reminders were shown (never which ones; written when one falls due, at the end, and otherwise at most every five minutes); safe to delete; what another machine brought and was not opened yet, as identifiers of commits and nothing else (`[changes] last_exchange, unopened`, M15-T17); whether the age of the text is shown beside a note (`[last] text_age`, M15-T16)
places.toml           the pinned files in their order and the ten last files opened, as paths (M10-T07); safe to delete
backups/              vault (SAFETY §8)
themes/               the palettes of the user, `<name>.css` (M12-T11); written by orgami only at an import of settings (M17)
imports/              the settings as they were before each import, as settings files; the newest five (M17, CONFIG §20)
calendars/            the copy of each calendar by address, as received (M16, SAFETY §10); safe to delete
journal/              append-only segments
logs/                 orgami.log, then orgami.1.log to orgami.4.log; no file content
```

Nothing is written next to the Org files except the transient temp file of a transaction,
and a file that the user asks to export there (`orgami.store.ExportFile`, `SAFETY.md` §10).
The application's own files are written by `orgami.store.ApplicationFile` (rule A4: only
the store writes files).

Layouts (M3-T08). Vault: `backups/<SHA-256 of the path>/<sequence>-<UTC time>-<size>-<SHA-256
of the content>.bak`; the sequence orders backups even if the clock goes back. Journal:
`journal/<10 digits>.journal`; a record is its length (4 bytes), the SHA-256 of length and
payload, and the payload (version, type, transaction, time; a `begin` adds operation, path,
both fingerprints and the inverse edits). A new segment starts with each session and after
1 MiB; nothing is appended after a torn record.

Log (M9-T09). `orgami.store.LogFile` appends whole lines through `FileOps`, on the thread
`orgami-log`. Before a line would make `orgami.log` larger than 1 MB, each file takes the
next name and the fifth is replaced. The log is not flushed to the drive. A failure is said
once on the console and stops nothing. Lines come from `orgami.store.Log`: a literal message
and `LogValue`s. A path is only shown as the first 12 hexadecimal digits of the SHA-256 that
names its backup folder; whoever can guess the path can confirm it. An exception that nobody
catches is logged with its classes and places in the program, not its message; the console
gets all of it. The log never uses standard output, which the start checks and the
measurement read. An entry is one line of at most 8,000 characters: a longer one is cut
between two characters, and a line break is written as a space.

## 10. Error handling

- `org-core` has no checked failure: parsing is total; formatting helpers validate arguments.
- `store` returns typed results: `Written`, `NoChange`, `Refused(reasons)`, `ChangedOnDisk`,
  `ReplacedNotConfirmed`, `RecoveryPending`; a pair gives `Done`, `NothingDone` or
  `HalfDone`. Exceptions do not cross the coordinator boundary.
- The UI shows every refusal with the reason and the affected file; nothing fails silently.
