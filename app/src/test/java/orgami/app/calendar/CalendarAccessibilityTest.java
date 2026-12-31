package orgami.app.calendar;

import java.time.Year;
import java.time.YearMonth;
import java.util.function.Supplier;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** The views of the calendar, as {@code AccessibilityTest} does for the window. */
@ExtendWith(HeadlessFx.class)
class CalendarAccessibilityTest {
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final AccessibilityAudit audit = new AccessibilityAudit();

  private void look(String page, Supplier<Control> maker) {
    Control view = HeadlessFx.call(maker::get);
    Scene scene =
        Snapshots.show(HeadlessFx.call(() -> new VBox(new Button("Other"), view)), 1000, 800);
    HeadlessFx.run(() -> {
      VBox.setVgrow(view, Priority.ALWAYS);
      view.requestFocus();
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> audit.readNames(page, view));
    audit.measure(page, scene, () -> view);
    // It is alone but for a button, for the difference that the focus makes.
    audit.walk(page, scene, scene::getRoot);
    HeadlessFx.run(() -> scene.getWindow().hide());
  }

  @Test
  void nothingIsWorseThanRecorded() {
    look(
        "week",
        () -> {
          TimeGridView view = new TimeGridView(messages, () -> SampleGrid.DEMO_TODAY.atTime(14, 5));
          view.show(SampleGrid.demo(SampleGrid.DEMO_WEEK, 7, Language.ENGLISH));
          // As the window does: the keyboard is on a day.
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
    look(
        "week-lines",
        () -> {
          WeekLineView view = new WeekLineView(messages, () -> SampleGrid.DEMO_TODAY.atTime(14, 5));
          view.show(SampleGrid.demo(SampleGrid.DEMO_WEEK, 7, Language.ENGLISH));
          // As the window does: the keyboard is on a day.
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
    look(
        "month",
        () -> {
          MonthGridView view = new MonthGridView(messages);
          view.show(SampleMonth.demo(YearMonth.from(SampleGrid.DEMO_TODAY), Language.ENGLISH));
          // As the window does: the keyboard is on a day.
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
    look(
        "month, a day open",
        () -> {
          MonthGridView view = new MonthGridView(messages);
          view.show(SampleMonth.demo(YearMonth.from(SampleGrid.DEMO_TODAY), Language.ENGLISH));
          view.goTo(SampleGrid.DEMO_TODAY);
          view.openDay(SampleGrid.DEMO_TODAY, new SampleBand("Today"));
          return view;
        });
    look(
        "timeline",
        () -> {
          TimelineView view = new TimelineView(messages);
          view.show(
              SampleTimeline.demo(TimelinePeriod.around(SampleGrid.DEMO_TODAY), Language.ENGLISH));
          // As the window does: the keyboard is on a day.
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
    look(
        "year",
        () -> {
          YearView view = new YearView(messages);
          view.show(
              YearRequestTest.model(
                  SampleGrid.demoFile(),
                  SampleGrid.demoPreferences(),
                  Year.from(SampleGrid.DEMO_TODAY),
                  SampleGrid.DEMO_TODAY,
                  Filter.NONE));
          // As the window does: the keyboard is on a day.
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
    AccessibilityBaseline.check("calendar", audit);
  }
}
