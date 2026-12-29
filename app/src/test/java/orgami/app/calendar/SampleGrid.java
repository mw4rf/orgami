package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.view.WorkspaceAgenda;

/** Models of the time grid, made from texts as the application makes them from files. */
final class SampleGrid {
  /** The week of the demonstration file with something in every lane. */
  static final LocalDate DEMO_WEEK = LocalDate.of(2026, 9, 7);

  static final LocalDate DEMO_TODAY = LocalDate.of(2026, 9, 9);

  /** A Monday far from {@link SampleAgenda#TODAY}, for texts written in a test. */
  static final LocalDate MONDAY = LocalDate.of(2026, 3, 2);

  /** A Wednesday, for {@link #LATE}. */
  static final LocalDate LATE_TODAY = LocalDate.of(2026, 3, 11);

  /** Three late entries whose repeats are due today, one that is only late, and two of today. */
  static final String LATE =
      """
      * TODO Water
      SCHEDULED: <2026-03-04 Wed 09:00-10:00 .+1w>
      * TODO Report
      SCHEDULED: <2026-03-04 Wed ++1w>
      * TODO Rent
      DEADLINE: <2026-03-04 Wed 14:00 +1w>
      * TODO Book
      SCHEDULED: <2026-03-03 Tue 11:00 .+1w>
      * Walk
      <2026-03-11 Wed 12:00-13:00>
      * Shop
      <2026-03-11 Wed>
      """;

  private SampleGrid() {}

  /**
   * Returns the demonstration preferences, but with done entries on their dates. Those of the
   * sample leave them out, and then no week of the file has something in every lane.
   */
  static Preferences demoPreferences() {
    return new PreferencesReader()
        .read(
            TestWorkspace.resource("/demo/preferences.toml")
                .replace("_if_done = true", "_if_done = false"))
        .preferences();
  }

  static FileOutline demoFile() {
    return SampleAgenda.outline(demoPreferences(), TestWorkspace.resource("/demo/demo.org"));
  }

  static TimeGridModel demo(LocalDate first, int days, Language language) {
    return model(demoFile(), demoPreferences(), first, days, DEMO_TODAY, Filter.NONE, language);
  }

  /** Reads a text with the default preferences. */
  static TimeGridModel model(String text, LocalDate first, int days) {
    return model(text, first, days, SampleAgenda.TODAY);
  }

  static TimeGridModel model(String text, LocalDate first, int days, LocalDate today) {
    return model(
        SampleAgenda.outline(Preferences.DEFAULTS, text),
        Preferences.DEFAULTS,
        first,
        days,
        today,
        Filter.NONE,
        Language.ENGLISH);
  }

  static TimeGridModel model(
      FileOutline file,
      Preferences preferences,
      LocalDate first,
      int days,
      LocalDate today,
      Filter filter,
      Language language) {
    List<FileOutline> files = List.of(file);
    TimeGridRequest request =
        new TimeGridRequest(
            first,
            days,
            filter,
            preferences,
            files,
            WorkspaceAgenda.of(files, preferences.agenda()),
            today);
    return CompletableFuture.supplyAsync(
            () -> request.evaluate(Messages.load(language), EntryColors.byCategory()))
        .join();
  }

  /** Writes a date as Org does. */
  static String stamp(LocalDate day, String time) {
    String name = day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    return "<" + day + " " + name + (time.isEmpty() ? "" : " " + time) + ">";
  }

  /** Writes a week with so many entries, of which one in ten is in a lane. */
  static String week(int entries) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < entries; i++) {
      LocalDate day = MONDAY.plusDays(i % 7);
      LocalTime start = LocalTime.of(6, 0).plusMinutes((i / 7 * 37L) % (16 * 60));
      LocalTime end = start.plusMinutes(20 + (i * 13L) % 80);
      text.append(i % 4 == 0 ? "* DONE " : "* TODO ").append("Entry ").append(i + 1);
      text.append(" with some more words\n");
      if (i % 10 == 0) {
        text.append(i % 20 == 0 ? "DEADLINE: " : "SCHEDULED: ").append(stamp(day, ""));
      } else {
        text.append("SCHEDULED: ").append(stamp(day, start + "-" + end));
      }
      text.append("\n:PROPERTIES:\n:CATEGORY: Category ").append(i % 9).append("\n:END:\n");
    }
    return text.toString();
  }
}
