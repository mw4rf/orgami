package orgami.engine.operations;

import java.time.LocalDate;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Creates the heading of a day in the date tree of a file and gives it a property: one change, for
 * a day that has no note yet. The file has the bytes that {@link CreateDay} and {@link SetProperty}
 * leave one after the other (oracle {@code property-datetree-day*}). If one of them is refused,
 * nothing is written.
 *
 * <p>A day that is there by then gets the property.
 *
 * @param key as in {@link SetProperty}
 * @param value as in {@link SetProperty}
 */
public record CreateDayWithProperty(LocalDate day, String key, String value) implements Operation {
  public CreateDayWithProperty {
    Objects.requireNonNull(day);
    Objects.requireNonNull(key);
    Objects.requireNonNull(value);
  }

  @Override
  public String name() {
    return "create-day-with-property";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    PlanSequence sequence = new PlanSequence(situation);
    sequence.add(new CreateDay(day).plan(situation), 0);
    if (sequence.isRefused()) {
      return sequence.build();
    }
    OptionalInt heading = CreateDay.find(sequence.whole().file(), day);
    if (heading.isEmpty()) {
      return new Outcome.Refused(Refusal.TARGET_NOT_FOUND, 0);
    }
    sequence.add(
        new SetProperty(PropertyHolder.ENTRY, key, value).plan(sequence.at(heading.getAsInt())), 0);
    return sequence.build();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "CreateDayWithProperty[day=" + day + ", length=" + value.length() + "]";
  }
}
