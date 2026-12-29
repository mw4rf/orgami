package orgami.app.editor.keys;

import orgami.app.editor.text.TextPoint;

/**
 * A motion of the Vim profile: where it goes from a character, and what an operator takes of it.
 */
@FunctionalInterface
interface VimMotion {
  /** What an operator takes. */
  enum Reach {
    /** Up to the place, without the character there. */
    EXCLUSIVE,
    /** The character at the place too. */
    INCLUSIVE,
    /** Whole lines. */
    LINES
  }

  /**
   * Where a motion went.
   *
   * @param wanted the column that the next {@code j} or {@code k} looks for, or -1 for that of
   *     {@code to}
   */
  record Target(TextPoint to, Reach reach, int wanted) {
    static Target exclusive(TextPoint to) {
      return new Target(to, Reach.EXCLUSIVE, -1);
    }

    static Target inclusive(TextPoint to) {
      return new Target(to, Reach.INCLUSIVE, -1);
    }
  }

  /** How a motion is used, where that changes where it goes. */
  enum Use {
    MOVE,
    OPERATOR,
    CHANGE
  }

  /**
   * Goes from a character.
   *
   * @param count what was typed before it, or 0
   * @return null if it cannot move, so that the command does nothing
   */
  Target from(TextPoint cursor, int count, Use use);
}
