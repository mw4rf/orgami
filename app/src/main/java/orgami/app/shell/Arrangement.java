package orgami.app.shell;

import orgami.app.controls.PaneLayout;
import orgami.engine.preferences.InterfacePreferences.Layout;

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
    double drawerRest) {
  /** The width of a column of text of the usual size. */
  static final double COLUMN = 760;

  enum Sides {
    /** Beside the content. */
    DOCKED,
    /** Over the content, when they are asked for. */
    DRAWERS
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
    OWN_ROW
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
    TODAY_BY_DAY
  }

  enum EntriesColumn {
    /** When the user has chosen so. */
    AS_CHOSEN,
    /** Wherever an entry can be dropped. */
    ALWAYS
  }

  /**
   * Returns what a layout asks for.
   *
   * @param fontScale the size of the text; 1 for the usual one
   */
  static Arrangement of(Layout layout, double fontScale) {
    double none = Double.POSITIVE_INFINITY;
    double rest = PaneLayout.DRAWER_REST;
    return switch (layout) {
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
              COLUMN * fontScale,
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
