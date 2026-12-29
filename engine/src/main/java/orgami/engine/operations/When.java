package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * A date that the user has chosen, with a time of day or a range of times if there is one. Any
 * value can be made; the operations refuse the ones that make no sense.
 *
 * @param end the end of the range. A range that passes midnight goes on counting: from 23:00 to
 *     25:00 (oracle {@code schedule-typed-duration})
 */
public record When(OrgDate date, Optional<ClockTime> start, Optional<ClockTime> end) {
  /** Org reads the hour of an end up to 29: the first digit is 0, 1 or 2. */
  private static final int LAST_END_HOUR = 29;

  public When {
    Objects.requireNonNull(date);
    Objects.requireNonNull(start);
    Objects.requireNonNull(end);
  }

  public static When day(OrgDate date) {
    return new When(date, Optional.empty(), Optional.empty());
  }

  /** Returns why no operation writes this, if so. */
  public Optional<Refusal> defect() {
    if (date.toLocalDate().isEmpty()) {
      return Optional.of(Refusal.INVALID_DATE);
    }
    boolean startFits =
        start.stream().allMatch(time -> StampText.isTimeOfDay(time.hour(), time.minute()));
    boolean endFits = end.isEmpty() || start.isPresent() && isEnd(start.get(), end.get());
    return startFits && endFits ? Optional.empty() : Optional.of(Refusal.INVALID_TIME);
  }

  /** Returns whether a time can end what starts at another. */
  static boolean isEnd(ClockTime start, ClockTime end) {
    return end.minute() < 60 && end.hour() <= LAST_END_HOUR && end.toMinutes() > start.toMinutes();
  }
}
