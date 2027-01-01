# TESTING — Strategy

Tests are the enforcement of `SAFETY.md` and `FIDELITY.md`. A feature without the tests named
here is not done.

## 1. Layers

| Layer | Target | Runs in |
|---|---|---|
| Unit | Every module | `./og check` |
| Round-trip and tiling | `org-core` | `./og check`, `./og fuzz` |
| Property-based | `org-core`, operations, gate | `./og check` (bounded), `./og fuzz` (long) |
| Oracle | Operations, syntax, agenda | `./og check` against committed expectations; `./og oracle` regenerates with Emacs |
| Fault injection | `store` | `./og check` |
| Interleaving | `store` | `./og check` |
| Architecture | All modules | `./og check` |
| UI | `app` | `./og test :app` (headless per M0-T06) |
| Generality | Production code and resources | `./og check` (DEC-026, M7-T11) |
| Performance | Parser, load, views | `./og bench`, tracked per milestone |
| Corpus | Real directories, read-only | `./og corpus <dir>`, run by the owner |

## 2. Fixtures and confidentiality (DEC-017)

- `fixtures/demo/` holds byte-identical copies of `plan/examples/demo.org` and
  `preferences.toml`; a test fails when they differ. `fixtures/` is on the test class path
  of every module (`/demo/demo.org`, `/synthetic/<name>.org`). The demo file is anonymised: names, places,
  identifiers, links and dates were replaced or shifted; the syntax is untouched.
- Other fixtures are synthetic and small, one construct per file, named after the construct.
- `fixtures/second-sample/` is an invented lending library of tools: preferences and a
  workspace unrelated to the demo file, for the scenarios that must work under any
  configuration (M7-T11).
- No file from a user's real directory is ever added. `./og check` fails if an Org file
  (`.org`, `.org_archive`, any letter case, or an Emacs backup or auto-save of one) exists
  outside `plan/examples/`, `fixtures/` and `oracle/cases/`, tracked by git or not. Skipped:
  `build` directories, and `.git`, `.gradle`, `.kotlin`, `.idea`, `.claude` at the root. A
  symbolic link with such a name is refused everywhere. The guard cannot tell real data
  from synthetic data inside the allowed directories: that is checked in review.
- Test output, assertion messages and logs print offsets and hashes for fixture content that
  could one day be real data paths (corpus tool); fixture text itself may be printed.

## 3. Round-trip, tiling, generators

- **Round-trip**: for each input, `text(parse(x)) == x`, and for bytes,
  `encode(decode(b)) == b` when `b` is valid UTF-8.
- **Tiling**: recursive assertion that children cover their parent without gap or overlap.
- **Inputs**: fixtures; documents generated from a grammar covering every node kind with
  adversarial variations (headline-like lines in blocks, unterminated drawers, mixed line
  endings, missing final newline, byte order mark, tabs, very long lines, non-BMP
  characters, combining marks, right-to-left text); and uniformly random strings and bytes.
- **Idempotence**: parsing is deterministic; parsing the text of a parsed document yields an
  equal structure digest.
- Generators are seeded; a failing seed is printed and added as a regression case.

## 4. Emacs oracle (DEC-014)

Purpose: establish what Emacs writes, instead of guessing.

- `oracle/` contains an Emacs Lisp runner, a settings translator, and cases.
- A case is a directory: `input.org`, `case.el` (target entry, command, arguments, frozen
  time, profiles, optional settings laid over each profile), and `expected.org` produced by
  Emacs. `expected.org` is the result under the first profile; another profile has
  `expected.<profile>.org` when its result differs. The build is recorded in
  `oracle/cases/versions.txt`; a build that differs is a warning when the expectations still
  match, and is named beside the differences when they do not.
- Org is loaded as byte code. The Org that ships with a native-compiled Emacs ignores the
  frozen clock silently (M0-T09); the runner checks before each case that every way of
  reading the time gives the frozen value, and stops otherwise.
- The runner starts Emacs in batch mode with no user configuration, loads Org, applies
  variables derived from a preferences file (keywords, logging, tag column, property
  format, …), freezes the clock, runs the command on the target, and writes the buffer.
- Syntax family (M1-T12): for every fixture and every `oracle/cases/syntax/*.org`, Emacs
  dumps the headlines it reads (level, keyword, priority, title, tags, planning items,
  property keys) into a `*.headlines` file; `oracle/README.md` gives the format. A fixture
  without a dump fails `./og check` until `./og oracle --update` has written it.
- Agenda family (M2 oracle): `oracle/cases/agenda/` holds synthetic sources, `runs.el`
  (profile, settings, frozen time and days of each run) and two kinds of dump: `*.entries`
  (per entry: keyword and state, category, priority value, own and inherited tags, inherited
  properties) and `*.agenda` (per day: the items Emacs lists, by source line and kind).
  Entries are named by line; no title or body text is dumped.
- Links family (M8-T05): each directory of `oracle/cases/links/` is a workspace;
  `<name>.links` says where `org-open-at-point` goes from each link, and `demo.links` holds
  no text of the file. The harness opens no link of another type, starts no program,
  declines to create a heading and fails if a link changes a file.
- Attachments family (M10-T15): `oracle/cases/attachments/` holds workspaces; the dumps
  say which folder `org-attach-dir` gives for each entry and which links
  `org-display-inline-images` shows, by line.
- The agenda family also dumps what `org-icalendar-export-to-ics` writes for the diary
  cases (`.ical`, M10-T20): the exported days are compared with it and with the agenda
  dumps, and the eleven expressions where Org's own rule has other days than its agenda
  are listed in `DiaryExportTest`.
- `:store:testIgnoringCase`, part of `./og check`, runs the tests of the operations on
  files once more with paths that ignore the letter case, as those of Windows do
  (`PathsIgnoringCase`, the JDK's own `DefaultFileSystemProvider`; M10-T11).
- Groups family (M10-T23): `oracle/cases/groups/` holds sources with group tags and the
  entries that `org-tags-view` lists for each search.
- The links family has two workspaces more (M10-T12, M10-T14): `places` says where
  `org-open-at-point` opens a link (`.places` dump), `mentions` which links Emacs reads
  after one was written at the words of a mention.
- Tasks family (M10-T18, M10-T19): `oracle/cases/tasks/` holds synthetic sources; the
  dumps say, by line, which entries `org-agenda-list-stuck-projects` lists and which
  entries Emacs refuses to finish, dims or hides under each setting.
- The agenda family loads org-habit for `habits*.org` and dumps the colour of each day
  of a graph (M10-T17).
- `expected.org` files are committed. `./og check` compares the application's output with
  them and needs no Emacs. `./og oracle` regenerates them with Emacs and fails if anything
  changes; the lead runs it before closing any task that touches an operation.
- The oracle targets the newest Emacs on the machine, development builds included, with
  the Org it ships (DEC-014). The build used is recorded next to the expectations. At the
  start of each milestone the lead checks whether Emacs or Org has moved; an upgrade is a
  task: regenerate, review differences, update `FIDELITY.md` and the code.
- Each case runs under the settings profiles it declares; at least Org's defaults and the
  sample preferences where the setting affects the text.
- The oracle also dumps Org's default values for the variables of `CONFIG.md` §12; a test
  compares orgami's built-in defaults with them.
- Three oracle families:
  1. **Operations**: one or more cases per operation and per relevant setting, plus edge
     cases listed in `FIDELITY.md` as **Verify**.
  2. **Syntax**: the element tree Emacs builds for fixtures, reduced to headlines, planning,
     property drawers and tags, compared with ours.
  3. **Agenda**: the entries Emacs lists for given days on fixtures, compared with the
     agenda engine.
- Every **Verify** in the plan is closed by naming the oracle case that settled it.

## 5. Operations: required tests per operation

1. Oracle cases: byte-equal output.
2. Containment property: on generated documents, the diff lies inside the declared region
   and all other entries are byte-identical.
3. Hostile neighbours: look-alike structure around and inside the target.
4. Refusals: invalid arguments, missing target, duplicate ID, read-only file.
5. Round-trip after edit: the result parses, and applying the inverse restores the input.
6. Line endings: the same cases on `\r\n` files and on files without final newline.

## 6. Store: fault injection and interleaving

- For the operations on files (`FileOperationsEveryStepTest`), a stop before a call is
  left out when the call before it only asked: it leaves what the stop before that call
  left (`CrashMatrix.checkEachStateOnce`, M10-T11). The other matrices check every stop.
- `FileOps` has a fault-injecting implementation (`FaultyFileOps`, M3-T10): any call can
  fail with no, half or full effect, and a "crash" can be simulated before or in the middle
  of any call; the in-memory implementation then gives every state a power loss may leave
  (each unflushed file survives as none, half or all; each directory keeps an ordered prefix
  of its name changes). Above 10,000 states it fails rather than sample. `CrashMatrix` in the
  tests enumerates a scenario against an invariant; the coordinator's tests reuse it.
- **Crash matrix**: for each step of the transaction (`SAFETY.md` §3) and each failure mode,
  assert that the target file equals the old or the new content, that recovery classifies
  the situation correctly, and that no temp file survives recovery. `SessionTest` applies it
  to a whole session of the coordinator: a write, a creation and a pair, one failure at most
  per run, followed by the recovery of the next session.
- **Interleaving**: a scripted external writer modifies, replaces, deletes or locks the file
  between every pair of steps; assert no lost update and a correct typed result.
- **Gate**: each check G1 to G8 has tests with plans that are wrong in exactly one way.
  Mutation testing on the gate and the coordinator must leave no surviving mutant in the
  checks. For the gate this is the in-house program `store/src/test/mutation/MutateGate.java`
  with its table `gate-mutants.txt` (216 mutants of the gate and of the edit code it relies
  on, none surviving at M3-T04; a full pass takes about 50 minutes and edits sources in
  place, so nothing else may build in that tree; an equivalent mutant is handled by removing
  the redundant code). PIT (DEP-011) stays recorded but is not what the gate uses. For the
  coordinator, `MutateGate.java --coordinator` applies `coordinator-mutants.txt` (160 mutants
  of the coordinator, the recheck, undo, the instance lock, entry references and the Emacs
  policy, none surviving at M3-T07; 183 since M10, which added those of the operations on
  files, of the trash and of the creation time, and repaired five entries that no longer
  found their text, three of them since M9-T09: only the repaired and the new ones were
  run again, all killed; a full pass takes about 50 minutes). An interrupted run
  restores the source; after a hard kill, check `git diff` before committing: a mutant may
  be left in the sources.
- **Coordinator stress**: concurrent submissions on many files with a deterministic
  scheduler.
- **Every step of every way of writing** (M9-T05): `EveryStepTest` runs each way of writing
  through the real coordinator on `MemoryFileOps`, states the ordered backup, journal and
  file calls of steps 9 to 14, and tries every fault at every call. A new way of writing is
  added to its `Way` list by hand.

## 7. Architecture tests

The rules run in `checks` on the compiled production classes of the five modules, read with
the JDK Class-File API; the classes are never loaded (M0-T11). The tables are in
`orgami.checks.ArchitectureRules`, which is the reference for the exact lists. A violation
names the rule, the module, the class and the reference, never file content.

| Rule | Applies to | Content |
|---|---|---|
| A1 Module direction | every descriptor | `requires` only what `ARCHITECTURE.md` §1 allows: `orgami.orgcore` reads `java.base` only; `store` adds `orgami.orgcore`; `engine` adds `orgami.store`; `cli` adds `orgami.engine`; `app` adds `orgami.engine` and the `javafx.*` and `jfx.*` modules except `javafx.fxml`. No `uses`, `provides`, `opens` or open module. An approved library adds its module name to the table with its DEP identifier. |
| A2 JavaFX confined | all but `app` | No reference to `javafx.*`, `jfx.*`, `com.sun.javafx.*`, `com.sun.glass.*`. |
| A3 No reflection or dynamic loading | all | `java.lang.reflect`, the reflective methods of `Class`, class loaders, `ServiceLoader`, `MethodHandles.Lookup` look-ups (including `bind`) and class definition, `MethodHandleProxies`, `javafx.fxml`, the reflective JavaFX bindings (`PropertyValueFactory`, `TreeItemPropertyValueFactory`, `javafx.beans.property.adapter`). What `javac` generates for lambdas, records, enums, switches, string concatenation and `assert` is allowed, and so are the method-handle combinators. Since W2 also `MethodType.fromMethodDescriptorString`, `resolveConstantDesc`, `resolveCallSiteDesc`, and `getStaticFinal`, `enumConstant`, `fieldVarHandle` and `staticFieldVarHandle` of `ConstantBootstraps`; by member, since `javac` emits `ConstantBootstraps.invoke`, `EnumDesc.of` and `ClassDesc.of`. Every pattern has a sample. |
| A4 File-writing API | all | File-mutating calls of `java.io` and `java.nio.file` are allowed only in the classes named in `FILE_WRITERS`. It holds `orgami.store.RealFileOps` only (M3-T01). |
| A5 Pure `org-core` | `org-core` | No I/O, network, threads, processes, clock, environment (`System`, system properties, default zone, locale and charset) or unseeded randomness. The `java.base` members that use the default locale without naming it are forbidden (`toLowerCase()`, `String.format` without a `Locale`, `formatted`, `DateTimeFormatter.ofPattern(String)`, the `java.text` factories, `Scanner` and the like); the overloads that take a `Locale` are allowed. A short list of exceptions is in the table (atomics, concurrent collections, `System.arraycopy`). Since W2 also `SimpleDateFormat` and the `DateFormat` factories in every overload (they read the default time zone), `Locale.setDefault`, `TimeZone.setDefault`. Not seen: `MessageFormat` with a date, the deprecated methods of `Date`. |
| A6 Operating-system tests | all | The strings `os.name`, `os.arch`, `os.version` appear only in `orgami.app.platform` (DEC-003). |
| A7 tomlj confined | all | `org.tomlj.*` is named only in `orgami.engine.toml.tomlj` (DEP-012). A1 lets `engine` require `org.tomlj`; A3 also forbids tomlj's object binding. |
| A8 Native code confined | all | `java.lang.foreign` and `System.load*` are named only in `orgami.app.platform` (DEC-033, DEC-041). |
| A9 AWT confined | all | `java.awt.*` and `javax.swing.*` are named only in `orgami.app.platform`; A1 lets `app` require `java.desktop`. |
| A10 Network confined (M16-T03) | all | `java.net.http`, `java.net.Socket`, `java.net.ServerSocket`, `java.net.URLConnection` and its kinds, `URL.openConnection`, `URL.openStream` and `URL.getContent` are named only in `orgami.engine.calendars` (DEC-052); A1 lets `engine` require `java.net.http`. The Unix-domain channels of M15-T03 (`java.nio.channels`) are not concerned. |
| A11 The settings file (M17-T07) | all | `ApplicationFile.palette` and `ApplicationFile.stylesheet` of `store`, the only ways to write a `.css`, are named only in `orgami.engine.settings.file` (and in `ApplicationFile` itself). In that package `ImportPlan`, `Rebasing`, `SettingsChange`, `SettingsFile`, `SettingsNames`, `SettingsReader` and `SettingsWriter`, with their nested types, name nothing of `java.io`, `java.net`, `java.nio.file` and `java.nio.channels`: what is asked of the computer comes through a predicate (DEC-054). A test fails if one of these names no longer exists. Not seen: a copy written to `imports/`, which is a `.toml` like the others. |

Known limits: a forbidden member called through a subclass, what a child process or native
code writes, and a property name built by concatenation are not seen. In `org-core`, a
`null` locale and the default time zone read by `DateFormat` and `SimpleDateFormat` are not
seen either.

**Generality** (DEC-026, M7-T11). `GeneralityTest` of `checks` reads the names of
`plan/examples` and of `fixtures/second-sample` with orgami's own readers and looks for
them, as whole words, in every file and file path below `*/src/main`. A finding names the
file, the line, the kind and the rank of the name; a name of `demo.org` is never shown. A
word that is Org's, orgami's or common has a line with its reason in
`GeneralityTest.ALLOWED`; a line that nothing needs fails the test. Not seen: names of one
character, names inside a compound identifier, names built at run time or broken over two
lines.

Open points:

- M0-T12: if native callbacks through the Foreign Function & Memory API are chosen, A3 needs
  a named exemption in `orgami.app.platform`. M0-T08 showed that the FSEvents wake-up
  (DEC-024) needs none: its call-back is a native function adapted with method-handle
  combinators, and no pattern of A3 matches the compiled classes.
- From M0-T08, before the binding is written (M3-T12): the FFM methods it calls are
  restricted, so under `-Xlint:all -Werror` the binding class carries
  `@SuppressWarnings("restricted")`, and the module that holds it is named in
  `--enable-native-access` for `./og run`, the tests and the launcher. Decide then whether
  a rule confines `java.lang.foreign` to `orgami.app.platform`.

Automated (M9-T09): `LogGuard` checks that every log line is a literal with typed values, and
`LogContentTest` and `DiagnosticActionsTest` look for the words of a marked workspace and of
the second sample in the log and in the diagnostics. Not automated: what is printed to the
console without the log, and what a reviewed `LogValue.key` holds at run time.

Automated (M5-T16): `MergeMarkGuard` looks for the marks of an unfinished merge at the start
of the lines of every text file of the repository (`java`, `properties`, `css`, `toml`,
`md`, `kts`, `sh`, `el`, `org`), untracked ones included, alone or followed by a name,
whatever ends the lines, and reports path and line only. A line of equal signs counts only
after an opening mark. Signs inside a line are allowed. `MessagesTest` refuses a key that
starts with such a sign.

## 8. UI tests

- Controls are tested in isolation with synthetic models: layout of overlapping entries,
  drag arithmetic, keyboard navigation, virtualisation.
- Scenario tests on a temporary copy of the demo workspace: change a state from the list,
  reschedule by drag, capture, edit a note, undo; assert on the resulting file bytes through
  oracle expectations where an oracle case exists.
- Screenshots are not compared pixel by pixel; structural assertions are preferred.
- UI tests run on the JavaFX headless platform through `orgami.app.testing.HeadlessFx`
  (M0-T06): no window appears, no display is needed, every wait has a time limit, and a
  failure on the JavaFX Application Thread fails the test. Limits of that platform in
  JavaFX 27.0.1.1, to review at each JavaFX upgrade:
  - the screen is fixed at 1000 by 1000 and a window must stay inside it;
  - no drag-and-drop gesture, and a `Robot` drag loses the pressed button: drags are tested
    with mouse events fired at the node (`HeadlessFx.drag`), so views keep their drag logic
    behind plain mouse handlers or a testable seam, and one real drag is checked by hand on
    the packaged application before a milestone with drags closes (M6);
  - `StageStyle.EXTENDED` and `HeaderBar` are unsupported: the unified title bar is checked
    on the packaged application;
  - no input methods or dead keys, and the platform colour scheme is always light (tests
    override it on the scene);
  - an accelerator declared as a character combination makes key presses throw before
    JavaFX 28: declare accelerators with key codes;
  - a primary click is flagged as a popup trigger, so clicking a table header does not sort.

Images for review (M0-T15, DEC-037). Nobody watches the screen during the unattended run,
so every interface task also renders what it built with `orgami.app.testing.Snapshots`:
`save(name, scene)`, `save(name, node)` or `show(component, width, height)` write
`app/build/snapshots/<name>-light.png` and `<name>-dark.png` on the headless platform. The
lead reads the images before accepting the task. They show layout, text and colours; they do
not show menus, tooltips or dialogs (other windows), the macOS title bar, animation, or how
the real display renders fonts.

## 9. Performance

Benchmarks for parser throughput, workspace load, agenda queries and list scrolling, on
synthetic corpora of documented size. Results are recorded per milestone; a regression
beyond a stated tolerance fails the milestone review. Budgets: `ARCHITECTURE.md` §8.

## 10. Corpus tool on real data

`./og corpus <dir> [--keywords …] [--preferences <file.toml>] [--today YYYY-MM-DD]` opens
every Org file read-only and reports: files, lines and entries; round-trip and tiling
failures (path and offset); files that would be read-only; settings, keywords, tags,
categories, priorities, repeaters and diagnostics as counts; occurrences in the 7 and 30
days from `--today`. Only names that the preferences or Org declare are printed; the others
are counted. It never prints file content and never writes.
The owner runs it on the real directory at M1, M3, M4 and before release
(`SAFETY.md` §12).

## 11. Fuzzing durations

- Each change to `org-core` or to an operation: ten minutes of `./og fuzz` before review
  (`--target operations` for an operation: every registered feature on generated files and
  damaged oracle cases, through the gate, and again on the result). 150 fixed seeds of it
  run inside `./og check`; their files are drawn from the oracle cases, so a lot that adds
  cases can expose an older defect.
- Before a milestone closes: one hour.
- `--target diary` (M10-T20): random expressions in random text; the reader never throws,
  stays in its time budget and never reads past the limit it is given.
- Before release (DEC-039, see `RELEASE-SAFETY.md`): `--target all --minutes 30`, then
  `--target operations --minutes 30`, on the released commit, with a new seed that is
  noted: one hour in all, as before a milestone closes. No test run lasts a day.

## 12. Local gates (no hosted CI, DEC-031)

| Gate | When | Who |
|---|---|---|
| `./og check` | Before every push (pre-push hook) and on a clean checkout before a change is accepted | Implementer, then lead |
| `./og oracle` | Before closing a task touching an operation, the parser or the agenda engine | Lead |
| `./og fuzz 10` | Before review of a change to `org-core` or an operation | Implementer |
| `./og package` and smoke start | Before closing each milestone from M5 on; on a Mac | Lead |
| `./og bench` | Before closing each milestone | Lead |

The result of each gate is pasted in the task's review record. A change is accepted only
with a green `./og check` run by the lead.
