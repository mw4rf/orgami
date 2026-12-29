package orgami.engine.editing.structure;

import java.util.Locale;
import java.util.Objects;
import orgami.engine.operations.Refusal;

/** Why a command is refused. */
public sealed interface Obstacle {
  /** Returns the key of the message for the user, such as {@code edit.outside-text}. */
  String key();

  /** A reason of the operation that the command uses. */
  record OfOperation(Refusal refusal) implements Obstacle {
    public OfOperation {
      Objects.requireNonNull(refusal);
    }

    @Override
    public String key() {
      return refusal.key();
    }
  }

  /** A reason of the editor. */
  enum OfEditor implements Obstacle {
    /** Something outside the text of the editor would change, such as a cookie of the parent. */
    OUTSIDE_TEXT,
    /**
     * The entry that is edited would change level, or the text would have a headline that is not in
     * it: only in the whole file can the outline around the entry change.
     */
    LEAVES_ENTRY,
    /** A drawer, a block, a planning line or a headline would be cut or lose its place. */
    CUTS_STRUCTURE,
    /** There is no element on that side, in the same entry, block or drawer. */
    NO_ELEMENT_TO_PASS,
    /** Org may see other elements there than orgami, or moves them in a way that no case shows. */
    UNCLEAR_ELEMENT,
    /** The selected lines, or the one that they pass, have a headline. */
    HEADLINE_IN_LINES,
    /** An item of the list has more than one line, or the selection ends in the middle of one. */
    UNUSUAL_ITEM,
    /** Emacs would write the text of an item in another way: a timestamp, a macro, a snippet. */
    ITEM_TEXT_REWRITTEN,
    /** A drawer cannot contain headlines. */
    HEADLINE_IN_DRAWER,
    /** There is no text in the selection. */
    NOTHING_SELECTED,
    /** The selection does not end at the end of a line. */
    PART_OF_LINE,
    /** Emacs would indent the lines of the drawer. */
    INDENTED_DRAWER;

    @Override
    public String key() {
      return "edit." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }
}
