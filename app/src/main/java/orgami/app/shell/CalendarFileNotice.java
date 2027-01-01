package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.platform.FileCalendar;
import orgami.app.platform.FileCalendar.Fault;
import orgami.app.platform.FileCalendar.Report;
import orgami.app.platform.SystemCalendar.State;
import orgami.store.Log;
import orgami.store.LogValue;

/** Says what was read of the calendar files of the preferences (DEC-041), and which were not. */
final class CalendarFileNotice implements SourceNotice {
  private static final Log LOG = Log.of(CalendarFileNotice.class);

  /** How many files a notice names. */
  private static final int NAMED = 3;

  private final MainWindow window;
  private final Messages messages;
  private final FileCalendar calendar;
  private final ReadOnlyStringWrapper words = new ReadOnlyStringWrapper(this, "words", "");

  private Report report = Report.NOTHING;
  private Map<Path, Fault> told = Map.of();

  CalendarFileNotice(MainWindow window, Messages messages, FileCalendar calendar) {
    this.window = window;
    this.messages = messages;
    this.calendar = calendar;
  }

  /** What was read last. */
  Report report() {
    return report;
  }

  @Override
  public Runnable gather() {
    Report found = calendar.report();
    return () -> report = found;
  }

  @Override
  public void tell(State state, Runnable ask) {
    if (state == State.OFF) {
      report = Report.NOTHING;
    }
    words.set(state == State.OFF ? "" : said());
    tell(report.faults());
  }

  @Override
  public ReadOnlyStringProperty words() {
    return words.getReadOnlyProperty();
  }

  /** Says once which files are not shown, and why. */
  private void tell(Map<Path, Fault> faults) {
    if (faults.equals(told)) {
      return;
    }
    told = faults;
    window.banners().clear(Banner.Subject.Kind.CALENDAR_FILES);
    if (faults.isEmpty()) {
      return;
    }
    LOG.warning("Calendar files that could not be read: {0}", LogValue.number(faults.size()));
    String files =
        faults.entrySet().stream()
            .limit(NAMED)
            .map(fault -> messages.text(key(fault.getValue()), fault.getKey().toString()))
            .collect(Collectors.joining("\n"));
    int others = faults.size() - NAMED;
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.WARNING,
                Banner.Subject.of(Banner.Subject.Kind.CALENDAR_FILES),
                messages.count("calendar.files.unread", faults.size()),
                others > 0 ? files + "\n" + messages.count("calendar.files.others", others) : files,
                List.of()));
  }

  private static String key(Fault fault) {
    return "calendar.files."
        + switch (fault) {
          case MISSING -> "missing";
          case UNREADABLE -> "unreadable";
          case TOO_LARGE -> "too-large";
          case NOT_A_CALENDAR -> "not-a-calendar";
        };
  }

  private String said() {
    StringBuilder words =
        new StringBuilder(
            messages.text(
                "calendar.files.read",
                messages.count("calendar.files.files", report.files()),
                messages.count("calendar.files.events", report.events()),
                messages.count("calendar.subscription.reminders", report.reminders())));
    add(words, "calendar.files.unread", report.faults().size());
    add(words, "calendar.files.unknown-rules", report.unknownRules());
    add(words, "calendar.files.unknown-zones", report.unknownZones());
    add(words, "calendar.files.undated", report.undated());
    add(words, "calendar.files.repeated-reminders", report.repeatedReminders());
    add(words, "calendar.files.unknown-reminder-zones", report.unknownReminderZones());
    add(words, "calendar.files.undated-reminders", report.undatedReminders());
    return words.toString();
  }

  private void add(StringBuilder words, String key, int count) {
    if (count > 0) {
      words
          .append(' ')
          .append(messages.count(key, count))
          .append(key.endsWith("unread") ? "." : "");
    }
  }
}
