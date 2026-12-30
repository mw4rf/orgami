package orgami.engine.operations;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.OrgDate;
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
    Optional<PlannedDate> scheduled,
    Optional<PlannedDate> deadline,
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

  /**
   * A date of the planning line; its day name is added when it is written.
   *
   * @param byCommand whether the line is as {@code org-schedule} writes it once the entry is there,
   *     and not as a template has it: with {@code format.adapt_indentation} the command indents the
   *     line at the top level too (oracle {@code capture-then-schedule-adapt-indentation})
   */
  public record PlannedDate(
      When when, Optional<Repeater> repeater, Optional<Delay> delay, boolean byCommand) {
    public PlannedDate {
      Objects.requireNonNull(when);
      Objects.requireNonNull(repeater);
      Objects.requireNonNull(delay);
    }

    /** Makes a date of a template. */
    public PlannedDate(When when, Optional<Repeater> repeater, Optional<Delay> delay) {
      this(when, repeater, delay, false);
    }

    /** Returns the date that the command writes for a day. */
    public static PlannedDate byCommand(LocalDate day) {
      return new PlannedDate(When.day(OrgDate.of(day)), Optional.empty(), Optional.empty(), true);
    }

    /** Returns a date without repeater and warning. */
    public static PlannedDate of(When when) {
      return new PlannedDate(when, Optional.empty(), Optional.empty());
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
