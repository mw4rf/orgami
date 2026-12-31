package orgami.engine.history;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * An entry that is not the same in two versions. Entries are given by their place in {@code
 * Document.allEntries}, {@link EntryPairs#TOP} for the text before the first headline.
 */
public sealed interface ChangedEntry {
  /**
   * An entry that both versions have.
   *
   * @param heading its heading line in the later text, without the terminator; empty for {@code
   *     TOP}
   * @param facts what changed, at least one, each kind in the order of {@link EntryFact}
   */
  record Changed(int earlier, int later, Span heading, List<EntryFact> facts)
      implements ChangedEntry {
    public Changed {
      facts = List.copyOf(facts);
      if (facts.isEmpty()) {
        throw new IllegalArgumentException("no change");
      }
    }

    /** Returns the fact of one kind; the first one if there are several. */
    public <T extends EntryFact> Optional<T> fact(Class<T> kind) {
      return facts.stream().filter(kind::isInstance).map(kind::cast).findFirst();
    }
  }

  /**
   * An entry that only the later version has.
   *
   * @param heading its heading line in the later text, without the terminator
   */
  record Added(int later, Span heading) implements ChangedEntry {}

  /**
   * An entry that only the earlier version has.
   *
   * @param heading its heading line in the earlier text, without the terminator
   * @param text the entry without those in it, in the earlier text
   * @param at the offset of the later text where it stood
   */
  record Removed(int earlier, Span heading, Span text, int at) implements ChangedEntry {}
}
