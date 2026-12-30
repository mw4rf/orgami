package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.platform.FileCalendar;
import orgami.app.platform.FileCalendar.Fault;
import orgami.app.platform.FileCalendar.Report;
import orgami.app.platform.SystemEvent;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The events of the calendar files of the preferences (DEC-041), read on a thread of their own.
 * Used on the JavaFX Application Thread.
 */
final class CalendarFileActions {
  private static final Log LOG = Log.of(CalendarFileActions.class);

  /** How many files a notice names. */
  private static final int NAMED = 3;

  private final MainWindow window;
  private final Messages messages;
  private final FileCalendar calendar;
  private final Runnable changed;
  private final Background background =
      new Background(
          Executors.newSingleThreadExecutor(
              work -> Thread.ofPlatform().daemon().name("orgami-calendar-files").unstarted(work)));
  private final Background.Slot access = background.slot();
  private final EventReading reading;
  private final ReadOnlyObjectWrapper<Report> report =
      new ReadOnlyObjectWrapper<>(this, "report", Report.NOTHING);

  /** Those that are read; empty while the preference is off. */
  private List<Path> paths = List.of();

  private Map<Path, Fault> told = Map.of();

  /**
   * @param changed draws the page in sight again
   */
  CalendarFileActions(
      MainWindow window, Messages messages, FileCalendar calendar, Runnable changed) {
    this.window = window;
    this.messages = messages;
    this.calendar = calendar;
    this.changed = changed;
    this.reading =
        new EventReading(
            background,
            calendar,
            different -> {
              if (different) {
                changed.run();
              }
            },
            this::failed);
    calendar.setOnChange(() ->
        Platform.runLater(() -> {
          if (isOn()) {
            open();
          }
        }));
  }

  /** What was read last. */
  ReadOnlyObjectProperty<Report> reportProperty() {
    return report.getReadOnlyProperty();
  }

  boolean isOn() {
    return !paths.isEmpty();
  }

  /** Reads these files from now on, none for none at all. */
  void follow(List<Path> wished) {
    if (wished.equals(paths)) {
      return;
    }
    paths = wished;
    if (isOn()) {
      open();
      return;
    }
    reading.forget();
    access.submit(
        () -> {
          calendar.setPaths(List.of());
          calendar.close();
          return true;
        },
        _ -> {},
        this::failed);
    report.set(Report.NOTHING);
    tell(Map.of());
    changed.run();
  }

  List<SystemEvent> between(LocalDate first, LocalDate last) {
    return isOn() ? reading.between(first, last) : List.of();
  }

  private void open() {
    List<Path> now = paths;
    access.submit(
        () -> {
          calendar.setPaths(now);
          calendar.open(false);
          return calendar.report();
        },
        found -> {
          report.set(found);
          tell(found.faults());
          if (!reading.again()) {
            changed.run();
          }
        },
        this::failed);
  }

  private void failed(Throwable failure) {
    // Its message is not trusted to say nothing of the events.
    LOG.error("The calendar files could not be read: {0}", LogValue.trace(failure));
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

  /** What the preferences window says of them; empty without any. */
  String words() {
    if (!isOn()) {
      return "";
    }
    Report now = report.get();
    StringBuilder words =
        new StringBuilder(
            messages.text(
                "calendar.files.read",
                messages.count("calendar.files.files", now.files()),
                messages.count("calendar.files.events", now.events())));
    add(words, "calendar.files.unread", now.faults().size());
    add(words, "calendar.files.unknown-rules", now.unknownRules());
    add(words, "calendar.files.unknown-zones", now.unknownZones());
    add(words, "calendar.files.undated", now.undated());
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
