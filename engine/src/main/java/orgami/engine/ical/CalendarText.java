package orgami.engine.ical;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import orgami.engine.index.EntryInfo;

/** Writes the calendar line by line. */
final class CalendarText {
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT);
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss", Locale.ROOT);

  private CalendarText() {}

  static String of(List<EntryEvents.Event> events, EntryIdentities identities, Instant now) {
    ContentLines lines = new ContentLines(CalendarExport.MARKER);
    lines.add("VERSION", "2.0");
    lines.add("CALSCALE", "GREGORIAN");
    if (events.isEmpty()) {
      addPlaceholder(lines);
    }
    String stamp = DATE_TIME.format(LocalDateTime.ofInstant(now, ZoneOffset.UTC)) + "Z";
    for (EntryEvents.Event event : events) {
      add(lines, event, identities, stamp);
    }
    lines.add("END", "VCALENDAR");
    return lines.toString();
  }

  private static void add(
      ContentLines lines, EntryEvents.Event event, EntryIdentities identities, String stamp) {
    EntryInfo entry = event.entry();
    lines.add("BEGIN", "VEVENT");
    String repeat = event.repeat().map(day -> "." + DATE.format(day)).orElse("");
    lines.addText("UID", event.date() + repeat + "-" + identities.of(entry) + "@orgami");
    lines.add("DTSTAMP", stamp);
    addTime(lines, "DTSTART", event.wholeDay(), Optional.of(event.start()));
    addTime(lines, "DTEND", event.wholeDay(), event.end());
    event.rule().ifPresent(rule -> lines.add("RRULE", rule));
    String summary = PlainTitle.of(entry);
    if (!summary.isEmpty()) {
      lines.addText("SUMMARY", summary);
    }
    if (!entry.tags().isEmpty()) {
      lines.addTexts("CATEGORIES", entry.tags());
    }
    lines.add("END", "VEVENT");
  }

  private static void addTime(
      ContentLines lines, String name, boolean wholeDay, Optional<LocalDateTime> time) {
    time.ifPresent(value -> {
      if (wholeDay) {
        lines.add(name + ";VALUE=DATE", DATE.format(value));
      } else {
        lines.add(name, DATE_TIME.format(value));
      }
    });
  }

  /** A calendar must have a component (RFC 5545 §3.6): a time zone that nothing uses is one. */
  private static void addPlaceholder(ContentLines lines) {
    lines.add("BEGIN", "VTIMEZONE");
    lines.add("TZID", "UTC");
    lines.add("BEGIN", "STANDARD");
    lines.add("DTSTART", "19700101T000000");
    lines.add("TZOFFSETFROM", "+0000");
    lines.add("TZOFFSETTO", "+0000");
    lines.add("END", "STANDARD");
    lines.add("END", "VTIMEZONE");
  }
}
