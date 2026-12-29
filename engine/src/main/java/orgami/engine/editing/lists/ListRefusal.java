package orgami.engine.editing.lists;

import java.util.Locale;
import java.util.Objects;
import orgami.engine.operations.Refusal;

/** Why a command is not carried out. */
public sealed interface ListRefusal {
  /** Returns the key of the message for the user. */
  String key();

  /** The reason of the operation on files that does the same, such as toggling a checkbox. */
  record ByOperation(Refusal reason) implements ListRefusal {
    public ByOperation {
      Objects.requireNonNull(reason);
    }

    @Override
    public String key() {
      return reason.key();
    }
  }

  /** The reasons that only these commands have. */
  enum ByCommand implements ListRefusal {
    /** The first item of a list has none before it under which it could go. */
    FIRST_ITEM_INDENTED,
    /** The item is at the first level of its list. */
    TOP_ITEM_OUTDENTED,
    /** The item has children, and would leave them behind. */
    CHILDREN_LEFT_BEHIND,
    /** The whole list is at the margin. */
    LIST_AT_MARGIN,
    /** There is no item before this one in its list. */
    NO_ITEM_ABOVE,
    /** There is no item after this one in its list. */
    NO_ITEM_BELOW,
    /** The item starts with a time that runs, and a new one would need a timer. */
    TIMER_LIST,
    /** A box in lower case, which Emacs would write a second time. */
    LOWER_CASE_BOX,
    /** Emacs loses the place of the children here, and breaks their indentation. */
    CHILDREN_MISPLACED,
    /** The text would have other headlines after the change. */
    TEXT_READ_DIFFERENTLY;

    @Override
    public String key() {
      return "editor.list." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }
}
