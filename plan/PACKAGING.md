# PACKAGING — Runtime, installer, startup

Decision: DEC-002. The application is delivered as a native application bundle containing its
own Java runtime and an ahead-of-time (AOT) cache. No JDK is required on the user's machine.

Facts in this document were checked on 2026-12-28. Items tagged **Verify** are settled by the
packaging spike (M0-T03) and finalised in M9.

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

## 2. Runtime image

- `jlink` with the modules reported by `jdeps` for the application, plus the JavaFX modules
  in use. Options: strip debug information, no header files, no man pages.
- **Verify**: source of JavaFX modules for `jlink` (JMOD files or modular JARs) for the
  pinned JavaFX version on macOS AArch64.
- Third-party libraries that are not explicit modules stay on the class path of the
  launcher; they are not linked into the runtime image. The application's own modules follow
  whichever arrangement the spike shows to work with the AOT cache.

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
4. The launcher configuration gets `java-options=-XX:AOTCache=$APPDIR/<name>.aot`.
5. A missing or rejected cache must not prevent startup. **Verify** the default behaviour of
   the pinned JDK when the cache does not validate, and add a smoke test that deletes the
   cache and starts the application.
6. Training needs a display. **Verify** how `./og package` runs it unattended on a Mac and
   whether the headless JavaFX platform is sufficient for a meaningful cache.

## 4. Startup budget

Measured, not assumed. M0-T03 records the baseline on the reference machine (cold start to
first rendered frame, three conditions: plain JVM, runtime image, runtime image with cache)
and M9 sets the final target. **Provisional** target: first frame under one second with the
cache on Apple Silicon. The application also starts with an empty window immediately and
loads the workspace in the background (`ARCHITECTURE.md` §6).

## 5. macOS specifics

- Bundle identifier, name and icon from build properties (DEC-020).
- Signing: ad hoc for local use; Developer ID and notarisation only if the application is
  distributed. Signing happens after the cache is added, since the cache is part of the
  bundle.
- Entitlements: none beyond what the JVM needs. The application is not sandboxed in v1; it
  reads and writes the directories the user configures.
- System integration through JavaFX: system menu bar, appearance, file dialogs.
- From M0-T02: the launcher needs `--enable-native-access=javafx.graphics`; run from Gradle,
  the application menu is named "java", so M0-T03 checks that the packaged application
  shows its own name there; Metal is the default renderer of JavaFX 27 on macOS.
- Apple Silicon only in v1 (DEC-003).

## 6. Versioning and updates

Semantic version from the Gradle project. No automatic update in v1; the installer replaces
the application. The application data directory format is versioned (`state.toml`,
journal segments) and migrated forward only, never the Org files.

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
