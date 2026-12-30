package orgami.app.controls;

/**
 * What the user has chosen for the side panes. A value, so that it can be remembered: the widths of
 * hidden panes are kept, and a window too narrow for a pane does not change it.
 */
public record PaneLayout(
    boolean sidebarShown, double sidebarWidth, boolean inspectorShown, double inspectorWidth) {
  public static final PaneLayout DEFAULT = new PaneLayout(true, 220, true, 280);

  static final double SIDEBAR_MIN = 180;
  static final double SIDEBAR_MAX = 400;
  static final double INSPECTOR_MIN = 220;
  static final double INSPECTOR_MAX = 480;

  /** With one side pane at its smallest, it still fits in the narrowest window. */
  static final double CONTENT_MIN = 400;

  /** What a drawer usually leaves in sight of the content, to show that it is over it. */
  public static final double DRAWER_REST = 48;

  public PaneLayout {
    sidebarWidth = Math.clamp(sidebarWidth, SIDEBAR_MIN, SIDEBAR_MAX);
    inspectorWidth = Math.clamp(inspectorWidth, INSPECTOR_MIN, INSPECTOR_MAX);
  }

  /** The widths in a window; 0 for a pane that is not visible. */
  public record Widths(double sidebar, double content, double inspector) {}

  /**
   * Shares a width. When it is too small the side panes shrink, the inspector first, then the
   * inspector is left out, then the sidebar.
   */
  public Widths in(double total) {
    double sidebar = sidebarShown ? sidebarWidth : 0;
    double inspector = inspectorShown ? inspectorWidth : 0;
    double lacking = CONTENT_MIN - (total - sidebar - inspector);
    if (lacking > 0 && inspectorShown) {
      double less = Math.min(lacking, inspector - INSPECTOR_MIN);
      inspector -= less;
      lacking -= less;
    }
    if (lacking > 0 && sidebarShown) {
      double less = Math.min(lacking, sidebar - SIDEBAR_MIN);
      sidebar -= less;
      lacking -= less;
    }
    if (lacking > 0 && inspectorShown) {
      return new PaneLayout(sidebarShown, sidebarWidth, false, inspectorWidth).in(total);
    }
    if (lacking > 0) {
      sidebar = 0;
    }
    return new Widths(sidebar, total - sidebar - inspector, inspector);
  }

  /**
   * The width of the sidebar as a drawer, over the content.
   *
   * @param rest what it leaves in sight of the content; 0 if it takes the whole width
   */
  double sidebarDrawer(double total, double rest) {
    return drawer(sidebarWidth, total, rest);
  }

  /** The same for the inspector. */
  double inspectorDrawer(double total, double rest) {
    return drawer(inspectorWidth, total, rest);
  }

  private static double drawer(double width, double total, double rest) {
    return rest == 0 ? total : Math.max(0, Math.min(width, total - rest));
  }

  /** Hides the sidebar if a window shows it, else shows it, instead of the inspector if need be. */
  public PaneLayout toggleSidebar(double total) {
    if (in(total).sidebar() > 0) {
      return new PaneLayout(false, sidebarWidth, inspectorShown, inspectorWidth);
    }
    return new PaneLayout(true, sidebarWidth, inspectorShown, inspectorWidth);
  }

  /** Hides the inspector if a window shows it, else shows it, instead of the sidebar if need be. */
  public PaneLayout toggleInspector(double total) {
    if (in(total).inspector() > 0) {
      return new PaneLayout(sidebarShown, sidebarWidth, false, inspectorWidth);
    }
    PaneLayout both = new PaneLayout(sidebarShown, sidebarWidth, true, inspectorWidth);
    return both.in(total).inspector() > 0
        ? both
        : new PaneLayout(false, sidebarWidth, true, inspectorWidth);
  }

  PaneLayout withSidebarWidth(double width) {
    return new PaneLayout(sidebarShown, width, inspectorShown, inspectorWidth);
  }

  PaneLayout withInspectorWidth(double width) {
    return new PaneLayout(sidebarShown, sidebarWidth, inspectorShown, width);
  }
}
