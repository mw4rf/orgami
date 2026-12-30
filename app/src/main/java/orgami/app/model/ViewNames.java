package orgami.app.model;

import java.util.Map;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;

/** Names the views. Those that come with the engine are translated; the user's are as written. */
public final class ViewNames {
  private static final Map<String, String> BUILT_IN =
      Map.of(
          "Today", "view.today",
          "Upcoming", "view.upcoming",
          "Deadlines", "view.deadlines",
          "Stuck Projects", "view.stuck-projects");

  private ViewNames() {}

  public static String of(ViewPreferences view, Preferences preferences, Messages messages) {
    String key = BUILT_IN.get(view.name());
    return key == null || preferences.views().contains(view) ? view.name() : messages.text(key);
  }
}
