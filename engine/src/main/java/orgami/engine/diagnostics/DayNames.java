package orgami.engine.diagnostics;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;

/**
 * Finds the day names of timestamps that are not those of their dates in one language. Letter case
 * and a final dot do not matter. Nothing is said of a timestamp without day name, nor of a date
 * that is not in the calendar.
 */
final class DayNames {
  private final Map<DayOfWeek, String> names = new EnumMap<>(DayOfWeek.class);
  private final boolean known;

  DayNames(Locale language) {
    boolean differs = false;
    for (DayOfWeek day : DayOfWeek.values()) {
      String name = day.getDisplayName(TextStyle.SHORT, language);
      names.put(day, folded(name));
      differs |= !name.equals(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
    }
    // Java gives English names for a language whose data it lacks (plan/CONFIG.md §14).
    this.known = differs || language.getLanguage().equals("en");
  }

  /** Returns the wrong day names of a timestamp, two at most. */
  List<Span> wrong(SourceText source, Span place, OrgTimestamp stamp) {
    List<Span> found = new ArrayList<>();
    if (known) {
      switch (stamp) {
        case DateStamp date -> wrong(source, place.start(), date).ifPresent(found::add);
        case DateRange range -> {
          wrong(source, place.start(), range.start()).ifPresent(found::add);
          int close = source.text().indexOf(range.start().active() ? '>' : ']', place.start());
          int open = source.text().indexOf(range.end().active() ? '<' : '[', close);
          wrong(source, open, range.end()).ifPresent(found::add);
        }
        default -> {}
      }
    }
    return found;
  }

  /**
   * @param open the place of the opening bracket
   */
  private Optional<Span> wrong(SourceText source, int open, DateStamp stamp) {
    Optional<LocalDate> date = stamp.date().toLocalDate();
    if (stamp.dayName().isEmpty() || date.isEmpty()) {
      return Optional.empty();
    }
    String name = stamp.dayName().get();
    if (folded(name).equals(names.get(date.get().getDayOfWeek()))) {
      return Optional.empty();
    }
    int start = source.text().indexOf(name, open + 1);
    return Optional.of(new Span(start, start + name.length()));
  }

  private static String folded(String name) {
    String lower = name.toLowerCase(Locale.ROOT);
    return lower.endsWith(".") ? lower.substring(0, lower.length() - 1) : lower;
  }
}
