package orgami.app.platform;

/** A part of the application that calls the system by native code, its own or that of the JDK. */
public enum NativePart {
  MENU_BAR_ITEM("menu-bar-item"),
  /** The same item in the tray of a system without a menu bar. */
  TRAY("tray"),
  CAPTURE_SHORTCUT("capture-shortcut"),
  SYSTEM_CALENDAR("system-calendar"),
  SYSTEM_REMINDERS("system-reminders"),
  NOTIFICATIONS("notifications"),
  /** The notifications of changes in files. */
  FILE_EVENTS("file-events");

  private final String word;

  NativePart(String word) {
    this.word = word;
  }

  /** Returns its name in the files of the application. */
  String word() {
    return word;
  }
}
