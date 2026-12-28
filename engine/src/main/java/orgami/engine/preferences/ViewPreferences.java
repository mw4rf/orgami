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
  public ViewPreferences {
    blocks = List.copyOf(blocks);
  }

  /**
   * One query with its presentation.
   *
   * @param title may be empty
   * @param query in the query language; not checked here
   * @param sort sort criteria, the first one deciding first; not checked here
   * @param columns keys of the properties shown as columns
   * @param sum key of the property to add up
   */
  public record Block(
      String title,
      String query,
      GroupBy groupBy,
      List<String> sort,
      List<String> columns,
      Optional<String> sum) {
    public Block {
      sort = List.copyOf(sort);
      columns = List.copyOf(columns);
    }
  }

  /** What the rows of a block are grouped by. */
  public enum GroupBy implements PreferenceWord {
    DAY("day"),
    CATEGORY("category"),
    KEYWORD("keyword"),
    TAG("tag"),
    PARENT("parent"),
    FILE("file"),
    NONE("none");

    private final String word;

    GroupBy(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
