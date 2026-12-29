package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.timestamp.DateStamp;

/**
 * The lines of a record of the log, without indentation, as {@code org-log-note-headings} and
 * {@code org-store-log-note} give them.
 */
final class LogText {
  /** Under the text of the item, after the bullet. */
  private static final String CONTINUED = "  ";

  private LogText() {}

  /** The record of a change of state; the keywords are padded (oracle {@code todo-mark-time-*}). */
  static String state(Optional<String> from, Optional<String> to, DateStamp now) {
    return "State " + padded(to) + " from " + padded(from) + " " + now.format();
  }

  /** The record of a completion with a note (oracle {@code todo-done-log-note}). */
  static String closing(DateStamp now) {
    return "CLOSING NOTE " + now.format();
  }

  private static String padded(Optional<String> state) {
    String quoted = state.map(word -> "\"" + word + "\"").orElse("");
    return quoted + " ".repeat(Math.max(0, 12 - quoted.length()));
  }

  /**
   * Returns the lines of a record.
   *
   * @param heading what the record says by itself
   * @param note what the user wrote; empty for a record without note
   */
  static List<String> lines(String heading, String note) {
    List<String> text = noteLines(note);
    List<String> lines = new ArrayList<>();
    lines.add("- " + heading + (text.isEmpty() ? "" : " \\\\"));
    text.forEach(line -> lines.add(line.isEmpty() ? "" : CONTINUED + line));
    return lines;
  }

  /**
   * Returns what Org keeps of a note: not the first lines if they start with a hash and a space,
   * nor the white space at the end, nor one empty line at the start (oracle {@code
   * note-comment-line}, {@code note-lines}, {@code todo-mark-note-lines}).
   */
  private static List<String> noteLines(String note) {
    String text = note.replace("\r\n", "\n");
    while (text.startsWith("# ") && text.indexOf('\n') >= 0) {
      int next = text.indexOf('\n') + 1;
      while (next < text.length() && " \t\n".indexOf(text.charAt(next)) >= 0) {
        next++;
      }
      text = text.substring(next);
    }
    text = text.stripTrailing();
    if (text.isEmpty()) {
      return List.of();
    }
    return List.of((text.startsWith("\n") ? text.substring(1) : text).split("\n", -1));
  }
}
