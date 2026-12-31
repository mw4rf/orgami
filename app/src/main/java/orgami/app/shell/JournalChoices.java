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
 */
public record JournalChoices(Set<String> parts, String level, boolean hours) {
  public static final JournalChoices NONE = new JournalChoices(Set.of());

  /** The level is the one at first, and Schedule a list. */
  public JournalChoices(Set<String> parts) {
    this(parts, "", false);
  }

  public JournalChoices {
    parts = Set.copyOf(parts);
  }

  /** Describes the size only: a section has the name that the user gave it. */
  @Override
  public String toString() {
    return "JournalChoices[parts=" + parts.size() + ", hours=" + hours + "]";
  }
}
