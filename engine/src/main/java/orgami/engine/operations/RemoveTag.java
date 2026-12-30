package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;

/**
 * Takes a tag away in a whole file: from every headline that has it, and from the lines {@code
 * #+FILETAGS:} and {@code #+TAGS:}.
 *
 * @param tag as it is written
 */
public record RemoveTag(String tag) implements Operation {
  public RemoveTag {
    Objects.requireNonNull(tag);
  }

  @Override
  public String name() {
    return "remove-tag";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    return TagChange.plan(situation, tag, Optional.empty());
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "RemoveTag[]";
  }
}
