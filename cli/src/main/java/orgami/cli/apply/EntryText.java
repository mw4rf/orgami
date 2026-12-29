package orgami.cli.apply;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.operations.DateMove;
import orgami.engine.operations.ItemPlace;
import orgami.engine.operations.MoveTimestamp;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** Finds the lines and the timestamps of an entry, or of the text before the first headline. */
final class EntryText {
  private static final String STAMP = "[<\\[][0-9]{4}-[0-9]{2}-[0-9]{2}[^>\\]\\r\\n]*[>\\]]";
  private static final Pattern ONE = Pattern.compile(STAMP);
  private static final Pattern RANGE = Pattern.compile(STAMP + "(?:--" + STAMP + ")?");
  private static final Pattern AT = Pattern.compile("([0-9]{1,9})(?::([0-9]{1,9}))?");

  private final Place place;
  private final SourceText source;
  private final Span span;

  EntryText(Place place) {
    this.place = place;
    var document = place.existing().document();
    this.source = document.source();
    if (place.isEntry()) {
      this.span = document.allEntries().get(place.entry()).ownSpan();
    } else {
      int end =
          document.entries().isEmpty()
              ? source.length()
              : document.entries().getFirst().span().start();
      this.span = new Span(0, end);
    }
  }

  /**
   * Returns how many lines a line of the file is below the start of this text.
   *
   * @param line from 1
   */
  int line(int line) {
    int index = line - 1;
    if (index >= source.lineCount()
        || source.lineStart(index) < span.start()
        || source.lineStart(index) >= span.end()) {
      throw Stopped.wrong("this line is not in the entry");
    }
    return index - source.positionAt(span.start()).line();
  }

  /** Returns a line as {@link ItemPlace} wants it. */
  ItemPlace item(int line) {
    int below = line(line);
    String text =
        source.text(new Span(source.lineStart(line - 1), source.lineContentEnd(line - 1)));
    return new ItemPlace(
        !place.isEntry(), below, line == 1 && text.startsWith("\uFEFF") ? text.substring(1) : text);
  }

  /**
   * Returns the move of a timestamp.
   *
   * @param at {@code LINE}, for the only timestamp or range of dates of that line, or {@code
   *     LINE:COLUMN}, both from 1, for the one that starts there
   * @param range whether the one that starts there is a range that moves as a whole
   */
  MoveTimestamp move(String at, boolean range, DateMove move) {
    Matcher parts = AT.matcher(at);
    if (!parts.matches()) {
      throw Stopped.wrong("wrong value of --at");
    }
    int line = Integer.parseInt(parts.group(1));
    line(line);
    int start = source.lineStart(line - 1);
    String text = source.text(new Span(start, source.lineContentEnd(line - 1)));
    boolean column = parts.group(2) != null;
    if (range && !column) {
      throw Stopped.wrong("--range goes with a column");
    }
    List<Span> found = new ArrayList<>();
    Matcher stamps = (column && !range ? ONE : RANGE).matcher(text);
    while (stamps.find()) {
      if (!column
          || 1 + text.codePointCount(0, stamps.start()) == Integer.parseInt(parts.group(2))) {
        found.add(new Span(stamps.start(), stamps.end()));
      }
    }
    if (found.size() != 1) {
      throw Stopped.wrong(
          found.isEmpty()
              ? "there is no timestamp at this place"
              : "there are several timestamps in this line: give the column of one");
    }
    Span stamp = found.getFirst();
    return new MoveTimestamp(
        start + stamp.start() - span.start(), text.substring(stamp.start(), stamp.end()), move);
  }
}
