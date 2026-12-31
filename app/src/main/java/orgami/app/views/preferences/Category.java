package orgami.app.views.preferences;

import java.util.Locale;

/** The categories of the window, in the order in which they are shown. */
enum Category {
  FILES,
  APPEARANCE,
  TASKS,
  AGENDA,
  CALENDAR,
  NOTES,
  EDITOR,
  CAPTURE,
  ORG_TEXT,
  REMINDERS,
  SYNC,
  SAFETY,
  WINDOW,
  SHORTCUTS;

  String id() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Returns the key of its title. */
  String titleKey() {
    return "preferences.category." + id();
  }
}
