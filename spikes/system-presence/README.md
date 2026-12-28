# System presence spike (M0-T12, DEC-033)

Prototypes of a menu-bar item, system notifications and a global shortcut for a packaged JavaFX
application on macOS. They are not part of the build: `./og check` does not compile them.

**The programs appear on the screen.** Only the owner starts them (`AGENTS.md` §2 rule 8).
`run.sh build` shows nothing; every other command prints what will appear and starts nothing
without `--i-am-at-the-screen`. The programs themselves refuse to start without it too. These two
refusals were read in the code, never run.

The spike was stopped before its end, on 2026-12-28, by that rule. Each statement below has a
status:

- **[seen]** observed before the stop, on macOS 27.0.1, Apple Silicon, Homebrew JDK 25.0.5.1,
  JavaFX 27.0.1.1. Nobody looked at the screen: the statement rests on what the program printed.
- **[static]** read from files that were built and not started, or from compiled classes.
- **[doc]** from documentation; the page is given.
- **[open]** not verified.

After the stop, `run.sh` gained its confirmation, the two-process test of the shortcut was removed,
and the test for "inside a bundle" was corrected. These versions were compiled and packaged, never
started.

## Findings

### 1. Menu-bar item: `NSStatusItem` and `NSMenu` through the FFM API (recommended)

- **[seen]** In the packaged application the item has its button, image and window, and the menu
  its three entries:

  ```
  javafx thread: main thread=true finished launching=true
  item: button=true image=true visible=true window=true
  item: frame=[2051.0, 1660.0, 32.0, 33.0] screen=[0.0, 0.0, 3008.0, 1692.0] occlusion=8194
  item: menu[1]=Quick capture... enabled=true
  quick capture asked by menu
  ```

  The last line follows `performActionForItemAtIndex:`, not a mouse click. The JavaFX application
  thread is the main thread, so AppKit is called from it directly.
- **[open]** That a person sees the item and that a click opens the menu. Whether the capture window
  comes in front of another application: after `activateIgnoringOtherApps:` the program was active
  in the run ended by Quit, and not active in the other complete runs that were read.
- By design, not tried: the menu is rebuilt when the data changes. Filling it at the moment it opens
  would need Java to run inside a call-back, which the technique below does not give.
- A popover is not prototyped. The frame of the item is known, so a small JavaFX window could be
  placed under it [open].

Alternatives:

- `java.awt.SystemTray`. **[seen]** It works beside JavaFX (`supported=true`, `icons=1`). But when
  the icon is not removed, closing the window does not end the process: it was still there at the
  20 s limit (exit status 3); with the icon removed it ended (status 0). It starts AWT and loads
  `libawt`, `libawt_lwawt` and `libfontmanager`. **[static]** `libfontmanager` is one of the
  libraries that the Homebrew JDK links to `/opt/homebrew`. It offers no global shortcut, and its
  notifications use a deprecated interface (below). It needs no native access, and is the fallback.
- Libraries: none qualifies, see below.

### 2. Notifications: `UNUserNotificationCenter` through the FFM API (recommended, unproven)

- **[seen]** In the ad hoc signed bundle the centre is available, the delegate is accepted before the
  application has finished launching, and the settings call-back answers:

  ```
  notifications: delegate set, finished launching=false
  notifications: delegate installed=true methods=true
  notifications: response synthetic
  notifications: completion block called
  notifications: presentation options=banner, sound
  notifications: authorization status=0 (not determined) alert setting=0
  ```

  The "response" is a call of our own delegate with a stand-in object, not a click.
- **[open]** Everything after that: the permission question was never asked, no notification was
  posted, no click was received. Whether macOS grants the permission to an ad hoc signed
  application, and whether the grant survives a rebuild (the signature changes each time), is
  unknown. The capability must not be planned as established before the checklist below is done.
- **[seen]** Outside an application bundle, `currentNotificationCenter` raises an Objective-C
  exception that ends the JVM (`bundleProxyForCurrentProcess is nil`, exit status 134). The bundle
  identifier does not tell: `bin/java` has its own, `net.java.openjdk.java`. The program now tests
  that the bundle path ends in `.app` [open: not run since]. It follows that `./og run`, which has no
  bundle, cannot have notifications.
- **[doc]** The delegate must be set before the application finishes launching
  ([UNUserNotificationCenterDelegate](https://developer.apple.com/documentation/usernotifications/unusernotificationcenterdelegate)).
  The delegate is therefore set before `Platform.startup`, on the thread of `main`, which is not the
  main thread of AppKit **[seen]**. After the first frame launching has finished **[seen]**; whether
  the runnable given to `Platform.startup` would still be in time was not checked **[open]**.
- **[doc]** The first request shows the question, later ones do not; the answer may arrive on a
  background thread; the person can change it at any time in the system settings
  ([requestAuthorization](https://developer.apple.com/documentation/usernotifications/unusernotificationcenter/requestauthorization(options:completionhandler:))).

Alternatives: `java.awt.TrayIcon.displayMessage` goes through `NSUserNotificationCenter`
**[static]** (strings of `libawt_lwawt.dylib`), deprecated since macOS 11 **[doc]**
(`NSUserNotification.h` of the SDK). It was not called.

### 3. Global shortcut: Carbon `RegisterEventHotKey` through the FFM API (recommended)

- **[seen]** Handler and registration are accepted, and an event sent to our own process reaches Java:

  ```
  hot key: handler status=0 installed=true
  hot key: control-option-command-O status=0 ref=true
  hot key: synthetic event created=0 handled=0
  quick capture asked by hot key
  hot key: unregister=0 handler removed=0
  ```

- **[open]** That a real key press arrives while another application is in front. That macOS shows no
  permission question: the program asks for none, but nobody was watching.
- **[doc]** An error for a key already in use comes only when both programs register it as exclusive
  (`CarbonEvents.h`). orgami therefore cannot tell the user that a shortcut is taken. **[seen]** A
  second process got status 0 while the first held the key; the first was not exclusive, so this
  test proved nothing about the release of the key and was removed.
- **[doc]** An Apple engineer prefers this function to the other ways but does not recommend it,
  because it belongs to Carbon, and recommends an event tap
  ([forum thread 735223](https://developer.apple.com/forums/thread/735223)). An event tap needs the
  Input Monitoring permission (same page), out of proportion for one shortcut. The risk is accepted
  with open eyes: the shortcut is optional.
- **[doc]** The function takes a virtual key code (`CarbonEvents.h`), a position on the keyboard and
  not a letter. A preference that names a letter must be
  translated with the current keyboard layout; not prototyped.

### Life cycle

**[seen]** With the item and the shortcut in place, `performClose:` on the window ended the process by
itself (status 0), with and without removing them first; so did `terminate:`, the action of Quit,
after which the window's close handler still ran. No process was left. The item and the key belong to the process, so
they should go with it, also after a crash; that they did was not checked [open]. The process ends
only when every JavaFX window is closed: the prototype closes the capture window together with the
main one, and orgami must do the same.

A notification already delivered may stay in Notification Center after orgami quits, and a click on
it may start orgami [open]. The prototype removes its notifications when the window closes.

### Call-backs without a look-up (rule A3)

No Java method is looked up. Each call-back is native code assembled with method-handle combinators:
it appends the object received to an `NSMutableArray` under a lock and signals a semaphore; a daemon
thread waits, and passes the object to Java on the JavaFX thread (`Callbacks.java`). Delegate
classes are made with `objc_allocateClassPair` and `class_addMethod`; blocks are 32-byte structures
built by hand. **[seen]** It worked for menu actions, the hot key, delegate methods with completion
blocks, and the settings block. **[static]** The compiled classes contain no reference to
`java.lang.reflect`, to a look-up of `MethodHandles.Lookup`, to `MethodHandleProxies` or to the
reflective methods of `Class` (searched with `javap`, not with the rules of `checks`). The spike
compiles with `-Xlint:all -Werror`; `ObjC`, `Callbacks` and `HotKey` carry
`@SuppressWarnings("restricted")`.

Consequence: Java never computes an answer while the system waits. The answers needed here are
constants. An Objective-C exception in a native call ends the JVM, so each call is guarded before.

The prototype supports Apple Silicon only, one shortcut, and never frees its stubs.

### Libraries

None qualifies. Read from Maven Central on 2026-12-28; none was run.

| Library | Version, date | Why not |
|---|---|---|
| `eu.hansolo:trayfx` | 25.0.3, 2026-06-15, Apache-2.0 | The nearest: uses the FFM API, but on top of AWT, with `Field.setAccessible` and `Lookup` look-ups; needs `javafx.swing`; notifications through a bundled helper application or `osascript`. Jar inspected, SHA-256 `22631960…9be18a6` as on Maven Central |
| `FXTrayIcon` | 4.2.3, 2025-06-10, MIT | Wraps the AWT tray; needs `javafx.swing` |
| `com.dorkbox:SystemTray`, `Notify` | 4.4, 2023; 4.5, 2023 | SystemTray: JNA. Notify: a tree of further dorkbox libraries; not examined further |
| `jnativehook` | 2.2.2, 2022-03-18, (L)GPL-3.0 | JNI; listens to the whole keyboard through an event tap |
| `jkeymaster` | 1.3, 2020-07-08 | JNA |
| `io.github.dogla:hotkeys` | 1.0.0, 2022-12-27 | JNA |
| `nucleus.global-hotkey`, `nucleus.notification-macos` | 3.1.0-dev, 2026-12-27; 1.15.11, 2026-06-24, MIT | Bring their own native libraries (`.dylib` in the jars) and the Kotlin library |
| `composenativetray` | 1.3.3, 2026-06-19, MIT | Needs the Kotlin library; its mechanism was not examined |

JavaFX 27.0.1.1 has no tray or notification class **[static]**; the request for one,
[JDK-8090475](https://bugs.openjdk.org/browse/JDK-8090475), is unresolved **[doc]**.

## Runtime image, signing

| | Window only | FFM (all three) | AWT (item only) |
|---|---|---|---|
| Extra JDK modules **[static]** | – | none | none: JavaFX already needs `java.desktop` |
| Runtime, KB **[static]** | 92 376 | 92 432 | 92 380 |
| Application without cache, KB **[static]** | 92 972 | 93 028 | 92 976 |
| AOT cache, KB **[seen]** | 22 896 | 28 000 | 26 784 |
| First frame, one start each, ms **[seen]** | 345 | 454 | 360 |

The first-frame figures are single starts, not a measurement: the planned one was interrupted after
its first round (352, 451, 408, then 375 for the window only). In the FFM variant 69 to 86 ms were
spent before `Platform.startup`, to load the frameworks and set the delegate, and 16 to 23 ms after
the first frame. The caches were accepted by the runs (no `[aot]` message). The FFM variant used
about 36 MB more memory than the window alone and three more threads (one sample each).

- **Native access [static]**: `--enable-native-access=javafx.graphics,<module of the binding>`.
  **[seen]** Without it JDK 25 prints a warning and goes on; the warning says that a later JDK will
  refuse.
- **`Info.plist`**: a bundle identifier, for the notifications. **[seen]** The item, the shortcut and
  the settings call-back worked with the file `jpackage` writes, unchanged. **[open]** That posting a
  notification needs no other key; none was found in the pages read. `LSUIElement`, which hides the
  Dock icon, is not used.
- **Ad hoc signature [static]**: valid, no hardened runtime, no entitlement.
- **Hardened runtime**, needed for notarisation **[doc]**
  ([Hardened Runtime](https://developer.apple.com/documentation/security/hardened-runtime)):
  the JVM needs
  [allow-jit](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.cs.allow-jit);
  [disable-library-validation](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.cs.disable-library-validation)
  is for libraries of another team, so not if one Developer ID signs everything. No entitlement for
  these three capabilities is in Apple's list there. **[seen]** Signed ad hoc with the hardened
  runtime and `allow-jit`, `allow-unsigned-executable-memory` and `disable-library-validation`
  (signature inspected afterwards), all call-backs worked and the window closed; the exit status was
  lost. Three smaller sets were tried too, but their output was lost: **[open]**, see
  `run.sh hardened`. `jpackage` by default also asks for the debugger, `dyld` variables and the
  microphone **[static]**: an own entitlements file is better.

## Checklist for the owner

Preparation (shows nothing, about a minute; the Gradle cache must hold JavaFX, as after
`./og check`):

```
mkdir -p /tmp/presence
spikes/system-presence/run.sh build /tmp/presence
```

Two minutes at the screen. Be ready to answer the macOS question:

```
spikes/system-presence/run.sh request-permission /tmp/presence --i-am-at-the-screen
```

1. A window opens, then by itself a small "Quick capture" window (the program tests itself at each
   start; close it). A calendar icon is in the menu bar.
2. macOS asks whether "presence-native" may send notifications. Allow within about 20 seconds. Was
   the question shown?
3. A second later a banner "Sample reminder" appears. It ends by itself after 30 seconds: the icon is
   gone. The terminal shows `answer granted=…` and `request added, error=…`.

```
spikes/system-presence/run.sh manual /tmp/presence --i-am-at-the-screen
```

4. Click the calendar icon: three entries, the first one grey. Choose "Quick capture...": the small
   window opens. Close it.
5. Go to another application and press control-option-command-O: the small window comes to the front.
   Did macOS ask for any permission?
6. Choose "Notify in 5 seconds" in the menu, go to another application, click the banner: the main
   window comes to the front, and the terminal shows `response note-1
   com.apple.UNNotificationDefaultActionIdentifier`.
7. Close the main window with its red button: the terminal gets its prompt back, the icon is gone,
   and control-option-command-O does nothing.

Optional; the windows come and go by themselves:

```
spikes/system-presence/run.sh train    /tmp/presence --i-am-at-the-screen   # before measure
spikes/system-presence/run.sh check    /tmp/presence --i-am-at-the-screen
spikes/system-presence/run.sh hardened /tmp/presence --i-am-at-the-screen
spikes/system-presence/run.sh measure  /tmp/presence --i-am-at-the-screen
```

Afterwards: delete `/tmp/presence`. "presence-native" may stay in the notification settings of
macOS.
