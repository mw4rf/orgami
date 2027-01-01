# DECISIONS — orgami

Decision log. Each entry states the decision, why it was taken, and what it rules out.
Status is one of: **Accepted**, **Pending** (belongs to the owner), **Spike** (decided by the
cited M0 task, then recorded here).

A decision is changed only by a new entry that supersedes it.

Facts about tool versions were checked on 2026-12-28; sources are listed at the end.

---

## DEC-001 — Java 25 LTS, JavaFX, Gradle

Status: Accepted.

- Language level and bundled runtime: Java 25 (LTS). Source and target `--release 25`.
- UI toolkit: JavaFX, taken from Maven Central (`org.openjfx`), platform classifier per target.
  JavaFX is pinned to 27.0.1.1, the newest GA release on 2026-12-28 (M0-T02, DEP-004).
  JavaFX 27 requires JDK 25 or later (release notes) and was run on JDK 25.0.5.1. A later
  JavaFX line is adopted only if it still runs on JDK 25; otherwise orgami stays on the
  newest line that does. The platform classifier is selected in `app/build.gradle.kts`,
  without a plugin.
- Build: Gradle Wrapper, Kotlin DSL, a version catalog (`gradle/libs.versions.toml`),
  dependency locking and checksum verification. The Gradle toolchain feature selects the JDK.

Why: an LTS runtime receives fixes without feature churn while the application bundles its own
runtime.

Rules out: preview language features; a JDK newer than 25 as a requirement.

## DEC-002 — Bundled JVM with AOT cache; no native image in v1

Status: Accepted (owner's choice, 2026-12-28).

The application ships as a `jpackage` app image containing a `jlink` runtime and an
ahead-of-time cache (JEP 483, JEP 514, JEP 515) trained at build time. See `PACKAGING.md`.

"As native as possible" is honoured as follows: native launcher and bundle, system menu bar,
native file dialogs, system appearance, AOT cache for startup, and code written so that a
closed-world compilation stays possible: no reflection, no FXML, no dynamic class loading, no
`ServiceLoader` discovery of our own code, resources referenced by explicit path.

A GraalVM native image is not a v1 deliverable. M9 contains an optional feasibility spike.

Why: JavaFX on the standard JVM is the path supported by OpenJDK and OpenJFX; native-image
support for desktop JavaFX depends on third-party toolchains.

Rules out: code that only works on a JVM by accident of reflection; GluonFX in the build.

## DEC-003 — macOS on Apple Silicon first

Status: Accepted.

Version 1 targets macOS on Apple Silicon. Linux and Windows follow. Platform-specific code
(paths, menu bar, notifications, file watching, appearance) lives behind interfaces in a
`platform` package with one implementation per system; nothing else may test the operating
system.

## DEC-004 — The Org files are the only source of truth

Status: Accepted.

No database, no sidecar files in the Org directory, no cache that the application needs in
order to be correct. Indices are built in memory from the files and rebuilt at will. The
application's own data (preferences, backups, journal) lives in the per-user application
directory, never among the Org files.

## DEC-005 — Permanent coexistence with Emacs

Status: Accepted.

Emacs and orgami edit the same files, possibly at the same time, indefinitely. orgami detects
external changes before every write and never requires a migration. Git and cloud-sync
clients are treated as external writers too. Lock files: DEC-030.

## DEC-006 — In-house lossless Org parser

Status: Accepted.

The parser is written for this project in a module without dependencies and without I/O
(`org-core`). Its tree is a tiling of the source text: every node is a span, the spans of the
children of a node cover it exactly, and the text of the document is the concatenation of its
leaves. Parsing never fails.

Rules out: third-party Org parsers; any model that regenerates text from a semantic tree.

## DEC-007 — Writes are minimal splices through a verification gate

Status: Accepted. This is the owner's explicit requirement of a "very robust engine with no
possibility of corrupting the Org files".

A write is a list of text replacements applied to the bytes just read from disk. Before the
file is replaced, the gate proves that the change is confined to the declared region, that the
result parses back to the expected structure, and that the file did not change meanwhile.
The replacement is atomic and verified by read-back. `SAFETY.md` is normative.

Rules out: "save buffer" semantics; reformatting, re-indenting or normalising anything that the
operation does not target; writing through any API other than the store.

## DEC-008 — No dirty buffers for structured operations

Status: Accepted.

Changing a keyword, a date, a tag, a property or the outline is a short transaction:
read the file, locate the target, compute the splice, pass the gate, replace the file. The
application holds no modified copy of a file between two operations. Only the note editor
holds unsaved text, limited to one section, and it saves through the same gate.

## DEC-009 — Org settings come from the preferences

Status: Accepted.

Settings are declared in orgami's preferences file (`CONFIG.md`). Settings written in the
files (`#+TODO:`, `#+TAGS:`, `#+CATEGORY:`, `#+FILETAGS:`, `#+PROPERTY:`, `#+ARCHIVE:`,
`#+STARTUP:`) take precedence for that file. The Emacs configuration is never read.

Consequence: a keyword that is not declared is title text. A diagnostics panel reports
probable undeclared keywords without changing anything.

## DEC-010 — Scope of version 1

Status: Accepted (revised 2026-12-28). See `PLAN.md` §3 and §4.

In: core, declarative configuration, tasks with capture templates, refile and archive,
calendar, typed properties and reports, clocking, manual Git synchronisation, iCalendar
export, reminders and menu-bar item while running, note editor (lists, checkboxes, tables
without formulas, code-block highlighting, three key maps), linked notes and daily notes.

Out: export back-ends, Babel execution, table formulas, scripting and plug-ins, background
agent, third-party software integration.

## DEC-011 — Spacious single-window interface

Status: Accepted (owner's choice, 2026-12-28).

One main window with three panes (navigation, content, detail), in the spirit of NotePlan.
The scene graph is built in Java code; there is no FXML. Styling is CSS, with light and dark
themes that follow the system appearance, and an optional user stylesheet. See `UI.md`.

Rules out: an MDI window manager; a dense "classic" layout as the default.

## DEC-012 — Calendar views are in-house components

Status: Accepted (owner's choice, 2026-12-28).

Day, multi-day, week, month and year views are custom controls that render Org entries
directly. No calendar library with its own event model.

## DEC-013 — Third-party JavaFX libraries are allowed for the interface

Status: Accepted (owner's statement, 2026-12-28): third-party JavaFX libraries may be used to
improve the interface, and any custom component may be written.

Policy (`DEPENDENCIES.md`): a UI library is adopted after an evaluation recorded as `DEP-NNN`
and approved by the lead. Runtime dependencies outside the interface stay minimal and are
approved by the owner. `org-core` has no dependency at all.

## DEC-014 — Fidelity is established by an oracle on current Emacs and Org

Status: Accepted (revised 2026-12-28: "current, always current"; revised again the same day
by the owner: the newest Emacs, development builds included).

For each write operation, Emacs in batch mode, with a configuration derived from the
preferences, produces the reference text. Tests compare orgami's output with it byte for
byte. See `TESTING.md` §4.

The oracle always targets the newest Emacs available on the machine that regenerates the
expectations, with the Org that this Emacs ships. A development build counts: the owner works
with one, and it is the reference (owner, 2026-12-28). Nothing is installed beside it for the
oracle, and no older stable release is kept for it. The runner accepts another Org directory,
so that a newer Org release can be tried without changing the harness.

The build in use is recorded with the committed expectations: Emacs version, build date,
repository revision when the build reports one, system configuration, and the Org version
string without its installation path. A version number alone does not identify a development build. At the start of
each milestone the lead checks whether Emacs or Org has moved; an upgrade is a task:
regenerate, review every difference, update `FIDELITY.md` and the code.

First build used (M0-T09): GNU Emacs 32.0.50 built 2026-09-04, with Org 9.8.7. Org 9.8.13 was
the newest separate Org release on that date; it is not used, because the reference is the
Org that the owner's Emacs loads.

Rules out: freezing fidelity on an old Org version; supporting several Org versions at once.

## DEC-015 — Fable leads, Opus implements

Status: Accepted.

Implementation is always done by Fable of the latest generation directing Opus agents of the
latest generation, who write the code under Fable's control and supervision. Implementers
never approve their own work. See `AGENTS.md` §3.

## DEC-016 — Plan in English, house conventions

Status: Accepted.

The plan and the code are in English. Conventions: Google Java Style, compilation with
`-Xlint:all -Werror`, a wrapper script (`./og`), a decision log with `DEC-NNN` identifiers,
plan files at `plan/` with one file per milestone.

## DEC-017 — Confidentiality of real files

Status: Accepted.

A user's real Org files never enter the repository, the tests, the logs or agent
transcripts. Fixtures are synthetic or anonymised. The corpus tool prints only paths,
positions, counts and hashes. Backups and journals stay on the user's machine.

## DEC-018 — Preferences in TOML

Status: Accepted for the format; **Pending** for the reading library. The lead's provisional
choice is tomlj 2.2.0 behind orgami's own interface (DEP-012, 2026-12-28), made on the
owner's instruction to proceed without waiting. It is in use since M2-T01; the owner's
confirmation stays open, and the library sits behind one class so that it can be replaced.

The preferences file is TOML: readable, commentable, typed, with tables and arrays of tables
that fit sequences, templates and views. The reader is chosen by the owner at M0-T04 on the
lead's proposal, among the candidates of `DEPENDENCIES.md`; a small in-house reader for the
subset in use is one of the options. Comments and unknown keys must survive a rewrite.

## DEC-019 — Git through the system executable

Status: Accepted. Asked again by the owner on 2026-12-31 and kept (DEC-050).

Synchronisation runs the user's `git` as a subprocess, with the user's configuration and
credentials. No Git library is embedded. Trigger: DEC-036.

## DEC-020 — Name and identifiers

Status: Accepted (owner, 2026-12-28).

The project is named **orgami**, written in lower case. Repository `orgami`, application name
`orgami`, module prefix `orgami.`, root package `orgami`, wrapper script `./og`. The bundle
identifier is a build property set at M0-T03.

Two web searches on 2026-12-28 returned no Org-related software of that name. This is not a
trademark clearance; one is needed before public distribution (DEC-022).

## DEC-021 — Interface languages

Status: Accepted (owner, 2026-12-28).

French and English, following the system language, with a manual override. All user-visible
strings go through resource bundles from the first UI task. Text written into Org files is
governed by `[format]` settings only, never by the interface language.

## DEC-022 — Licence and distribution

Status: **Pending** (owner: to be decided later).

The plan keeps every option open: each `DEP-NNN` records the dependency's licence; signing is
ad hoc until distribution is decided; no licence file is added before the decision.

## DEC-023 — Note editor component

Status: Accepted, provisional (lead, M0-T07, 2026-12-28). Every measurement and test behind
it ran on the headless platform; it becomes final when the owner has run the manual
checklist of M0-T07 (`M0.md`), of which the steps on dead keys, press-and-hold accents and
input methods decide.

The note editor is an in-house control: one `TextFlow` per visible line, over a document of
ours that holds the lines, the folds and the undo history, behind the interface `OrgEditor`.
Fallback: RichTextFX, kept runnable in the `spike` source set until the decision is final.

Why. The three candidates were given the same minimal editor
(`app/src/spike/java/orgami/app/spike/editor/`).

- The incubating `CodeArea` of JavaFX 27.0.1.1 has no folding, so our own document, folds
  and undo history had to be put under it anyway; its undo loses the text of lines hidden
  through the decorator, and removing many lines above the viewport leaves the view blank.
  Both defects are pinned by `RichTextAreaLimitsTest`, which fails the day they are fixed.
  It is an incubating module and prints a warning on standard error at start.
- RichTextFX 0.11.8 is the most complete today. It brings five jars without a module
  descriptor, two of them from 2016 and 2018. As reported by the implementer and not
  replayed by the lead: `jlink` refuses them as published, and the library has no
  accessibility support for its text area.
- DEC-032 makes most commands ours whatever the component. In the in-house control the block
  caret is drawn directly, also at a line end, and composed text stays out of the document
  until it is committed.
- Latency does not decide: work per key at line 4,000 of 5,000, median and 99th percentile,
  was 0.37 and 0.63 ms in-house, 1.53 and 2.52 ms with RichTextFX, 5.27 and 6.79 ms with
  `CodeArea` (lead's rerun, headless, software rendering; rendering and display excluded).
  The comparison flatters the in-house prototype: the two libraries wrap long lines, it does
  not. All three stay well inside a frame.

What the in-house prototype does not have, and M8 must build: soft wrapping of long lines
with rows of varying height (both libraries have it), accessibility beyond the role, auto-scroll while selecting, double and triple click, drag and drop, a context menu,
right-to-left text, caret blinking.

Reverse the choice if: dead keys or input methods fail on the real screen and are not fixed
quickly (take RichTextFX); VoiceOver is required in v1 and judged too costly in-house
(`CodeArea` gained accessibility in JavaFX 27); or `CodeArea` leaves incubation with
folding and the two defects fixed.

## DEC-024 — File watching is advisory

Status: Accepted for the principle. Mechanism accepted (lead, M0-T08, 2026-12-28) on a local
volume, measured with the programs of `spikes/file-watching/`. Open: the same measurements
in a cloud-synchronised folder, which only the owner can run (`M0.md`, status of M0-T08),
and the binding inside the packaged application.

Built (W2, DEC-041). `SystemWakeUps` in `orgami.app.platform` takes FSEvents on macOS on
Apple Silicon, behind a trial record (`file-events`); if it is unavailable, ended orgami
before, or fails, the `WatchService` of Java; if that fails too, polling alone. Linux has
the `WatchService`, one watch per folder; an overflow is a wake-up, and the folders are
looked over again. Windows has polling alone: a watch on each folder would keep the user
from renaming the folders above it, and the watch of a whole tree needs `jdk.unsupported`
and a compilation without `--release`, for a gain of at most two seconds. Watching starts
once the window is there and sends one wake-up when it begins. `workspace.watch = false`
turns it off; a dry run keeps it. No link inside a root is followed. FSEvents also wakes for
`.git`; the Java source does not. Open: the first run of the binding, in the packaged
application.

Correctness never depends on a file-system notification: the store compares fingerprints
before every write (`SAFETY.md` S7).

Changes are detected by one operation: a scan that compares, for every file of the
workspace, what a `stat` gives (size, modification time, file identity; links followed) with
the last values seen. A file whose values differ is read again; its full fingerprint,
SHA-256 included, is computed then. The scan runs on a timer, every 2 seconds by default (a
preference), on window focus, and when a wake-up source asks for it. A wake-up carries no
information, neither path nor flag: losing one only delays the display until the next tick,
and a flood of them is one scan. Wake-ups are grouped over a short delay (100 ms,
provisional) and a file is reloaded once its values are stable, so that a burst gives one
reload per file.

On macOS the wake-up source is FSEvents through the Foreign Function & Memory API: one
stream per configured root, directory-level events, latency 50 ms, flags "no defer" and
"watch root", on a dispatch queue. The native call-back is `dispatch_semaphore_signal`
itself, adapted with method-handle combinators; a Java thread waits on the semaphore. No
Java method is looked up by name, so the rule against reflection (DEC-002, rule A3) is
respected without an exemption; the binding still needs the restricted FFM methods and
`--enable-native-access` (`TESTING.md` §7, `PACKAGING.md` §5). If the stream fails to start,
polling continues alone. The command-line tool only polls. Provisional, settled at M3-T12:
the binding lives in `orgami.app.platform` and reaches the `ChangeDetector` of `store`
through an interface.

The timer stays on when the wake-up source works: FSEvents reports a file that a program
keeps open only when it is closed, and does not report a change to the target of a symbolic
link that lies outside the roots.

Measured on 200 files, on a local APFS volume: a single change (write in place, rename over
the file, creation, deletion, save by Emacs) is noticed in 13 to 17 ms (median) with the
wake-up, and within the interval without it; nothing was missed. Polling every 2 seconds
costs about 0.2 % of one core in a long session; the FSEvents stream costs nothing
measurable when idle.

Rejected:

- `WatchService` on macOS: it polls every 2 seconds, compares modification times only, and
  its sensitivity modifier is deprecated and without effect. It is only the fallback there. On Linux it is the wake-up source, with its overflow
  event treated as any wake-up; on Windows it is not used (see the status).
- kqueue: a descriptor per file, to reopen after each rename; on the directory alone it
  misses writes in place.
- `io.methvin:directory-watcher` (DEP-013).
- FSEvents with a Java call-back and file-level events: it needs a method look-up that
  DEC-002 forbids, and brings duplicates for no useful gain.

Known limit, to consider at M3-T12: a change that keeps the size and puts the modification
time back is not noticed by the scan (the write gate still catches it through the SHA-256).
Adding the change time to the compared values is the candidate remedy; not measured.

## DEC-025 — Title bar

Status: Accepted (M0-T02). `StageStyle.EXTENDED` and `HeaderBar` are final API in JavaFX 27
(module `javafx.graphics`, no preview flag; they were preview features in 25 and 26). The
main window uses a unified title bar with a `HeaderBar`. Where
`ConditionalFeature.EXTENDED_WINDOW` is not supported it uses the standard decorated window;
the layout of `UI.md` §3 works in both cases. The rendering of the unified title bar on
macOS is still to be confirmed on screen by the owner (see `M0.md`, status of M0-T02).

## DEC-026 — General-purpose software, declarative configuration

Status: Accepted (owner, 2026-12-28).

orgami is a generalist Org system. It is not adapted to its owner's workflow and contains no
profession-specific concept: no built-in keyword beyond Org's defaults, no built-in tag, no
built-in property meaning beyond Org's special properties, no "billing" feature. A custom
keyword such as the `FACTURER` of the demo file is an ordinary user-declared keyword.

- Built-in defaults are Org's defaults (`TODO | DONE`, priorities A to C, no tags, …).
- Every behaviour that Org exposes as a common variable has a preference (`CONFIG.md` §12).
- Views, capture templates, reminders, typed properties, colours and shortcuts are data.
- Configuration is declarative only in v1. No user code, script or plug-in is executed.
- `examples/preferences.toml` is one user's configuration, used as a fixture. Production
  code must not contain any identifier from it; a test enforces this (M7-T11).

Rules out: features named after a use case; defaults chosen to suit the demo file.

## DEC-027 — Order of milestones after the application shell

Status: Accepted (owner, 2026-12-28).

After M5: calendar (M6), then properties, reports, synchronisation, export and presence
(M7), then notes and linked notes (M8). The note editor is the heaviest and least certain
part; placing it last delays nothing else.

## DEC-028 — ID policy

Status: Accepted (owner, 2026-12-28).

Preference `ids.ensure`: `never` (built-in default, as Org), `created`, `touched`, `file`.
With `file`, after each successful write to a file orgami gives an `:ID:` to every heading of
that file lacking one, as a `before-save-hook` calling `org-id-get-create` on all entries
does in Emacs. This runs as its own transaction through the gate, with its own journal
record (`FIDELITY.md` F10, `SAFETY.md` §10). The owner uses `file`.

## DEC-029 — Archives

Status: Accepted (owner, 2026-12-28).

Archiving a subtree from orgami is part of v1 (`FIDELITY.md` F14), following the configured
archive location. Archive files are loaded read-only for search and history; the archive
operation is the only writer of archive files.

## DEC-030 — Emacs lock files: warn, then write

Status: Accepted (owner, 2026-12-28).

When a lock file shows unsaved changes in Emacs, orgami by default warns and writes. Emacs
will report the conflict at its next save. Preference `emacs.lock_files`: `warn` (default),
`refuse`, `ignore`.

## DEC-031 — GitHub hosting, local checks, no hosted CI

Status: Accepted (owner, 2026-12-28).

The repository is hosted on GitHub. There is no hosted continuous integration. `./og check`
is the gate; the lead runs it on a clean checkout before accepting a change, and a
pre-push Git hook runs it locally. Oracle, fuzzing, packaging and benchmarks are run by the
lead at the points stated in `TESTING.md` §12.

Consequence: discipline rests on the lead's review. `AGENTS.md` makes the checks part of the
definition of done.

## DEC-032 — Editor key maps

Status: Accepted (owner, 2026-12-28).

The note editor offers three key maps, chosen in the preferences: standard macOS (default),
Emacs-style, and a Vim-style modal subset. The subsets are specified in `UI.md` §8. The key
map layer is ours and independent of the editor component.

From M0-T07: an event filter on the focused node sees every key before the control's own
bindings, on the three candidates. Composed text arrives as input-method events, not as
keys: the key layer filters both, and a modal state must stop both.

## DEC-033 — Application lifecycle and presence

Status: Accepted (owner, 2026-12-28). Mechanism provisional (M0-T12): chosen on programs
that ran but that nobody watched, and stopped before its end; it stands until the owner has
run the checklist of `spikes/system-presence/README.md`. Built in M7-T09 through the Foreign
Function & Memory API, never executed by an agent, with a trial record (DEC-038, item 59);
notifications are not built.

Closing the main window quits orgami. Reminders (system notifications) and the menu-bar item
(today's agenda, quick capture, global shortcut) work while orgami is running. No background
agent, no launch at login. The spike establishes how to create a menu-bar item, post
notifications and register a global shortcut from a JavaFX application on macOS.

Mechanism on macOS, through the Foreign Function & Memory API and without any look-up (rule
A3 needs no exemption: each call-back is native code composed with method-handle
combinators, which queues the object and signals a semaphore that a Java thread waits on):

- Menu-bar item: `NSStatusItem` with an `NSMenu`. The item, its menu entries and the path
  from a menu action to Java were seen working in the packaged prototype. Fallback:
  `java.awt.SystemTray`, whose icon must be removed before exit or the process does not end,
  and which loads AWT libraries.
- Notifications: `UNUserNotificationCenter`. **Not established**: the permission was never
  requested, nothing was posted, no click was received. Known: it exists only inside an
  application bundle (outside one the call ends the JVM, so the code tests the bundle path
  first), and the delegate is set before `Platform.startup`. If macOS refuses notifications
  to the ad hoc signed application, reminders are shown inside orgami only.
- Global shortcut: Carbon `RegisterEventHotKey`, optional and off by default. Registration
  and a synthetic event were seen working; a real key press with another application in
  front was not. Apple does not recommend Carbon and points to event taps, which need the
  Input Monitoring permission: out of proportion for one shortcut. A conflict with another
  program cannot be detected.

Every JavaFX window closes with the main one, the capture window included: the process ends
only then. Rejected: event taps; `TrayIcon.displayMessage` (deprecated system interface);
the libraries listed in the spike's README (JNA, JNI, AWT with reflection, or a helper
program).

## DEC-034 — Org features interpreted in v1

Status: Accepted (owner, 2026-12-28).

Beyond preservation: lists and checkboxes with statistics cookies; tables with assisted
editing and alignment, without formulas (formula lines are preserved untouched); source
blocks with syntax highlighting, without execution. Export and Babel execution stay out.

## DEC-035 — The Rust project is superseded

Status: Accepted (owner, 2026-12-28).

orgami replaces the Rust project planned earlier under the working name "Calepin". This plan
is self-contained and refers to no other plan.

## DEC-036 — Git synchronisation is manual

Status: Accepted (owner, 2026-12-28). Amended by DEC-050 (owner, 2026-12-31): versions and
exchanges are made by themselves unless the preferences say manual, and the pending point
below is settled: commit, receive, rehearse the merge, merge, send.

A "Sync" command runs pull, commit and push. No automatic or periodic synchronisation in v1.

**Pending** (owner), found at M7-T05: the order. As decided, the pull comes first. When the
same file has changes that are not committed here and new commits on the remote, which is
the usual case of one agenda file edited on two machines, git refuses the pull: "Sync" stops
(`LOCAL_CHANGES_IN_THE_WAY`), nothing is changed, and the user commits by hand. The other
order (commit, pull, push) lets git merge changes to different parts of a file, and a real
overlap leaves conflict marks in the Org file, as after a merge by hand; a pull that timed
out must then not have its half-written files committed. The implementer recommends the
second order; the lead kept the owner's, which never puts conflict marks into a file by
itself. Also for the owner: with `pull.rebase` set, git rewrites the commits that were not
pushed yet, which "never rewrites history" (M7-T05) does not forbid as built, since the
choice is the user's own configuration of git.

---

## Sources checked on 2026-12-28

- JDK 27 general availability (15 September 2026), JDK 25 as LTS: Oracle release notes and announcement.
- JavaFX 26 requires JDK 24 or later: <https://openjfx.io/highlights/26>.
- JavaFX 25 designed for JDK 25; controls in the title bar as preview: <https://inside.java/2025/09/23/javafx-25/>.
- JavaFX 27 requires JDK 25 or later: <https://github.com/openjdk/jfx/blob/master/doc-files/release-notes-27.md>.
- `HeaderBar` final in JavaFX 27: <https://openjfx.io/javadoc/27/javafx.graphics/javafx/scene/layout/HeaderBar.html>.
- `RichTextArea` incubator: <https://openjfx.io/javadoc/26/jfx.incubator.richtext/module-summary.html>.
- AOT cache workflow (`-XX:AOTCacheOutput`, `-XX:AOTCache`): <https://inside.java/2026/01/09/run-aot-cache/>.
- macOS `WatchService`: <https://bugs.openjdk.org/browse/JDK-8293067>.
- Org syntax reference: <https://orgmode.org/worg/org-syntax.html>.

## DEC-037 — The implementation runs unattended to the end

Status: Accepted (owner, 2026-12-28).

The owner asked that the whole implementation, M1 to M9, be carried to the end without
stopping and without questions, while the owner is away from the machine. The lead decides
what the plan leaves open, records each decision here or in the milestone file, and moves on.
A task that cannot be done is recorded with its reason and the next independent task is
taken.

What this does not lift:

- Rule 8 of `AGENTS.md`: nothing is shown on the screen. The application is never started by
  an agent; interface work is judged on headless tests and on images rendered off screen
  (M0-T15). The finished application is built by the owner with `./og dist`.
- The confidentiality rule: no real Org directory is ever read. `./og corpus` runs on
  fixtures only; the owner's run on the real directory stays the owner's.
- The owner's own decisions and gates: licence, bundle identifier, signing and notarisation,
  the demo scenarios, the corpus report. A milestone is therefore marked "accepted on
  unattended evidence", never closed.
- "Never guess Emacs behaviour": expectations come from `./og oracle` before the Java that
  must match them.

Process, for this run: an implementer may receive a short chain of consecutive tasks of one
module on one branch, with one commit per task; branches are cut from the lead's current
`master` and integrated by cherry-pick. Every commit on `master` is pushed to `origin` as
soon as it is made (owner's order, 2026-12-28), after the lead has checked that `master`
descends from the rewritten history and that no commit holds the former text of the demo
file.
The status table of each milestone file is the record of where the run stands.

## DEC-038 — Decisions the lead took during the unattended run

Status: Taken by the lead under DEC-037, each open to the owner's review. This record is the
single list; the documents named hold the detail.

1. **Follow Emacs's default case folding (V-07).** Emacs reads `[#a]` as a priority cookie
   and lower-case planning keywords under its defaults; orgami reads what Emacs reads. The
   oracle dumps are regenerated with folding on and the parser follows them (M1-T12).
   `ORG-FORMAT.md` §2, §3, §11.
2. **The reference result is the file as Emacs saves it.** A write therefore adds a missing
   final newline, as a declared edit; reading never does; a no-op writes nothing. This
   amends the sentence of `SAFETY.md` §2 on the missing final newline. `FIDELITY.md`, common
   rules.
3. **Six places where orgami does not follow Emacs**, because the command destroys text
   outside its target or writes before it refuses. `FIDELITY.md`, "Where orgami does not
   follow Emacs".
4. **A property key keeps the spelling of the file** when its value is replaced, although
   Emacs takes the spelling of the command: orgami passes the key as the file spells it.
   `FIDELITY.md` F09.
5. **`#+SETUPFILE:` is not followed in v1**; the line is preserved and reported.
   `ORG-FORMAT.md` §7.
6. **The priority of `* DONE WORD [#A] Title` is A and `WORD` stays in the title** (V-01).
   `ORG-FORMAT.md` §2.
7. **Preferences**: severity policy, built-in defaults where `CONFIG.md` was silent, the
   refile default (Org's: the top-level headings of the entry's own file), the new key
   `agenda.skip_timestamp_if_done`. `CONFIG.md` §9, §14.
8. **tomlj is in the build** (DEP-012) behind one class; the owner's confirmation is open.
9. **Backups**: one is removed only when older than `backup_keep_days` and beyond
   `backup_keep_count` newer ones of the same file. `SAFETY.md` §8.
10. **A failure after the replace is "replaced, not confirmed"**, never a refusal; a
    write-protected file is refused although a rename could replace it. `SAFETY.md` §3, §6.
11. **Recovery completes nothing by itself**, half-done pairs of refile and archive
    included. `SAFETY.md` §3.
12. **The FSEvents accelerator of DEC-024 was deferred, and is built since W2**, with the
    `WatchService` of Java on Linux and as its fallback on macOS. Windows only polls. The
    native part has not been run by an agent.
13. **Every commit is pushed** on the owner's order; when the owner's password manager does
    not sign, commits wait locally and one attempt is made at each milestone gate.

14. **A planning word that is not in capitals keeps its own kind** in the tree, with the
    spelling marked; operations read all items, displays by date only those Emacs's agenda
    sees. Org's parser, which makes every such word a `CLOSED` item, is not followed.
    `ORG-FORMAT.md` §3.
15. **A lower-case priority cookie ranks by its character**, below every capital, and is
    reported; Emacs's agenda, which ignores it, is not imitated. `ORG-FORMAT.md` §2.
16. **A capture template's body is literal text in v1**; dates come from the structured
    fields. `CONFIG.md` §8.
17. **The gate's stricter readings** of `SAFETY.md` §4, listed there, and the gate as the
    public interface of `store`.
18. **Views**: a block key `agenda`, built-in views as replaceable data, sums of own values
    only. `CONFIG.md` §7. **Probable keywords** are dismissed by `diagnostics.not_keywords`.
19. **Mutation testing of the gate and of the coordinator uses an in-house program**, not
    PIT. `TESTING.md` §6.

20. **Eight more places where orgami does not follow Emacs** (second half of the operation
    cases): lower-case planning lines on completion and repetition, refile first at the top
    level, the cookie updated by archiving, existing clock lines, a clock closed before its
    start, demotion of an empty headline. The blank lines that capture deletes are followed
    as Emacs writes them. `FIDELITY.md`.

21. **The coordinator**: one queue for the whole workspace; no automatic retry after a
    change on disk; undo requires the whole file to equal what the write left; the undo of a
    creation is refused; journal segments are pruned by age and beyond 64 MiB. `SAFETY.md` §8.
22. **Emacs locks**: a lock whose process is gone counts for nothing; an auto-save file
    newer than the file warns and never refuses; orgami takes no lock of its own.
    `SAFETY.md` §7.

23. **The oracle runs Emacs under `en_US.UTF-8`** (times stay in the `C` locale, messages
    keep plain quotes). Under `C`, Emacs counts one column for a combining mark, which
    aligned tags too far after a decomposed accent. One expectation changed among 823 cases.
    `oracle/README.md`.
24. **State changes**: a planning line not in capitals makes `org-todo`'s replay unsafe
    (Emacs writes a second planning line): refused. The same state again writes nothing.
    Indentation is written as spaces. `FIDELITY.md`, F01 and the deviation table.
25. **Interface**: the theme is orgami's own stylesheet over Modena, without AtlantaFX
    (DEP-006 stays approved, not in the build). Day names other than `en` need
    `jdk.localedata` in the runtime image: until M9 settles it, operations refuse to write
    such a date. Nine shortcuts added to `UI.md` §12.

26. **No directory is created for an Org file**: where Emacs creates a missing directory
    (capture into a new file there, an archive location there), orgami refuses; the user
    creates the directory. A recorded deviation (`capture-new-file-in-new-directory`,
    `archive-location-missing-directory`).
27. **Moves hold their text**: the half that removes a subtree carries the text that the
    other half added and refuses if it differs. `SAFETY.md` §5.
28. **Undo, as built**: the whole file must be unchanged, so several changes to one file are
    undone latest first. `M4.md`, M4-T12.

29. **The reference Emacs was rebuilt on the second machine.** The work moved to a machine
    whose Emacs is 30.2 with Org 9.7.11: two tests of the oracle's harness fail there (the
    letter case read by Org's parser, the locks of another process), so `./og oracle` cannot
    run with it. The lead built GNU Emacs from its sources at the date of the recorded build
    (revision `5d0939c7`, 2026-09-04, version 32.0.50, Org 9.8.7), without graphical
    interface and without native compilation, in `~/.cache/orgami/emacs-src`; it is not
    installed, not on `PATH`, and used only through `ORGAMI_EMACS`. With it the 927 cases,
    48 syntax dumps and 128 agenda dumps come out without difference. This reads DEC-014's
    "nothing is installed beside it" as: nothing is installed. The owner may prefer to
    upgrade the Emacs of that machine; the oracle then needs no variable.
30. **Three choices of M4-T03 and M4-T11**: the note editor refuses an edit of `#+TODO:`
    that would change how a headline of the file reads; "none" on an entry without priority
    cookie is a refusal, as in Emacs; there is no operation that adds or removes one tag,
    the interface sends the whole list and splits typed text itself. `FIDELITY.md` F03, F04,
    F19.
31. **`HANDOFF.md`**, the file that carried the run from one machine to the other, was
    acted on and deleted; the owner's standing orders it listed are in DEC-037 and here.
32. **Emacs is followed where it loses parts of the timestamp that a command replaces**
    (cookies written apart, the second part of a habit's repeater): the timestamp is the
    target of the command. `FIDELITY.md` F05.
33. **Free text on a planning line is never lost.** Emacs removes, with an item that a
    command takes out of the planning line, the text that follows it. The first lots refused
    this between two items for dates only, and followed Emacs after the last item and for
    states. One rule now: every such command is refused (`PLANNING_TEXT_LOST`), wherever the
    text is. Two more cases join the deviation table. `FIDELITY.md`.
34. **The first archiving into a file that does not exist yet cannot be undone**, because
    the undo of a creation is refused (item 21). The interface says so before the action
    (M5-T11). Letting the store undo a creation it made, when the file is unchanged, is a
    change of `SAFETY.md` §8 left open for the owner.

35. **A file exported beside the Org files has its own writer in the store**
    (`ExportFile`, M7-T07), not a general one: it writes only content that starts with a
    mark of at least 16 bytes, and replaces only a file that starts with it. `SAFETY.md` §10,
    `ARCHITECTURE.md` §9.
36. **The calendar layout** (M6-T01): an entry widens into the columns that are free beside
    it; the number of columns of a day is capped, and what finds no column is reported as
    overflow for a "+N" marker; the minimum height is counted in the overlap.
37. **Lots that meet in the same files of the interface are rebased by their implementer**
    over what is already integrated, not merged by the lead: the joins are decisions about
    behaviour (which handler a page takes, why a command is disabled), not unions of text.
38. **While the preferences file has errors, the application writes no file** (M5-T07,
    `CONFIG.md` §1): the former preferences stay in force for reading, and undo steps are
    kept.
39. **An undo or a redo waits for the writes that are on their way** (M5-T07), so that it
    always concerns the last one.
40. **Questions inside a batch** (M5-T07): "no" to the question of many repetitions leaves
    that entry as it is, without a banner, and the batch goes on; giving up a note ends the
    batch. The sheet names the entry.
41. **Following a link never creates anything** (M8-T05): where Emacs proposes a new heading
    or visits an empty buffer, orgami reports the link unresolved; an identifier that two
    entries have is unresolved too, since the entry Emacs takes depends on its session
    (`ORG-FORMAT.md` §8).
42. **Lead times of a reminder for a date without time** (M7-T08): leads in days or weeks
    apply to it, at `all_day_at` of the earlier day, in addition to the day itself; leads in
    minutes or hours do not. `CONFIG.md` said `before` was for timed entries only, but its
    own sample rule (`1d` on deadlines) shows what a user expects, and most deadlines have
    no time. A report copied as text has a line of headers; in CSV a name taken from the
    workspace that starts with `=`, `+`, `-` or `@` gets an apostrophe in front.
43. **A text being typed counts as entered when its window closes** (M5-T13): at Quit, at
    the closing of the preferences or of the main window, what is typed in a field of the
    preferences is written if the file is valid with it, and dropped otherwise; the file
    then stays as it was. The end waits for that answer; a second Quit does not wait.
44. **Snapping in the calendar** (M6-T03): the resulting time snaps, not the distance
    dragged (an entry at 10:05 lands on 10:00 or 10:15). The step is 15 minutes, 5 with
    Alt. Provisional: `M6.md` names it a question for the owner.
45. **A missing folder for notes is created only when the user agrees** (M8-T07): the store
    creates no folder by itself. The interface asks, and a store task then creates the
    folder that the preferences name, inside a workspace root only.
46. **Recent capture places are kept in `state.toml`** (M5-T09) as the file and the outline
    path that finds the heading again, and nothing else of an entry. Provisional: the owner
    may prefer files only.
47. **A date set on several entries keeps what each has** (M5-T08) for the time, the
    repeater and the warning, unless the user gives one for all or removes it.
48. **A move by keys in the time grid is one write**, made when Alt is released (M6-T03),
    so that it leaves one record. **A planned date of an entry with `CLOSED` is not
    draggable**: `SetDate`, like Emacs, would remove `CLOSED`, which is more than the date
    dragged.
49. **The date popover reads typed dates more strictly than Org's prompt** (M5-T08): a typed
    day keeps the time shown; unknown text and `3/5` are refused; a typed `+1m` from the end
    of a month gives the last day of the next; a time before a day name still counts from
    today; an unchanged date writes nothing; every unit of a repeater or delay is offered,
    each shown by an oracle case; a habit's limit and `--` delays are kept, never offered;
    a loss of cookies is announced before the date is set; timestamps of the text only
    move. In the capture sheet a picked date replaces the word of the title line.
50. **A late repeating date is shown on today when its repeat is due** (M6-T07), in the
    time grid, the month and the year, as a repeat that cannot be dragged. The agenda's
    arithmetic decides (steps from the written date, for `.+` too). Rejected: showing
    nothing (a weekly entry left undone vanished from the calendar on its own day), and
    showing every late reminder (the calendar would repeat the Today list).
51. **A block of a view has a period, and `CLOCKSUM` names the clocked time** (M7-T02b):
    `period = "clocked:this-month"` and `sum = "CLOCKSUM"`. Rejected: guessing the period
    from the query, a new query filter `clocked:`, a key `clocked = true`, and Org's column
    view that adds the children (the time would count twice in a total).
52. **In the macOS key map Option-Left and Option-Right stay the word keys** in the note
    editor (M8-T08b), as in every text field of a Mac; Org's commands of Meta-Left and
    Meta-Right are on Ctrl-Option there. Option-Up and Option-Down follow Org in the three
    maps. The Emacs and Vim maps keep Org's keys. The owner may change this.
53. **Reminders are listed in the window before notifications exist** (M7-T08b): a banner,
    a count and a list, behind `ReminderNotifier`, whose native implementation waits for
    the owner's checklist (DEC-033). A reminder not dismissed is not listed again at the
    next start, and going to its entry does not dismiss it.
54. **A command on several entries is one undo step** (M5-T15), across files too; a refile
    from several files is one journal pair per source file, not one large write to the
    destination. Move, promote and demote take only neighbours of one level. An entry whose
    ancestor is selected goes with it. Recent refile targets are kept in memory only.
    Without `refile.targets`, entries are offered the first level of their own files.
55. **Required values are a matter of the window only** (M7-T03): a required property that
    is read-only is not asked for and does not prevent the state; a missing uuid is asked
    for as text and not generated; `ID` may be required; a change of state typed or made by
    a command in the note editor asks for nothing, as a file edited elsewhere. Provisional:
    the owner may want the editor to ask.
56. **In a file with both line endings the breaks stay where they are** (M8-T12): a line
    that a command of the editor moves or rewrites ends as the line that stood there before,
    not as it did itself, because the write gate refuses a move that carries its ending; a
    new line ends as the line it is made from. A command that changes hidden text opens the
    fold. Provisional, both: Emacs carries the ending with the line, and the owner may
    prefer a fold to stay closed.
57. **The calendar's colour is one preference, `agenda.color_by`** (M6-T09): category by
    default (a hue from the name), keyword or tag. A second change of an entry asked while
    the first is being written is refused, not asked again. The calendar comes back at its
    last date only on the day it was seen. Provisional: the owner may want a key for the
    category colours, and a snapping other than 15 and 5 minutes.
58. **A preference that does nothing says so, quietly** (M9): keys that this version reads
    and does not use (`ui.menu_bar_item`, `ui.global_capture_shortcut`, `view[].key`,
    `tags.key`, `ids.ensure` beyond `created`) are left out of the preferences window and
    reported by a note, which is listed and not counted as a warning. `agenda.default_span`,
    when the file sets it, starts a window that remembers no page on the calendar with that
    span. The frames of controls stay fainter than 3:1. Provisional, all three: the owner
    may prefer the first view at the start, and darker frames. Since the second wave
    (item 59) none of these keys is unused; the note remains for a key that the system at
    hand cannot serve.
59. **Second wave: what was parked is built** (after the owner's "not finished", DEC-040,
    DEC-041). Choices of the lead, all **Provisional** until the owner has used them:
    a native part (menu-bar item, shortcut, system calendar) records a trial before its
    first call and is not called again by the same version after it ended orgami; all of
    them are off in a dry run, without a notice. "Move Overdue to Today…" moves scheduled
    dates only, asks first, and leaves repeaters as Emacs does. The plain-Java calendar is
    `calendar.ics`, read-only; macOS on Intel has no menu-bar item, the one exception to the
    fallback rule. The record of a command of several writes is for telling only: a command
    is never refused because the record cannot be written. On Windows a replaced file keeps
    its own access list and owner, or the write is refused. Daily notes follow Emacs through
    general preferences only (DEC-026): nothing of the owner's configuration is in the code.
    Collisions of shortcuts off macOS (the keys of Emacs and Vim before the window's;
    Control-Shift-U under IBus; Alt and the menu bar) are left for the owner.

60. **Third wave: what the plan still called later is built** (after the owner's order of
    2026-12-30 to finish everything that was planned). Provisional choices of the lead: in the
    palette, Enter takes the first line that matches by more than letters in order, whatever its
    kind. Windows only polls for changes of files. `workspace.watch` and `ui.notifications` are
    on by default; a dry run keeps the first and drops the second. The delegate of the
    notifications is set when they are first allowed, not before the start of JavaFX, so a click
    cannot start orgami and the notifications go when it quits (a deviation from DEC-033). A
    name pattern that not every system takes is a warning, never an error, and only a new file
    is refused. A write refused on Windows because another program holds the file is not tried
    again (`SAFETY.md` §10 stays as the owner wrote it). The icon of the packages for Linux and
    Windows is the drawing of the tray until there is artwork; their vendor is "the orgami
    authors", and they carry no licence and no signature (DEC-022 is the owner's). The row
    "later" of `M8.md` was out of date: there is one resolver of links since M8-T06. Another
    session of the owner builds M10 on the same branch (DEC-043); each lead rebases on the
    other's commits and neither rewrites history.

Later decisions of the run are appended here with the next number.

## DEC-039 — Test runs stay in proportion

Status: Accepted (owner, 2026-12-29).

The owner refused a 24-hour fuzzing run before release: orgami is a desktop application for
notes and an agenda, and its checks must stay in proportion to that. The release fuzzing is
one hour in all (`TESTING.md` §11, `RELEASE-SAFETY.md`), the same as before a milestone
closes. No task, brief or release criterion may ask for a test run of many hours; the
mutation passes of the gate and the coordinator (about 50 minutes each) are not repeated
for the release unless the owner asks. The safety rules themselves (`SAFETY.md`) do not
change: every write still goes through the gate.

## DEC-040 — Three additions asked by the owner after the first release record

Status: Accepted (owner, 2026-12-30). Details provisional (lead), marked below.

After the record of version 1.0.0 the owner compared orgami with its reference, NotePlan
(`PLAN.md` §1), and asked for three additions:

1. **Events of the system calendar**, shown read-only beside the entries in the calendar
   views and the lists of a day. They are never written to an Org file, to the exported
   calendar, to a log or to the diagnostics. Provisional: off by default (a preference turns
   it on, because the system then asks for the permission); on macOS through EventKit and
   the Foreign Function & Memory API, behind `orgami.app.platform`, as DEC-033 does for the
   menu-bar item; a failure never stops or delays the launch. The native path is never run
   by an agent (`AGENTS.md` rule 8, and the owner's calendar is real user data): it is tested
   against a fake, and the owner's first launch with the preference on is its first run.
2. **Unfinished entries of past days moved to today in one gesture**: one command, one undo
   step, through the existing change of a scheduled date of several entries. Provisional:
   scheduled dates only, never deadlines; the time of day is kept.
3. **Notes of the week, the month and the year**, beside the daily note, with the same rules
   (`CONFIG.md` §10): created only on demand, a missing folder only after a question.

These are part of version 1; the non-goals of `PLAN.md` §4 are unchanged (no CalDAV,
Exchange or Google synchronisation: the system calendar is read on the machine only). The
release record (`RELEASE-SAFETY.md`) is repeated on the commit that has them.

## DEC-041 — Linux and Windows too; every native part has a Java fallback

Status: Accepted (owner, 2026-12-30). Changes DEC-003 ("Linux and Windows follow") and the
heading of `PACKAGING.md` §7 ("after v1"): the three systems are part of version 1. Details
provisional (lead), marked below.

The owner, on seeing the native macOS parts of DEC-033 and DEC-040: orgami runs on a JVM and
must work on Windows and Linux as well; whatever is done with a native call must also be
done in plain Java.

1. **No feature exists only through a native call.** A native implementation is an
   improvement on one system; the same interface of `orgami.app.platform` has an
   implementation in plain Java that every system can use, and that is the one the tests
   run. Where plain Java cannot do it at all, the feature says so on that system and the
   rest works. Provisional:
   - menu-bar item: `java.awt.SystemTray` where the system has a tray; the native item on
     macOS;
   - global capture shortcut: the JDK has no such thing; outside macOS the preference says
     that it is not available, and the tray's menu has the entry "New Entry…";
   - events of a calendar (DEC-040): read-only iCalendar files (`.ics`) named in the
     preferences, on every system; EventKit on macOS in addition;
   - file watching and reminders are already plain Java (polling; notices in the window).
2. **The base runs on the three systems**: the data directory, the menus and default
   shortcuts (`Ctrl` for `Cmd`), the JavaFX libraries of each system in the build, and the
   file operations of `store` (permissions, flushing a directory, file identity, locks,
   paths) where Windows differs from POSIX. The safety rules do not change: where a system
   cannot give a guarantee of `SAFETY.md`, orgami says what it promises there, and refuses
   rather than write without it.
3. **Evidence**: the agents work on macOS only. The checks run on Linux and Windows through
   a workflow of the repository's host that only starts by hand (provisional: the lead
   starts it once per system for the release record, DEC-039's proportion). What no test
   can show there — the look, input methods, screen readers, the tray of each desktop — is
   the owner's to try, as on macOS.

## DEC-042 — orgami may remove the lock that its own stopped git left on Windows

Status: Accepted (owner, 2026-12-30). An exception to `SAFETY.md` §6 ("the application never
creates, edits or deletes … any file outside the configured directories") and to the rule
that orgami changes a repository only through git (DEC-036).

When git takes too long, orgami ends it. On Windows a process can only be killed, so git
has no chance to remove `.git/index.lock`, and every later synchronisation says that
another git works on the repository until the user deletes that file by hand. The lead had
left it so, since the rule forbade a deletion there; the owner allows the removal.

1. Only on Windows, where the end of a process is hard. Elsewhere git is asked to end and
   removes its lock itself.
2. Only after orgami itself has killed its own `git add` or `git commit` of this run, and
   only if `index.lock` was not there when that command started. Never after a pull or a
   push, never for a lock found at the start, never another file of `.git`.
3. The removal goes through the store's file operations (guard A4), is refused in a dry
   run, and is said in the log of the synchronisation. If it fails, the run says so and
   the help text tells how to remove the file by hand, as before.
4. Known and accepted: another git could take the lock in the short time between the kill
   and the removal (a hook that is still running, for example). **Provisional** detail of
   the lead: the lock is removed only if it is still the one seen right after the kill
   (same size and time). **Provisional** too: on a real Windows the first build never
   removed the lock, because git was still counted alive just after its exit code
   (workflow run of 2026-12-30). orgami now waits for the real end of git, at most the 5
   seconds that the stop already had; a living process that git started keeps the lock;
   and a removal that the system refuses is tried again inside those 5 seconds, each time
   only if the lock is still the one seen. This repeats the removal that this decision
   allows, not a write of a file of the user (`SAFETY.md` §10).


## DEC-043 — A notebook with a calendar: milestone M10

Status: Accepted (owner, 2026-12-30). Details provisional (lead), marked below.

After version 1.0.0 the owner asked what orgami still lacked to be a manager of Org notes
with its calendar inside, as Org mode and NotePlan are together: one note for each day,
thematic notes, links between notes, the agenda views of Org, the upkeep of tags and
keywords, folders and subfolders, and the order of the list on the left. The lead compared
the code with both and listed what was missing; the owner accepted the whole list. It is
milestone M10 (`M10.md`, 26 tasks), part of version 1.1.0.

Two points of the list change earlier rules, and the owner accepted them with it:

1. **orgami may rename, move and put away Org files.** Until now it created files and
   never removed or renamed one (`SAFETY.md` §6; "No Org file is ever deleted" in
   `docs/limitations.md`). From M10 the store renames a file, moves it inside the
   workspace, and moves it to a trash. Provisional: the trash is a folder of orgami's own
   data directory, so that no synchronisation carries it and no Org file is ever deleted
   by orgami: it is moved, kept with its path, and restored on demand; orgami never
   empties the trash. A move between two volumes removes the original only after the copy
   was read back and its hash compared. Each operation goes through the coordinator and
   the journal, is refused under the conditions of a write (changed on disk, read-only,
   archive, unsaved text), and is undone by Undo. The links that led to a renamed file are
   rewritten through the gate in the same step (M10-T12).
2. **A closed list of diary expressions is read.** `PLAN.md` §4 excluded the evaluation of
   diary sexps. No Lisp is evaluated still: the forms that are plain data
   (`org-anniversary`, `diary-anniversary`, `diary-float`, `diary-block`, `diary-cyclic`,
   `diary-date`, `org-class`) are recognised and shown on their days, read-only; any other
   expression is kept and not shown, as before. Holidays are declared in the preferences,
   none is built in.

Provisional choices of the lead, each in its task: tasks of a daily note are dated only
when a preference asks for it, by writing `SCHEDULED` or by showing them, Org's behaviour
being the default (M10-T03); pins, recent notes and the order of the sidebar live in
orgami's data directory, never in an Org file (M10-T07); the map of the links is in-house
(M10-T16); whatever changes what an agenda lists is off by default (DEC-026).

Roles are those of DEC-015; the owner named the implementers for this milestone: Opus
agents of the latest generation.


## DEC-044 — Layouts, and the owner's rule for the interface: milestone M11

Status: Accepted (owner, 2026-12-30). Details provisional (lead), marked below.

The owner asked for other kinds of interface than the three panes of DEC-011, as an
option, and chose three among those that the lead proposed: Focus, Strip and Planner. The
choice is made in the preferences (`ui.layout`); the three panes stay the default. It is
milestone M11 (`M11.md`, 4 tasks).

1. **DEC-011 is amended, not replaced.** One main window still; the three panes are its
   default layout and no longer its only one. What DEC-011 rules out stays ruled out: a
   window manager, and a dense layout as the default.
2. **The owner's rule for the whole interface**, in the owner's words (translated):
   powerful functions, but an interface that is sober, well built and well organised:
   understandable, its functions well identified to the eye, its elements consistent with
   one another, and beautiful in its sobriety. It is principle 6 of `UI.md` §1 and a point
   of the lead's review of every interface task, judged on the off-screen images.
3. **A layout moves things; it changes no behaviour.** No command does or writes
   something else in another layout. A layout may refuse a page that it cannot show well,
   with its reason.

Provisional choices of the lead: outside the three panes the sidebar and the inspector are
drawers over the content, one mechanism for the three new layouts; the frame of the strip
is remembered apart from the one of the wide window; the strip is above the other windows
only if `ui.strip.on_top` says so; the layout commands have no default shortcut; a text
column of 760 px in Focus; no animation of the drawers.

Rules out: layouts that show several pages or several editors at once (tiles, a
continuous journal) in this milestone: they need the middle pane to hold more than one
page, which is a change of its own; a canvas, whose positions would live outside the Org
files.

## DEC-045 — The journal layout, the default, and palettes: milestone M12

Status: Accepted (owner, 2026-12-31). Details provisional (lead), marked below.

The owner asked for a new interface from four drawings (not kept in the repository, at
the owner's word): a home page that is the journal of a day, an agenda whose week is drawn
day by line, a month that opens a day in place, and a search page with a preview. The new
interface is the default; the interface that exists stays, as a choice of the preferences.
Colours can be changed by themes; the default ones are those of the first drawing, and the
other three drawings are built with its look, not with their own colours. It is milestone
M12 (`M12.md`).

1. **One more layout, and it is the default.** `ui.layout` gets the value `"journal"`,
   which holds when the key is absent. `"panes"`, `"focus"`, `"planner"` and `"strip"` are
   the interface as it was, unchanged. DEC-011 and DEC-044 are amended: the default is no
   longer three panes.
2. **The journal layout has pages of its own**: Journal, the Agenda (a day, a week by
   lines, a month with a day opened in place), Wiki, and a search page. This amends point 3
   of DEC-044 for this layout only. What stays: no command writes something else in another
   layout, and no page adds a way to write an Org file. A box checked on a page is the
   operation `ToggleCheckbox`; a text changed on a page is the note editor.
3. **A page is read as a page and edited as Org text.** The journal layout shows an entry
   or a file rendered (headings, paragraphs, boxes, links); a pencil, Enter or a double
   click puts the note editor in its place, on the real text (`UI.md` §1, principle 2).
4. **Palettes.** `ui.palette` names the colours: a palette gives every colour token of the
   interface for the light and for the dark appearance. `"garnet"` (the first drawing) is
   the palette of the journal layout and `"slate"` (the colours that existed) that of the
   other layouts when the key is absent; any palette can be chosen with any layout. A user
   adds a palette as a CSS file in the folder `themes` beside `preferences.toml`. `ui.theme`
   still chooses between light and dark.
5. **The owner's rule holds** (`UI.md` §1, principle 6): one accent, few borders, each
   function one place and one name.

Provisional choices of the lead: the choice is a value of `ui.layout`, not a key of its
own, so that the Preferences window has one field for it; the type of the journal layout
is a serif face of the system (no font is bundled: none is a dependency); the pages of the
journal layout are refused in the other layouts with their reason, so that those stay as
they were; a launch option `--layout` starts the window in a layout whatever the
preferences say, which is also how the tests of the former layouts keep running on them;
the palettes beside garnet and slate take their hues from the other three drawings.

Rules out: a WYSIWYG editor of Org text; a bundled font; palettes that change anything but
colours (a user stylesheet does that already).

## DEC-046 — Preferences for every aspect, and a window that explains them: milestone M13

Status: Accepted (owner, 2026-12-31). Details provisional (lead), marked below.

The owner asked for two things: very many preferences, so that every aspect of orgami can
be set, each explained clearly in the Preferences window; and that window built again on
the model of the owner's other application (a search field, a better organisation). It is
milestone M13 (`M13.md`).

1. **Every aspect that a user can name is a preference.** An audit of the code on
   2026-12-31 gave about 220 candidates; `M13.md` keeps about 195 and says why the others
   are left. The default of each new key is exactly the behaviour before it.
2. **A preference never weakens `SAFETY.md`.** No key turns off the gate, a backup, a
   refusal, or a question that guards a write. A key that changes written Org text exists
   only where Emacs has a variable for it, and each of its values has an oracle case.
3. **A key is delivered whole**: reader, real consumer, test of each value, field, title
   and explanation in both languages, documentation. No key that does nothing, no field
   that waits for its code.
4. **Every setting is explained.** A field of the window has a title and an explanation
   in English and in French, checked by a test with no exemption.
5. **The window** has a search field, a tree of categories and pages, titled sections,
   and for each setting its title, its explanation, its control and the return to the
   default (`UI.md` §14). Changes are still written at once; there is no button to save.

Provisional choices of the lead: the organisation in fourteen categories (`M13.md`, T01);
the names of the new tables and keys; the key and the Org variable of a setting are
searched and shown in the results and in a tooltip, not on the row; the mark of a changed
setting is its button that returns to the default; the question before a delete may be
turned off, since Undo takes a delete back, and no other question may.

Rules out, as decisions that stand (the owner's to reopen): synchronising by itself
(DEC-036); running without a window (DEC-033). Left for a decision of their own: the day
that ends after midnight; an editor whose shown columns differ from the text's; idle time
of a clock; spell checking.

## DEC-047 — Packaging shows nothing: `./og dist` runs off the screen

Status: Accepted (owner, 2026-12-31). Details provisional (lead), marked below.

The owner ran `./og dist` and saw the application start again and again: the training run
of the AOT cache, then six starts that checked the result. The owner asked that the command
compile and package, that it does not start the application on the machine, and that it can
run without a display. (Number 046 is taken by the milestone M13, on its branch.)

1. **`./og dist` and `./og package dmg` show nothing.** No window, no Dock icon: every
   process of the application that they start runs on the headless JavaFX platform
   (`-Dglass.platform=headless -Dprism.order=sw`), away from the files of the user. They
   need no display.
2. **The bundle keeps its AOT cache** (DEC-002). The training run goes through the launcher
   of the image, off the screen. Such a cache lacks the Metal and macOS windowing classes
   (`PACKAGING.md` §3, rule 6); the JVM accepts it.
3. **The checks stay, off the screen**: the image starts without a cache, then with its
   cache, which the JVM must accept, and once more from `dist/` before the previous bundle
   is deleted.
4. **The screen is asked for by name.** `./og package` (training on the screen, starts with
   and without the cache) and `./og package measure` are the only packaging commands that
   use it, and are the owner's. `-Porgami.training=screen` trains on the screen; `./og
   package` passes it, and `./og package dmg` takes it.
5. **Rule 8 of `AGENTS.md` is amended**: agents may run `./og dist`. The line of DEC-038
   that leaves the finished application to the owner's `./og dist` no longer holds.

Evidence (lead's spike, 2026-12-31, macOS 27, JDK 25, on the linked image of the day): the
launcher started on the headless platform reports its first page and never registers with
Launch Services (`lsappinfo` read every 30 ms during the run); the training run through it
takes about 5 s and writes a cache of 63 MB; the start that follows prints no `[aot]` line.

Provisional (lead): how much later the first frame comes with a cache trained off the screen
is not measured, since a measure needs a lit window. `./og package measure` measures the
image of the last `packageApp`: the owner compares its figures after `./og package` (trained
on the screen) and after `./gradlew :app:packageApp` (trained off the screen, then shown
like the other); if the difference matters, `./og package dmg -Porgami.training=screen`
makes the installer with the other cache. Without a logged-in session (a remote shell on a
machine where nobody is logged in) the command is untried.

## DEC-048 — In the journal layout the text is written in the page

Date: 2026-12-31. Owner's request after seeing the layout: every function of the drawing
of the Journal, where a caret stands in the rendered page and the bottom line says Saved.

Decision:

1. **Point 3 of DEC-045 is taken back for the journal layout.** A page is written where
   it is read: the note editor gets a page face — the same document of Org text, the
   same commands and the same way through the gate, drawn as the page is, with the marks
   of Org hidden except on the line of the caret. It is not a second editor and not a
   model of the text other than the Org text; nothing is hidden that the caret cannot
   reach (M12-T12).
2. **The page saves by itself**: after a pause in typing, on leaving, and where the
   editor already did; never under a dry run, never a refused text again (`SAFETY.md` §7
   is unchanged: the same hashes, conflict choices and refusals).
3. **A link by name leads to the note of that name** where Org finds nothing in the
   file (M12-T13). Org is not contradicted: it would find nothing. The linking file is
   never rewritten.
4. The other layouts keep the note editor as it is.

Rules out: a rich-text model that is converted to Org when saved; hiding text that the
keyboard cannot reach; a save that goes round the gate.

## DEC-049 — The Journal is a daily journal: milestone M14

Status: Accepted (owner, 2026-12-31). Details provisional (lead), marked below.

The owner asked that the Journal tab be a daily journal and not only a list of tasks: in
the spirit of NotePlan, more elaborate, with the functions of Org's diary. A note for
each day with text, links to the other notes and tasks of its own; by themselves, all the
other tasks that concern the day, whether scheduled for it, under way, due or anything
else; and whatever else serves that purpose, visible and within reach in the interface.
It is milestone M14 (`M14.md`). The owner chose, from three drawings in words and four
proposals:

1. **The note of the day is the heart of the page and stays in sight**, at the right; the
   day is a column at its left, in parts that say why a task is there: Schedule, To do,
   Late, Deadlines ahead, Under way, Earlier notes, Habits, Done, and the user's own.
   This amends the first drawing of DEC-045, where a selected line took the place of the
   note.
2. **A line of the column opens in its place** (its text, its boxes, its actions); its
   whole page takes the place of the note only when asked, with a way back.
3. **In this milestone too**: the days in a row, to read the journal; the hours with time
   blocks in the column; properties of a day declared by the user; pages for the week,
   the month and the year.
4. **M13 is merged first**; the keys of this milestone are delivered as M13 delivers a key.

What the lead adds, in the same spirit: links to a day and the dates that a text names
(what is linked to a day), the notes of the same day of earlier years, an entry added
from the page, completion of links while typing, a writing bar, carrying over the tasks
of earlier notes, the small month and Go to Date.

Rules that this decision sets:

5. **No new way to write** (DEC-045, point 2, holds): every gesture of the page is an
   operation that exists; looking creates nothing.
6. **What is under way is the user's to say** (DEC-026): a range of days that holds
   today, a clock that runs and, by choice, an entry scheduled in the past whose deadline
   is to come are under way by themselves; a keyword is under way only through the query
   `ui.journal.under_way`. No keyword, property or part of one user is built in.
7. **Carrying over is offered, never done by itself**: the tasks left open in earlier
   notes are listed on today, and one action moves them (a refile, one step for Undo).
8. **A day is named in a text by a link to its note or by an inactive date**, both forms
   that Emacs follows; orgami leads both to the Journal on that day.
9. **The other layouts keep their day page.**

Provisional choices of the lead: the names of the parts and of the keys (`CONFIG.md`
§16); `scheduled_before_deadline = "under-way"` by default, in the Journal only; the
levels Day, Week, Month, Year and All at the left of the row; the days in a row are read,
and a click opens the day to write; the default list of parts has every built-in part.

Rules out: a write that the user did not ask for (a note created by looking, tasks moved
when a day begins); a second model of the text; a database of the journal beside the
files.

## DEC-050 — Versions: git as the memory of the notes: milestone M15

Status: Accepted (owner, 2026-12-31). Details provisional (lead), marked below.

The owner's folder of notes and agenda is a git repository. The owner asked that orgami
handle git, with the system executable or a Java library or both, noted that a library
may not reach the ssh key that the shell reaches, and asked for the power of git inside
the software: the chronology of a note, its differences shown in the note and not as git
shows them, a simple way back to an earlier version in the spirit of Time Machine, and
whatever else git allows. It is milestone M15 (`M15.md`). The lead set out the choices;
the owner chose:

1. **The system `git` alone** (DEC-019 holds). Reading a history is local and needs no
   key; only receiving and sending use ssh, and there the executable is the one that has
   the user's keys, agent, `~/.ssh/config`, configuration and hooks, exactly as the
   terminal has them. A library (JGit) would bring its own ssh to set up and to test
   apart, would read only a part of the user's configuration, and would add about ten
   jars that are not explicit modules to an image that `jlink` links (DEC-002,
   `PACKAGING.md` §2). Ruled out: JGit for reading only, JGit alone.
2. **Everything by itself** (amends DEC-036): orgami commits after a quiet time and at
   quit, receives at start and from time to time, and sends after each commit. The
   command Sync stays. `git.commit = "manual"` and `git.sync = "manual"` give back the
   behaviour of M7.
3. **A rehearsed merge and a choice for each note** (settles the pending point of
   DEC-036): commit, receive, merge rehearsed without touching a file; clean, it is
   made and sent; else nothing is touched and orgami shows what is in conflict, with
   Mine, Theirs and Both. A file never holds a conflict mark.
4. **The bar of time in the page**: a thin bar at the top of the note, a mark for each
   version, the arrows to go through them, the note drawn as it was with its changes
   marked, and Restore.

What the lead adds, and the owner saw listed: the changes of an entry said in the words
of Org; restoring one entry or one passage; the history of an entry; the age of the
text; the page Changes and what another machine brought; deleted notes brought back; a
search in the past; what changed on a day, in the Journal; named versions; the state of
the exchanges in the status bar; messages of commits made of counts; the check of the
connection, and the questions of ssh asked in a window of orgami.

Rules that this decision sets:

5. **The real risk for the key is the environment**, not the executable: an application
   started from the Finder has a short `PATH` and none of what the shell's start files
   export. orgami reads the environment of the user's login shell once and keeps a closed
   list of variables from it (`git.environment = "shell"`); `"inherit"` and
   `git.executable` are there for the other cases. Starting that shell runs the user's
   own start files, as opening a terminal does; nothing else of them is kept. Measured
   by the lead on the owner's second machine on 2026-12-31: `git` 2.54 is `/usr/bin/git`,
   and the shell and the applications see the same agent of the system; the packaged
   application has not been tried against the real remote: that is the owner's, with
   Check the Connection (M15-T23).
6. **A closed list of git commands**, held by a test: none that throws work away or
   rewrites history (no `checkout`, `reset`, `stash`, `rebase`, `clean`, forced push,
   `--amend`). orgami does not run `pull`: it fetches and merges, and never rebases,
   whatever `pull.rebase` says, so that commits that were not sent are never rewritten.
7. **An Org file comes back through the gate**: a version, an entry or a deleted note is
   restored by an operation of `store`, with its backup, its record and its Undo. git
   changes working files only by a merge, under held writes, as a pull did.
8. **A conflict is resolved without a conflicted working tree**: the resolved files are
   made into a merge commit by git's own plumbing on an index of orgami's, and the branch
   moves to it by a fast-forward. A stop at any moment leaves the folder as it was.
9. **A merge by entries**: where git's merge by lines stops, orgami pairs the entries of
   the three versions; what one side alone changed is merged by itself, and the choice is
   asked only for entries that both sides changed. The result is made of slices of the
   three texts and passes the gate's checks of content.
10. **The text of a version is the user's text**: in memory only, never in a log, a
    fixture or a file of orgami's; a commit message made by orgami holds counts, never a
    title or a line; `./og history` prints counts and hashes.
11. **A local commit holds no write**; only a merge does, for its time.

Provisional choices of the lead: the names of the keys and their defaults (`CONFIG.md`
§17: five minutes of quiet, a receive every fifteen minutes, eight seconds at quit);
`git.enabled` stays `false` by default, and once it is set everything is automatic; git
2.38 for the rehearsed merge, and with an older git a merge that is not a fast-forward
stops as before; no cache of versions on disk; the second launcher for the questions of
ssh, if the spike of M15-T03 allows it; the budgets of `M15.md`.

Rules out: a git library; branches, stashes, rebases and tags in the interface; a forced
push; resolving conflict marks by hand in orgami; a restore that goes round the gate; a
history kept beside the repository.

As built (lead, while M15 was implemented; `M15.md` has the detail in its table):

- **One way to move the files** (rules 6 to 8). Every merge, clean or resolved, is made
  as a commit by `commit-tree` from a tree that is already known to hold no conflict,
  and the branch moves to it by `merge --ff-only`; git's own `merge --no-edit`, which
  the plan named for a clean merge, is not used, so there is no state of a merge under
  way to leave behind. The closed list is the enum `GitCommand`, asked before each
  start; `-c` passes five settings only, none of which names a program (the fifth,
  `trailer.separators=:`, lets the mark of a version be read the same whatever the user
  has set, M15-T20b).
- **The questions of ssh** (rule 5): the second launcher exists; the question is shown
  in a sheet that says the words are ssh's, the answer goes to ssh and is kept nowhere,
  and the time of the answer counts in git's limit.
- **A restored file has no Undo** (rule 7): `restore-file` of a deleted note is a
  creation and has none; a whole version and an entry are one step each, which Undo and
  Redo take back and forth, by the keys in the text too; a passage is typed text.
- **Letters in the search of the past** are those of the search page; with accents
  ignored a long history can pass the limit of ten seconds, and the search says so.
- **By themselves, by default** (rules 1 to 3, the owner's choice): `git.commit` and
  `git.sync` are `"auto"` unless the preferences say otherwise, so a user of an earlier
  release who had `git.enabled = true` gets automatic versions and exchanges with this
  one; the release note says it first. A commit made by itself holds no write; a merge
  holds them until the files are read again; the Sync that the user asks holds them from
  start to end.
- **A run that no user asked for starts no git**: the checks of a start and the training
  open a demonstration whose preferences turn git on; there git is as if turned off, and
  the login shell is not asked.
- **The end may wait**: the last commit and its send are bounded by `git.quit_seconds`,
  and the application ends at the latest 75 s after it was asked to.
- **The choice compares again before it merges**: while a conflict waits nothing is
  received, so Merge first looks at both sides again and merges only what was shown;
  the sheet does not use the network when it merely opens.
- **A named version**: only one marked in orgami (a trailer of its commit) stands in the
  bar of every note; a commit made by hand is named where it touched the note. Otherwise
  a repository kept by hand would put every commit in every bar.
- **One meaning of "the last exchange"**: the commit that this machine had before the
  other's came in, kept in `state.toml`; the common commit with the upstream when none
  was kept.

## DEC-051 — The menus can be in the window on macOS, as a bar or behind a button

Date: 2026-12-31. Owner's request. Details provisional (lead), marked below. The commits of the
task call it DEC-049, a number that M14 took first.

1. **On macOS the menus stay in the menu bar of the system** by default;
   `ui.menu.in_window` puts them in the window, as on Windows and Linux.
2. **In the window they have two looks**, on every system (`ui.menu.form`): a menu bar in the
   style of orgami, or one button with three lines that opens all of them.
3. **The button is at the right, beside that of the right-hand panel** (owner), in every
   layout. The three lines mean the menus only: the button of the sidebar in the bar of the
   journal layout, which had them, now has the icon of a window with a panel.

Provisional (lead): in an extended window the row of the menus is the title bar, except in
the strip, where the buttons of the system leave no room for it. The menu bar of macOS
keeps the application menu with Quit, which the system makes itself. The default form is
the bar, which is what Windows and Linux had.

Not seen on a screen: tests run on the headless platform, which has neither the buttons of
the system in the title bar nor a system menu bar.

## DEC-052 — Other calendars: the reminders of the system, calendars by address: milestone M16

Status: Accepted (owner, 2027-01-01). Details provisional (lead), marked below. The point
that was Pending was answered by the owner on 2027-01-01: yes (at the end).

The owner asked for a milestone that connects orgami with other calendars and shows them:
at the least the events of the macOS calendars (macOS keeps them in step itself), if
possible the macOS reminders (the Reminders application), and a remote calendar by its
URL. It is milestone M16 (`M16.md`). It extends DEC-040 and DEC-041, whose code exists
(M6-T12) and whose macOS side has never been executed.

1. **Three sources more than the entries, each on its own**: the events of the system
   (DEC-040), the reminders of the system (new), calendars by address (new), beside the
   calendar files of DEC-041. Each has its key, its state and its notice; none needs
   another. This changes DEC-041 in one point: `calendar.ics` no longer needs
   `calendar.system_events`.
2. **Only read, for all of them.** A reminder is shown and is not ticked from orgami;
   nothing is created, changed or removed in another program. Nothing of an event or a
   reminder goes into an Org file, an export, the state file, a log or the diagnostics
   (`SAFETY.md` §10, as DEC-040 said).
3. **A calendar by address is a file that is fetched, not a synchronisation.** One `GET`
   of an iCalendar file over `https` (`webcal` is read as `https`; `http` only by an
   explicit key of that subscription), read again at a rhythm, with the JDK's own client
   (`java.net.http`: a module of the image, no library). No account, no password, no
   CalDAV, no interface of a service: the non-goal of `PLAN.md` §4 stands, reworded.
   This changes DEC-041 and `SAFETY.md` §10, which said that nothing is fetched from a
   network address: orgami now reaches the network for the addresses that the user
   names, and for nothing else.
4. **The reminders of the system are, on every system, the `VTODO` of calendar files and
   of subscriptions**; on macOS also those of EventKit (DEC-041, point 1: no feature
   through a native call only).
5. **The calendars have a place in the window**: a panel that lists them with their
   colour, by source and account, where one click shows or hides a calendar; a page for
   the reminders of the system; the rest as the events are shown today (`UI.md` §16).
6. Provisional (lead):
   - Every key is off by default, and with all of them off the window is as before.
   - The bytes of a subscription are kept as received in the data directory of the
     application, so that the calendar is there without network and at the start; they
     go with the subscription. It is the one file that holds what a calendar says, as
     the vault is the one place that holds copies of Org files.
   - An address is treated as a secret: it is in `preferences.toml` and in no log, name
     of a file, notice or report; an address that carries a user name or a password is
     refused.
   - Certificates are judged by the JDK's own list, not by the keychain of the system.
   - A reminder that repeats is shown once, at the date the system gives it.
   - Late reminders are shown on today for `calendar.reminders.late_days` days (30).
   - A calendar is named in the preferences by its name, or by `account/name` when two
     have one name.
   - The macOS side checks, before its first call, that the system knows every class and
     selector it will use, and stays off with a code if one is missing: a wrong name can
     then not end the application. The spelling of each is read from Apple's
     documentation by the lead (`M16.md`, T06, T07).
   - Check the Calendars (`M16.md`, T15) reports in numbers only, so that the owner can
     hand the result of the first real run to the lead without a word of a calendar.
7. **No agent runs EventKit and no agent reaches the network** (as DEC-040, `AGENTS.md`
   rules 2 and 8): fakes, invented files and a server on the loopback interface. The
   owner's first launch with the keys on is the first run of the macOS side.

Not built, and why: ticking a reminder, creating an event (point 2); accounts and
passwords (point 3); notices of orgami before an event of another calendar (the system
gives its own); events of other calendars in the search, in the views by query and in
the export (they are not entries); reading when orgami is closed (DEC-033).

**Asked of the owner, and answered yes (2027-01-01).** Whether an agent may run, headless,
the one part of the macOS side that asks nothing and reads nothing: loading EventKit,
asking the Objective-C runtime whether each name of the table exists, and reading the
state of the permission (a number). It shows nothing and touches no calendar, and it lets
the lead find a wrong name before the owner does. `SAFETY.md` §10 said that no agent runs
native code, and that rule is the owner's: the yes is an exception to it for this part
and for nothing more (`SAFETY.md` §10, `M16.md` T19). What stays forbidden to an agent,
as before: making a store of EventKit, asking for the permission, reading a calendar, a
list, an event or a reminder, watching for changes, and every other native part of
`orgami.app.platform`. The state that is read is that of the program that runs the
command, not that of the packaged application: the owner's first launch stays the first
run of everything else.

## DEC-053 — An item that several calendars hold is shown once

Status: Accepted (owner, 2027-01-01). Details provisional (lead), marked below.

The owner asked, during M16, for a preference that is on by default: when two calendars
or more hold the same item (the same text, on the same day, at the same time), it is
shown once, and orgami says in which calendars it is found. It is built in M16
(`M16.md`, T17 and T18).

1. **The key** is `calendar.merge_duplicates`, `true` by default (`CONFIG.md` §19), with
   its switch on the page Other calendars. Off, every item is shown as its calendar
   holds it.
2. **What the same item is** (provisional). Two events: the same title, the same start,
   the same end, and both or neither last whole days. Two reminders: the same title, the
   same day and the same time due (or both without), and both or neither done. Titles
   are compared without the blanks around them, a run of blanks counting as one, and
   without regard to case. The end counts because two events that end at different times
   are drawn differently: one of the two drawings would be lost. An event is never the
   same item as a reminder, and nothing of another calendar is ever the same item as an
   entry of the user's files.
3. **Across calendars only.** Two items of one calendar are never merged, however alike:
   they may be two things (two hearings at one hour). Of the items that are alike, the
   first of each calendar are one item, the second of each are another, and so on. A
   calendar is told by its source, its account and its name: a subscription and a
   calendar of the system that have one name are two calendars.
4. **After the choice of calendars.** A calendar that is hidden, or not among the only
   ones shown, does not count and is not named.
5. **What is shown** (provisional). The item of the first calendar, in the order of the
   sources (the system, the files, the subscriptions) and in each the order that the
   source gives, in the colour of that calendar. Its place, its notes and its address
   are each those of the first of the merged items that has one. Where an item names
   its calendar it names all of them: each with its colour in the popover; the first
   and "+N" in a row; all in what a screen reader hears. It counts once in the counts of
   a day.
6. **Check the Calendars** says how many items were merged, as a number.

Not built, and why: merging an event with an entry of the user's files (an entry is the
user's own text, and hiding either would hide something that can be acted on); merging
titles that are only alike (a guess that could hide an event).

## DEC-054 — The settings file: every setting in one TOML file: milestone M17

Status: Accepted (owner, 2027-01-01). Details provisional (lead), marked below.

The owner asked for a milestone that exports all the preferences and the configuration
of the software to a text file, so that they can be imported on another computer, and
left the format to the lead: JSON or another. It is milestone M17 (`M17.md`). (The number
DEC-053 is taken by M16 on its branch.)

1. **The format is TOML** (lead; confirmed by the owner the same day: "on garde TOML, pas
   de JSON"). The preferences are TOML already (DEC-018), so the file is read by the
   reader orgami has, a person who mends `preferences.toml` by hand reads it without
   learning anything, it takes comments, and no JSON code or library enters orgami
   (`AGENTS.md` rule 4). JSON would have gained nothing: no other program reads the file.
2. **The preferences travel as their text**, in one string, character for character, not
   as values written again. `preferences.toml` is the user's own writing: comments, order
   and keys of another version must arrive as they left. The cost is that this part of
   the file has no colours in an editor; it stays plain text that can be read and mended.
3. **"All the configuration" is five parts** (lead, provisional): the preferences; the
   palettes of `themes/`; the stylesheet; the pinned files; the arrangement of the window,
   a closed list of keys of `state.toml`. Not carried, because each is either history, a
   fact of one machine, or made again by itself: the last view and the recent files and
   places, the place of the window on a screen, what another machine brought, the instant
   of the reminders, backups, the journal, logs, the copies of calendars by address, and
   the permissions that the system gave.
4. **An import is looked at before it changes anything, and can be taken back.** The
   review shows the parts, the settings that would change by their titles and the folders
   that are not on this computer. Before the first write the settings in force are kept
   as a settings file in `imports/` of the application directory (the newest five), and
   one command restores the newest. This is the safety of this milestone; the gate is not
   concerned, since no Org file is.
5. **Folders can be pointed to their place** (lead, provisional). A second computer often
   has the Org folder elsewhere. Each missing folder of the workspace can be chosen at
   the import, and the paths under it follow, in the preferences through the editor that
   changes one value and nothing else. Other missing paths are listed and left as
   written. Nothing about the first computer is recorded in the file for this: not its
   home, not its name, not its user.
6. **An import writes only in the application directory**, under names it checks, and
   runs nothing (`SAFETY.md` §10). A settings file may come from anyone: a name with a
   separator or `..` refuses the whole file. A stylesheet that lived outside the
   directory is written beside the preferences, and named there, only when nothing is at
   its old place.
7. **Preferences with errors are neither exported nor imported, and an import does not
   replace a `preferences.toml` with errors** (lead). The rule "an invalid file is never
   overwritten" (`CONFIG.md`) stays whole, and the copy kept before an import is always
   a file that an import accepts. Someone whose file is broken mends it first, in the
   Preferences window, which shows the errors.
8. **A settings file holds what the preferences name**, the addresses of calendars of
   M16 included. DEC-052 said that an address is in `preferences.toml` and nowhere else;
   this decision adds, by the user's own command only, the settings file and the copies
   of `imports/`. The window says so where the export is offered. There is no export
   "without what is private" (lead, provisional): the purpose is the user's own second
   computer; sharing a configuration with someone else is done by hand, as
   `docs/adapting.md` describes.
9. **What applies when** (lead, provisional). The preferences, the palettes and the
   stylesheet at once, through the paths that follow a change by hand. The pinned files
   and the arrangement at the next start: the window holds both in memory and writes
   them as it changes, so an import sets them in the files and the window stops writing
   over them until it closes. Applying them to a running window would reach into every
   pane for something that is done once per computer.
10. **The same from a terminal**: `./og settings check|export|import`, in numbers, so
    that the lead and the agents, who show nothing on a screen, run the whole journey,
    and so that a settings file can be checked without opening orgami.

Not built, and why: a merge of two sets of preferences key by key (an import replaces a
part or leaves it; a person who wants half of a file edits the file, which is text);
synchronising settings between computers by themselves (the Org folder is synchronised
by git, DEC-050; the settings change rarely, and a file in that folder would put one
machine's paths on the other); an encrypted file (it is as private as `preferences.toml`,
and stands beside it in trust).
