# PACKAGING — Runtime, installer, startup

Decision: DEC-002. The application is delivered as a native application bundle containing its
own Java runtime and an ahead-of-time (AOT) cache. No JDK is required on the user's machine.

Facts in this document were checked on 2026-12-28. The **Verify** items of §2 and §3 were settled by
the packaging spike (M0-T03); M9 finalises the pipeline. The pipeline is in
`app/packaging/packaging.gradle.kts`, run by `./og package`.

## 1. Pipeline

```
compile -> jars
        -> jlink        custom runtime image (JDK modules + JavaFX modules)
        -> jpackage     app image  (orgami.app on macOS)
        -> AOT training run inside the app image, with its own runtime
        -> AOT cache written into the app image; launcher option added
        -> sign
        -> jpackage --app-image     installer (.dmg on macOS)
        -> notarise (only for distribution outside the owner's machines)
```

Everything is driven by Gradle tasks that call the JDK tools of the toolchain. A packaging
plugin is used only if recorded as a dependency (`DEPENDENCIES.md`); plain `Exec` tasks are
the default.

`./og package link` (M0-T15) runs the pipeline up to `jpackage` and stops: the Gradle task
`linkImage` builds the image, `packageLink` checks it without starting it (modules of the
runtime, main class in the image, JavaFX native libraries, launcher file and its
configuration) and signs it ad hoc. The AOT training run, the start checks and the cache
belong to `appImage` and `packageApp`, which only `./og package` and `./og dist` run. After
`link` the image has no AOT cache. Agents use `link` to prove that the application still
links; the start half was cut out of the old task and has not been run since, so the owner's
next `./og dist` is its first test.

`./og dist` (M0-T14) is not a second pipeline: it takes the finished, signed image, copies it
with `ditto` (links, extended attributes and dates kept), checks the signature of the copy,
and renames it into `dist/orgami.app` at the repository root, a directory that Git ignores.
The previous bundle is set aside first and deleted only after the new one has passed its
signature check and shown its first frame from `dist/`; otherwise it is put back. Only that
one bundle is ever moved or deleted, and links are never followed. The bundle has the limits
of §2: on a machine without the packaging JDK's libraries it is not self-contained.

## 2. Runtime image

- `jlink` with the modules reported by `jdeps` for the application, plus the JavaFX modules
  in use. Options: strip debug information, no header files, no man pages.
- JavaFX modules come from the Maven Central jars of DEP-004. The build repacks each as a
  JMOD file with the JDK's `jmod` tool, native libraries in the `lib` section, so that they
  are linked into the runtime, signed with the bundle and never extracted to `~/.openjfx` at
  run time (M0-T03). Linking the jars directly also works, but JavaFX then extracts its
  libraries outside the signed bundle.
- The application's own modules are linked into the runtime image. Jars on the module path
  of the launcher work with the AOT cache too, but are slightly slower and the cache is
  rejected when a jar's timestamp changes.
- Third-party libraries that are not explicit modules cannot be linked by `jlink`. The task
  `modularJars` copies the application jars and gives each jar without descriptor the one
  `jdeps --generate-module-info` derives from its classes (compiled with `--patch-module`,
  added with a fixed date so that the bytes are stable). The build, the tests and `./og run`
  keep the published jar. Today this concerns `org.tomlj` (DEP-012).
- Result of M0-T03: modules `java.base`, `java.datatransfer`, `java.desktop`, `java.prefs`,
  `java.xml`, the three JavaFX modules and the four orgami modules; runtime 90 MB, cache
  24 MB, application image 115 MB. `jdk.localedata` and `java.logging` are not included;
  they are added when a feature needs them.
- **Open (owner, before any distribution)**: the JDK used for packaging. The Homebrew JDK
  links four of its libraries (`libfontmanager`, `libjavajpeg`, `liblcms`,
  `libsplashscreen`) against Homebrew libraries under `/opt/homebrew`, so an image built
  with it is not self-contained and is for local use only. Distribution needs a vendor
  JDK 25 build without such dependencies.

## 3. AOT cache

Background: the JDK can record class loading and linking, and method profiles, during a
training run and reuse them at later starts (JEP 483 in JDK 24; JEP 514 and JEP 515 in
JDK 25). With JDK 25 one command creates the cache: `-XX:AOTCacheOutput=<file>` on a training
run; later runs pass `-XX:AOTCache=<file>`.

Rules:

1. The cache is trained **with the runtime of the app image itself**, after `jpackage`
   created the image and before the installer is built. A cache is tied to the exact runtime
   and class path it was trained on.
2. The training run starts the application in a dedicated mode
   (`--aot-training <workspace>`), which loads `examples/demo.org`, shows each main view once
   (list, week, month, inspector, editor), performs one dry-run operation, and exits. It
   writes nothing outside a temporary directory.
3. The training run uses the same JVM options as the launcher (heap, garbage collector).
   It goes through the native launcher with `-XX:AOTCacheOutput` in `JAVA_TOOL_OPTIONS`; the
   `AOTCache` option is added to the launcher afterwards, because the JVM refuses both
   together. The runtime keeps its `bin/java`, which the JVM starts to write the cache. A
   cache is rejected when the garbage collector, compressed pointers, object headers or the
   module options differ from training; a different maximum heap is accepted. Fixing heap
   and collector in the launcher is decided at M9-T02.
4. The launcher configuration gets `java-options=-XX:AOTCache=$APPDIR/<name>.aot`.
5. A missing or rejected cache does not prevent startup: with the default
   `-XX:AOTMode=auto` the JVM prints `[aot]` messages on standard output and continues
   without it (M0-T03, JDK 25.0.5.1). Damaged content is detected only with
   `-XX:+VerifySharedSpaces`, which the launcher passes; without it a damaged cache made one
   test start fail. `./og package` starts the application with the cache and without it, and
   fails if either start fails or if the cache is rejected. Diagnostics: `-Xlog:aot`; strict
   mode for debugging: `-XX:AOTMode=on`.
6. Training runs unattended in a logged-in session, with the screen locked and the display
   off (M0-T03); without a session it is untested. A cache trained on the headless JavaFX
   platform is accepted but lacks the Metal and macOS windowing classes; it is a fallback
   only.

## 4. Startup budget

Measured, not assumed. Baseline of M0-T03, 2026-12-28, Apple M4 Pro, macOS 27.0.1, time
from process start to the first rendered frame, median (minimum to maximum) of 10 new
processes per condition, conditions alternating, files already in the file cache:

| Condition | First frame |
|---|---|
| Plain JVM, module path | 444 ms (437 to 458) |
| Application image, cache missing | 429 ms (424 to 476) |
| Application image, with cache | 311.5 ms (300 to 320) |

The display was off and the session locked during these runs: the owner reruns
`./og package measure` with the display on, and those figures replace the table. The first
start of a newly copied bundle takes about 0.8 s with the cache. M9 sets the final target.
**Provisional** target: first frame under one second with the cache on Apple Silicon. The application also starts with an empty window immediately and
loads the workspace in the background (`ARCHITECTURE.md` §6).

## 5. macOS specifics

- Bundle identifier, name and icon from build properties (DEC-020).
- Signing: ad hoc for local use; Developer ID and notarisation only if the application is
  distributed. Signing happens after the cache is added, since the cache is part of the
  bundle: `jpackage` signs the image itself, adding the cache breaks that seal, and the
  build signs the bundle again (M0-T03).
- `jpackage` refuses a version whose first number is 0. The build passes `1.x` and restores
  the real version in `Info.plist` and in the launcher configuration.
- To revisit at M9: `--strip-debug` removes line numbers from stack traces; the defaults
  `jpackage` writes into `Info.plist` (minimum system version, usage descriptions).
- Entitlements: none beyond what the JVM needs. The application is not sandboxed in v1; it
  reads and writes the directories the user configures.
- System integration through JavaFX: system menu bar, appearance, file dialogs.
- From M0-T08: once the FSEvents binding exists (DEC-024, M3-T12), `orgami.app` joins
  `javafx.graphics` in `--enable-native-access`. The binding needs `java.base` only. Start
  it after the first frame, off the UI thread: it took 64 to 85 ms in a fresh JVM. Not yet
  checked: the binding in the packaged application, with the AOT cache, under the hardened
  runtime, and across sleep and wake.
- From M0-T12 (provisional, DEC-033): the presence binding adds no JDK module to the runtime
  image; its module joins `--enable-native-access`. Notifications exist only inside the
  `.app`. Loading the frameworks before `Platform.startup` took 69 to 86 ms in single
  starts: to be measured. For the hardened runtime, write an entitlements file of our own
  instead of the default of `jpackage`, which also asks for the debugger, `dyld` variables
  and the microphone; the smallest working set is open.
- From M0-T02: the launcher needs `--enable-native-access=javafx.graphics`; run from Gradle,
  the application menu is named "java", so M0-T03 checks that the packaged application
  shows its own name there; Metal is the default renderer of JavaFX 27 on macOS.
- Apple Silicon only in v1 (DEC-003).

## 6. Versioning and updates

Semantic version from the Gradle project. No automatic update in v1; the installer replaces
the application. The application data directory format is versioned (journal segments) and
migrated forward only, never the Org files. `state.toml` has no version: unknown keys are
kept and a wrong value falls back to its default.

## 7. Linux and Windows (after v1)

`jpackage` produces `.deb`/`.rpm` and `.msi`/`.exe` from the same pipeline; each system needs
its own build host. Platform services are isolated in `app.platform` (DEC-003). Checklist in
`M9.md`.

## 8. Native image: kept possible, not delivered

The owner asked for native compilation of as much as possible, then chose the bundled JVM
with AOT cache as the delivery strategy. A GraalVM native image stays possible later because
production code obeys closed-world rules (DEC-002).

State of the tooling on 2026-12-28, for the optional spike M9-T12:

- Liberica Native Image Kit 25 (BellSoft, JDK 25 based) lists macOS AArch64 among its
  platforms; BellSoft documents a "Full" edition bundling OpenJFX for JavaFX native images
  (**Verify** for the 25 line).
- The GluonFX Gradle plugin's latest release is 1.0.29 (June 2026); third-party reports
  describe it as tied to an older GraalVM and JavaFX 21. Treat as unverified.

The spike builds the application with a native-image toolchain, records what fails
(reflection metadata, JNI, resources, third-party libraries), and reports size and startup.
Its outcome is a report and a DEC entry, not a deliverable.
