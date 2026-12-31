package orgami.app.model;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.model.DateMark.Tone;
import orgami.app.model.LineSign.Glyph;
import orgami.engine.agenda.RangePart;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DaySign;
import orgami.engine.journal.DaySign.Running;
import orgami.engine.preferences.FormatPreferences.DurationDisplay;
import orgami.engine.preferences.Preferences;
import orgami.engine.report.DurationStyle;
import orgami.orgcore.logbook.LogNote;
import orgami.orgcore.text.Span;

/** Says the signs of the lines of a day, and how long something took. Immutable. */
public final class SignWords {
  /** The letters of a note that are read at most: a line shows fewer. */
  private static final int NOTE_LENGTH = 120;

  private final Messages messages;
  private final DateWords dates;
  private final DurationStyle style;
  private final int soonDays;

  public SignWords(Messages messages, Preferences preferences, LocalDate today) {
    this.messages = messages;
    this.dates = new DateWords(messages, today);
    this.style = DurationStyle.of(preferences);
    this.soonDays = preferences.lists().soonDays(preferences.agenda());
  }

  /**
   * Returns the words of a sign; nothing if there is nothing to add, and for a clock that runs,
   * whose words change with the time: see {@link #running}.
   *
   * @param entry the one of the line
   */
  public Optional<LineSign> of(DaySign sign, EntryInfo entry) {
    return switch (sign) {
      case DaySign.None _, Running _ -> Optional.empty();
      case DaySign.DaysLate(int days) -> Optional.of(days("late", days, Tone.LATE, Glyph.NONE));
      case DaySign.DaysPast(int days) -> Optional.of(days("past", days, Tone.OVERDUE, Glyph.FLAG));
      case DaySign.DaysLeft(int days) ->
          Optional.of(days("left", days, days <= soonDays ? Tone.SOON : Tone.NORMAL, Glyph.FLAG));
      case DaySign.PartOfRange(RangePart(int day, int days)) ->
          Optional.of(
              sign(
                  messages.text("journal.sign.range", day, days),
                  messages.text("journal.sign.range.spoken", day, days),
                  Glyph.NONE));
      case DaySign.Clocked(_, long minutes) ->
          Optional.of(
              sign(
                  duration(minutes),
                  messages.text("journal.sign.clocked", ClockWords.spoken(messages, minutes)),
                  Glyph.CLOCK));
      case DaySign.Closed _ -> {
        String closed = messages.text("journal.sign.closed");
        yield Optional.of(sign(closed, closed, Glyph.NONE));
      }
      case DaySign.StateChanged(Optional<String> from, Optional<String> to) -> {
        String none = messages.text("journal.sign.state.none");
        yield Optional.of(
            under(
                messages.text("journal.sign.state", from.orElse(none), to.orElse(none)),
                messages.text("journal.sign.state.spoken", from.orElse(none), to.orElse(none))));
      }
      case DaySign.NoteTaken(LogNote record) -> {
        String text =
            record
                .note()
                .map(span -> firstWords(entry, span))
                .filter(words -> !words.isEmpty())
                .map(words -> messages.text("journal.sign.note.text", words))
                .orElseGet(() -> messages.text("journal.sign.note"));
        yield Optional.of(under(text, text));
      }
      case DaySign.LeftInNote(LocalDate day) ->
          Optional.of(
              sign(
                  dates.date(day),
                  messages.text("journal.sign.left-in-note", dates.full(day)),
                  Glyph.NONE));
    };
  }

  /** Returns the sign of an entry whose deadline is the day itself. */
  public LineSign dueOnTheDay() {
    return sign("", messages.text("date.deadline.short"), Glyph.FLAG);
  }

  /** Returns the sign of a clock that runs, as it is at a time. */
  public LineSign running(LocalDateTime since, LocalDateTime now) {
    long minutes = Math.max(0, Duration.between(since, now).toMinutes());
    return sign(
        duration(minutes),
        messages.text("journal.sign.running", ClockWords.spoken(messages, minutes)),
        Glyph.CLOCK);
  }

  /** Returns a length of time that cannot be taken for a time of day, such as {@code 1 h 20}. */
  public String duration(long minutes) {
    if (style.display() != DurationDisplay.HOURS) {
      return DurationWords.of(messages, style, BigDecimal.valueOf(60 * minutes));
    }
    if (minutes < 60) {
      return messages.text("journal.duration.minutes", minutes);
    }
    long rest = minutes % 60;
    String hours = messages.whole(minutes / 60);
    return rest == 0
        ? messages.text("journal.duration.hours", hours)
        : messages.text("journal.duration", hours, (rest < 10 ? "0" : "") + rest);
  }

  private LineSign days(String key, int days, Tone tone, Glyph glyph) {
    String name = "journal.sign." + key;
    return new LineSign(
        messages.text(name, days), messages.count(name + ".spoken", days), tone, glyph, false);
  }

  private static LineSign sign(String text, String spoken, Glyph glyph) {
    return new LineSign(text, spoken, Tone.NORMAL, glyph, false);
  }

  private static LineSign under(String text, String spoken) {
    return new LineSign(text, spoken, Tone.NORMAL, Glyph.NONE, true);
  }

  /** The note as it reads, on one line. */
  private static String firstWords(EntryInfo entry, Span note) {
    String words =
        TitleRuns.plain(TitleRuns.of(entry.file().document().source(), note))
            .strip()
            .replaceAll("\\s+", " ");
    if (words.length() <= NOTE_LENGTH) {
      return words;
    }
    int end = words.lastIndexOf(' ', NOTE_LENGTH);
    return words.substring(0, end > 0 ? end : NOTE_LENGTH) + "…";
  }
}
