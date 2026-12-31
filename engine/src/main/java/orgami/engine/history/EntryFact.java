package orgami.engine.history;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * One thing that changed in an entry that both versions have, in the words of Org. Texts are as in
 * the files. No fact is about something that is the same in both.
 */
public sealed interface EntryFact {
  /** The task keyword; empty for none. */
  record State(Optional<String> from, Optional<String> to) implements EntryFact {
    public State {
      requireChange(from, to);
    }

    @Override
    public String toString() {
      return "State[]";
    }
  }

  /** The priority without its brackets, such as {@code A}; empty for none. */
  record Priority(Optional<String> from, Optional<String> to) implements EntryFact {
    public Priority {
      requireChange(from, to);
    }

    @Override
    public String toString() {
      return "Priority[]";
    }
  }

  /** The tags of the entry itself. That they are in another order is no fact. */
  record Tags(List<String> added, List<String> removed) implements EntryFact {
    public Tags {
      added = List.copyOf(added);
      removed = List.copyOf(removed);
      if (added.isEmpty() && removed.isEmpty()) {
        throw new IllegalArgumentException("no change");
      }
    }

    @Override
    public String toString() {
      return "Tags[added=" + added.size() + ", removed=" + removed.size() + "]";
    }
  }

  /**
   * A date of the planning line.
   *
   * @param from the timestamp as written, brackets, repeater and delay included; empty for none
   */
  record Planned(PlanningKeyword which, Optional<String> from, Optional<String> to)
      implements EntryFact {
    public Planned {
      Objects.requireNonNull(which);
      requireChange(from, to);
    }

    @Override
    public String toString() {
      return "Planned[" + which + "]";
    }
  }

  /**
   * A line of the property drawer. If there are several with one name, each is a property.
   *
   * @param name as written, with the {@code +} of a value that extends another
   * @param from the value, empty if there was no such line; a line without value has the value ""
   */
  record Property(String name, Optional<String> from, Optional<String> to) implements EntryFact {
    public Property {
      Objects.requireNonNull(name);
      requireChange(from, to);
    }

    @Override
    public String toString() {
      return "Property[]";
    }
  }

  /**
   * The title, with the word {@code COMMENT} if there is one. A statistics cookie that counts
   * otherwise is no fact.
   */
  record Title(String from, String to) implements EntryFact {
    public Title {
      requireChange(from, to);
    }

    @Override
    public String toString() {
      return "Title[]";
    }
  }

  /**
   * The number of stars, of an entry that stayed where it was in the text. The entries that went
   * with their parent do not say it, nor does one that {@link Moved}.
   */
  record Level(int from, int to) implements EntryFact {
    public Level {
      requireChange(from, to);
    }
  }

  /**
   * The entry is at another place in the file. Those that went with it do not say it. The paths are
   * the titles from the first level down to the parent; they are equal if the entry changed its
   * place among its neighbours.
   */
  record Moved(List<String> from, List<String> to) implements EntryFact {
    public Moved {
      from = List.copyOf(from);
      to = List.copyOf(to);
    }

    @Override
    public String toString() {
      return "Moved[]";
    }
  }

  /** What Org records of the entry: changes of state and of dates, notes, clocks. */
  record Log() implements EntryFact {}

  /**
   * The text of the entry, the entries in it left out. How lines end is no fact, nor are the blank
   * lines after the text, nor its indentation if the level of the entry changed.
   *
   * @param passages the number of stretches of lines that changed, 1 or more
   */
  record Body(int passages) implements EntryFact {
    public Body {
      if (passages < 1) {
        throw new IllegalArgumentException("no change");
      }
    }
  }

  private static void requireChange(Object from, Object to) {
    if (from.equals(to)) {
      throw new IllegalArgumentException("no change");
    }
  }
}
