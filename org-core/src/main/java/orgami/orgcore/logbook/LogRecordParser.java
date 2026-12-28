package orgami.orgcore.logbook;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.TimestampParser;
import orgami.orgcore.tree.TimestampNode;

/** Reads the text of a list item as a record. Case matters, as Org writes these words itself. */
final class LogRecordParser {
  private static final String STATE = "State ";
  private static final String FROM = "from ";
  private static final String ON = "on ";

  private final SourceText source;
  private final Span item;

  /** Where the first line starts and ends, without surrounding blanks and the {@code \\}. */
  private final int start;

  private final int end;

  private final Optional<Span> note;

  LogRecordParser(SourceText source, Span item) {
    this.source = source;
    this.item = item;
    int firstLine = item.isEmpty() ? 0 : source.positionAt(item.start()).line();
    int lineEnd = item.isEmpty() ? item.end() : Math.min(source.lineEnd(firstLine), item.end());
    int contentEnd =
        item.isEmpty() ? item.end() : Math.min(source.lineContentEnd(firstLine), item.end());
    this.start = skip(item.start(), contentEnd);
    int textEnd = skipBack(start, contentEnd);
    // The mark says that a note follows, so it says nothing more than the note itself.
    boolean mark = textEnd - start >= 2 && source.text().startsWith("\\\\", textEnd - 2);
    this.end = mark ? skipBack(start, textEnd - 2) : textEnd;
    this.note = note(lineEnd);
  }

  Optional<LogRecord> parse() {
    Optional<TimestampNode> at = lastTimestamp();
    if (at.isEmpty()) {
      return Optional.empty();
    }
    return stateChange(at.get())
        .or(() -> planningChange(at.get()))
        .or(() -> Optional.of(logNote(at.get())));
  }

  /**
   * Returns the inactive timestamp that ends the first line. Only the last opening bracket is
   * tried: a date stamp holds no other one, and a range is not a time of record.
   */
  private Optional<TimestampNode> lastTimestamp() {
    int open = source.text().lastIndexOf('[', end - 1);
    if (open < start) {
      return Optional.empty();
    }
    return TimestampParser.parseAt(source.text(), open, end)
        .filter(found -> found.end() == end && !found.timestamp().active())
        .map(found -> new TimestampNode(new Span(open, end), found.timestamp()));
  }

  private Optional<LogRecord> stateChange(TimestampNode at) {
    if (!source.text().startsWith(STATE, start)) {
      return Optional.empty();
    }
    int next = skip(start + STATE.length(), at.span().start());
    Optional<Span> to = quoted(next, at.span().start());
    next = skip(to.map(span -> span.end() + 1).orElse(next), at.span().start());
    if (!source.text().startsWith(FROM, next)) {
      return Optional.empty();
    }
    next = skip(next + FROM.length(), at.span().start());
    Optional<Span> from = quoted(next, at.span().start());
    next = skip(from.map(span -> span.end() + 1).orElse(next), at.span().start());
    return next == at.span().start()
        ? Optional.of(new StateChange(item, to, from, at, note))
        : Optional.empty();
  }

  private Optional<LogRecord> planningChange(TimestampNode at) {
    for (PlanningChange.Kind kind : PlanningChange.Kind.values()) {
      if (source.text().startsWith(kind.wording(), start)) {
        int next = skip(start + kind.wording().length(), at.span().start());
        Optional<TimestampNode> before =
            quoted(next, at.span().start()).flatMap(this::wholeTimestamp);
        return before
            .filter(node -> {
              int on = skip(node.span().end() + 1, at.span().start());
              return source.text().startsWith(ON, on)
                  && skip(on + ON.length(), at.span().start()) == at.span().start();
            })
            .map(node -> new PlanningChange(item, kind, node, at, note));
      }
    }
    return Optional.empty();
  }

  private LogRecord logNote(TimestampNode at) {
    int labelEnd = skipBack(start, at.span().start());
    Optional<Span> label =
        start < labelEnd ? Optional.of(new Span(start, labelEnd)) : Optional.empty();
    return new LogNote(item, label, at, note);
  }

  private Optional<TimestampNode> wholeTimestamp(Span span) {
    return TimestampParser.parseAt(source.text(), span.start(), span.end())
        .filter(found -> found.end() == span.end())
        .map(found -> new TimestampNode(span, found.timestamp()));
  }

  /** Returns what is between the quotes that open at an offset and close before {@code limit}. */
  private Optional<Span> quoted(int offset, int limit) {
    if (offset >= limit || source.charAt(offset) != '"') {
      return Optional.empty();
    }
    int at = offset + 1;
    while (at < limit && source.charAt(at) != '"') {
      at++;
    }
    return at < limit ? Optional.of(new Span(offset + 1, at)) : Optional.empty();
  }

  private Optional<Span> note(int noteStart) {
    int noteEnd = item.end();
    while (noteEnd > noteStart && isSpace(source.charAt(noteEnd - 1))) {
      noteEnd--;
    }
    return noteStart < noteEnd ? Optional.of(new Span(noteStart, noteEnd)) : Optional.empty();
  }

  static String unindent(SourceText source, Span note) {
    List<Span> lines = new ArrayList<>();
    int shared = Integer.MAX_VALUE;
    int last = source.positionAt(note.end() - 1).line();
    for (int line = source.positionAt(note.start()).line(); line <= last; line++) {
      int start = Math.max(source.lineStart(line), note.start());
      int end = Math.min(source.lineContentEnd(line), note.end());
      int text = start;
      while (text < end && OrgCharacters.isBlank(source.charAt(text))) {
        text++;
      }
      if (text < end) {
        shared = Math.min(shared, text - start);
      }
      lines.add(new Span(start, end));
    }
    StringBuilder text = new StringBuilder(note.length());
    for (Span line : lines) {
      if (line != lines.getFirst()) {
        text.append('\n');
      }
      text.append(source.text(), Math.min(line.start() + shared, line.end()), line.end());
    }
    return text.toString();
  }

  private static boolean isSpace(char c) {
    return OrgCharacters.isBlank(c) || c == '\n' || c == '\r';
  }

  private int skip(int from, int limit) {
    int at = from;
    while (at < limit && OrgCharacters.isBlank(source.charAt(at))) {
      at++;
    }
    return at;
  }

  private int skipBack(int from, int limit) {
    int at = limit;
    while (at > from && OrgCharacters.isBlank(source.charAt(at - 1))) {
      at--;
    }
    return at;
  }
}
