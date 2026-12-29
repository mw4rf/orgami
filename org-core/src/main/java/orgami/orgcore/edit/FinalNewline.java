package orgami.orgcore.edit;

/**
 * What a change does to the newline at the end of a file. An empty file is complete, also with a
 * byte order mark: no line of it lacks a newline.
 */
public enum FinalNewline {
  /** The file ends with a newline, before and after. */
  KEPT(true, true),
  /** The missing newline is added, as Emacs does when it saves. */
  ADDED(false, true),
  /** The newline is taken away. Only the inverse of {@link #ADDED} does it. */
  REMOVED(true, false),
  /** The newline is missing before and after. No write leaves a file so. */
  ABSENT(false, false);

  private final boolean before;
  private final boolean after;

  FinalNewline(boolean before, boolean after) {
    this.before = before;
    this.after = after;
  }

  /** Returns what happens to the final newline between two texts. */
  public static FinalNewline between(String before, String after) {
    return of(isComplete(before), isComplete(after));
  }

  private static FinalNewline of(boolean before, boolean after) {
    if (before) {
      return after ? KEPT : REMOVED;
    }
    return after ? ADDED : ABSENT;
  }

  private static boolean isComplete(String text) {
    return text.isEmpty() || text.equals("\uFEFF") || text.endsWith("\n");
  }

  FinalNewline inverse() {
    return of(after, before);
  }

  FinalNewline then(FinalNewline second) {
    return of(before, second.after);
  }
}
