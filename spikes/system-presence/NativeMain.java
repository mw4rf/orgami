package presence;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;

/** The three capabilities through the Foreign Function and Memory API. */
final class NativeMain implements Presence {
  private Shell shell;
  private Callbacks callbacks;
  private Notifications notifications;
  private StatusItem item;
  private HotKey hotKey;

  public static void main(String[] args) {
    Shell.run(Options.parse(args), new NativeMain());
  }

  @Override
  public void prepare() {
    long before = System.nanoTime();
    callbacks = new Callbacks();
    if (Notifications.available()) {
      // The consumer runs on the JavaFX thread, after start() of the shell.
      notifications = new Notifications(callbacks, this::clicked);
      Shell.log("notifications: delegate set, finished launching=" + finishedLaunching());
    }
    Shell.log("prepare-ms=" + (System.nanoTime() - before) / 1_000_000);
  }

  @Override
  public void install(Shell shell) {
    this.shell = shell;
    Shell.log(
        "javafx thread: main thread=" + mainThread() + " finished launching="
            + finishedLaunching());
    shell.closer = stage -> pressCloseButton();
    shell.quitter = () -> ObjC.run(application(), "terminate:", ObjC.NIL);

    item = new StatusItem(callbacks);
    item.add("Today: 2 entries (sample)", null);
    item.add("Quick capture...", () -> capture("menu"));
    item.add("Notify in 5 seconds", () -> notify("note-1", 5));
    hotKey = new HotKey(callbacks, () -> capture("hot key"));

    Shell.after(1, () -> {
      item.describe();
      item.choose(1);
      hotKey.simulate();
      if (notifications != null) {
        notifications.simulateClick();
        notifications.readStatus(status -> {
          if (shell.options().requestPermission()) {
            requestPermission();
          }
        });
      }
    });
  }

  private void requestPermission() {
    Shell.log("notifications: permission requested");
    notifications.requestPermission(granted -> {
      notify("note-1", 1);
      Shell.after(3, () -> notifications.readStatus(status -> {}));
    });
  }

  private void notify(String identifier, double seconds) {
    if (notifications == null) {
      Shell.log("notifications: unavailable");
      return;
    }
    notifications.post(identifier, "orgami", "Sample reminder", seconds);
  }

  private void clicked(String response) {
    Shell.log("notifications: response " + response);
    ObjC.run(application(), "activateIgnoringOtherApps:", true);
    shell.showMain("notification");
  }

  private void capture(String origin) {
    ObjC.run(application(), "activateIgnoringOtherApps:", true);
    shell.openCapture(origin);
    Shell.after(0.5, () -> Shell.log("active=" + ObjC.flag(application(), "isActive")));
  }

  @Override
  public void uninstall() {
    item.remove();
    hotKey.remove();
    if (notifications != null) {
      notifications.remove();
    }
  }

  private static MemorySegment application() {
    return ObjC.send(ObjC.classNamed("NSApplication"), "sharedApplication");
  }

  private static void pressCloseButton() {
    MemorySegment windows = ObjC.send(application(), "windows");
    long count = ObjC.number(windows, "count");
    for (long i = 0; i < count; i++) {
      MemorySegment window = ObjC.send(windows, "objectAtIndex:", i);
      if (ObjC.text(ObjC.send(window, "title")).equals(Shell.TITLE)) {
        Shell.log("close button pressed");
        ObjC.run(window, "performClose:", ObjC.NIL);
        return;
      }
    }
    Shell.log("window not found");
  }

  private static boolean finishedLaunching() {
    return ObjC.flag(
        ObjC.send(ObjC.classNamed("NSRunningApplication"), "currentApplication"),
        "isFinishedLaunching");
  }

  private static boolean mainThread() {
    try {
      return (int) ObjC.system("pthread_main_np", FunctionDescriptor.of(JAVA_INT)).invokeExact()
          != 0;
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
  }
}
