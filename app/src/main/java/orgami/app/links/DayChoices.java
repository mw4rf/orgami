package orgami.app.links;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.app.i18n.Messages;
import orgami.app.model.DateInput;
import orgami.engine.links.DayCompletion;

/** The days that a typed link can lead to, in the words of the interface. */
public final class DayChoices {
  /** A day and a month at least: a number alone is more often a part of a title. */
  private static final Pattern FIGURES = Pattern.compile("\\d{1,4}[-.]\\d{1,2}.*");

  private DayChoices() {}

  /** A date in figures is read as in the fields for dates. */
  public static DayCompletion of(Messages messages, LocalDate today) {
    DateInput input = new DateInput(messages, today, today);
    return new DayCompletion(
        new DayCompletion.Words(
            messages.text("date.today"),
            messages.text("date.tomorrow"),
            messages.text("date.yesterday"),
            Arrays.stream(DayOfWeek.values())
                .map(day -> messages.text("day." + day.getValue()))
                .toList()),
        today,
        text ->
            FIGURES.matcher(text).matches()
                    && input.read(text) instanceof DateInput.Typed typed
                    && typed.times().isEmpty()
                ? typed.day()
                : Optional.empty());
  }
}
