package orgami.app.note;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.orgcore.edit.TextEdit;

/**
 * The lines that have folded what is below them, through a command that changes the text around
 * them, or moves them with it.
 */
final class KeptFolds {
  /**
   * @param line where the first line is after the edits, or -1 if it was replaced
   * @param lines what it was, down to the last hidden line, if it was replaced
   */
  private record Fold(int line, List<String> lines) {}

  private final List<Fold> folds = new ArrayList<>();

  /** Where the text changes, in lines after the edits. */
  private int first;

  /**
   * @param document before the edits
   * @param edits in order and apart; at least one
   */
  KeptFolds(TextDocument document, List<TextEdit> edits) {
    List<Integer> headers = document.foldHeaders();
    if (headers.isEmpty()) {
      return;
    }
    first = document.pointAt(edits.getFirst().start()).line();
    int line = 0;
    int start = 0;
    int next = 0;
    int added = 0;
    for (int header : headers) {
      for (; line < header; line++) {
        start += document.line(line).length() + document.lineAt(line).ending().length();
      }
      int end = start + document.line(header).length();
      while (next < edits.size() && isBefore(edits.get(next), start)) {
        added += addedLines(document, edits.get(next++));
      }
      boolean replaced = false;
      for (int i = next; i < edits.size() && edits.get(i).start() <= end; i++) {
        replaced |= removed(document, edits.get(i)).indexOf('\n') >= 0;
      }
      folds.add(
          replaced
              ? new Fold(-1, lines(document, header, document.foldOf(header).orElse(header)))
              : new Fold(header + added, List.of()));
    }
  }

  /** Whether an edit leaves a line whole, and is above it. */
  private static boolean isBefore(TextEdit edit, int lineStart) {
    return edit.end() < lineStart
        || edit.end() == lineStart
            && (edit.start() < lineStart || edit.replacement().endsWith("\n"));
  }

  private static String removed(TextDocument document, TextEdit edit) {
    return edit.start() == edit.end()
        ? ""
        : document.text(document.pointAt(edit.start()), document.pointAt(edit.end()));
  }

  private static int addedLines(TextDocument document, TextEdit edit) {
    return breaks(edit.replacement()) - breaks(removed(document, edit));
  }

  private static int breaks(String text) {
    return (int) text.chars().filter(c -> c == '\n').count();
  }

  private static List<String> lines(TextDocument document, int from, int to) {
    List<String> lines = new ArrayList<>();
    for (int line = from; line <= to; line++) {
      lines.add(document.line(line));
    }
    return lines;
  }

  /**
   * Returns the lines in the document after the edits. What was moved is looked for where the text
   * has changed, as it was: if the command has also changed it, it stays open.
   *
   * @param end where the changed text ends now
   */
  List<Integer> headers(TextDocument document, TextPoint end) {
    BitSet found = new BitSet();
    folds.stream().filter(fold -> fold.line() >= 0).forEach(fold -> found.set(fold.line()));
    for (Fold fold : folds) {
      if (fold.line() < 0) {
        int line = first;
        while (line <= end.line() && (found.get(line) || !isAt(document, line, fold.lines()))) {
          line++;
        }
        if (line <= end.line()) {
          found.set(line);
        }
      }
    }
    return found.stream().filter(line -> line < document.lineCount()).boxed().toList();
  }

  private static boolean isAt(TextDocument document, int line, List<String> lines) {
    if (line + lines.size() > document.lineCount()) {
      return false;
    }
    for (int i = 0; i < lines.size(); i++) {
      if (!document.line(line + i).equals(lines.get(i))) {
        return false;
      }
    }
    return true;
  }
}
