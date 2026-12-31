package orgami.app.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What is displayed of the changes of a text, beside its lines and between them: {@link
 * EditorControl#setMarks}. Lines are those of the document. Immutable.
 *
 * <p>Invariant: nothing of it is a part of the text. What was removed stands between two lines and
 * has no place that the caret, a search or an edit could reach.
 *
 * <p>For a text that is being written there are {@link #beside} marks only: these add no line to
 * what is displayed, so that nothing moves under the hands of who writes.
 */
public final class LineMarks {
  /** No mark at all. */
  public static final LineMarks NONE = new LineMarks(new Mark[0], new TreeMap<>(), false, false);

  /** What a line has become. */
  public enum Kind {
    /** All of it is new. */
    ADDED,
    /** A part of it is new or gone. */
    CHANGED
  }

  /** The characters of a line from a column to another that are new. */
  public record Range(int start, int end) {}

  /**
   * A few words at the end of a line.
   *
   * @param text as short as it can be
   * @param spoken the same for a screen reader, in whole words
   */
  public record Label(String text, String spoken) {
    /** Without the words, which may be those of a file. */
    @Override
    public String toString() {
      return "Label[]";
    }
  }

  /** A part of a line that is displayed: what is gone, or what was around it and is not. */
  public record Piece(String text, boolean struck) {
    /** Without the text. */
    @Override
    public String toString() {
      return "Piece[length=" + text.length() + ", struck=" + struck + "]";
    }
  }

  /** A line of a former text, as it is displayed. */
  public record Former(List<Piece> pieces) {
    /** What stands before such a line, where it is displayed and where it is copied. */
    public static final String PREFIX = "− ";

    public Former {
      pieces = List.copyOf(pieces);
    }

    /** As it is copied. */
    String text() {
      StringBuilder text = new StringBuilder(PREFIX);
      pieces.forEach(piece -> text.append(piece.text()));
      return text.toString();
    }
  }

  /**
   * What stood before a line and is gone.
   *
   * @param word what became of it, if it stands as one line that opens; empty otherwise
   * @param lines at least one
   * @param first how many of them are displayed until it is opened
   * @param passages what the maker of the marks calls it by
   */
  public record Removed(
      Optional<String> word, List<Former> lines, int first, List<Integer> passages) {
    public Removed {
      lines = List.copyOf(lines);
      passages = List.copyOf(passages);
      if (lines.isEmpty() || first < 1 || first > lines.size()) {
        throw new IllegalArgumentException("no line of display");
      }
    }

    boolean opens() {
      return first < lines.size();
    }
  }

  /**
   * What a line has.
   *
   * @param kind nothing if the line is as it was
   * @param gone whether something was removed before the line, all of its lines
   * @param added in order, without overlap; what is tinted and underlined
   * @param labels at the end of the line
   * @param removed what is displayed before the line
   */
  public record Mark(
      Optional<Kind> kind,
      boolean gone,
      List<Range> added,
      List<Label> labels,
      List<Removed> removed) {
    public Mark {
      added = List.copyOf(added);
      labels = List.copyOf(labels);
      removed = List.copyOf(removed);
    }

    /** Whether the line, or the place before it, changed. */
    public boolean isChange() {
      return kind.isPresent() || gone;
    }

    Mark beside() {
      return new Mark(kind, gone, List.of(), labels, List.of());
    }
  }

  /** What a line without changes has. */
  public static final Mark PLAIN =
      new Mark(Optional.empty(), false, List.of(), List.of(), List.of());

  /**
   * Lines without change that a fold hides.
   *
   * @param words displayed in their place
   */
  record Gap(int last, String words) {}

  /** By line, and one more for what stands after the last one; null for a line without any. */
  private final Mark[] marks;

  /** By the line that is the header of the fold. */
  private final TreeMap<Integer, Gap> gaps;

  private final boolean between;

  /** Whether the text is one that is being written. */
  private final boolean writing;

  private LineMarks(Mark[] marks, TreeMap<Integer, Gap> gaps, boolean between, boolean writing) {
    this.marks = marks;
    this.gaps = gaps;
    this.between = between;
    this.writing = writing;
  }

  /**
   * Makes the marks of a text.
   *
   * @param byLine one for each line, and one more for what was removed after the last one, whose
   *     other parts are empty
   */
  public static LineMarks of(List<Mark> byLine) {
    Mark[] marks =
        byLine.stream().map(mark -> mark.equals(PLAIN) ? null : mark).toArray(Mark[]::new);
    if (Arrays.stream(marks).allMatch(Objects::isNull)) {
      return NONE;
    }
    boolean between =
        Arrays.stream(marks).anyMatch(mark -> mark != null && !mark.removed().isEmpty());
    return new LineMarks(marks, new TreeMap<>(), between, false);
  }

  /** Only what stands beside the lines, for a text that is being written. */
  public LineMarks beside() {
    Mark[] now =
        Arrays.stream(marks).map(mark -> mark == null ? null : mark.beside()).toArray(Mark[]::new);
    return new LineMarks(now, new TreeMap<>(), false, true);
  }

  /** The same with words in the place of hidden lines, given by the header of their fold. */
  LineMarks with(TreeMap<Integer, Gap> hidden) {
    return new LineMarks(marks, hidden, between, writing);
  }

  public boolean isEmpty() {
    return marks.length == 0;
  }

  /** The number of lines of the text; what is there after the last one has this number. */
  int lines() {
    return Math.max(0, marks.length - 1);
  }

  /** What a line has; {@link #PLAIN} if there is nothing. */
  public Mark at(int line) {
    Mark mark = line < marks.length ? marks[line] : null;
    return mark == null ? PLAIN : mark;
  }

  /** Whether nothing of it may add a line to what is displayed. */
  boolean isWriting() {
    return writing;
  }

  /** Whether something may be displayed between two lines. */
  boolean isBetween() {
    return between || !gaps.isEmpty();
  }

  /** Whether a line is the header of a fold that has words instead of its sign. */
  Optional<Gap> gapOf(int header) {
    return Optional.ofNullable(gaps.get(header));
  }

  /** The header of the lines without change that end before a line, or -1. */
  int gapBefore(int line) {
    Map.Entry<Integer, Gap> gap = gaps.lowerEntry(line);
    return gap != null && gap.getValue().last() == line - 1 ? gap.getKey() : -1;
  }

  List<Integer> gapHeaders() {
    return List.copyOf(gaps.keySet());
  }

  /**
   * The first lines of the changes: lines that follow each other are one change, but an entry with
   * something to say of itself begins another one. What was removed after the last line is at the
   * last line.
   */
  public List<Integer> changes() {
    List<Integer> changes = new ArrayList<>();
    boolean before = false;
    for (int line = 0; line < marks.length; line++) {
      boolean here = at(line).isChange();
      int place = Math.min(line, lines() - 1);
      if (here
          && (!before || !at(line).labels().isEmpty())
          && (changes.isEmpty() || changes.getLast() != place)) {
        changes.add(place);
      }
      before = here;
    }
    return List.copyOf(changes);
  }

  /**
   * The marks where the lines are after a change of the text, until they are made again. A line
   * that was replaced keeps the mark of the first one.
   */
  LineMarks follow(int start, int oldEnd, int newEnd) {
    if (isEmpty() || oldEnd == newEnd) {
      return this;
    }
    Mark[] now = new Mark[Math.max(1, marks.length + newEnd - oldEnd)];
    System.arraycopy(marks, 0, now, 0, Math.min(start + 1, Math.min(marks.length, now.length)));
    int rest = Math.min(marks.length - oldEnd - 1, now.length - newEnd - 1);
    if (rest > 0) {
      System.arraycopy(marks, oldEnd + 1, now, newEnd + 1, rest);
    }
    return new LineMarks(now, new TreeMap<>(), between, writing);
  }

  /** Describes the sizes only: the texts are those of a file. */
  @Override
  public String toString() {
    return "LineMarks[lines=" + lines() + ", changes=" + changes().size() + "]";
  }
}
