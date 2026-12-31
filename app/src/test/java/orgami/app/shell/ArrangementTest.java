package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import orgami.app.shell.Arrangement.EntriesColumn;
import orgami.app.shell.Arrangement.Frame;
import orgami.app.shell.Arrangement.Opening;
import orgami.app.shell.Arrangement.SearchPlace;
import orgami.app.shell.Arrangement.Sides;
import orgami.app.shell.Arrangement.Views;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

class ArrangementTest {
  private static final double NO_LIMIT = Double.POSITIVE_INFINITY;

  @Test
  void eachLayoutAsksForItsOwn() {
    assertEquals(
        new Arrangement(
            Sides.DOCKED,
            Views.ALL,
            SearchPlace.IN_ROW,
            NO_LIMIT,
            Frame.WIDE,
            Opening.REMEMBERED,
            EntriesColumn.AS_CHOSEN,
            48),
        Arrangement.of(InterfacePreferences.DEFAULTS.with(Layout.PANES)));
    assertEquals(
        new Arrangement(
            Sides.DRAWERS,
            Views.NONE,
            SearchPlace.IN_ROW,
            760,
            Frame.WIDE,
            Opening.REMEMBERED,
            EntriesColumn.AS_CHOSEN,
            48),
        Arrangement.of(InterfacePreferences.DEFAULTS.with(Layout.FOCUS)));
    assertEquals(
        new Arrangement(
            Sides.DRAWERS,
            Views.PERIODS,
            SearchPlace.IN_ROW,
            NO_LIMIT,
            Frame.WIDE,
            Opening.TODAY_BY_DAY,
            EntriesColumn.ALWAYS,
            48),
        Arrangement.of(InterfacePreferences.DEFAULTS.with(Layout.PLANNER)));
    assertEquals(
        new Arrangement(
            Sides.DRAWERS,
            Views.NONE,
            SearchPlace.OWN_ROW,
            NO_LIMIT,
            Frame.STRIP,
            Opening.REMEMBERED,
            EntriesColumn.AS_CHOSEN,
            0),
        Arrangement.of(InterfacePreferences.DEFAULTS.with(Layout.STRIP)));
  }

  @Test
  void theColumnGrowsWithTheText() {
    assertEquals(
        988,
        Arrangement.of(InterfacePreferences.DEFAULTS.with(Layout.FOCUS).withFontScale(1.3))
            .measure(),
        1e-9);
  }
}
