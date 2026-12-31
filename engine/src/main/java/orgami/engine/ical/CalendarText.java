package orgami.engine.ical;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.IcalPreferences;

/** Writes the calendar line by line. */
final class CalendarText {
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT);
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss", Locale.ROOT);

  private CalendarText() {}

  /** A holiday of the preferences on one of its days. */
  record HolidayEvent(String name, LocalDate day) {}

  static String of(
      List<EntryEvents.Event> events,
      List<HolidayEvent> holidays,
      EntryIdentities identities,
      IcalPreferences preferences,
      Instant now) {
    ContentLines lines = new ContentLines(CalendarExport.MARKER);
    lines.add("VERSION", "2.0");
    lines.add("CALSCALE", "GREGORIAN");
    if (events.isEmpty() && holidays.isEmpty()) {
      addPlaceholder(lines);
    }
    String stamp = DATE_TIME.format(LocalDateTime.ofInstant(now, ZoneOffset.UTC)) + "Z";
    for (EntryEvents.Event event : events) {
      add(lines, event, identities, preferences, stamp);
    }
    for (HolidayEvent holiday : holidays) {
      add(lines, holiday, stamp);
    }
    lines.add("END", "VCALENDAR");
    return lines.toString();
  }

  private static void add(
      ContentLines lines,
      EntryEvents.Event event,
      EntryIdentities identities,
      IcalPreferences preferences,
      String stamp) {
    EntryInfo entry = event.entry();
    lines.add("BEGIN", "VEVENT");
    String repeat = event.repeat().map(day -> "." + DATE.format(day)).orElse("");
    lines.addText("UID", event.date() + repeat + "-" + identities.of(entry) + "@orgami");
    lines.add("DTSTAMP", stamp);
    addTime(lines, "DTSTART", event.wholeDay(), Optional.of(event.start()));
    addTime(lines, "DTEND", event.wholeDay(), event.end());
    event.rule().ifPresent(rule -> lines.add("RRULE", rule));
    String summary =
        prefix(event, preferences) + event.summary().orElseGet(() -> PlainTitle.of(entry));
    if (!summary.isEmpty()) {
      lines.addText("SUMMARY", summary);
    }
    if (preferences.description()) {
      String text = EntryText.of(entry);
      if (!text.isEmpty()) {
        lines.addText("DESCRIPTION", text);
      }
    }
    List<String> categories =
        preferences.categories().stream()
            .flatMap(category ->
                switch (category) {
                  case TAGS -> entry.tags().stream();
                  case OWN_TAGS -> entry.ownTags().stream();
                  case CATEGORY -> Stream.of(entry.category());
                  case KEYWORD -> entry.keyword().stream();
                })
            .filter(name -> !name.isEmpty())
            .distinct()
            .toList();
    if (!categories.isEmpty()) {
      lines.addTexts("CATEGORIES", categories);
    }
    if (preferences.alarmMinutes() > 0 && !event.wholeDay()) {
      addAlarm(lines, preferences.alarmMinutes(), summary);
    }
    lines.add("END", "VEVENT");
  }

  /** RFC 5545 §3.6.6: what the alarm shows has to be there, be it empty. */
  private static void addAlarm(ContentLines lines, int minutes, String shown) {
    lines.add("BEGIN", "VALARM");
    lines.add("ACTION", "DISPLAY");
    lines.addText("DESCRIPTION", shown);
    lines.add("TRIGGER", "-PT" + minutes + "M");
    lines.add("END", "VALARM");
  }

  private static String prefix(EntryEvents.Event event, IcalPreferences preferences) {
    return switch (event.kind()) {
      case SCHEDULED -> preferences.scheduledPrefix();
      case DEADLINE -> preferences.deadlinePrefix();
      case TIMESTAMP, DIARY -> "";
    };
  }

  /** The name is in the identifier as a digest, since two holidays may be on one day. */
  private static void add(ContentLines lines, HolidayEvent holiday, String stamp) {
    lines.add("BEGIN", "VEVENT");
    lines.addText(
        "UID",
        "HD."
            + DATE.format(holiday.day())
            + "-"
            + EntryIdentities.digest(holiday.name())
            + "@orgami");
    lines.add("DTSTAMP", stamp);
    LocalDateTime start = holiday.day().atStartOfDay();
    addTime(lines, "DTSTART", true, Optional.of(start));
    addTime(lines, "DTEND", true, Optional.of(start.plusDays(1)));
    lines.addText("SUMMARY", holiday.name());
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
