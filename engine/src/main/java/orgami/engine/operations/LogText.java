package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.timestamp.DateStamp;

/**
 * The lines of a record of the log, without indentation, as {@code org-log-note-headings} and
 * {@code org-store-log-note} give them.
 */
final class LogText {
  /** Under the text of the item, after the bullet. */
  static final String CONTINUED = "  ";

  private LogText() {}

  /** The record of a change of state; the keywords are padded (oracle {@code todo-mark-time-*}). */
  static String state(Optional<String> from, Optional<String> to, DateStamp now) {
    return "State " + padded(to) + " from " + padded(from) + " " + now.format();
  }

  /** The record of a completion with a note (oracle {@code todo-done-log-note}). */
  static String closing(DateStamp now) {
    return "CLOSING NOTE " + now.format();
  }

  /** The record of a note that the user adds by itself (oracle {@code note-new}). */
  static String note(DateStamp now) {
    return "Note taken on " + now.format();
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

  /** Returns the lines of the note of a clock, which has no heading; none for an empty note. */
  static List<String> clockNote(String note) {
    List<String> lines = new ArrayList<>();
    for (String line : noteLines(note)) {
      lines.add(lines.isEmpty() ? "- " + line : line.isEmpty() ? "" : CONTINUED + line);
    }
    return lines;
  }

  /**
   * Returns what Org keeps of a note: neither the blanks and empty lines at the start, nor the
   * first lines if they start with a hash and a space, nor the white space at the end (oracle
   * {@code note-leading-blanks}, {@code note-comment-line}, {@code note-hash-alone}, {@code
   * note-trailing-space}).
   */
  private static List<String> noteLines(String note) {
    String text = note.replace("\r\n", "\n");
    int start = textStart(text, 0);
    while (text.startsWith("# ", start) && text.indexOf('\n', start) >= 0) {
      start = textStart(text, text.indexOf('\n', start));
    }
    int end = text.length();
    while (end > start && OrgCharacters.isWhitespace(text.charAt(end - 1))) {
      end--;
    }
    return start == end ? List.of() : List.of(text.substring(start, end).split("\n", -1));
  }

  private static int textStart(String text, int from) {
    int at = from;
    while (at < text.length()
        && (OrgCharacters.isBlank(text.charAt(at)) || text.charAt(at) == '\n')) {
      at++;
    }
    return at;
  }
}
