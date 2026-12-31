# orgami

orgami is a general-purpose desktop Org system: calendar, tasks and notes on top of a
directory of Emacs Org-mode files. The files stay plain `.org` files, edited by Emacs and by
orgami side by side. The window has three tabs at first: the journal of a day, the agenda and a wiki of the
notes. [Other layouts and colours](docs/using.md#layouts) are a preference, and so is
[most of the rest](docs/using.md#preferences).

This is version 1.1.0, for macOS on Apple Silicon. [`CHANGELOG.md`](CHANGELOG.md) says what it does,
what it does not do yet, and its known limits. The documentation for its users is in
[`docs/`](docs/README.md). This page is for those who build it.

## Prerequisites

JDK 25, installed where Gradle can find it (`JAVA_HOME`, `PATH`, or a standard location of the
system). The build never downloads a JDK. Gradle itself comes with the wrapper.

## Commands

| Command | Effect |
|---|---|
| `./og check` | format check, compile all modules with `-Werror`, unit tests |
| `./og test [:module]` | tests of all modules or one, for example `./og test :store` |
| `./og oracle [--update]` | compare the expectations of `oracle/` with what Emacs writes, see [`oracle/README.md`](oracle/README.md) |
| `./og fuzz [--minutes N] [--seed S] [--target T]` | round-trip fuzzing of the parser (`parser`, `inline`, `timestamp`, `diary`, `codec`, `all`), or with `--target operations` the operations on generated files through the gate (not in `all`); prints the seed, never the input |
| `./og bench` | performance benchmarks |
| `./og corpus <dir>` | read-only report on a directory of Org files: integrity, and counts of what the engine finds; never content |
| `./og run [args]` | run the application |
| `./og package` | build the macOS application image `app/build/package/orgami.app`, train its AOT cache on the screen and show it with and without that cache; on Linux, see [below](#linux-and-windows) |
| `./og package link` | build that image without its AOT cache and check it without starting anything |
| `./og package dmg` | build that image and its AOT cache without showing anything, then its installer `app/build/package/orgami-<version>.dmg` |
| `./og package measure [runs]` | time to the first frame, time to the loaded workspace and memory, of the image of the last `./og package` and of the plain JVM, 10 runs per condition by default |
| `./og dist` | build the application without showing anything and put it in `dist/orgami.app`, ready for a double click; a new run replaces it |
| `./og format` | apply the formatter to all Java sources |
| `./og hooks install` | install the pre-push hook |

On Windows, `og.cmd` has `og check`, `og test [:module]`, `og format`, `og run [options]` and
`og package [link]`, which start the same Gradle tasks. The other commands need the shell of Git for
Windows: `./og fuzz` in Git Bash. The oracle is not made for Windows.

### Options of `./og run`

| Option | Effect |
|---|---|
| `--smoke` | show the window, print one line about the first rendered frame, exit (0 on success) |
| `--smoke --area <directory>` | the run that `./og package measure` makes: open the workspace of the directory, print one line about the first rendered frame and one about the loaded workspace (counts and times, never content), exit once the standard input ends. Everything is read and written in the directory, which the build prepares |
| `--aot-training <directory>` | the run that the packaging commands make to train the AOT cache: show each main view once, rehearse one change, exit. Everything is read and written in the directory, which the build prepares |
| `--stage=extended` | header bar in the title bar (default; standard title bar where unsupported) |
| `--stage=decorated` | standard title bar |
| `--layout NAME` | start in the layout `journal`, `panes`, `focus`, `planner` or `strip`, whatever the preferences say |

### Packaging

On macOS, `./og package` writes only under `app/build/package`. It opens the
application window briefly five times (once to train the cache, then twice with it and twice without
it), so it needs a logged-in session; the screen may be locked. The image is signed ad hoc, for this machine:
with a JDK from Homebrew, some of its libraries still refer to Homebrew packages.

`./og dist` and `./og package dmg` show nothing, no window and no Dock icon, and need no display: they
train the cache and start the application, with and without it, on the headless platform of JavaFX
only. `./og package` and `./og package measure` are the only packaging commands that use the screen.
A cache trained off the screen lacks the classes of Metal and of the windows of macOS. To train it on
the screen, use `./og package`, or `./og package dmg -Porgami.training=screen`, which then opens the
window once.

What the bundle says of itself comes from `gradle.properties`: `version`, `orgami.bundleId`,
`orgami.copyright` and `orgami.minimumSystemVersion`. The icon of each system is in
[`app/packaging/icons/`](app/packaging/icons/README.md). `app/packaging/legal/` holds the notices
of the libraries, which `./og package link` compares with the jars that are linked.

A distribution needs three more properties, on the command line of `./og package dmg` or in
`~/.gradle/gradle.properties`, never in the repository. Without them nothing reads the keychain or
uses the network.

| Property | Value |
|---|---|
| `orgami.packagingJdk` | home of a JDK 25 whose libraries refer to nothing outside it |
| `orgami.signing.identity` | name of a "Developer ID Application" certificate in the keychain |
| `orgami.signing.notaryProfile` | profile stored with `xcrun notarytool store-credentials` |

For representative figures from `./og package measure`, keep the display on and the machine idle.
The output says whether the display was active. Each run is a new process; the files are already in
the file cache. With 10 runs the command opens a window 66 times, for some eight minutes, on two
workspaces that the build makes under `app/build/measure`: a generated one of 200 files and
200,000 lines, and a small sample.
It never opens your files or your preferences. Its table is in the form of `plan/PACKAGING.md` §4.

#### Linux and Windows

`./og package` on Linux and `og package` on Windows build the application for the system they run on
and put it in an archive, `app/build/package/orgami-<version>-linux-x64.tar.gz` or
`orgami-<version>-windows-x64.zip`. It holds the Java runtime and needs no JDK. Before that, they
check what the image holds and start it on the headless platform of JavaFX, on the demonstration
file: no window is shown. With `link`, nothing is packed or started. There is no signature and no AOT
cache yet.

`./gradlew :app:packageInstaller` then makes the packages of the system, also in `app/build/package`: a
`.deb` and an `.rpm` on Linux, which needs `dpkg-deb`, `fakeroot` and `rpmbuild`; an `.msi` on Windows,
which needs the WiX Toolset, 3 or later. Each is taken apart, checked and started without a window
before it is kept; nothing is installed. A `.deb` asks for the packages of the system on which it was
made. On macOS the task refuses.

The workflow `systems.yml` does the same on both systems when it is started with the box "Also build
the application and its installers" checked, and keeps the archives and the installers for 7 days.

## Pre-push hook

`./og check` is the gate; nothing hosted runs by itself. The workflow `.github/workflows/systems.yml`
makes the same checks on Linux and on Windows, and starts by hand only. Run `./og hooks install` once per clone. Git
then runs `.githooks/pre-push` before each push and blocks the push when the check fails. The
hook checks the working tree, not the commits being pushed.

## UI tests

The tests of `app` that show windows run on the headless platform of JavaFX: nothing appears on the
screen and no display is needed. Start them with Gradle (`./og test :app`), which selects that
platform. New UI tests use `orgami.app.testing.HeadlessFx`, whose documentation lists the limits.

## Fixtures

Test data lives in [`fixtures/`](fixtures/README.md) and is on the test class path of every
module. Only the anonymised demo file and synthetic files are allowed. `./og check` fails when an
Org file, or an Emacs backup of one, appears anywhere else than `fixtures/`, `plan/examples/` or
`oracle/cases/`, even if git ignores it.

## Changing a dependency

Versions are pinned in `gradle/libs.versions.toml`, locked in the `*.lockfile` files and
verified by checksum. After an approved change (`plan/DEPENDENCIES.md`), regenerate both, with
an empty Gradle home so that no artifact is missed. The `dependencies` tasks resolve the
configurations that `check` does not; without them their lock state is lost:

```
GRADLE_USER_HOME=$(mktemp -d) ./gradlew check :dependencies :org-core:dependencies \
  :store:dependencies :engine:dependencies :app:dependencies :cli:dependencies \
  :oracle:dependencies :checks:dependencies \
  --rerun-tasks --write-locks --write-verification-metadata sha256
```

Review the diff of `gradle/verification-metadata.xml`.

JavaFX has one jar per platform, selected by a classifier from the host in `app/build.gradle.kts`.
Lock files record no classifier, so they are the same on every host. Checksums are per file: the
command above also records the jars of the other platforms, through the configuration
`javafxAllPlatforms`, whatever host it runs on. After a JavaFX change, each of the three modules
must have a jar in the metadata for each of `mac-aarch64`, `mac`, `linux`, `linux-aarch64` and `win`. To support another
platform, add its classifier to `javafxPlatforms` and its host to `hostPlatform`.

## Working on the project

Read [`AGENTS.md`](AGENTS.md), then [`plan/PLAN.md`](plan/PLAN.md).
