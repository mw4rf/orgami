package orgami.app.shell;

import orgami.app.controls.PaneLayout;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.SidebarPreferences;

/**
 * What a layout asks of the window. The parts of the window ask this and never which layout is
 * chosen, so that a function has one place and one look in all those that ask the same.
 *
 * @param sides where the sidebar and the inspector are
 * @param views which kinds of view the header offers
 * @param search where the search field is
 * @param measure the width in pixels of a page of text, in the middle of a larger window; infinite
 *     for no limit
 * @param frame which size and place the window has and remembers
 * @param opening what a window shows when it starts, and when this is asked of it later
 * @param column when the entries are beside the calendar
 * @param head what is above the page
 * @param sidebarEdge the edge where the sidebar is, or from which it comes when it is a drawer
 * @param drawerRest how much of the content a drawer leaves in sight, in pixels
 */
record Arrangement(
    Sides sides,
    Views views,
    SearchPlace search,
    double measure,
    Frame frame,
    Opening opening,
    EntriesColumn column,
    Head head,
    Edge sidebarEdge,
    double drawerRest) {
  enum Sides {
    /** Beside the content. */
    DOCKED,
    /** Over the content, when they are asked for. */
    DRAWERS
  }

  enum Head {
    /** The header, with the title, the views and the search field. */
    HEADER,
    /**
     * The bar of the tabs, and under it the title of the page. The line under the page then says
     * which file the page shows, and whether its text is saved.
     */
    TABS
  }

  enum Edge {
    LEFT,
    RIGHT
  }

  enum Views {
    ALL,
    /** The periods on which an entry can be dropped. */
    PERIODS,
    /** None: the menu, the shortcuts and the palette have them. */
    NONE
  }

  enum SearchPlace {
    /** In the row of the buttons. */
    IN_ROW,
    /** In a row of its own, as wide as the window. */
    OWN_ROW,
    /** The search is a page, which has a field of its own. */
    ON_PAGE
  }

  enum Frame {
    WIDE,
    /** A narrow column at an edge of the screen. */
    STRIP
  }

  enum Opening {
    /** What was shown last. */
    REMEMBERED,
    /** The calendar of today, by day. */
    TODAY_BY_DAY,
    /** The page of the journal of today. */
    JOURNAL
  }

  enum EntriesColumn {
    /** When the user has chosen so. */
    AS_CHOSEN,
    /** Wherever an entry can be dropped. */
    ALWAYS
  }

  /** An arrangement with the header, and the sidebar at the left. */
  Arrangement(
      Sides sides,
      Views views,
      SearchPlace search,
      double measure,
      Frame frame,
      Opening opening,
      EntriesColumn column,
      double drawerRest) {
    this(sides, views, search, measure, frame, opening, column, Head.HEADER, Edge.LEFT, drawerRest);
  }

  /** Returns what the preferences ask for: what the layout does, but for what they say apart. */
  static Arrangement of(InterfacePreferences preferences) {
    return ofLayout(preferences).withSidebar(preferences.sidebar().side());
  }

  private Arrangement withSidebar(SidebarPreferences.Side side) {
    Edge edge =
        switch (side) {
          case LAYOUT -> sidebarEdge;
          case LEFT -> Edge.LEFT;
          case RIGHT -> Edge.RIGHT;
        };
    return new Arrangement(
        sides, views, search, measure, frame, opening, column, head, edge, drawerRest);
  }

  private static Arrangement ofLayout(InterfacePreferences preferences) {
    double none = Double.POSITIVE_INFINITY;
    double rest = PaneLayout.DRAWER_REST;
    return switch (preferences.layout()) {
      case JOURNAL ->
          new Arrangement(
              Sides.DRAWERS,
              Views.PERIODS,
              SearchPlace.ON_PAGE,
              none,
              Frame.WIDE,
              Opening.JOURNAL,
              EntriesColumn.AS_CHOSEN,
              Head.TABS,
              Edge.RIGHT,
              rest);
      case PANES ->
          new Arrangement(
              Sides.DOCKED,
              Views.ALL,
              SearchPlace.IN_ROW,
              none,
              Frame.WIDE,
              Opening.REMEMBERED,
              EntriesColumn.AS_CHOSEN,
              rest);
      case FOCUS ->
          new Arrangement(
              Sides.DRAWERS,
              Views.NONE,
              SearchPlace.IN_ROW,
              preferences.focusWidth() * preferences.fontScale(),
              Frame.WIDE,
              Opening.REMEMBERED,
              EntriesColumn.AS_CHOSEN,
              rest);
      case PLANNER ->
          new Arrangement(
              Sides.DRAWERS,
              Views.PERIODS,
              SearchPlace.IN_ROW,
              none,
              Frame.WIDE,
              Opening.TODAY_BY_DAY,
              EntriesColumn.ALWAYS,
              rest);
      case STRIP ->
          new Arrangement(
              Sides.DRAWERS,
              Views.NONE,
              SearchPlace.OWN_ROW,
              none,
              Frame.STRIP,
              Opening.REMEMBERED,
              EntriesColumn.AS_CHOSEN,
              0);
    };
  }
}
