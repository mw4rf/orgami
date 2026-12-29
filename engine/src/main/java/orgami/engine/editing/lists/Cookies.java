package orgami.engine.editing.lists;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.operations.ListReading;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.tree.Document;

/** The statistics cookies after a change of a list. */
final class Cookies {
  private static final Pattern COOKIE = Pattern.compile("\\[(?:[0-9]*%|[0-9]*/[0-9]*)\\]");
  private static final Pattern TAGS = Pattern.compile("[ \\t]+(:[^ \\t]*:)[ \\t]*\\z");

  private Cookies() {}

  /**
   * Counts the boxes of the entry of the caret again, as {@code org-update-checkbox-count-maybe}.
   *
   * @return why that is not done, if so
   */
  static Optional<ListRefusal> update(ListInput input, WorkingText text) {
    String now = text.text();
    if (!COOKIE.matcher(now).find()) {
      return Optional.empty();
    }
    Document document = ListCommands.parse(input, now);
    Situation situation = situation(input, document, ListReading.entryAt(document, text.caret()));
    return switch (ListReading.updateCookies(situation, text.caret())) {
      case Outcome.Planned planned -> {
        apply(text, withoutFinalNewline(planned.plan().edits(), now));
        yield Optional.empty();
      }
      case Outcome.NoChange unused -> Optional.empty();
      case Outcome.Refused refused -> Optional.of(new ListRefusal.ByOperation(refused.reason()));
      case Outcome.NeedsInput unused -> throw new IllegalStateException("counting asks nothing");
    };
  }

  /** The operations use neither the name of the file nor the time when they count boxes. */
  static Situation situation(ListInput input, Document document, OptionalInt entry) {
    return new Situation(
        new OrgFile(Path.of("buffer.org"), document, input.settings()),
        entry,
        input.preferences(),
        LocalDateTime.MIN);
  }

  /**
   * An operation ends each file that it writes with a newline; a command of the editor does not.
   */
  static List<TextEdit> withoutFinalNewline(List<TextEdit> edits, String text) {
    if (edits.isEmpty()) {
      return edits;
    }
    TextEdit last = edits.getLast();
    boolean added =
        last.start() == text.length()
            && last.replacement().strip().isEmpty()
            && last.replacement().endsWith("\n")
            && !text.endsWith("\n");
    return added ? edits.subList(0, edits.size() - 1) : edits;
  }

  private static void apply(WorkingText text, List<TextEdit> edits) {
    int caret = text.caret();
    int start = text.lineStart(caret);
    String before = text.line(start);
    int moved = start;
    for (TextEdit edit : edits.reversed()) {
      text.delete(edit.start(), edit.end());
      text.insert(edit.start(), edit.replacement());
      if (edit.start() < start) {
        moved += edit.replacement().length() - (edit.end() - edit.start());
      }
    }
    text.moveCaret(moved + caretAfter(before, text.line(moved), caret - start));
  }

  /**
   * Returns the caret in a line whose cookies have been counted again: one in a cookie that has
   * changed goes after it (oracle {@code edit-list-toggle-headline-cookie}), and the tags of a
   * headline may have been aligned.
   */
  static int caretAfter(String before, String after, int caret) {
    Matcher old = COOKIE.matcher(before);
    Matcher counted = COOKIE.matcher(after);
    int moved = caret;
    while (old.find() && old.start() < caret && counted.find()) {
      boolean same = old.group().equals(counted.group());
      moved =
          caret >= old.end() || !same
              ? counted.end() + Math.max(0, caret - old.end())
              : counted.start() + caret - old.start();
    }
    if (!before.startsWith("*")) {
      return moved;
    }
    Matcher tags = TAGS.matcher(before);
    Matcher aligned = TAGS.matcher(after);
    if (tags.find() && aligned.find() && caret > tags.start()) {
      boolean sameBlanks = tags.start(1) - tags.start() == aligned.start(1) - aligned.start();
      if (caret >= tags.start(1)) {
        return caret == tags.start(1) && !sameBlanks
            ? aligned.start()
            : aligned.start(1) + caret - tags.start(1);
      }
      return sameBlanks ? aligned.start() + caret - tags.start() : aligned.start();
    }
    return moved;
  }
}
