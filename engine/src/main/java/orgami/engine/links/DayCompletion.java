package orgami.engine.links;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.engine.index.PlainText;

/**
 * The days that a link can be made to, for a completion list, beside the places of {@link
 * LinkCompletion}. {@link LinkWriter#toDay} writes the link. Immutable, and quick enough for any
 * thread.
 *
 * <p>A day is found by the start of a word: today, tomorrow, yesterday and the names of the seven
 * days after today, in English and in the language of the interface. Letter case and the accents of
 * Latin letters do not matter. A date in figures is the day that it says.
 */
public final class DayCompletion {
  /**
   * The words of the language of the interface.
   *
   * @param weekdays the seven names, that of Monday first
   */
  public record Words(String today, String tomorrow, String yesterday, List<String> weekdays) {
    static final Words ENGLISH =
        new Words(
            "Today",
            "Tomorrow",
            "Yesterday",
            List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"));

    public Words {
      Objects.requireNonNull(today);
      Objects.requireNonNull(tomorrow);
      Objects.requireNonNull(yesterday);
      weekdays = List.copyOf(weekdays);
      if (weekdays.size() != DayOfWeek.values().length) {
        throw new IllegalArgumentException("a week has seven days");
      }
    }
  }

  /**
   * A day to link to.
   *
   * @param word the word that found it, as the words have it; nothing for a date in figures
   */
  public record Candidate(LocalDate day, Optional<String> word) {
    public Candidate {
      Objects.requireNonNull(day);
      Objects.requireNonNull(word);
    }
  }

  /** What finds a day, in the order of the list. */
  private final List<Candidate> known;

  private final Function<String, Optional<LocalDate>> figures;

  /**
   * @param figures reads a date in figures as the fields of the interface do; it is asked of texts
   *     that are no date of the form {@code 2027-02-03}
   */
  public DayCompletion(
      Words words, LocalDate today, Function<String, Optional<LocalDate>> figures) {
    this.figures = Objects.requireNonNull(figures);
    // The language of the interface first: it names a day that both find.
    this.known =
        Stream.concat(
                near(words, Words.ENGLISH, today),
                IntStream.rangeClosed(1, 7)
                    .mapToObj(today::plusDays)
                    .flatMap(day ->
                        Stream.of(words, Words.ENGLISH)
                            .map(all -> all.weekdays().get(day.getDayOfWeek().getValue() - 1))
                            .map(word -> new Candidate(day, Optional.of(word)))))
            .toList();
  }

  private static Stream<Candidate> near(Words own, Words english, LocalDate today) {
    return Stream.of(
        new Candidate(today, Optional.of(own.today())),
        new Candidate(today, Optional.of(english.today())),
        new Candidate(today.plusDays(1), Optional.of(own.tomorrow())),
        new Candidate(today.plusDays(1), Optional.of(english.tomorrow())),
        new Candidate(today.minusDays(1), Optional.of(own.yesterday())),
        new Candidate(today.minusDays(1), Optional.of(english.yesterday())));
  }

  /**
   * Returns the days that a text finds, each once: today, tomorrow, yesterday, then the others from
   * the nearest on. Without any text they are all there.
   */
  public List<Candidate> candidates(String typed) {
    String text = key(typed.strip());
    if (!text.isEmpty() && Character.isDigit(text.charAt(0))) {
      return LinkedDays.date(text)
          .or(() -> figures.apply(text))
          .map(day -> new Candidate(day, Optional.empty()))
          .stream()
          .toList();
    }
    Set<LocalDate> seen = new HashSet<>();
    List<Candidate> found = new ArrayList<>();
    for (Candidate one : known) {
      if (key(one.word().orElseThrow()).startsWith(text) && seen.add(one.day())) {
        found.add(one);
      }
    }
    return List.copyOf(found);
  }

  /** The apostrophe of a word may be typed as the one of a keyboard. */
  private static String key(String text) {
    return PlainText.of(text).replace('’', '\'');
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "DayCompletion[words=" + known.size() + "]";
  }
}
