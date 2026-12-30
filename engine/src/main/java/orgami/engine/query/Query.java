package orgami.engine.query;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A query of the search language (plan/UI.md §4). Immutable.
 *
 * <p>{@link QueryParser} makes it from a text; {@link #print} gives back a text that is read as an
 * equal query, if the query is not nested deeper than {@link QueryParser#MAX_DEPTH}. {@link
 * QueryMatcher} applies it.
 */
public sealed interface Query {
  /** Returns the usual spelling of this query. */
  default String print() {
    return QueryPrinter.print(this);
  }

  /**
   * Every part holds.
   *
   * @param parts two or more
   */
  record And(List<Query> parts) implements Query {
    public And {
      parts = twoOrMore(parts);
    }
  }

  /**
   * One part holds at least.
   *
   * @param parts two or more
   */
  record Or(List<Query> parts) implements Query {
    public Or {
      parts = twoOrMore(parts);
    }
  }

  record Not(Query part) implements Query {}

  /** What the task keyword says, whichever it is. */
  record State(Status status) implements Query {
    /** A state of a task. */
    public enum Status {
      /** It has a keyword: it is a task. */
      ANY,
      /** It has none. */
      NONE,
      ACTIVE,
      DONE
    }
  }

  /** What the preferences and the entries below say of an entry. */
  enum Condition implements Query {
    /** The entry is selected by {@code projects.match}. */
    PROJECT(QueryWords.PROJECT),
    /** It is a project without a next action (oracle {@code tasks/projects.org.*.stuck}). */
    STUCK(QueryWords.STUCK),
    /** It is an open task that waits for others or for its checkboxes, as the preferences ask. */
    BLOCKED(QueryWords.BLOCKED);

    private final String word;

    Condition(String word) {
      this.word = word;
    }

    /** Returns the word of the language. */
    String word() {
      return word;
    }
  }

  /** The entry has this task keyword. */
  record Keyword(String word) implements Query {
    public Keyword {
      notEmpty(word);
    }
  }

  /** The entry has this tag, or inherits it. */
  record Tag(String name) implements Query {
    public Tag {
      notEmpty(name);
    }
  }

  /** The entry is of this category. */
  record Category(String name) implements Query {
    public Category {
      notEmpty(name);
    }
  }

  /**
   * The priority compares with another. {@code GREATER} means more important: A is greater than B.
   * An entry without cookie has the default priority of its file.
   *
   * @param comparison not {@code CONTAINS}
   * @param priority a capital letter or a number from 0 to 64
   */
  record Priority(Comparison comparison, String priority) implements Query {
    private static final Pattern VALUE = Pattern.compile("[A-Z]|[0-9]|[1-5][0-9]|6[0-4]");

    public Priority {
      if (comparison == Comparison.CONTAINS || !isPriority(priority)) {
        throw new IllegalArgumentException("not a comparison of priorities");
      }
    }

    static boolean isPriority(String text) {
      return VALUE.matcher(text).matches();
    }
  }

  /**
   * The level compares with another. The first one is 1; if the file has odd levels only, they
   * count 1, 2, 3, as for Org (oracle {@code tasks/projects-odd.org.stuck}).
   *
   * @param comparison not {@code CONTAINS}
   * @param level at least 1
   */
  record Level(Comparison comparison, int level) implements Query {
    /** More digits than any file has stars. */
    private static final Pattern VALUE = Pattern.compile("[1-9][0-9]{0,8}");

    public Level {
      if (comparison == Comparison.CONTAINS || level < 1) {
        throw new IllegalArgumentException("not a comparison of levels");
      }
    }

    static boolean isLevel(String text) {
      return VALUE.matcher(text).matches();
    }
  }

  /**
   * The entry has a property, inherited if the preferences say so, and its value passes the test.
   *
   * @param key whatever its letter case
   */
  record Property(String key, Optional<ValueTest> test) implements Query {
    public Property {
      notEmpty(key);
    }
  }

  /** A comparison of the value of a property, which its type decides. */
  record ValueTest(Comparison comparison, String value) {}

  /** A date of the entry passes a test. */
  record Dated(DateField field, DateTest test) implements Query {}

  /**
   * The entry is in a file.
   *
   * @param path names that end the path of the file, without extension if one likes; with a slash
   *     at the end, names of directories above it. A star stands for any part of a name.
   */
  record InFile(String path) implements Query {
    public InFile {
      notEmpty(path);
    }
  }

  /** The title or the body has a text, whatever the letter case. */
  record Text(String text) implements Query {
    public Text {
      notEmpty(text);
    }
  }

  private static List<Query> twoOrMore(List<Query> parts) {
    if (parts.size() < 2) {
      throw new IllegalArgumentException("fewer than two parts");
    }
    return List.copyOf(parts);
  }

  private static void notEmpty(String text) {
    if (text.isEmpty()) {
      throw new IllegalArgumentException("empty");
    }
  }
}
