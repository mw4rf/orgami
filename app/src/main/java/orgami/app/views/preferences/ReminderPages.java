package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;

/**
 * Reminders: the table {@code [[reminder]]}, and the keys of {@code [ui]} on the notifications, the
 * menu bar and the shortcut that works in any application.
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
                Field.text("reminder.all_day_at", "09:00"))));
  }

  private static Page notifications() {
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
            Part.other(context -> new StateLine(context.notifications()))));
  }

  private static Page menuBar() {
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
                        : field.withHint("hint-none").asUnavailable())));
  }
}
