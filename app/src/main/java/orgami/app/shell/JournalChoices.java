package orgami.app.shell;

import java.util.Set;
import orgami.app.journal.JournalLevel;

/**
 * How the user has the Journal. Immutable.
 *
 * @param parts the parts that they have folded, or unfolded if they are folded at first, by the
 *     words of {@code ui.journal.parts}
 * @param level how much of the journal is shown, by the word of {@link JournalLevel}; empty as long
 *     as the user has chosen none
 * @param hours whether Schedule is shown as hours, and not as a list
 * @param under the lists under the note that are folded, by their words
 */
public record JournalChoices(Set<String> parts, String level, boolean hours, Set<String> under) {
  public static final JournalChoices NONE = new JournalChoices(Set.of());

  /** The level is the one at first, Schedule a list, and what is under the note open. */
  public JournalChoices(Set<String> parts) {
    this(parts, "", false, Set.of());
  }

  public JournalChoices {
    parts = Set.copyOf(parts);
    under = Set.copyOf(under);
  }

  /** Describes the size only: a section has the name that the user gave it. */
  @Override
  public String toString() {
    return "JournalChoices[parts="
        + parts.size()
        + ", hours="
        + hours
        + ", under="
        + under.size()
        + "]";
  }
}
