package orgami.engine.view;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.preferences.ViewPreferences;

/** The views of the sidebar (plan/UI.md §4). */
public final class Views {
  /**
   * The views that exist without preferences, written as in a preferences file. Nothing else in the
   * code knows them.
   */
  static final String BUILT_IN =
      """
      [[view]]
      name = "Today"
        [[view.block]]
        agenda = "day"

      [[view]]
      name = "Upcoming"
        [[view.block]]
        agenda = 14
        group_by = "day"

      [[view]]
      name = "Deadlines"
        [[view.block]]
        query = "dead:any and not done"
        group_by = "day"
        sort = ["deadline", "priority"]

      [[view]]
      name = "Stuck Projects"
        [[view.block]]
        query = "stuck"
        sort = ["priority"]
      """;

  private static final List<ViewPreferences> BUILT_IN_VIEWS = readBuiltIn();

  private Views() {}

  /**
   * Returns the built-in views, then those of the preferences. A view of the preferences with the
   * name of a built-in one takes its place.
   */
  public static List<ViewPreferences> of(Preferences preferences) {
    List<ViewPreferences> own = new ArrayList<>(preferences.views());
    List<ViewPreferences> all = new ArrayList<>();
    for (ViewPreferences builtIn : BUILT_IN_VIEWS) {
      List<ViewPreferences> replacing =
          own.stream().filter(view -> view.name().equals(builtIn.name())).toList();
      all.addAll(replacing.isEmpty() ? List.of(builtIn) : replacing);
      own.removeAll(replacing);
    }
    all.addAll(own);
    return List.copyOf(all);
  }

  private static List<ViewPreferences> readBuiltIn() {
    PreferencesResult result = new PreferencesReader().read(BUILT_IN);
    if (!result.problems().isEmpty()) {
      throw new IllegalStateException("built-in views: " + result.problems());
    }
    return result.preferences().views();
  }
}
