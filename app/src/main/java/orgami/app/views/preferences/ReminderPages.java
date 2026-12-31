package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;
import java.util.stream.Stream;
import orgami.app.platform.SystemPresence.Place;
import orgami.engine.preferences.MenuBarPreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceWord;
import orgami.engine.preferences.ReminderPreferences;

/**
 * Reminders: the table {@code [[reminder]]}, and the tables {@code [notifications]} and {@code
 * [menu_bar]}, with the keys of {@code [ui]} on the same and on the shortcut that works in any
 * application.
 */
final class ReminderPages {
  private ReminderPages() {}

  static List<Page> pages() {
    return List.of(rules(), notifications(), menuBar());
  }

  private static Page rules() {
    return Page.of(
        Category.REMINDERS,
        "reminders/rules",
        Block.of(
            "rules",
            ItemList.Kind.of(
                "reminder",
                "reminder",
                (item, _) -> text(item, "query"),
                _ -> table("query", "sched:any or dead:any"),
                Field.text("reminder.query", "").asRequired(),
                Field.words("reminder.before", List.of()),
                Field.flag("reminder.whole_days", true),
                Field.text("reminder.all_day_at", "09:00"),
                checks("reminder.dates", "reminder-date", ReminderPreferences.DateKind.values()))));
  }

  private static Page notifications() {
    var defaults = NONE.notifications();
    return Page.of(
        Category.REMINDERS,
        "reminders/notifications",
        Block.of(
            "system",
            Part.fields(
                Field.flag("ui.notifications", NONE.ui().notifications())
                    .fitting((field, host) ->
                        switch (host.place()) {
                          case MENU_BAR -> field;
                          case TRAY -> field.withHint("hint-tray");
                          case NONE -> field.withHint("hint-none");
                        })),
            Part.other(context -> new StateLine(context.notifications())),
            Part.fields(
                Field.flag("notifications.show_title", defaults.showTitle()),
                Field.flag("notifications.sound", defaults.sound())
                    // Elsewhere a notification has no say in it.
                    .fitting((field, host) ->
                        host.place() == Place.MENU_BAR
                            ? field
                            : field.withHint("hint-none").asUnavailable()),
                Field.whole("notifications.most_at_once", defaults.mostAtOnce()))),
        Block.of(
            "window",
            Field.flag("notifications.banner", defaults.banner()),
            Field.whole("notifications.missed_days", defaults.missedDays()),
            Field.words("notifications.snooze", List.of())),
        Block.of("quiet", Field.text("notifications.quiet_hours", "")));
  }

  /** All of the words are the default. */
  private static Field checks(String id, String set, PreferenceWord[] words) {
    return Field.of(id, new Field.Checks(set, Field.words(words)), Field.words(words));
  }

  private static Page menuBar() {
    var defaults = NONE.menuBar();
    return Page.of(
        Category.REMINDERS,
        "reminders/menu-bar",
        Block.of(
            "presence",
            Field.flag("ui.menu_bar_item", NONE.ui().menuBarItem())
                .fitting((field, host) ->
                    switch (host.place()) {
                      case MENU_BAR -> field;
                      case TRAY -> field.withName("tray").withHint("hint-tray");
                      case NONE -> field.withHint("hint-none");
                    }),
            Field.text("ui.global_capture_shortcut", "")
                .fitting((field, host) ->
                    host.place().hasShortcut()
                        ? field
                        : field.withHint("hint-none").asUnavailable())),
        Block.of(
            "menu",
            Field.choice("menu_bar.view", "menu-view", List.of(ABSENT), ABSENT)
                .orNamed(ReminderPages::views),
            checks("menu_bar.show", "menu-line", MenuBarPreferences.Line.values()),
            Field.whole("menu_bar.items", defaults.items()),
            Field.whole("menu_bar.title_length", defaults.titleLength())));
  }

  /** The names of the views, and the one that is set even if no view has it. */
  private static List<String> views(Context context) {
    return Stream.concat(
            context.store().items(PreferencePath.of("view")).stream()
                .map(item -> text(item, "name")),
            context.store().value(PreferencePath.of("menu_bar", "view")).stream()
                .map(Object::toString))
        .filter(name -> !name.isEmpty())
        .distinct()
        .toList();
  }
}
