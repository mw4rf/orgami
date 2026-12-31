package orgami.app.editor;

import java.util.Optional;
import orgami.orgcore.tree.CheckboxState;

/**
 * How a line stands in a page: its margin, and what is drawn before it in the place of characters
 * that are hidden. Without one, a line is as wide as the editor and has nothing before it.
 *
 * @param depth how many sections it is in, its own included for the title of one
 * @param indent how many lists it is in
 * @param signs how many signs the text goes past, when it goes on under that of an item
 * @param sign what is drawn before the text
 * @param prefix the characters at the start that a click never puts the caret among, as they are
 *     hidden; 0 for none
 * @param away whether the line takes no room at all
 * @param ground whether the line stands on the ground of a table or of a block
 * @param first whether it is the first line of its paragraph, table or block
 * @param last whether it is the last one
 * @param checked whether it is of an item that is done
 */
public record LineFrame(
    int depth,
    int indent,
    int signs,
    Sign sign,
    int prefix,
    boolean away,
    boolean ground,
    boolean first,
    boolean last,
    boolean checked) {
  /** What is drawn before a line. */
  public sealed interface Sign {}

  public record None() implements Sign {}

  /** The sign of a line that has none. */
  public static final Sign NONE = new None();

  public record Bullet() implements Sign {}

  /** The number of an item without a box. */
  public record Number(String text) implements Sign {
    @Override
    public String toString() {
      return "Number";
    }
  }

  /** The box of an item, after its number if it has one. */
  public record Box(CheckboxState state, Optional<String> number) implements Sign {
    @Override
    public String toString() {
      return "Box[" + state + "]";
    }
  }

  /** What folds the lines below a title. */
  public record Triangle(int level) implements Sign {}

  /**
   * The state of a title that has one, after the triangle if it has one.
   *
   * @param round whether it is a ring and not a box
   * @param triangle the level of the title if something is below it, else 0
   */
  public record Task(boolean done, boolean round, int triangle) implements Sign {}
}
