package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.YearMonth;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.scene.Parent;
import javafx.scene.Scene;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.engine.preferences.InterfacePreferences;

/**
 * The calendars that lay the most colours on each other, in each palette: a day opened in the
 * month, with the keyboard on it, and the week by lines.
 */
@ExtendWith(HeadlessFx.class)
class PaletteCalendarTest {
  private final Messages messages = Messages.load(Language.ENGLISH);

  private static Stream<String> palettes() {
    return Theme.palettes().stream();
  }

  @ParameterizedTest
  @MethodSource("palettes")
  void theSurfacesStayApart(String palette) {
    look(
        "month-" + palette,
        palette,
        () -> {
          MonthGridView view = new MonthGridView(messages);
          view.show(SampleMonth.demo(YearMonth.from(SampleGrid.DEMO_TODAY), Language.ENGLISH));
          view.goTo(SampleGrid.DEMO_TODAY);
          view.openDay(SampleGrid.DEMO_TODAY, new SampleBand("Today"));
          return view;
        });
    look(
        "week-lines-" + palette,
        palette,
        () -> {
          WeekLineView view = new WeekLineView(messages, () -> SampleGrid.DEMO_TODAY.atTime(14, 5));
          view.show(SampleGrid.demo(SampleGrid.DEMO_WEEK, 7, Language.ENGLISH));
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
  }

  private static void look(String name, String palette, Supplier<Parent> maker) {
    Parent view = HeadlessFx.call(maker::get);
    Scene scene = Snapshots.show(view, 1000, 700);
    HeadlessFx.run(() -> {
      Theme.apply(scene, TestWorkspace.inPalette(palette, InterfacePreferences.DEFAULTS));
      view.requestFocus();
    });
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("palette-" + name, scene);
    AccessibilityAudit audit = new AccessibilityAudit();
    audit.measure(name, scene, () -> view);
    assertEquals(List.of(), audit.unreadable());
    HeadlessFx.run(scene.getWindow()::hide);
  }
}
