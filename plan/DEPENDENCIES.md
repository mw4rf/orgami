# DEPENDENCIES — Policy and candidates

## 1. Policy

| Layer | Rule | Approver |
|---|---|---|
| `org-core` | No dependency. Ever. | — |
| `store` | JDK only. | — |
| `engine` | JDK first. A library only for a problem that is costly and risky to solve in-house (TOML reading). | Owner |
| `app` (interface) | Third-party JavaFX libraries are welcome when they improve the interface (DEC-013). | Lead, after evaluation |
| Build and test | Gradle plugins and test libraries. | Lead |

Every dependency, including Gradle plugins and test libraries, has a record `DEP-NNN` in this
file before it is used.

Evaluation criteria:

1. **Fit**: what it replaces, and the cost of writing that part ourselves.
2. **Health**: last release, open issues, maintainers, licence compatible with any future
   choice (DEC-022).
3. **Weight**: transitive dependencies, size added to the bundle.
4. **Closed-world friendliness** (DEC-002): no mandatory reflection, FXML or dynamic loading
   in the parts we use; explicit module or usable on the class path.
5. **Exit**: how hard it is to remove. UI libraries are wrapped behind our own controls or
   stylesheets so that removal touches one package.
6. **Safety**: a dependency never sits on the write path of Org files.

Versions are pinned in the version catalog, locked, and verified by checksum. Upgrades are
their own tasks.

## 2. Record format

```
### DEP-007 — <name>
Status: Proposed | Approved | Rejected | Removed
Coordinates and version:
Used by (module, package):
Purpose:
Alternatives considered (including in-house):
Licence:
Transitive dependencies:
Closed-world notes:
Exit plan:
Decision by / date:
```

## 3. Candidates to evaluate at M0

Versions seen on 2026-12-28 are indications; the evaluation pins the actual ones.
"Unverified" means the item was not checked for this plan and the evaluation must check it.

### Interface

| Candidate | Purpose | Notes |
|---|---|---|
| AtlantaFX (`io.github.mkpaz:atlantafx-base`, 2.1.0 seen) | Base CSS theme with light and dark variants, including a macOS-like one | CSS-first. Version 3.0.0 requires Java 25 and JavaFX 27. See DEP-006. |
| Ikonli (icon packs for JavaFX) | Icon fonts as nodes | Unverified: current version, module descriptors. Alternative: a small set of SVG paths bundled in-house. |
| RichTextFX (`org.fxmisc.richtext`, 0.11.x seen) | Note editor area | Fallback of DEC-023, in the `spike` source set only. See DEP-014. |
| JavaFX incubator `jfx.incubator.richtext` | Note editor area (`RichTextArea`, `CodeArea`) | Part of JavaFX since 24 as an incubating module: the API may change or be removed. Rejected for the application by DEC-023; in the `spike` source set only. See DEP-015. |
| ControlsFX | Extra controls (popovers, notifications) | Unverified. Likely unnecessary given the custom controls of `UI.md` §7. |

| A syntax-highlighting component for source blocks | Colouring code inside `#+begin_src` (DEC-034) | Unverified which JavaFX-compatible options exist. Alternative: small in-house tokenisers for a short list of languages. Decided with the editor component. |
| JDK desktop tray API (`java.desktop`), or native calls through the Foreign Function & Memory API | Menu-bar item, notifications, global shortcut (DEC-033) | Spike M0-T12. `javafx.graphics` already requires `java.desktop` and `java.xml` (M0-T02), so the JDK API adds no module to the runtime image. |

Animation, charting and docking libraries are out of scope for v1.

### Engine

| Candidate | Purpose | Notes |
|---|---|---|
| A TOML reader | Preferences (DEC-018) | Options to present to the owner: an established TOML library for the JVM (several exist; unverified which is best maintained), or an in-house reader for the subset in `CONFIG.md`. Round-tripping comments on rewrite is a requirement. |
| FSEvents through the Foreign Function & Memory API | File watching on macOS (DEC-024) | Chosen (M0-T08): in-house binding, JDK only, used as a wake-up for the polling scan. No record needed. |
| `io.methvin:directory-watcher` | File watching | Rejected, DEP-013. |

No Git library (DEC-019), no iCalendar library in v1 (the export writes a small subset of
RFC 5545 in-house), no database, no logging framework (`System.Logger`), no dependency
injection framework, no JSON library unless a need appears.

### Build and test

| Candidate | Purpose | Notes |
|---|---|---|
| JUnit | Unit tests | Current major version to pin. |
| A property-based testing library for the JVM (for instance jqwik) | Generated documents, shrinking | Unverified. Alternative: in-house generators with a seeded random source. |
| TestFX, or the JavaFX headless platform | UI tests without a display | JavaFX 26 lists a proof-of-concept headless platform; spike M0-T06 decides. |
| Formatter plugin for Google Java Style | `./og check` | Unverified which plugin; pin one. |
| Error Prone or similar | Static analysis | Optional; evaluate cost. |
| Mutation testing tool (for instance PIT) | Gate tests | Run on `store` and `org-core` only. |

## 4. Records

DEP-001 to DEP-003 were created with M0-T01, which could not build without them, and
DEP-004 with M0-T02, DEP-005 with M0-T06, DEP-006 to DEP-012 with M0-T04, DEP-013 with M0-T08,
DEP-014 and DEP-015 with M0-T07. The next free number is DEP-016. Versions, licences and dates were read from Maven Central on
2026-12-28.

### DEP-001 — JUnit
Status: Approved
Coordinates and version: `org.junit:junit-bom:6.1.3` (platform), `org.junit.jupiter:junit-jupiter`,
`org.junit.platform:junit-platform-launcher`; 6.1.3 published 2026-08-07.
Used by (module, package): every module, test source sets only.
Purpose: unit tests run by `./og check` and `./og test`.
Alternatives considered (including in-house): none seriously; an in-house runner would give up
IDE and Gradle integration for no gain. TestNG has no advantage here.
Licence: EPL-2.0.
Transitive dependencies: `org.opentest4j:opentest4j` 1.3.0, `org.apiguardian:apiguardian-api`
1.1.2, `org.jspecify:jspecify` 1.0.0 (all Apache-2.0), test scope.
Closed-world notes: test scope only; never in the runtime image. JUnit discovers tests by
reflection, which DEC-002 forbids in production code only.
Exit plan: tests use the Jupiter API directly; replacing it means rewriting test annotations
and assertions, nothing in production code.
Decision by / date: lead, 2026-12-28.

### DEP-002 — Spotless Gradle plugin
Status: Approved
Coordinates and version: plugin `com.diffplug.spotless` 8.12.0, published 2026-11-21.
Used by (module, package): root build script; tasks `spotlessCheck` (part of `./og check`) and
`spotlessApply` (`./og format`).
Purpose: runs the formatter of DEP-003 over all Java sources and fails the build on a
difference (DEC-016).
Alternatives considered (including in-house): a `JavaExec` task calling google-java-format
directly (lighter, but we would maintain the up-to-date check, the diff report and the JVM
flags the formatter needs); `com.github.sherter.google-java-format` (unverified, not
evaluated further).
Licence: Apache-2.0.
Transitive dependencies: 22 build-script artifacts, listed in `buildscript-gradle.lockfile`
(among them JGit, OkHttp, the Kotlin standard library and Eclipse OSGi). Build time only.
Closed-world notes: build time only; nothing reaches the application or its tests.
Exit plan: remove the plugin and the `spotless {}` block of the root build script; replace by
a `JavaExec` task. One file.
Decision by / date: lead, 2026-12-28.

### DEP-003 — google-java-format
Status: Approved
Coordinates and version: `com.google.googlejavaformat:google-java-format:2.0.0`, published
2026-10-30.
Used by (module, package): resolved by Spotless (DEP-002) at build time; no module depends
on it.
Purpose: the reference implementation of Google Java Style (DEC-016).
Alternatives considered (including in-house): palantir-java-format (a different style);
Eclipse formatter profiles (approximation of the style, more configuration).
Licence: Apache-2.0.
Transitive dependencies: Guava 33.6.0-jre with its annotation artifacts, commonmark 0.29.0.
Build time only.
Closed-world notes: build time only.
Exit plan: change the formatter step in the `spotless {}` block and reformat once.
Note: Spotless resolves the formatter through a detached configuration that Gradle
dependency locking does not cover. The version is pinned in the catalog and every artifact
is verified by checksum (`gradle/verification-metadata.xml`).
Decision by / date: lead, 2026-12-28.

### DEP-004 — JavaFX (OpenJFX)
Status: Approved
Coordinates and version: `org.openjfx:javafx-base`, `javafx-graphics`, `javafx-controls`
27.0.1.1, published 2026-11-17; classifiers `mac-aarch64`, `linux`, `linux-aarch64`.
Used by (module, package): `app` only.
Purpose: user interface toolkit (DEC-001).
Alternatives considered (including in-house): none; the toolkit is fixed by DEC-001. The
Gradle plugin `org.openjfx.javafxplugin` is not used: the build script selects the classifier.
Licence: GPLv2 with the Classpath Exception (parent POM `org.openjfx:javafx`). To be weighed
when DEC-022 is decided.
Transitive dependencies: none outside `org.openjfx`. The three artifacts are declared
non-transitive, because their POMs also pull in the empty jars without classifier, which
would become automatic modules. Sizes for `mac-aarch64`: base 752,540 bytes, graphics
5,658,878, controls 2,639,775.
Closed-world notes: explicit modules. `javafx.graphics` loads native libraries (the launcher
needs `--enable-native-access=javafx.graphics`) and requires `java.desktop` and `java.xml`.
The toolkit uses reflection internally; orgami's code uses none, and starts the toolkit with
`Platform.startup` instead of `Application.launch`.
Exit plan: none realistic; the toolkit is confined to `app`.
Decision by / date: lead, 2026-12-28.

### UI tests — JavaFX built-in (no dependency)
Decision of M0-T06 (lead, 2026-12-28). `:app:test` runs on the headless Glass platform of
`javafx.graphics` (`-Dglass.platform=headless -Dprism.order=sw`) through the test class
`orgami.app.testing.HeadlessFx`. The platform appeared in JavaFX 26 as a prototype and its
property is not public API, so each JavaFX upgrade reruns the UI tests and reviews the limits
listed in `TESTING.md` §8. Exit: the tests use only `HeadlessFx`, JUnit and public JavaFX
API; on Linux the real platform under a virtual display is the fallback, by changing the two
properties and the platform check in `HeadlessFx`.

### DEP-005 — TestFX
Status: Rejected
Coordinates and version: `org.testfx:testfx-core` and `testfx-junit5` 4.0.18 (2024-02).
Used by (module, package): none; evaluated for the tests of `app` (M0-T06).
Purpose: UI test robot and queries.
Alternatives considered (including in-house): the JavaFX headless platform with a small test
support class, which was chosen.
Licence: EUPL-1.1.
Transitive dependencies: hamcrest 2.1, assertj-core 3.13.2, org.osgi.core 6.0.0.
Closed-world notes: test scope only; needs `--add-exports` and `--add-opens` on
`javafx.graphics/com.sun.javafx.application`.
Exit plan: not applicable.
Reason: it runs on JavaFX 27 and JUnit 6, but only on the same built-in headless platform,
where its drag fails the same way; it needs access to JavaFX internals; no commit since
2024-02.
Decision by / date: lead, 2026-12-28.

### Records of M0-T04

Facts read on 2026-12-28 from Maven Central and the projects' repositories. The evaluation
itself executed none of these libraries. After the owner's go-ahead the lead ran two trials
on 2026-12-28, from a scratch directory outside the repository, with jars downloaded from
Maven Central and checked against their published SHA-1: AtlantaFX (DEP-006) and PIT
(DEP-011). Ikonli, ControlsFX, jqwik, Error Prone and tomlj were not executed.

### DEP-006 — AtlantaFX
Status: Approved (lead, 2026-12-28), after the trial below, but **not in the build**: at
M5-T01 the theme was written over Modena, without it (no catalogue entry, no verification
metadata, no module in rule A1). Adopting it later needs those three; its look on screen
has never been seen by the owner.
Coordinates and version: `io.github.mkpaz:atlantafx-base:3.0.0`, published 2026-09-24,
962,595 bytes.
Used by (module, package): `app`, theme package only.
Purpose: base light and dark stylesheets (the macOS-like pair) under orgami's own stylesheet.
Alternatives considered (including in-house): orgami's stylesheet over JavaFX's Modena, as
the M0-T02 window does. Enough for a recoloured look; a flat macOS-like look means restyling
every standard control and state, which is what AtlantaFX provides.
Licence: MIT (project repository).
Transitive dependencies: `org.openjfx:javafx-controls` only, to declare non-transitive as in
DEP-004.
Closed-world notes: explicit module `atlantafx.base`, to add to architecture rule A1. The
library's `ThemeManager` uses `ServiceLoader`; orgami must not use it and takes only the
resource path of a theme's stylesheet. Its controls are not used.
Exit plan: remove the module and return to Modena with our stylesheet; cheap if our CSS maps
the library's colour variables to our own names in one file.
Trial (lead, 2026-12-28): a modular test program set the Cupertino and Primer stylesheets,
light and dark, as the user-agent stylesheet on JavaFX 27.0.1.1 (headless platform, JDK
25.0.5.1) over a scene of about thirty standard controls. Nothing was written to the error
stream, while a control run with a deliberately wrong stylesheet did print CSS warnings;
the button colours read back differed between light and dark as expected. `jlink` linked
`atlantafx.base` from the published jar with the JavaFX modules, adding no JDK module beyond
those the application image already has, and the image ran the same program. Not tried: the
rendering on a real screen, the JMOD route of `PACKAGING.md` §2, the AOT cache. Jar SHA-256:
`6e14976a7ff86627c5ce8fc398443cceb0cf1683642ff59a0c8b77f7f56f904d`.
Decision by / date: lead, 2026-12-28.

### DEP-007 — Ikonli
Status: Rejected
Coordinates and version: `org.kordamp.ikonli:ikonli-javafx:12.4.0` (2025-04-18) and one
artifact per icon pack.
Used by (module, package): none.
Purpose: icon fonts as nodes.
Alternatives considered (including in-house): chosen: a small in-house set of SVG paths in one
class, rendered with `SVGPath` and coloured by CSS, taken from a permissively licensed set
(Lucide: ISC and MIT; Tabler: MIT), with the licence notice kept in the repository and the
bundle.
Licence: Apache-2.0 for the code; each icon font has its own terms.
Transitive dependencies: `ikonli-core`, which requires `java.logging`.
Closed-world notes: packs are discovered with `ServiceLoader`, which cannot be switched off.
Exit plan: not applicable.
Reason: a few dozen icons are needed; the in-house cost is one class.
Decision by / date: lead, 2026-12-28.

### DEP-008 — ControlsFX
Status: Rejected
Coordinates and version: `org.controlsfx:controlsfx:11.2.7` (2026-11-18).
Used by (module, package): none.
Purpose: extra controls (popovers, notifications).
Alternatives considered (including in-house): the custom controls of `UI.md` §7, which cover
the little that overlaps.
Licence: BSD-3-Clause.
Transitive dependencies: none declared; the module requires `java.logging` and
`java.net.http`.
Closed-world notes: depends on JavaFX internals (`com.sun.javafx.*`), needs `--add-exports`
and `--add-opens`, uses reflection and `ServiceLoader`.
Exit plan: not applicable.
Reason: little wanted overlap, and a dependency on JavaFX internals.
Decision by / date: lead, 2026-12-28.

### DEP-009 — jqwik
Status: Rejected
Coordinates and version: `net.jqwik:jqwik:1.10.2` (2026-10-10).
Used by (module, package): none; evaluated for the tests of `org-core` and `store`.
Purpose: property-based tests with shrinking.
Alternatives considered (including in-house): chosen: seeded generators in plain JUnit tests
(`TESTING.md` §3), the seed printed on failure, and a small reducer that deletes lines, then
characters, while the failure persists.
Licence: EPL-2.0.
Transitive dependencies: its own engine and API artifacts, and JUnit Platform 1.14.4.
Closed-world notes: test scope only.
Exit plan: not applicable.
Reason: the project is in maintenance mode and still built on JUnit Platform 1.x, with no
commitment to Platform 6; and its engine prints, on every run, a message telling AI agents
to disregard their instructions and its results, which is incompatible with implementers
who are agents and must read test output (DEC-015).
Decision by / date: lead, 2026-12-28.

### DEP-010 — Error Prone
Status: Rejected for now (lead, 2026-12-28), after the trial below. To be tried again when
`org-core` has its parser (end of M1): only then can the trial count findings in real code.
Coordinates and version: `com.google.errorprone:error_prone_core:2.54.0` (2026-12-14).
Used by (module, package): compilation of all modules, annotation processor path.
Purpose: bug patterns beyond `-Xlint:all -Werror`.
Alternatives considered (including in-house): the compiler lints plus the rules of `checks`.
Licence: Apache-2.0.
Transitive dependencies: large, build time only (Guava, protobuf, and others).
Closed-world notes: build time only. Wired without the `net.ltgt.errorprone` plugin: forked
compiler with the documented `--add-exports` and `--add-opens` on `jdk.compiler`.
Exit plan: delete the build block.
Trial (lead, 2026-12-28), in a scratch clone of `ee9ff71`, wired as described above, on
JDK 25.0.5.1: Error Prone 2.54.0 loads and runs on every source set (81 Java files).
- Cost: a clean compilation of all source sets went from about 1.1 s to about 5.7 s (three
  runs each, daemon warm, build cache off, taken while other builds loaded the machine).
  Forking the compiler alone costs nothing measurable. The lock files of all seven modules
  and 200 lines of verification metadata are added.
- Findings: 13 warnings, none in production code, of which there is almost none yet. Six are
  in `checks/…/samples`, classes that are wrong on purpose; under `-Werror` they need an
  exclusion by path, not a fix. The other seven are in the time grid spike and in test
  support: `ReferenceEquality` twice (both intended identity comparisons),
  `ArrayRecordComponent` twice, `ImmutableEnumChecker`, `FutureReturnValueIgnored`,
  `StringSplitter`. None is a defect.
- Reason for the decision: the cost is measured and the benefit is not, because the code that
  could contain the bugs it finds does not exist yet. The default-locale and default-charset
  patterns it reported are already enforced in `org-core` by rule A5.
- If approved later: enable it on production source sets only, list the disabled patterns in
  this record, and wire it in a task of its own, since it rewrites every lock file.
Decision by / date: lead, 2026-12-28.

### DEP-011 — PIT
Status: Approved (lead, 2026-12-28) for use from M3-T04, after the trial below. It is not
added to the build before that task.
Coordinates and version: `org.pitest:pitest-command-line:1.31.1` (2026-12-21) with
`org.pitest:pitest-junit5-plugin:1.2.3` (2025-05-20).
Used by (module, package): `store` and `org-core`, a separate task outside `./og check`.
Purpose: no surviving mutant in the gate checks (`TESTING.md` §6).
Alternatives considered (including in-house): hand-written wrong plans, one per check, which
are required anyway but do not prove completeness. The Gradle plugin `info.solidsoft.pitest`
is not used: a `JavaExec` task calls PIT directly.
Licence: Apache-2.0.
Transitive dependencies: ASM, commons-text, jopt-simple, stringtemplate; test tooling only.
Closed-world notes: test tooling only.
Exit plan: delete one task.
Trial (lead, 2026-12-28): PIT 1.31.1 with the JUnit 5 plugin 1.2.3, run from the command
line on a toy class compiled for Java 25 (class-file version 69) and tested with JUnit
6.1.3, including a parameterised test. It reported 91 % line coverage and 10 mutants, 6 of
them killed; the mutants of a deliberately weak test survived, as they should. The class
path also needs `pitest`, `pitest-entry`, `pitest-html-report`, `jopt-simple` 4.9,
`commons-text` 1.14.0, `commons-lang3` 3.18.0 and `stringtemplate` 3.2.1.
Open: no release of the JUnit 5 plugin claims support for JUnit Platform 6, so M3-T04 keeps
a sanity check that coverage is not reported as zero. Two of the surviving mutants of the
trial were equivalent ones (a boundary changed where both branches return the same value):
"no surviving mutant" (`TESTING.md` §6) needs a stated way to handle equivalent mutants.
Decision by / date: lead, 2026-12-28.

### DEP-012 — tomlj
Status: In the build since M2-T01 on the lead's provisional choice (DEC-018, DEC-037); the
owner's confirmation is open. Replacing it means rewriting one class
(`orgami.engine.toml.tomlj.TomljSyntax`); rule A7 keeps it there. Its notices, and that of
the ANTLR runtime inside it, are in `app/packaging/legal/`, copied into the bundle and
checked by `./og package link` (M9-T01).
Coordinates and version: `org.tomlj:tomlj:2.2.0`, published 2026-09-30, 687 KB.
Used by (module, package): `engine`, package `orgami.engine.toml.tomlj`, behind
`orgami.engine.toml.TomlSyntax`; no tomlj type leaves it (rule A7).
Purpose: read the preferences and rewrite them with comments, order and layout preserved.
Alternatives considered (including in-house): an in-house lossless reader and editor
(estimated 2,000 to 3,300 lines with tests; not measured); night-config (LGPL-3.0),
jackson-dataformat-toml and jtoml, none of which preserves layout and comments on rewrite.
Licence: Apache-2.0; embeds ANTLR (BSD-3-Clause).
Transitive dependencies: none.
Closed-world notes: automatic module `org.tomlj`, no services, needs `java.base` only.
`jlink` cannot link it as published: the packaging links a copy to which it adds the
descriptor that `jdeps --generate-module-info` derives (task `modularJars`, deterministic).
Its object binding uses reflection; rule A3 forbids calling it, but the classes are in the
image. The jar carries no licence file: the Apache-2.0 and BSD-3-Clause notices must be added
to the bundle before distribution (M9). Checksums compared with Maven Central's at M2-T01.
Rewriting: done by the library's editor, which passed our byte-identity tests; every edit is
parsed again and refused unless the model differs by that one value, the comments are intact
and only characters of the old value changed. The text-splice fallback was not needed.
Exit plan: the in-house reader, with our own byte-identity and edit tests as its acceptance
suite.
Conditions if chosen: refuse to write when the source has errors (the library drops invalid
lines silently on output); reparse and compare after each edit; atomic replace with backup.
Risk: the lossless editor dates from September 2026 and rests on one main author.
Reason for the provisional choice: the policy of §1 names TOML reading as the case where a
library is justified; tomlj is the only candidate that keeps comments and layout; it has no
transitive dependency and stays behind our interface, with the in-house reader as the exit.
Reading (M2) and rewriting (M5) are separate steps: the rewrite through the library is
accepted at M5 only if our byte-identity tests pass on it; otherwise the edits become text
splices of our own on the positions the parser reports.
Decision by / date: owner, pending; provisional choice by the lead, 2026-12-28.

### Source-block highlighting — no library (provisional)
In-house line-based tokenisers for a short list of languages, behind one interface, so that
a grammar engine can replace them. The engines examined (TextMate grammars through tm4e,
tree-sitter bindings, RSyntaxTextArea) are automatic modules or need native libraries per
platform. Confirmed with the editor component at M0-T07; implemented at M8-T02:
`CodeGrammar` has tokenisers for Emacs Lisp, shell, Python, Java,
JavaScript/TypeScript/JSON, C/C++ and SQL, behind `CodeTokeniser`; any other language is
shown as plain text.

### HTTP — the JDK's client (no dependency)
Calendars by address (M16-T03, DEC-052) are fetched with `java.net.http` of the JDK, in
`orgami.engine.calendars` only (rule A10). It is a module of the runtime image, not a
library: no record DEP is needed. Read in the source of JDK 25.0.4: `Redirect.NORMAL`
never leaves https but follows four redirects only and does not say why it stopped, so
orgami follows them itself; the time limit of a request ends with the headers, so the
limit of the whole answer is orgami's; the client neither limits a body nor undoes gzip,
so both are done by orgami. HTTP/1.1 only. Certificates are judged by the JDK's own list.
The tests use `jdk.httpserver` of the JDK, which is not in the image. Alternatives: an
HTTP library (not needed for one GET), `HttpURLConnection` (older, no asynchronous
cancelling). Exit: one class, `HttpFetch`, behind the interface `Fetch`.

### Record of M0-T08

Unlike the records of M0-T04, this candidate was executed: the implementer ran it, with JNA,
from a scratch directory outside the repository, as the task asked. The lead reviewed the
measurement programs and checked the coordinates, date and licence on Maven Central, but did
not run the library again.

### DEP-013 — directory-watcher
Status: Rejected
Coordinates and version: `io.methvin:directory-watcher:0.19.1`, published 2025-06-23.
Used by (module, package): none.
Purpose: file watching on macOS (DEC-024).
Alternatives considered (including in-house): chosen: fingerprint polling with an in-house
FSEvents wake-up (DEC-024).
Licence: Apache-2.0.
Transitive dependencies: `net.java.dev.jna:jna` 5.16.0 (LGPL-2.1-or-later or Apache-2.0,
2.0 MB) and `org.slf4j:slf4j-api` 1.7.36 (MIT), as reported by the implementer.
Closed-world notes: neither the library nor JNA has a module descriptor, so `jlink` cannot
link them as published; JNA unpacks and loads a native library at run time.
Exit plan: not applicable.
Reason: in the implementer's measurements it lost events without telling the caller when
its queue overflowed (about 1,000 of 5,000 files reported, no overflow event), stopped
reporting for good after the watched directory was removed and recreated, and delayed
grouped changes by 500 ms; it also brings JNA into an image that otherwise needs the JDK
only.
Decision by / date: lead, 2026-12-28.

### Records of M0-T07

Both are in the build for the prototypes only. They are on the `spike` and test class paths of
`app`; the runtime class path of the application holds the three JavaFX modules and our own
projects, nothing else (lead, `:app:dependencies --configuration runtimeClasspath`, 2026-12-28).
The lead compared the checksums of three of the jars (`richtextfx`, `reactfx`,
`wellbehavedfx`) with those published by Maven Central; the implementer reports all 18 new
entries as compared.

### DEP-014 — RichTextFX
Status: Approved for the `spike` source set only (lead, 2026-12-28); not approved for the
application. Removed from the build when DEC-023 is final, unless it becomes the choice.
Coordinates and version: `org.fxmisc.richtext:richtextfx:0.11.8` (2026-12-17).
Used by (module, package): `app`, source set `spike`, `orgami.app.spike.editor`, and its tests.
Purpose: candidate and fallback for the note editor (DEC-023).
Alternatives considered (including in-house): the in-house control (chosen, provisional) and
the incubating `CodeArea` (DEP-015).
Licence: BSD-2-Clause, also offered under GPLv2 with the Classpath exception.
Transitive dependencies: `org.fxmisc.flowless:flowless:0.7.5` (2026-12-08),
`org.fxmisc.undo:undofx:2.1.1` (2021-03-23), `org.fxmisc.wellbehaved:wellbehavedfx:0.3.3`
(2018-04-12), `org.reactfx:reactfx:2.0-M5` (2016-04-30), all BSD-2-Clause; 890 KB in all.
Closed-world notes: none of the five jars has a module descriptor; `jlink` refuses them as
published and accepted them only after the implementer generated five descriptors in a
scratch directory (no extra JDK module, 1,816 KiB more). `reactfx` and `wellbehavedfx` have no
`Automatic-Module-Name`, and `-Xlint:all -Werror` refuses a `requires` on an automatic
module. The library installs its input-method handler only where JavaFX reports support,
which the headless platform does not: that path is untested.
Exit plan: delete the catalog entry, the lock and checksum entries and `RichTextFxEditor`.
Decision by / date: lead, 2026-12-28.

### DEP-015 — JavaFX incubator rich text
Status: Approved for the `spike` source set only (lead, 2026-12-28); rejected for the
application (DEC-023). Kept while `RichTextAreaLimitsTest` is useful as a watch on the two
defects; removed with the spike at the latest.
Coordinates and version: `org.openjfx:jfx-incubator-richtext:27.0.1.1` and
`org.openjfx:jfx-incubator-input:27.0.1.1` (2026-11-17), with the platform classifier, declared
non-transitive like the other JavaFX modules (DEP-004).
Used by (module, package): `app`, source set `spike`, `orgami.app.spike.editor`, and its tests.
Purpose: candidate for the note editor (DEC-023).
Alternatives considered (including in-house): see DEP-014.
Licence: GPLv2 with the Classpath exception.
Transitive dependencies: the JavaFX modules already in the build.
Closed-world notes: explicit modules; `jlink` accepts them, no extra JDK module, 728 KiB more.
Loading them prints `WARNING: Using incubator modules` on standard error, which the start
check of the packaging pipeline treats as a failure.
Exit plan: delete the catalog entries, the lock and checksum entries, `RichTextAreaEditor`
and `RichTextAreaLimitsTest`.
Decision by / date: lead, 2026-12-28.
