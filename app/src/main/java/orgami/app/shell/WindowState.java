package orgami.app.shell;

import java.util.Set;
import orgami.app.controls.PaneLayout;

/**
 * What a window remembers. A value; nothing stores it yet ({@code state.toml}, plan/ARCHITECTURE.md
 * §9).
 *
 * @param sidebarGroups the groups of the sidebar that the user has closed, or opened
 */
public record WindowState(
    double width, double height, boolean fullScreen, PaneLayout panes, Set<String> sidebarGroups) {
  public static final double MIN_WIDTH = 640;
  public static final double MIN_HEIGHT = 400;
  public static final WindowState DEFAULT =
      new WindowState(1200, 760, false, PaneLayout.DEFAULT, Set.of());

  public WindowState {
    width = Math.max(width, MIN_WIDTH);
    height = Math.max(height, MIN_HEIGHT);
    sidebarGroups = Set.copyOf(sidebarGroups);
  }
}
