package orgami.app.calendar;

import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.WorkspaceAgenda;

/** Models of the timeline, made from texts as the application makes them from files. */
final class SampleTimeline {
  private SampleTimeline() {}

  static TimelineModel demo(TimelinePeriod period, Language language) {
    return model(
        SampleGrid.demoFile(),
        SampleGrid.demoPreferences(),
        period,
        SampleGrid.DEMO_TODAY,
        Filter.NONE,
        language);
  }

  /** Reads a text with the default preferences. */
  static TimelineModel model(String text, TimelinePeriod period, LocalDate today) {
    return model(
        SampleAgenda.outline(Preferences.DEFAULTS, text),
        Preferences.DEFAULTS,
        period,
        today,
        Filter.NONE,
        Language.ENGLISH);
  }

  static TimelineModel model(
      FileOutline file,
      Preferences preferences,
      TimelinePeriod period,
      LocalDate today,
      Filter filter,
      Language language) {
    List<FileOutline> files = List.of(file);
    return evaluate(
        new TimelineRequest(
            period,
            filter,
            preferences,
            files,
            WorkspaceAgenda.of(files, preferences.agenda()),
            today),
        language);
  }

  static TimelineModel evaluate(TimelineRequest request, Language language) {
    return CompletableFuture.supplyAsync(
            () -> request.evaluate(Messages.load(language), EntryColors.byCategory()))
        .join();
  }

  /** Writes an entry on each of so many days from one on; the title is the date. */
  static String daily(LocalDate first, int days) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < days; i++) {
      LocalDate day = first.plusDays(i);
      text.append("* e").append(day).append("\n").append(stamp(day, "09:00")).append("\n");
    }
    return text.toString();
  }
}
