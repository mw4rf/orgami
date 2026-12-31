package orgami.app.views.preferences;

import java.util.Locale;
import orgami.app.theme.Icon;

/** The categories of the window, in the order in which they are shown. */
enum Category {
  FILES(Icon.FOLDER),
  APPEARANCE(Icon.CONTRAST),
  TASKS(Icon.BOX_CHECKED),
  AGENDA(Icon.LIST),
  CALENDAR(Icon.SCHEDULED),
  NOTES(Icon.NOTE),
  EDITOR(Icon.PENCIL),
  CAPTURE(Icon.TRAY),
  ORG_TEXT(Icon.STAR),
  REMINDERS(Icon.BELL),
  SYNC(Icon.SYNC),
  SAFETY(Icon.SHIELD),
  WINDOW(Icon.WINDOW),
  SHORTCUTS(Icon.KEYBOARD);

  private final Icon icon;

  Category(Icon icon) {
    this.icon = icon;
  }

  Icon icon() {
    return icon;
  }

  String id() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Returns the key of its title. */
  String titleKey() {
    return "preferences.category." + id();
  }
}
