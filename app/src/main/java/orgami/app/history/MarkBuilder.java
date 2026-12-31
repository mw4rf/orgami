package orgami.app.history;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import orgami.app.editor.LineMarks;
import orgami.app.editor.LineMarks.Former;
import orgami.app.editor.LineMarks.Kind;
import orgami.app.editor.LineMarks.Label;
import orgami.app.editor.LineMarks.Mark;
import orgami.app.editor.LineMarks.Piece;
import orgami.app.editor.LineMarks.Range;
import orgami.app.editor.LineMarks.Removed;
import orgami.app.i18n.Messages;
import orgami.engine.history.ChangedEntry;
import orgami.engine.history.NoteChanges;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * Makes what is displayed of the changes of a note. Pure, and for the background: it goes once
 * through both texts.
 *
 * <p>What is tinted and what is struck is what {@link NoteChanges} says was added and removed, to
 * the character; the ends of the lines are no characters of a line.
 */
final class MarkBuilder {
  /** The lines of a passage that are displayed at first. */
  static final int FIRST = 40;

  /** What is displayed of a line on each side of what is gone. */
  private static final int AROUND = 40;

  /** Stands for the end of a line where nothing else of it is gone. */
  static final String LINE_END = "↵";

  /** A shorter stretch without change is never hidden. */
  private static final int LONGEST_SHOWN = 8;

  /** The lines that stay beside a change. */
  private static final int CONTEXT = 3;

  /**
   * A part of the later text that an editor has.
   *
   * @param start of a line
   */
  record Part(int start, int length) {
    int end() {
      return start + length;
    }
  }

  /** The lines of a text as the editor counts them: after the last line break is one more. */
  private static final class Lines {
    private final String text;
    private final int start;
    private final int[] starts;
    private final int end;

    Lines(String text, int start, int length) {
      this.text = text;
      this.start = start;
      this.end = start + length;
      int[] found = new int[16];
      int count = 1;
      found[0] = start;
      for (int at = text.indexOf('\n', start);
          at >= 0 && at < end;
          at = text.indexOf('\n', at + 1)) {
        if (count == found.length) {
          found = Arrays.copyOf(found, 2 * count);
        }
        found[count++] = at + 1;
      }
      starts = Arrays.copyOf(found, count);
    }

    int count() {
      return starts.length;
    }

    int lineOf(int offset) {
      int found = Arrays.binarySearch(starts, offset);
      return found >= 0 ? found : -found - 2;
    }

    int start(int line) {
      return starts[line];
    }

    /** With its line break. */
    int end(int line) {
      return line + 1 < starts.length ? starts[line + 1] : end;
    }

    int contentEnd(int line) {
      int at = end(line);
      if (at > starts[line] && line + 1 < starts.length) {
        at--;
        if (at > starts[line] && text.charAt(at - 1) == '\r') {
          at--;
        }
      }
      return at;
    }

    String content(int line) {
      return text.substring(start(line), contentEnd(line));
    }
  }

  /** A line of the earlier text of which something is gone, while it is found. */
  private static final class Gone {
    private final int line;
    private final List<Span> struck = new ArrayList<>();

    Gone(int line) {
      this.line = line;
    }
  }

  private final Messages messages;
  private final FactWords words;
  private final OrgFile laterFile;
  private final NoteChanges changes;
  private final Lines earlier;
  private final Lines later;
  private final int count;

  private final boolean[] touched;
  private final boolean[] whole;
  private final boolean[] gone;
  private final List<List<Range>> added = new ArrayList<>();
  private final List<List<Label>> labels = new ArrayList<>();
  private final List<List<Removed>> removed = new ArrayList<>();

  private MarkBuilder(
      OrgFile earlierFile,
      OrgFile laterFile,
      NoteChanges changes,
      Part part,
      Messages messages,
      FactWords words) {
    this.messages = messages;
    this.words = words;
    this.laterFile = laterFile;
    this.changes = changes;
    String before = earlierFile.document().source().text();
    this.earlier = new Lines(before, 0, before.length());
    this.later = new Lines(laterFile.document().source().text(), part.start(), part.length());
    this.count = later.count();
    touched = new boolean[count];
    whole = new boolean[count];
    gone = new boolean[count + 1];
    for (int i = 0; i <= count; i++) {
      added.add(List.of());
      labels.add(List.of());
      removed.add(List.of());
    }
  }

  /**
   * Makes the marks of a text, or of a part of it.
   *
   * @param changes between the two files
   * @param words those of the labels
   */
  static LineMarks of(
      OrgFile earlier,
      OrgFile later,
      NoteChanges changes,
      Part part,
      Messages messages,
      FactWords words) {
    if (changes.isEmpty()) {
      return LineMarks.NONE;
    }
    MarkBuilder builder = new MarkBuilder(earlier, later, changes, part, messages, words);
    builder.add();
    builder.remove();
    builder.label();
    return builder.marks();
  }

  private LineMarks marks() {
    List<Mark> marks = new ArrayList<>(count + 1);
    for (int line = 0; line <= count; line++) {
      boolean here = line < count;
      Optional<Kind> kind =
          !here || !touched[line]
              ? Optional.empty()
              : Optional.of(whole[line] ? Kind.ADDED : Kind.CHANGED);
      marks.add(new Mark(kind, gone[line], added.get(line), labels.get(line), removed.get(line)));
    }
    return LineMarks.of(marks);
  }

  private static <T> void put(List<List<T>> lists, int line, T value) {
    if (lists.get(line).isEmpty()) {
      lists.set(line, new ArrayList<>());
    }
    lists.get(line).add(value);
  }

  private void add() {
    for (NoteChanges.Added one : changes.added()) {
      int from = Math.max(one.span().start(), later.start);
      int to = Math.min(one.span().end(), later.end);
      if (from >= to) {
        continue;
      }
      for (int line = later.lineOf(from); line < count && later.start(line) < to; line++) {
        int start = later.start(line);
        int content = later.contentEnd(line);
        int first = Math.max(from, start);
        int last = Math.min(to, content);
        if (first < last) {
          put(added, line, new Range(first - start, last - start));
        }
        touched[line] = true;
        whole[line] |= from <= start && to >= content && (content > start || to > content);
      }
    }
  }

  // --- What is gone --------------------------------------------------------------

  private void remove() {
    Map<Span, Integer> entries = new HashMap<>();
    for (ChangedEntry entry : changes.entries()) {
      if (entry instanceof ChangedEntry.Removed one) {
        entries.put(one.text(), one.earlier());
      }
    }
    List<NoteChanges.Removed> all = changes.removed();
    int next = 0;
    while (next < all.size()) {
      int first = next;
      NoteChanges.Removed passage = all.get(first);
      next++;
      if (passage.at() < later.start || passage.at() > later.end) {
        continue;
      }
      int place = placeOf(passage);
      if (entries.containsKey(passage.span())) {
        put(removed, place, asOne("history.marks.removed", List.of(first)));
        continue;
      }
      boolean moved = passage.move().isPresent();
      // What moved together stands as one.
      while (next < all.size()
          && placeOf(all.get(next)) == place
          && !entries.containsKey(all.get(next).span())
          && all.get(next).move().equals(passage.move())
          && (!moved || all.get(next).span().start() == all.get(next - 1).span().end())) {
        next++;
      }
      List<Integer> group = new ArrayList<>();
      for (int i = first; i < next; i++) {
        group.add(i);
      }
      put(removed, place, moved ? asOne("history.marks.elsewhere", group) : passage(group));
    }
  }

  private Removed passage(List<Integer> group) {
    List<Former> lines = former(group);
    return new Removed(Optional.empty(), lines, Math.min(FIRST, lines.size()), group);
  }

  private Removed asOne(String word, List<Integer> group) {
    return new Removed(Optional.of(messages.text(word)), former(group), 1, group);
  }

  /** The line that a passage stands before, and what it does to this line. */
  private int placeOf(NoteChanges.Removed passage) {
    int at = passage.at();
    if (at > later.end) {
      return -1;
    }
    int line = later.lineOf(at);
    boolean lines =
        at == later.start(line)
            && passage.span().end() > passage.span().start()
            && (earlier.text.charAt(passage.span().end() - 1) == '\n'
                || at == later.end && passage.span().end() == earlier.end);
    if (lines) {
      // After the last line break there is a line of the editor, but none of the text.
      int place = at == later.end && at > later.start ? count : line;
      gone[place] = true;
      return place;
    }
    touched[line] = true;
    whole[line] = false;
    gone[line] = true;
    return line;
  }

  private List<Former> former(List<Integer> group) {
    List<Gone> lines = new ArrayList<>();
    for (int index : group) {
      Span span = changes.removed().get(index).span();
      for (int line = earlier.lineOf(span.start());
          line < earlier.count() && earlier.start(line) < span.end();
          line++) {
        if (lines.isEmpty() || lines.getLast().line != line) {
          lines.add(new Gone(line));
        }
        int start = earlier.start(line);
        lines
            .getLast()
            .struck
            .add(
                new Span(
                    Math.max(span.start(), start) - start,
                    Math.min(span.end(), earlier.end(line)) - start));
      }
    }
    return lines.stream().map(this::former).toList();
  }

  private Former former(Gone gone) {
    String content = earlier.content(gone.line);
    List<Piece> pieces = new ArrayList<>();
    boolean any = false;
    int at = 0;
    for (int i = 0; i < gone.struck.size(); i++) {
      Span span = gone.struck.get(i);
      int from = Math.min(span.start(), content.length());
      int to = Math.min(span.end(), content.length());
      around(pieces, content.substring(at, from), i > 0, true);
      if (from < to) {
        pieces.add(new Piece(content.substring(from, to), true));
        any = true;
      }
      at = to;
    }
    around(pieces, content.substring(at), true, false);
    if (!any && !content.isEmpty()) {
      pieces.add(new Piece(LINE_END, true));
    }
    return new Former(pieces);
  }

  /** Adds what stood beside what is gone, no more than is needed to know the place again. */
  private static void around(List<Piece> pieces, String text, boolean after, boolean before) {
    if (text.isEmpty()) {
      return;
    }
    int most = (after ? AROUND : 0) + (before ? AROUND : 0);
    String shown = text;
    if (text.length() > most) {
      shown =
          (after ? text.substring(0, whole(text, AROUND)) : "")
              + "…"
              + (before ? text.substring(whole(text, text.length() - AROUND)) : "");
    }
    pieces.add(new Piece(shown, false));
  }

  /** Not between the two halves of a character. */
  private static int whole(String text, int at) {
    return at > 0 && at < text.length() && Character.isLowSurrogate(text.charAt(at)) ? at - 1 : at;
  }

  // --- The labels ----------------------------------------------------------------

  private void label() {
    List<Entry> entries = laterFile.document().allEntries();
    for (ChangedEntry entry : changes.entries()) {
      OptionalInt index =
          switch (entry) {
            case ChangedEntry.Added one -> OptionalInt.of(one.later());
            case ChangedEntry.Changed one when one.later() >= 0 && !one.heading().isEmpty() ->
                OptionalInt.of(one.later());
            default -> OptionalInt.empty();
          };
      if (index.isEmpty()) {
        continue;
      }
      Span own = entries.get(index.getAsInt()).ownSpan();
      if (own.start() < later.start || own.start() >= later.end) {
        continue;
      }
      int line = later.lineOf(own.start());
      labels.set(line, words.labels(entry, newLines(own)));
    }
  }

  private List<String> newLines(Span own) {
    List<String> lines = new ArrayList<>();
    int end = Math.min(own.end(), later.end);
    for (int line = later.lineOf(own.start()); line < count && later.start(line) < end; line++) {
      if (touched[line]) {
        lines.add(later.content(line));
      }
    }
    return lines;
  }

  // --- What did not change -------------------------------------------------------

  /**
   * The long stretches of lines without change, some lines beside the changes left out: the last
   * line to hide by the last one before it that is not hidden.
   *
   * @param count the lines of the text
   */
  static NavigableMap<Integer, Integer> unchanged(LineMarks marks, int count) {
    NavigableMap<Integer, Integer> stretches = new TreeMap<>();
    if (marks.isEmpty()) {
      return stretches;
    }
    int start = 0;
    for (int line = 0; line <= count; line++) {
      if (line < count && !marks.at(line).isChange()) {
        continue;
      }
      if (line - start > LONGEST_SHOWN) {
        int header = start == 0 ? 0 : start + CONTEXT - 1;
        boolean last = line == count && !marks.at(count).isChange();
        stretches.put(header, last ? count - 1 : line - CONTEXT - 1);
      }
      start = line + 1;
    }
    return stretches;
  }
}
