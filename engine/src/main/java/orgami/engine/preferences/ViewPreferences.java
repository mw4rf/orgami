package orgami.engine.preferences;

import java.util.List;
import java.util.Optional;

/**
 * An entry of {@code view}: a named page made of blocks.
 *
 * @param key selection key, one character or more
 * @param blocks at least one
 */
public record ViewPreferences(String name, Optional<String> key, List<Block> blocks) {
  /**
   * The word of {@code sum} for the time clocked on the entries, in any letter case. Org keeps this
   * name for the same thing, so that no property has it.
   */
  public static final String CLOCKED_TIME = "CLOCKSUM";

  public ViewPreferences {
    blocks = List.copyOf(blocks);
  }

  /**
   * One list with its presentation: the entries that match a query or, with {@code agenda}, what
   * the agenda shows on some days.
   *
   * @param title may be empty
   * @param query in the query language; not checked here. Only a block with {@code agenda} may have
   *     an empty one, which leaves nothing out.
   * @param agenda the days shown, from today for a number of days, else the day, week, fortnight,
   *     month or year that today is in
   * @param sort sort criteria, the first one deciding first; not checked here
   * @param columns keys of the properties shown as columns
   * @param sum key of the property to add up, or {@link #CLOCKED_TIME}
   * @param period the only days whose entries are listed, as a date filter of the query language or
   *     as {@code clocked:} with the same dates; not checked here
   */
  public record Block(
      String title,
      String query,
      Optional<AgendaPreferences.Span> agenda,
      GroupBy groupBy,
      List<String> sort,
      List<String> columns,
      Optional<String> sum,
      Optional<String> period) {
    public Block {
      sort = List.copyOf(sort);
      columns = List.copyOf(columns);
    }

    /** Makes a block without period. */
    public Block(
        String title,
        String query,
        Optional<AgendaPreferences.Span> agenda,
        GroupBy groupBy,
        List<String> sort,
        List<String> columns,
        Optional<String> sum) {
      this(title, query, agenda, groupBy, sort, columns, sum, Optional.empty());
    }

    /** Returns whether {@code sum} asks for the clocked time. */
    public boolean sumsClockedTime() {
      return sum.filter(CLOCKED_TIME::equalsIgnoreCase).isPresent();
    }

    /** Returns the same block with another query. */
    public Block withQuery(String other) {
      return new Block(title, other, agenda, groupBy, sort, columns, sum, period);
    }

    /** Returns the same block in another order. */
    public Block withSort(List<String> other) {
      return new Block(title, query, agenda, groupBy, other, columns, sum, period);
    }

    /** Returns the same block for another period. */
    public Block withPeriod(String other) {
      return new Block(title, query, agenda, groupBy, sort, columns, sum, Optional.of(other));
    }
  }

  /** What the rows of a block are grouped by. */
  public sealed interface GroupBy {}

  /** A grouping that every workspace has. */
  public enum NamedGroup implements GroupBy, PreferenceWord {
    DAY("day"),
    /** The month of what would be the day. */
    MONTH("month"),
    CATEGORY("category"),
    KEYWORD("keyword"),
    TAG("tag"),
    PARENT("parent"),
    FILE("file"),
    NONE("none");

    private final String word;

    NamedGroup(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /**
   * The value of a property, written {@code property:KEY}.
   *
   * @param key letter case does not matter
   */
  public record PropertyGroup(String key) implements GroupBy {
    static final String PREFIX = "property:";
  }
}
