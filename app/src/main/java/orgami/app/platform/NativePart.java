package orgami.app.platform;

/** A part of the application that calls native code, each with a trial of its own. */
public enum NativePart {
  MENU_BAR_ITEM("menu-bar-item"),
  CAPTURE_SHORTCUT("capture-shortcut"),
  SYSTEM_CALENDAR("system-calendar");

  private final String word;

  NativePart(String word) {
    this.word = word;
  }

  /** Returns its name in the files of the application. */
  String word() {
    return word;
  }
}
