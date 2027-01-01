# PACKAGING — Runtime, installer, startup

Decision: DEC-002. The application is delivered as a native application bundle containing its
own Java runtime and an ahead-of-time (AOT) cache. No JDK is required on the user's machine.

Facts in this document were checked on 2026-12-28. The **Verify** items of §2 and §3 were settled by
the packaging spike (M0-T03); M9 finalises the pipeline. The pipeline is in
`app/packaging/packaging.gradle.kts`, run by `./og package` and `./og dist`. Since DEC-047
`./og dist` and `./og package dmg` show nothing: only `./og package` and `./og package
measure` use the screen.

## 1. Pipeline

```
compile -> jars
        -> jlink        custom runtime image (JDK modules + JavaFX modules)
        -> jpackage     app image  (orgami.app on macOS)
        -> AOT training run inside the app image, with its own runtime
        -> AOT cache written into the app image; launcher option added
        -> sign
        -> hdiutil create           installer (.dmg on macOS), ./og package dmg
        -> notarise (only for distribution outside the owner's machines)
```

Everything is driven by Gradle tasks that call the JDK tools of the toolchain. A packaging
plugin is used only if recorded as a dependency (`DEPENDENCIES.md`); plain `Exec` tasks are
the default.

`./og package link` (M0-T15) runs the pipeline up to `jpackage` and stops: the Gradle task
`linkImage` builds the image, `packageLink` checks it without starting it (modules of the
runtime, main class in the image, JavaFX native libraries, launcher file and its
configuration) and signs it ad hoc. The AOT training run and the cache belong to `appImage`,
the starts on the screen to `packageApp`, which only `./og package` runs. After
`link` the image has no AOT cache. Since M9-T01 `link` also compares `Info.plist`, the
launcher options, the exact list of modules, the legal notices and the minimum system
version with what the build expects, and refuses classes of tests or prototypes and any
file of `fixtures/` or `plan/examples/`. Agents use `link` to prove that the application still
links.

Off the screen (DEC-047): `checkImageStart` starts the linked image without a cache, its JVM
then its launcher; `appImage` trains the cache through the launcher and signs; `checkAppImage`
starts the launcher again and fails if the JVM refuses the cache. All three run on the
headless JavaFX platform, on the demonstration file, in a directory of the build; none shows
a window or a Dock icon, none needs a display. `./og dist` and `./og package dmg` end with
them. `./og package` trains on the screen instead (`-Porgami.training=screen`, which `./og
package dmg` also takes) and then starts the application on the screen with and without the
cache (`packageApp`).

`./og dist` (M0-T14) is not a second pipeline: it takes the finished, signed image, copies it
with `ditto` (links, extended attributes and dates kept), checks the signature of the copy,
and renames it into `dist/orgami.app` at the repository root, a directory that Git ignores.
The previous bundle is set aside first and deleted only after the new one has passed its
signature check and started from `dist/`, off the screen and with its cache accepted;
otherwise it is put back. Only that
one bundle is ever moved or deleted, and links are never followed. The bundle has the limits
of §2: on a machine without the packaging JDK's libraries it is not self-contained.

**The second launcher (M15-T03).** The image has a second launcher, `orgami-askpass`
(`jpackage --add-launcher`), beside the first: ssh and git start it to ask a passphrase or
a confirmation, and it passes the question to the window of orgami through a socket of the
user's own. Its main class is `orgami.engine.askpass.Main`, which needs `java.base` alone:
no window, no Dock icon, no JavaFX. The packaging rules check both launchers. Verified on
macOS (it asks after 0.06 s and is not listed by the system as an application while it
waits); on Windows and Linux the second launcher, sockets of the Unix kind on Windows and
the single shortcut of the installer are still to verify (§7). A build that is not
packaged uses a script of the build in the data directory instead.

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
- Since M16-T03 the image also holds `java.net.http` (calendars by address), found by
  `jdeps` because `orgami.engine` requires it. The image check compares the modules with
  what `jdeps` reports, so it has no list to extend.
- **Open (owner, before any distribution)**: the JDK used for packaging. The Homebrew JDK
  links four of its libraries (`libfontmanager`, `libjavajpeg`, `liblcms`,
  `libsplashscreen`) against Homebrew libraries under `/opt/homebrew`, so an image built
  with it is not self-contained and is for local use only. Distribution needs a vendor
  JDK 25 build without such dependencies. `orgami.packagingJdk` names the JDK that is
  packaged; with a signing identity the build refuses an image whose libraries refer to
  anything outside it.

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
   (`--aot-training <directory>`), which loads `examples/demo.org`, shows each main view once
   (list, week, month, inspector, editor), performs one dry-run operation, and exits. It
   writes nothing outside a temporary directory. As built (M9-T02): the build prepares
   `data/preferences.toml` and `home/org/` in the directory (the demonstration file and a
   file with dates around today). The preferences name the folder `~/org`, and `~` is
   `<directory>/home`; data, workspace and home are resolved from this directory only
   (`AotTraining.Area.environment()`), the run fails if any other folder is open, and a
   directory that lacks them is refused. The JVM of the packaged run gets a home that does
   not exist. `./og check` makes the same run on the
   headless platform and fails if the Org files change or if anything is written elsewhere.
3. The training run uses the same JVM options as the launcher (heap, garbage collector).
   It goes through the native launcher with `-XX:AOTCacheOutput` in `JAVA_TOOL_OPTIONS`; the
   `AOTCache` option is added to the launcher afterwards, because the JVM refuses both
   together. The runtime keeps its `bin/java`, which the JVM starts to write the cache. A
   cache is rejected when the garbage collector, compressed pointers, object headers or the
   module options differ from training; a different maximum heap is accepted. The launcher
   fixes the collector (`-XX:+UseG1GC`); the maximum heap is decided with the figures of
   M9-T04 (a very large default heap would turn compressed pointers off and make the JVM
   refuse the cache: not tried).
4. The launcher configuration gets `java-options=-XX:AOTCache=$APPDIR/<name>.aot`.
5. A missing or rejected cache does not prevent startup: with the default
   `-XX:AOTMode=auto` the JVM prints `[aot]` messages on standard output and continues
   without it (M0-T03, JDK 25.0.5.1). Damaged content is detected only with
   `-XX:+VerifySharedSpaces`, which the launcher passes; without it a damaged cache made one
   test start fail. `./og package` starts the application with the cache and without it, and
   fails if either start fails or if the cache is rejected; `./og dist` and `./og package
   dmg` make the same two starts off the screen. Diagnostics: `-Xlog:aot`; strict
   mode for debugging: `-XX:AOTMode=on`.
6. Training on the screen runs unattended in a logged-in session, with the screen locked and
   the display off (M0-T03). A cache trained on the headless JavaFX platform is accepted but
   lacks the Metal and macOS windowing classes. Since DEC-047 it is the cache of `./og dist`
   and of `./og package dmg`, which must show nothing: through the launcher the run takes
   about 5 s. What the start loses with it is not measured (the owner's `./og package
   measure` after `./og package`, then after `./gradlew :app:packageApp`, which trains off
   the screen); `-Porgami.training=screen` trains on the screen.
   Without a logged-in session both ways are untested.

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
`./og package measure` with the display on, and those figures replace the table. As built
(M9-T04): each run is a new process, the conditions alternate, one run of each is discarded;
figures are median (minimum to maximum). First frame: from process start to the first
rendered frame of a start that opens a workspace (the baseline above is an empty window
without a session, and is not comparable). Workspace loaded: from process start to the
rendered first list. Memory: resident size given by `ps -o rss=`, 5 s after that; it
includes pages shared with other processes. The build makes both workspaces: "Generated"
has 200 files and 200,000 lines, "Sample" is that of the training run. The first
start of a newly copied bundle takes about 0.8 s with the cache. M9 sets the final target.
**Provisional** target: first frame under one second with the cache on Apple Silicon. The application also starts with an empty window immediately and
loads the workspace in the background (`ARCHITECTURE.md` §6).

## 5. macOS specifics

- Bundle identifier, name and icon from build properties (DEC-020). As built (M9-T01):
  identifier, copyright and minimum system version are in `gradle.properties`; the icon is
  `app/packaging/icons/orgami.icns` (OFF-02), and the check of the image compares that of the
  bundle with it. `./og run` gives it to the Dock with `-Xdock:icon`. `orgami.signing.identity` and
  `orgami.signing.notaryProfile` are optional and never in the repository; without them the
  build signs ad hoc and uses neither keychain nor network. Entitlements for the hardened
  runtime: `app/packaging/orgami.entitlements`.
- Signing: ad hoc for local use; Developer ID and notarisation only if the application is
  distributed. Signing happens after the cache is added, since the cache is part of the
  bundle: `jpackage` signs the image itself, adding the cache breaks that seal, and the
  build signs the bundle again (M0-T03).
- `jpackage` refuses a version whose first number is 0. The build passes `1.x` and restores
  the real version in `Info.plist` and in the launcher configuration.
- Open at M9-T04: `--strip-debug` removes line numbers from stack traces and saves about
  15 MB; the implementer of M9-T01 recommends keeping the line numbers.
- Entitlements: none beyond what the JVM needs. The application is not sandboxed in v1; it
  reads and writes the directories the user configures.
- System integration through JavaFX: system menu bar, appearance, file dialogs.
- The FSEvents binding (DEC-024, built in W2) needs `java.base` only; `orgami.app` is in
  `--enable-native-access` already. It starts once the window is there, on a thread of its
  own. Not yet checked: the binding in the packaged application, with the AOT cache, under the
  hardened runtime, and across sleep and wake.
- Notifications (W2): `UNUserNotificationCenter` needs the `.app` bundle and its identifier;
  no usage key in Info.plist, no entitlement, no JDK module. Open: whether macOS grants the
  permission to an ad hoc signed application. Windows and Linux use
  `java.awt.TrayIcon.displayMessage`, so no application user model identifier and no D-Bus
  binding.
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

Second wave: `--enable-native-access` also lists `orgami.app` (the bindings of
`orgami.app.platform`). Info.plist has `NSCalendarsFullAccessUsageDescription` (macOS 14 and
later) and `NSCalendarsUsageDescription` (before); the check of the image requires both with
their text and refuses any other usage key. The entitlements add
`com.apple.security.personal-information.calendars`, needed under the hardened runtime.
`Contents/Resources/{en,fr}.lproj/InfoPlist.strings` hold the two calendar sentences; they
are written before the signature and compared by the image check.

M16 (DEC-052): Info.plist gains `NSRemindersFullAccessUsageDescription` and
`NSRemindersUsageDescription` with their sentences in both `lproj` folders, and the image
check requires the four usage keys and refuses any other (M16-T07: built). No
entitlement was added for reminders: Apple documents none, and the owner's first run
with the key on tells whether the hardened runtime wants one. The launcher sets
`java.net.useSystemProxies` (M16-T08), so that the JDK reads the proxies of the system. The runtime image gains
the module `java.net.http` (M16-T03). An application signed ad hoc is another
application for macOS after each build: the system may ask for the permissions again.

## 6. Versioning and updates

Semantic version from the Gradle project. No automatic update in v1; the installer replaces
the application. The application data directory format is versioned (journal segments) and
migrated forward only, never the Org files. `state.toml` has no version: unknown keys are
kept and a wrong value falls back to its default.

## 7. Linux and Windows (DEC-041)

As built in the second wave; the checklist below stays as the list of what a real desktop of
each system has to confirm, and its estimates are those of M9-T10.

- Base: `DataDirectory` follows `%APPDATA%` and `XDG_DATA_HOME`, one directory per system.
  Menus, menu key, default shortcuts and text keys are given by `OperatingSystem` and tested
  by value for the three systems. No default is Control with Alt off macOS. In the editor,
  the keys of Emacs and the few Control keys of Vim go before the window's. Fonts are
  JavaFX's logical ones, with Menlo in a stylesheet read on macOS only. Git is looked for on
  the search path (`git`, `git.exe`), and its process tree is ended on a time-out; on
  Windows that end is hard and may leave `index.lock`. `core.autocrlf` is the user's
  setting: orgami does not change it, and a checkout may rewrite line ends.
- Build: the JavaFX of `mac-aarch64`, `mac`, `linux`, `linux-aarch64` and `win`; `og.cmd`
  for check, test, format, run and package; the workflow `.github/workflows/systems.yml`,
  started by hand only, read-only, without a secret, with its actions pinned by commit. The
  accessibility sizes and contrasts are compared on macOS only.
- Application: `./og package` on Linux and `og package` on Windows build the application for
  their own system: `jlink`, `jpackage --type app-image`, the content check of §1 without
  its macOS part, a headless smoke start of the JVM and then of the launcher, and an archive
  (`tar.gz`, `zip`). `./og package link` stops before the start. The workflow does it on
  both systems with the input `image` and keeps the archives for 7 days. JavaFX's copy of
  the Microsoft C runtime is left out, because the JDK brings its own and `jlink` refuses
  duplicates. Installers: `:app:packageInstaller` makes a `.deb` and an `.rpm` on Linux and a per-user
  `.msi` on Windows from the linked image, with an entry in the menu and no file association.
  Each is taken apart without being installed, checked like the image and started headless
  before it is kept; the workflow does it with the input `image` and keeps them for 7 days
  (green on both systems on 2026-12-30). On macOS the task refuses. The runner has the tools
  (`dpkg-deb`, `fakeroot`, `rpmbuild`; WiX 3.14.1, where `jpackage` 25 takes 3.0 or later).
  The `.deb` names the packages of the system it was made on. `orgami.windowsUpgradeCode` must
  never change. For a finished image `jpackage` 25 ignores `--icon`: the icon goes by
  `--resource-dir`. It is the artwork of the owner, `orgami.png` and `orgami.ico` in
  `app/packaging/icons/` (OFF-02); the windows and the tray have the same images from the
  resources (`AppIcon`), which `AppIconTest` compares with the `.ico`. Not yet seen on a
  desktop of either system. On Linux the legal notices are in `lib/legal`, because `jpackage`
  takes only `bin` and `lib` of a finished image. To do: a real installation, upgrade and
  removal on a desktop of each system; signatures; a maintainer address and a licence in the
  packages (DEC-022); AOT cache off macOS; images for ARM.
- Store: permissions, flushing, file identity, locks and paths are built behind
  `FileOps.posix()` and tested on a simulated file system (SAFETY.md §1); to confirm on
  NTFS and exFAT. Atomic replace: refusal, no retry; to confirm with Emacs, an indexer, an
  antivirus and a cloud client. Junctions are followed like links; placeholders of cloud
  clients are still to try.
- Presence: the item of the tray is built in plain Java (`TrayPresence`, `AwtTray`) and was
  never run. To try per system: icon at each scale, menu, coming to the front, end of the
  process, X11 and Wayland, a desktop without a tray. No global shortcut in plain Java.
  `java.desktop` is required by `orgami.app`.
- Calendar: `calendar.ics` in plain Java on every system; the native calendar is macOS only.


`jpackage` produces `.deb`/`.rpm` and `.msi`/`.exe` from the same pipeline; each system needs
its own build host. Platform services are isolated in `app.platform` (DEC-003).

Checklist (M9-T10; nothing of it is implemented). Estimates are working days for one
implementer with the lead's review, per system where both are named; they assume version 1
on macOS is finished. Items marked **Verify** rest on what the documentation of the tool
says and were not tried.

Platform services (`app.platform` and the bindings):

| Item | What is to do | Estimate |
|---|---|---|
| `DataDirectory` | Linux: the XDG directories (`XDG_CONFIG_HOME` for the preferences, `XDG_DATA_HOME` for backups, `XDG_STATE_HOME` for the journal and the log), today one directory under `~/.local/share`. Windows: `%APPDATA%` and `%LOCALAPPDATA%`. A move of existing data is not needed: no version exists there. | 0.5 |
| `SystemMenu` | A menu bar inside the window: built (OFF-03, DEC-051), in the style of the window or behind one button; `Ctrl` in place of `Cmd` in the default shortcuts and in what the shortcut pane shows; the places of Preferences, About and Quit that each system expects; mnemonics on Windows. | 2 |
| Shortcuts | A table of defaults per system. `Ctrl-Alt` combinations collide with `AltGr` on many keyboards; the Emacs key map of the editor (DEC-032) wants `Ctrl` for itself, which collides with the system's `Ctrl` shortcuts: a decision for the owner. | 2 |
| `FolderChooser`, `SystemLocale` | The JavaFX dialogs are native on both; check the portal dialog under Flatpak-like confinement. First day of the week and 12/24 hours from the system. | 1 |
| File watching | Built (W2). Linux: inotify through `WatchService` (`JavaFolderWatch`), one watch per folder; at the limit `max_user_watches` the root is left to polling and the log says so; no events on network and some FUSE volumes. Windows: polling every 2 seconds alone, by decision (DEC-024). The scan stays the safety net everywhere, and an overflow leads to one. To try: a large tree on Linux. | 0.5 |
| Presence (DEC-033) | Notifications: the `org.freedesktop.Notifications` D-Bus service on Linux; toast notifications on Windows, which need an application user model identifier and a Start-menu shortcut (**Verify**). Menu-bar item: a tray icon on Windows; on Linux the status-notifier protocol, absent from a default GNOME: probably dropped there with a DEC entry. Global shortcut: `RegisterHotKey` on Windows; under Wayland only through the desktop portal (**Verify**). Each needs a native binding with the Foreign Function API, as on macOS. Built (W2): notifications on Windows and Linux through `java.awt.TrayIcon.displayMessage`, at the icon of the tray, so without a D-Bus binding, an application user model identifier or a native call; no global shortcut there. | 6 to 8 |
| Appearance | Light and dark and the accent colour from `Platform.Preferences` (**Verify** on GTK); window decorations; fractional scaling on Windows (125 %, 150 %) and its effect on hairlines, icons and the calendar grid; every snapshot so far was taken with macOS metrics. | 3 |
| Fonts | The interface uses the system font; the editor needs a monospaced one. Fallback for emoji and CJK differs per system; text measured in tests (truncation, column widths, snapshots) depends on it: pin the test fonts or keep one snapshot set per system. | 2 |
| Input methods | IBus and Fcitx under X11 and Wayland, the Windows IME, dead keys: the manual checklist of M8-T01b again, on each system. | 2 |
| Accessibility | Windows: the checklist of M9-T06 with Narrator and NVDA. Linux: JavaFX has no bridge to the accessibility service of the desktop (**Verify** for JavaFX 27); recorded as a limitation if so. | 2 |

File-system semantics to verify again (`store`; every item ends with the fault-injection and
crash tests of `TESTING.md` §6 run on the real file systems: ext4, btrfs and XFS; NTFS and
exFAT):

| Item | What is to do | Estimate |
|---|---|---|
| Permissions | `RealFileOps` needs POSIX permissions: on NTFS the calls throw. The private files (journal, backups, lock) and "the temp file has the target's permissions" need the equivalent with access-control lists, or a stated weaker promise. | 3 |
| Atomic replace (S8) | On Windows a rename over a file fails while another program holds it open without sharing deletion: Emacs, an indexer, an antivirus, a cloud client. Decide between refusing (the present rule: no automatic retry) and a bounded retry; check that readers see the old or the new file and never a missing one. On Linux check the rename and directory flush on each file system. | 4 |
| Flushing (S9) | Linux: `FileChannel.force` is `fsync`; durability of a rename needs the flush of the directory, which the code does. Windows: a directory cannot be opened as a channel, so `forceDirectory` has no equivalent: state what S9 promises there. Drives that lie about flushing: document. | 2 |
| File identity and change detection | `FileStat` uses the file key, which is null on Windows; time stamps have 2 s resolution on exFAT and FAT. Names: NTFS and APFS ignore letter case by default, ext4 does not; no system but macOS folds Unicode composition. Every comparison of paths (workspace membership, the export file, links to files, the Git runner's list) must be reviewed. | 3 |
| Links and placeholders | Symbolic links are refused or resolved by stated rules; Windows adds junctions and the placeholders of cloud clients ("files on demand"), which read as files and download when opened. The questions of M3-T06 (cloud folders) again for OneDrive and Dropbox on Windows. | 2 |
| Locks | `InstanceLock`: file locks are mandatory on Windows and advisory elsewhere; on network volumes neither is reliable. Emacs: its lock `.#name` is a symbolic link on POSIX and a regular file on Windows (**Verify**); `EmacsPolicy` must read both. | 1.5 |
| Paths | Drive letters, UNC paths, backslashes in preferences, the 260-character limit, reserved names (`CON`, `NUL`), names ending in a dot or a blank: the rule for the file name of a note, the export path, `file:` links (Org writes `file:c:/…`), `~`. Built (W2): names of new files follow one rule on every system (`SAFETY.md` §6), and on Windows a new file whose path exceeds 259 characters is refused. Tested by value and on the simulated Windows file system; to confirm on NTFS: a note titled "Con", an archive location that names a device, and a path just below and just above the limit opened in Emacs. | 2 |
| Git runner | Find `git.exe` (Git for Windows), the search path of a program started from the desktop on each system, the credential helpers, ending the whole process tree on a time-out, `core.autocrlf` (which rewrites files on checkout: orgami keeps line endings byte for byte and must say so). | 2 |

Packaging:

| Item | What is to do | Estimate |
|---|---|---|
| Runtime image | The JavaFX artifacts of the system; the macOS bindings left out; the list of `--enable-native-access`. Linux on x86-64 and on AArch64 are two builds. | 1 |
| Linux installer | `.deb` and `.rpm` need `dpkg-deb` and `rpmbuild` on the build host; desktop entry, icon set, dependencies on GTK 3, the oldest glibc to support; X11 and Wayland (**Verify** what JavaFX 27 does under Wayland). No AppImage or Flatpak from `jpackage`. | 3 |
| Windows installer | `.msi` needs the WiX toolset on the build host (**Verify** the version `jpackage` 25 accepts); per-user installation; a stable upgrade identifier; the icon; Authenticode signing, without which SmartScreen warns. | 3 |
| AOT cache | One cache per system, processor and JDK build; the training run works on the headless platform; the cache must be made at build time, since the installed directory is not writable. | 1 per system |
| Budgets | Startup, memory and frame budgets measured again: the renderer is Direct3D on Windows and OpenGL on Linux, software in most virtual machines. | 1 per system |
| Build and tests | `./og` and `oracle/run.sh` are POSIX shell: on Windows they need Git Bash, or the checks get a Gradle-only entry. The oracle need not run on each system: what Emacs writes does not depend on it. `./og check` on a build host of each system before any release (DEC-031: no hosted CI). | 2 |

Sum: about 30 days for Windows and 25 for Linux, of which 10 are common; the file-system
items come first, since they decide whether the safety promises can be kept at all.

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
