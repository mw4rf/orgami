package orgami.engine.operations;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * An entry that is not in a file yet, without its place. Any text may be given: what cannot be
 * written as it is meant is refused by {@link CaptureEntry}.
 *
 * @param keyword a task keyword of the file; empty for a plain heading
 * @param priority what goes between {@code [#} and {@code ]}
 * @param title one line; the blanks around it are left out
 * @param properties those of the property drawer, in order; a new identifier is the property {@code
 *     ID} here, since no operation makes one up
 * @param body literal text; its headlines are shifted with the entry, tabs become spaces and blank
 *     lines at its end go
 */
public record NewEntry(
    Optional<String> keyword,
    Optional<String> priority,
    String title,
    List<String> tags,
    Optional<When> scheduled,
    Optional<When> deadline,
    List<Property> properties,
    String body) {
  public NewEntry {
    Objects.requireNonNull(keyword);
    Objects.requireNonNull(priority);
    Objects.requireNonNull(title);
    tags = List.copyOf(tags);
    Objects.requireNonNull(scheduled);
    Objects.requireNonNull(deadline);
    properties = List.copyOf(properties);
    Objects.requireNonNull(body);
  }

  /** Returns a plain heading. */
  public static NewEntry titled(String title) {
    return new NewEntry(
        Optional.empty(),
        Optional.empty(),
        title,
        List.of(),
        Optional.empty(),
        Optional.empty(),
        List.of(),
        "");
  }

  /** A date of the planning line; its day name is added when it is written. */
  public record When(
      LocalDate date,
      Optional<ClockTime> start,
      Optional<ClockTime> end,
      Optional<Repeater> repeater,
      Optional<Delay> delay) {
    /**
     * @throws IllegalArgumentException if there is an end without a start, or a year that has not
     *     four digits
     */
    public When {
      Objects.requireNonNull(date);
      if (end.isPresent() && start.isEmpty()) {
        throw new IllegalArgumentException("end time without a start time");
      }
      if (date.getYear() < 0 || date.getYear() > 9999) {
        throw new IllegalArgumentException("a year has four digits");
      }
    }

    public static When on(LocalDate date) {
      return new When(date, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }
  }

  /** Describes the sizes only (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "NewEntry[title="
        + title.length()
        + ", tags="
        + tags.size()
        + ", properties="
        + properties.size()
        + ", body="
        + body.length()
        + "]";
  }
}
