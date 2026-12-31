package orgami.app.history;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** What is brought into view in the text of a version. No {@code toString} shows a title. */
public sealed interface Sight {
  /** Where the text begins; from another version, the place where the caret was. */
  record Nothing() implements Sight {}

  /**
   * An entry. One that the version does not have is not looked for elsewhere: nothing moves.
   *
   * @param id its {@code ID}, by which it is found if the version has it
   * @param titles those of the entries above it and its own, from the top; for a version in which
   *     no entry has the {@code ID}, or without one
   */
  record Entry(Optional<String> id, List<String> titles) implements Sight {
    public Entry {
      Objects.requireNonNull(id);
      titles = List.copyOf(titles);
    }

    @Override
    public String toString() {
      return "Entry[]";
    }
  }

  /** A part of the text of the version, by its offsets there; it is selected. */
  record Range(Span span) implements Sight {
    public Range {
      Objects.requireNonNull(span);
    }
  }
}
