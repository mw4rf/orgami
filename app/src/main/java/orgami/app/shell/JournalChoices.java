package orgami.app.shell;

import java.util.Set;

/**
 * How the user has the day of the Journal. Immutable.
 *
 * @param parts the parts that they have folded, or unfolded if they are folded at first, by the
 *     words of {@code ui.journal.parts}
 * @param hours whether Schedule is shown as hours, and not as a list
 */
public record JournalChoices(Set<String> parts, boolean hours) {
  public static final JournalChoices NONE = new JournalChoices(Set.of(), false);

  public JournalChoices {
    parts = Set.copyOf(parts);
  }

  /** Describes the size only: a section has the name that the user gave it. */
  @Override
  public String toString() {
    return "JournalChoices[parts=" + parts.size() + ", hours=" + hours + "]";
  }
}
