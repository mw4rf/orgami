package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.LineDiff.Kind;
import orgami.orgcore.edit.LineDiff.Line;

/**
 * The lines of a {@link LineDiff} as they are shown: those that change, a few around them, and how
 * many are left out in between. Immutable.
 */
public record DiffRows(List<Row> rows, int added, int removed) {
  public static final DiffRows EMPTY = new DiffRows(List.of(), 0, 0);

  /** The lines kept before and after each change. */
  private static final int CONTEXT = 3;

  /** A longer line would take long to lay out and fill the view. */
  static final int LONGEST = 2_000;

  /** A row of the view. */
  public sealed interface Row {}

  /** Lines that are the same in both texts and are not shown. */
  public record Gap(int lines) implements Row {}

  /**
   * A line of one of the two texts, or of both.
   *
   * @param number from 1, in the text of before for a removed line, in that of after for others
   * @param text without its end; it may be the start only
   * @param cut how many characters are left out at the end
   */
  public record TextRow(Kind kind, int number, String text, Ending ending, int cut) implements Row {
    /** Describes the place only. */
    @Override
    public String toString() {
      return "TextRow[" + kind + ", " + number + "]";
    }
  }

  /** How a line ends. */
  public enum Ending {
    LF,
    CRLF,
    /** It is the last one, without a newline. */
    NONE
  }

  public DiffRows {
    rows = List.copyOf(rows);
  }

  public static DiffRows of(LineDiff diff) {
    List<Line> lines = diff.lines();
    boolean[] near = new boolean[lines.size()];
    int added = 0;
    int removed = 0;
    for (int i = 0; i < near.length; i++) {
      Kind kind = lines.get(i).kind();
      if (kind != Kind.KEPT) {
        added += kind == Kind.ADDED ? 1 : 0;
        removed += kind == Kind.REMOVED ? 1 : 0;
        for (int j = Math.max(0, i - CONTEXT); j <= Math.min(near.length - 1, i + CONTEXT); j++) {
          near[j] = true;
        }
      }
    }
    List<Row> rows = new ArrayList<>();
    int hidden = 0;
    for (int i = 0; i < near.length; i++) {
      Line line = lines.get(i);
      if (line.text().isEmpty()) {
        // What follows the last newline is no line.
        continue;
      }
      if (!near[i]) {
        hidden++;
        continue;
      }
      if (hidden > 0) {
        rows.add(new Gap(hidden));
        hidden = 0;
      }
      rows.add(row(line));
    }
    if (hidden > 0) {
      rows.add(new Gap(hidden));
    }
    return new DiffRows(rows, added, removed);
  }

  private static TextRow row(Line line) {
    String text = line.text();
    Ending ending =
        text.endsWith("\r\n") ? Ending.CRLF : text.endsWith("\n") ? Ending.LF : Ending.NONE;
    int end = text.length() - (ending == Ending.CRLF ? 2 : ending == Ending.LF ? 1 : 0);
    int shown = Math.min(end, LONGEST);
    if (shown < end && Character.isHighSurrogate(text.charAt(shown - 1))) {
      shown--;
    }
    // A lone carriage return would break the line in the view and not in the file.
    return new TextRow(
        line.kind(),
        line.number() + 1,
        text.substring(0, shown).replace('\r', '\u240d'),
        ending,
        end - shown);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DiffRows[" + rows.size() + ", added=" + added + ", removed=" + removed + "]";
  }
}
