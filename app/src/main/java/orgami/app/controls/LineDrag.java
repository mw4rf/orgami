package orgami.app.controls;

import orgami.app.model.SidebarItem.Key;

/**
 * Something that the pointer drags over the lines of a {@link SidebarView}. Used on the JavaFX
 * Application Thread.
 */
@FunctionalInterface
public interface LineDrag {
  /** How a line shows what a drop on it does. */
  enum Mark {
    /** The line takes it. */
    INTO,
    /** It goes before the line. */
    BEFORE,
    /** It goes after the line. */
    AFTER,
    /** Nothing is marked, and the pointer says no. */
    REFUSED,
    /** Nothing is marked, nor said. */
    NONE
  }

  /**
   * What a line does with it.
   *
   * @param onDrop what a drop does; it says why nothing is done if the line does not take it
   */
  record Reception(Mark mark, Runnable onDrop) {
    public static final Reception NONE = new Reception(Mark.NONE, () -> {});

    /** What is dragged is there already: a drop does nothing, and there is nothing to say. */
    public static final Reception PRESENT = new Reception(Mark.REFUSED, () -> {});
  }

  /**
   * Returns what a line would do now. Asked at each move of the pointer, it must answer at once and
   * change nothing.
   *
   * @param lower whether the pointer is in the lower half of the line
   */
  Reception over(Key line, boolean lower);
}
