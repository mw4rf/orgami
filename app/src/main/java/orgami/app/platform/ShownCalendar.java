package orgami.app.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.paint.Color;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.engine.ical.Occurrence;
import orgami.engine.ical.ReadCalendar;
import orgami.engine.ical.ReadTask;
import orgami.engine.query.Days;

/**
 * A calendar that was read as iCalendar, from a file or an address, as the window shows it.
 *
 * @param color as {@code #rrggbb}; nothing if it says none
 * @param parts what was read of it: a folder has a file for each event, and an address may have
 *     given nothing yet
 */
record ShownCalendar(String name, Optional<String> color, Origin origin, List<ReadCalendar> parts) {
  /**
   * The colours of calendars without one, in the order in which they are given. They are in a file
   * beside the code, as every colour is: the code names none.
   */
  static final List<String> COLORS = colors();

  private static List<String> colors() {
    String path = "calendar-colors.txt";
    try (InputStream stream = ShownCalendar.class.getResourceAsStream(path)) {
      if (stream == null) {
        throw new IllegalStateException("missing " + path);
      }
      // A line is a colour and its name; the first lines say what the file is.
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8)
          .lines()
          .filter(line -> line.length() > 7 && line.charAt(7) == ' ')
          .map(line -> line.substring(0, 7))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  ShownCalendar {
    parts = List.copyOf(parts);
  }

  /**
   * Gives each calendar without a colour one of {@link #COLORS}, in turn. Those of files take them
   * from the first and those of addresses from the last, so that the two do not meet early although
   * neither knows of the other.
   */
  static List<ShownCalendar> colored(List<ShownCalendar> calendars) {
    List<ShownCalendar> colored = new ArrayList<>();
    int without = 0;
    for (ShownCalendar one : calendars) {
      if (one.color.isPresent()) {
        colored.add(one);
        continue;
      }
      List<String> row = one.origin == Origin.FILE ? COLORS : COLORS.reversed();
      colored.add(
          new ShownCalendar(
              one.name, Optional.of(row.get(without++ % row.size())), one.origin, one.parts));
    }
    return List.copyOf(colored);
  }

  /** Returns {@code #rrggbb}, or nothing for what is no colour. */
  static Optional<String> color(String written) {
    try {
      Color color = Color.web(written);
      return Optional.of("#" + color.toString().substring(2, 8));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  static List<SystemEvent> events(List<ShownCalendar> calendars, LocalDate first, LocalDate last) {
    Days days = new Days(first, last);
    return calendars.stream()
        .flatMap(one -> one.parts.stream().flatMap(part -> part.on(days).stream()).map(one::event))
        .toList();
  }

  /** Returns those that {@link SystemReminders#reminders} asks for. */
  static List<SystemReminder> reminders(List<ShownCalendar> calendars, LocalDate doneSince) {
    return calendars.stream()
        .flatMap(
            one -> one.parts.stream().flatMap(part -> part.tasks().stream()).map(one::reminder))
        .filter(reminder -> !reminder.done() || reminder.isDoneSince(doneSince))
        .toList();
  }

  static List<CalendarInfo> infos(List<ShownCalendar> calendars) {
    return calendars.stream().flatMap(ShownCalendar::infos).toList();
  }

  /** One for each kind of what it has; one without anything is a calendar of events. */
  private Stream<CalendarInfo> infos() {
    boolean reminders = parts.stream().anyMatch(part -> !part.tasks().isEmpty());
    boolean events = !reminders || parts.stream().anyMatch(part -> part.events() > 0);
    return Stream.concat(
            events ? Stream.of(Kind.EVENTS) : Stream.empty(),
            reminders ? Stream.of(Kind.REMINDERS) : Stream.empty())
        .map(kind -> new CalendarInfo(name, Optional.empty(), color, kind, origin));
  }

  private SystemEvent event(Occurrence one) {
    return new SystemEvent(
        one.title(),
        one.start(),
        one.end(),
        one.wholeDay(),
        name,
        color,
        one.place(),
        false,
        Optional.empty(),
        one.notes(),
        one.address());
  }

  private SystemReminder reminder(ReadTask task) {
    return new SystemReminder(
        task.title(),
        task.due(),
        task.time(),
        task.done(),
        task.doneOn(),
        switch (task.priority()) {
          case NONE -> SystemReminder.Priority.NONE;
          case LOW -> SystemReminder.Priority.LOW;
          case MEDIUM -> SystemReminder.Priority.MEDIUM;
          case HIGH -> SystemReminder.Priority.HIGH;
        },
        name,
        Optional.empty(),
        color,
        task.notes(),
        task.address());
  }

  /** Does not say its name: a log or a report may hold this. */
  @Override
  public String toString() {
    return "ShownCalendar[origin=" + origin + ", parts=" + parts.size() + "]";
  }
}
