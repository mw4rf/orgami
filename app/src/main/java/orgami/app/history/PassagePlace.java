package orgami.app.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import orgami.app.session.SessionState;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.NoteChanges.Added;
import orgami.engine.history.NoteChanges.Removed;
import orgami.engine.index.IdHolder;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Where a passage that a version removed goes in the text of today.
 *
 * <p>A place is never guessed. It is known if the lines around it in the version, the nearest ones
 * that are not blank, are in the text of today side by side and as they were; at an end of the
 * version, if today's text ends there too. A passage of whole lines is put between them. A part of
 * a line takes the place of what the version has written instead of it, so that the line is again
 * as it was.
 *
 * <p>Pure, and not for the JavaFX thread, as it compares two texts.
 */
final class PassagePlace {
  /** What becomes of the text of today. */
  sealed interface Result {
    /**
     * @param edits in the order of the text
     * @param back where the passage then is, in the text with the edits
     */
    record Edits(List<TextEdit> edits, Span back) implements Result {
      public Edits {
        edits = List.copyOf(edits);
      }
    }

    /** Nothing: the reason is that of the first passage that has no place. */
    record None(Reason reason) implements Result {}
  }

  enum Reason {
    /** The version has the text too, in another place. */
    MOVED,
    /** The text around the place is not what it was. */
    CHANGED
  }

  private static final Pattern IDENTIFIER =
      Pattern.compile(
          "^[ \\t]*:ID:[ \\t]+(\\S.*?)[ \\t\\r]*$", Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);

  /** A stretch that the version and today have in common. */
  private record Same(int then, int now, int length) {}

  private final String then;
  private final String now;
  private final String before;
  private final List<Added> written;
  private final List<Same> same;
  private final String newLine;

  private PassagePlace(Comparison shown, OrgFile today, String newLine) {
    this.before = shown.earlier().document().source().text();
    this.then = shown.later().document().source().text();
    this.now = today.document().source().text();
    this.written = shown.changes().added();
    this.same = same(NoteChanges.between(shown.later(), today));
    this.newLine = newLine;
  }

  /**
   * Finds the place of passages that go back together.
   *
   * @param shown from what the version is compared with to the version
   * @param passages some of those that this has, at least one
   * @param today the note as it is now, with what is typed
   * @param newLine what ends its lines
   */
  static Result of(Comparison shown, List<Removed> passages, OrgFile today, String newLine) {
    return new PassagePlace(shown, today, newLine).find(passages);
  }

  /** The text of passages, as it is copied. */
  static String text(Comparison shown, List<Removed> passages) {
    SourceText source = shown.earlier().document().source();
    StringBuilder text = new StringBuilder();
    passages.stream()
        .sorted(Comparator.comparingInt(one -> one.span().start()))
        .forEach(one -> text.append(source.text(one.span())));
    return text.toString();
  }

  /** The identifiers of the entries, or of the note, that a text brings with it. */
  static List<String> identifiers(String text) {
    return IDENTIFIER.matcher(text).results().map(found -> found.group(1)).distinct().toList();
  }

  /** The first other note that has one of some identifiers now. */
  static Optional<Path> holder(SessionState state, Iterable<String> identifiers, Path file) {
    for (String id : identifiers) {
      Optional<Path> found =
          state.content().index().withId(id).stream()
              .map(IdHolder::file)
              .filter(other -> !other.equals(file))
              .findFirst();
      if (found.isPresent()) {
        return found;
      }
    }
    return Optional.empty();
  }

  private List<Same> same(NoteChanges changes) {
    List<Removed> gone =
        changes.removed().stream().sorted(Comparator.comparingInt(Removed::at)).toList();
    List<Added> added =
        changes.added().stream()
            .sorted(Comparator.comparingInt(one -> one.span().start()))
            .toList();
    List<Same> found = new ArrayList<>();
    int from = 0;
    int to = 0;
    int nextGone = 0;
    int nextAdded = 0;
    while (true) {
      int goneAt = nextGone < gone.size() ? gone.get(nextGone).at() : Integer.MAX_VALUE;
      int addedAt =
          nextAdded < added.size() ? added.get(nextAdded).span().start() : Integer.MAX_VALUE;
      int end = Math.min(Math.min(goneAt, addedAt), now.length());
      if (end > to) {
        found.add(new Same(from, to, end - to));
        from += end - to;
        to = end;
      }
      if (goneAt == Integer.MAX_VALUE && addedAt == Integer.MAX_VALUE) {
        return found;
      }
      if (goneAt <= addedAt) {
        from += gone.get(nextGone++).span().length();
      } else {
        to = added.get(nextAdded++).span().end();
      }
    }
  }

  private Result find(List<Removed> passages) {
    List<TextEdit> edits = new ArrayList<>();
    for (Removed passage :
        passages.stream().sorted(Comparator.comparingInt(one -> one.span().start())).toList()) {
      if (passage.move().isPresent()) {
        return new Result.None(Reason.MOVED);
      }
      Optional<TextEdit> edit = isOfLines(passage) ? lines(passage) : part(passage);
      if (edit.isEmpty()) {
        return new Result.None(Reason.CHANGED);
      }
      TextEdit last = edits.isEmpty() ? null : edits.getLast();
      if (last != null && edit.get().start() < last.end() && edit.get().start() != last.start()) {
        return new Result.None(Reason.CHANGED);
      }
      if (last != null
          && (edit.get().start() == last.start() || edit.get().start() == last.end())) {
        edits.removeLast();
        edits.add(
            new TextEdit(
                last.start(),
                Math.max(last.end(), edit.get().end()),
                last.replacement() + edit.get().replacement()));
      } else {
        edits.add(edit.get());
      }
    }
    int growth = edits.stream().limit(edits.size() - 1).mapToInt(TextEdit::growth).sum();
    TextEdit last = edits.getLast();
    return new Result.Edits(
        edits,
        new Span(edits.getFirst().start(), last.start() + growth + last.replacement().length()));
  }

  private boolean isOfLines(Removed passage) {
    Span span = passage.span();
    return isLineStart(before, span.start())
        && (span.end() == before.length() || isLineStart(before, span.end()))
        && (passage.at() == then.length() || isLineStart(then, passage.at()));
  }

  private static boolean isLineStart(String text, int at) {
    return at == 0 || text.charAt(at - 1) == '\n';
  }

  private String text(Removed passage) {
    return before
        .substring(passage.span().start(), passage.span().end())
        .replace("\r\n", "\n")
        .replace("\n", newLine);
  }

  /** The lines go between those that they stood between. */
  private Optional<TextEdit> lines(Removed passage) {
    OptionalInt place = between(passage.at());
    if (place.isEmpty()) {
      return Optional.empty();
    }
    int at = place.getAsInt();
    if (!isLineStart(now, at)) {
      // The version did not end its last line, and today's text may do so.
      int end = now.indexOf('\n', at);
      at = end < 0 ? now.length() : end + 1;
    }
    String text = text(passage);
    return Optional.of(
        TextEdit.insert(
            at,
            (isLineStart(now, at) ? "" : newLine) + text + (text.endsWith("\n") ? "" : newLine)));
  }

  private OptionalInt between(int at) {
    int from = at;
    while (from > 0 && then.substring(from, at).isBlank()) {
      from = then.lastIndexOf('\n', from - 2) + 1;
    }
    int to = at;
    while (to < then.length() && then.substring(at, to).isBlank()) {
      int end = then.indexOf('\n', to);
      to = end < 0 ? then.length() : end + 1;
    }
    boolean first = then.substring(from, at).isBlank();
    boolean last = then.substring(at, to).isBlank();
    // Whether the last line is ended is no change of it.
    int least =
        last
            ? Math.max(from, then.substring(0, at).stripTrailing().length())
            : at + then.substring(at, to).stripTrailing().length();
    int most = first ? at : from;
    if (first && last) {
      return now.isBlank() ? OptionalInt.of(now.length()) : OptionalInt.empty();
    }
    return same.stream()
        .filter(one -> one.then() <= most && least <= one.then() + one.length())
        .mapToInt(one -> one.now() + Math.min(at - one.then(), one.length()))
        .filter(place ->
            (!first || now.substring(0, place).isBlank())
                && (!last || now.substring(place).isBlank()))
        .findFirst();
  }

  /** A part of a line is back in its line, which must be as the version has it. */
  private Optional<TextEdit> part(Removed passage) {
    int at = passage.at();
    int end =
        written.stream()
            .filter(one -> one.span().start() == at && one.move().isEmpty())
            .mapToInt(one -> one.span().end())
            .findFirst()
            .orElse(at);
    int from = then.lastIndexOf('\n', at - 1) + 1;
    int lineEnd = end > at && isLineStart(then, end) ? end - 1 : then.indexOf('\n', end);
    int to = lineEnd < 0 ? then.length() : lineEnd;
    if (then.substring(from, to).isBlank()) {
      // Such a line is nowhere by itself: those around it say where it is.
      OptionalInt line = between(from);
      return line.isEmpty()
          ? Optional.empty()
          : Optional.of(edit(passage, at, end, line.getAsInt() - from));
    }
    return same.stream()
        .filter(one -> one.then() <= from && to <= one.then() + one.length())
        .findFirst()
        .map(one -> one.now() - one.then())
        .map(moved -> edit(passage, at, end, moved));
  }

  private TextEdit edit(Removed passage, int from, int to, int moved) {
    return new TextEdit(from + moved, to + moved, text(passage));
  }
}
