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
| AtlantaFX (`io.github.mkpaz:atlantafx-base`, 2.1.0 seen) | Base CSS theme with light and dark variants, including a macOS-like one | CSS-first; requires JavaFX 17 or later. Evaluate as the base under our own stylesheet. |
| Ikonli (icon packs for JavaFX) | Icon fonts as nodes | Unverified: current version, module descriptors. Alternative: a small set of SVG paths bundled in-house. |
| RichTextFX (`org.fxmisc.richtext`, 0.11.x seen) | Note editor area | Candidate for DEC-023. Unverified: maintenance pace, behaviour on the pinned JavaFX. Brings transitive libraries. |
| JavaFX incubator `jfx.incubator.richtext` | Note editor area (`RichTextArea`, `CodeArea`) | Part of JavaFX since 24 as an incubating module: the API may change or be removed. Candidate for DEC-023. |
| ControlsFX | Extra controls (popovers, notifications) | Unverified. Likely unnecessary given the custom controls of `UI.md` §7. |

| A syntax-highlighting component for source blocks | Colouring code inside `#+begin_src` (DEC-034) | Unverified which JavaFX-compatible options exist. Alternative: small in-house tokenisers for a short list of languages. Decided with the editor component. |
| JDK desktop tray API (`java.desktop`), or native calls through the Foreign Function & Memory API | Menu-bar item, notifications, global shortcut (DEC-033) | Spike M0-T12. `javafx.graphics` already requires `java.desktop` and `java.xml` (M0-T02), so the JDK API adds no module to the runtime image. |

Animation, charting and docking libraries are out of scope for v1.

### Engine

| Candidate | Purpose | Notes |
|---|---|---|
| A TOML reader | Preferences (DEC-018) | Options to present to the owner: an established TOML library for the JVM (several exist; unverified which is best maintained), or an in-house reader for the subset in `CONFIG.md`. Round-tripping comments on rewrite is a requirement. |
| FSEvents through the Foreign Function & Memory API | File watching on macOS (DEC-024) | In-house binding; no library. Advisory only. |
| `io.methvin:directory-watcher` (0.19.0 seen) | File watching | Uses JNA for macOS. Alternative to the in-house binding. |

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
DEP-004 with M0-T02, DEP-005 with M0-T06. M0-T04 continues from DEP-006. Versions, licences and dates were read from Maven Central on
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

