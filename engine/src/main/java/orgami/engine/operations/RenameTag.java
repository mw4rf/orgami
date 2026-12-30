package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;

/**
 * Gives a tag another name in a whole file: on every headline that has it, and in the lines {@code
 * #+FILETAGS:} and {@code #+TAGS:}. If the other name is a tag already, the two become one, which
 * an entry then has once.
 *
 * @param from the tag as it is written
 * @param to refused if Org would not read it as a tag
 */
public record RenameTag(String from, String to) implements Operation {
  public RenameTag {
    Objects.requireNonNull(from);
    Objects.requireNonNull(to);
  }

  @Override
  public String name() {
    return "rename-tag";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    return TagChange.plan(situation, from, Optional.of(to));
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "RenameTag[]";
  }
}
