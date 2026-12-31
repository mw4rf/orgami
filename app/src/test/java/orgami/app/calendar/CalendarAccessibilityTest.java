package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.controls.MiniMonth;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;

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

  /** Where the sidebar has it, whose own colour is not that of the views. */
  private void lookAtTheSmallMonth() {
    MiniMonth month = HeadlessFx.call(() -> new MiniMonth(messages, SampleGrid.DEMO_TODAY));
    Scene scene =
        Snapshots.show(
            HeadlessFx.call(() -> {
              VBox side = new VBox(month);
              side.getStyleClass().add("sidebar-pane");
              return side;
            }),
            300,
            300);
    HeadlessFx.run(() -> month.setShaded(Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)));
    HeadlessFx.awaitLayout(scene);
    audit.measure("small month, weekends shaded", scene, () -> month);
    HeadlessFx.run(() -> scene.getWindow().hide());
  }

  /** With a shade on the weekend, and with nothing but the working day. */
  private void lookAtWeekendsAndTheWorkingDay() {
    // A Saturday with entries.
    LocalDate day = SampleGrid.DEMO_WEEK.plusDays(5);
    Preferences preferences =
        SampleMonth.preferences(
            """
            agenda.day_start_hour = 9
            agenda.day_end_hour = 12
            calendar.shade_weekends = true
            calendar.hours.only_working_day = true
            """);
    String text =
        List.of("07:00-08:00", "08:30-10:00", "10:15-11:00", "11:30-13:00", "14:00", "").stream()
            .map(time -> "* TODO Entry\n" + SampleGrid.stamp(day, time) + "\n")
            .collect(Collectors.joining("", "", "* Rent\nDEADLINE: " + SampleGrid.stamp(day, "")));
    FileOutline file = SampleAgenda.outline(preferences, text);
    TimeGridModel week =
        SampleGrid.model(
            file, preferences, SampleGrid.DEMO_WEEK, 7, day, Filter.NONE, Language.ENGLISH);
    look(
        "week, only the working day",
        () -> {
          TimeGridView view = new TimeGridView(messages, () -> day.atTime(11, 5));
          view.show(week);
          view.goTo(day);
          return view;
        });
    look(
        "week-lines, only the working day",
        () -> {
          WeekLineView view = new WeekLineView(messages, () -> day.atTime(11, 5));
          view.show(week);
          view.goTo(day);
          return view;
        });
    look(
        "month, weekends shaded",
        () -> {
          MonthGridView view = new MonthGridView(messages);
          view.show(
              SampleMonth.model(
                  file,
                  preferences,
                  YearMonth.from(day),
                  SampleGrid.DEMO_TODAY,
                  Filter.NONE,
                  Language.ENGLISH));
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
    look(
        "year, weekends shaded",
        () -> {
          YearView view = new YearView(messages);
          view.show(
              YearRequestTest.model(
                  file, preferences, Year.from(day), SampleGrid.DEMO_TODAY, Filter.NONE));
          view.goTo(SampleGrid.DEMO_TODAY);
          return view;
        });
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
    lookAtWeekendsAndTheWorkingDay();
    lookAtTheSmallMonth();
    AccessibilityBaseline.check("calendar", audit);
  }
}
