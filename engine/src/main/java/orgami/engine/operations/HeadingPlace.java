package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.preferences.FormatPreferences.BlankBeforeEntry;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * The place in a file where headings are inserted, and the blank lines around them, which depend on
 * the headings near by and on {@code format.blank_before_new_entry} in ways that differ between the
 * commands of Emacs.
 *
 * <p>The commands are followed step by step on a copy of the text, as in the buffer of Emacs, with
 * the names of its functions given below; {@link #write} then states what changed. Use one object
 * for one place, and one command.
 */
final class HeadingPlace {
  private final SourceText source;
  private final BlankBeforeEntry rule;

  /** The line of the file before which the headings go, or the end of the file. */
  private final int place;

  /** The whole text, each line ending being a newline, without byte order mark. */
  private final StringBuilder text;

  /** How many characters are below the place: they never change. */
  private final int below;

  /** What is before this offset has not changed. */
  private int cut;

  /** The part that Emacs has narrowed the buffer to: its start, and what is left out below it. */
  private int first;

  private int hidden;

  /** Where the next heading goes. */
  private int point;

  /**
   * @param place an offset in the file: the start of a line, or the end
   */
  HeadingPlace(SourceText source, int place, BlankBeforeEntry rule) {
    this.source = source;
    this.place = place;
    this.rule = rule;
    String above = plain(source.text().substring(textStart(source), place));
    this.text = new StringBuilder(above).append(plain(source.text().substring(place)));
    this.below = text.length() - above.length();
    this.cut = above.length();
    this.point = above.length();
  }

  /** Returns where a text starts, after a byte order mark. */
  static int textStart(SourceText source) {
    return source.length() > 0 && source.charAt(0) == '\uFEFF' ? 1 : 0;
  }

  /** In a file with mixed line endings a carriage return is a character, as for Emacs. */
  private String plain(String part) {
    return source.lineEndings().style() == LineEndings.Style.CRLF
        ? part.replace("\r\n", "\n")
        : part;
  }

  /**
   * Inserts an entry as {@code org-capture-place-entry}: the blank lines above go away and one
   * comes back if one is wanted and there was none; with {@code never} they stay (oracle {@code
   * capture-*-blank-*}, {@code capture-*-spaced}).
   */
  void capture(List<String> lines) {
    first = 0;
    hidden = 0;
    point = text.length() - below;
    startLine();
    boolean blank = wantsBlank(false) && !isLineAboveBlank(point);
    if (rule != BlankBeforeEntry.NEVER) {
      int start = Math.min(nextLine(skipBack(point, true)), point);
      delete(start);
    }
    insert((blank ? "\n" : "") + String.join("\n", lines) + "\n");
  }

  /**
   * Limits what is seen to the part under a heading, as {@code org-narrow-to-subtree}: when
   * something follows, the last newline is left out.
   *
   * @param start of a heading above the place, in the file
   * @param end of its subtree, in the file
   */
  void narrow(int start, int end) {
    int length = plain(source.text().substring(textStart(source), start)).length();
    int last = plain(source.text().substring(textStart(source), end)).length();
    narrowPlain(length, last);
  }

  private void narrowPlain(int start, int end) {
    int limit = limit();
    first = start;
    hidden = text.length() - Math.min(limit, end == limit ? end : end - 1);
  }

  /**
   * Creates a heading of a date tree, as {@code org-datetree--find-create-subheading}, and narrows
   * to it. White space above goes away under every setting, and what is seen then of the headings
   * around decides on the blank line (oracle {@code capture-datetree-*}).
   *
   * @param atEnd whether it goes to the end of what is seen, instead of the place itself
   */
  void createHeading(String heading, boolean atEnd) {
    point = atEnd ? limit() : text.length() - below;
    if (atEnd) {
      startLine();
    }
    delete(skipBack(point, false));
    if (wantsBlank(false)) {
      insert("\n");
    }
    insert("\n");
    int start = point;
    insert(heading + "\n");
    int end = nextHeadline(start);
    narrowPlain(start, end < 0 ? text.length() : end);
  }

  /**
   * Inserts a heading as {@code org-insert-heading} does when it respects the content: at the end
   * of a subtree, or before the first headline (oracle {@code heading-after-subtree-*}, {@code
   * heading-before-first-headline-*}).
   *
   * @param at the entry on which the command is called, as an offset in the file; -1 if it is
   *     called above the first headline
   * @param blankOfParent whether the parent decides on the blank line
   * @return whether the heading is on a line of its own; Emacs fails or joins it to a text if not
   */
  boolean insertAfter(String heading, int at, boolean blankOfParent) {
    int end = point;
    boolean outside = at < 0;
    point = outside ? 0 : plain(source.text().substring(textStart(source), at)).length();
    boolean blank = wantsBlank(blankOfParent);
    point = end;
    startLine();
    if (blank && point == 0) {
      return false;
    }
    if (blank && headlineAt(point - 1) < 0) {
      insert("\n");
      point--;
    }
    if (outside && point < text.length() && point > 0) {
      if (isHeadline(point)) {
        insert("\n");
      }
      point--;
    }
    if (point > 0 && text.charAt(point - 1) != '\n') {
      return false;
    }
    setBlankLines(blank);
    insertHeading(heading, blank);
    return true;
  }

  /**
   * Inserts a heading as {@code org-insert-heading} at the start of a headline (oracle {@code
   * heading-start-of-headline*}).
   */
  void insertAbove(String heading) {
    boolean blank = wantsBlank(false);
    setBlankLines(blank);
    insert(heading + "\n" + (blank ? "\n" : ""));
  }

  /**
   * Inserts a heading as {@code org-insert-heading} at the end of a line that is not blank (oracle
   * {@code heading-end-of-*}): what is below the line is then under the new heading.
   *
   * @param at the headline of the entry, as an offset in the file
   */
  void insertBelow(String heading, int at) {
    int end = point;
    point = plain(source.text().substring(textStart(source), at)).length();
    boolean blank = wantsBlank(false);
    point = end;
    startLine();
    insert(blank ? "\n" : "");
    insertHeading(heading, blank);
  }

  /** Inserts the line, and a blank one if one is wanted and another heading follows. */
  private void insertHeading(String heading, boolean blank) {
    insert(heading + "\n");
    if (blank && isHeadline(point)) {
      insert("\n");
    }
  }

  /** {@code org-N-empty-lines-before-current}, unless a blank line is wanted and there. */
  private void setBlankLines(boolean blank) {
    if (blank && isLineAboveBlank(point)) {
      return;
    }
    if (point > 0) {
      int start = lineEnd(skipBack(point, true));
      if (start < point - 1) {
        // The newline of the last blank line ends the line above them.
        int end = point - 1;
        text.delete(start, end);
        point -= end - start;
        cut = Math.min(cut, start);
      }
    }
    insert(blank ? "\n" : "");
  }

  /** {@code org--blank-before-heading-p}. */
  private boolean wantsBlank(boolean ofParent) {
    if (rule != BlankBeforeEntry.AUTO) {
      return rule == BlankBeforeEntry.ALWAYS;
    }
    int heading = headlineAt(point);
    if (heading < 0) {
      heading = nextHeadline(point);
      if (heading < 0) {
        return false;
      }
    } else if (ofParent) {
      int level = level(heading);
      int above = heading;
      while (above > first && level(above) >= level) {
        above = headlineAt(above - 1);
      }
      heading = above >= first && level(above) < level ? above : heading;
    }
    if (heading > first) {
      return isLineAboveBlank(heading);
    }
    int next = nextHeadline(heading);
    if (next >= 0) {
      return isLineAboveBlank(next);
    }
    int end = limit();
    while (end > first && OrgCharacters.isBlank(text.charAt(end - 1))) {
      end--;
    }
    return isLineStart(end) && isLineAboveBlank(end);
  }

  /** {@code org-previous-line-empty-p}. */
  private boolean isLineAboveBlank(int at) {
    if (at <= first) {
      return false;
    }
    int line = lineStart(at);
    int start = line > first ? lineStart(line - 1) : line;
    while (start < limit() && OrgCharacters.isBlank(text.charAt(start))) {
      start++;
    }
    return start == limit() || text.charAt(start) == '\n';
  }

  private int limit() {
    return text.length() - hidden;
  }

  private boolean isLineStart(int at) {
    return at <= first || text.charAt(at - 1) == '\n';
  }

  private int lineStart(int at) {
    int start = at;
    while (!isLineStart(start)) {
      start--;
    }
    return Math.max(start, first);
  }

  private int lineEnd(int at) {
    int end = text.indexOf("\n", at);
    return end < 0 ? text.length() : end;
  }

  private int nextLine(int at) {
    return Math.min(lineEnd(at) + 1, text.length());
  }

  private int skipBack(int from, boolean carriageReturns) {
    int at = from;
    while (at > first
        && (" \t\n".indexOf(text.charAt(at - 1)) >= 0
            || carriageReturns && text.charAt(at - 1) == '\r')) {
      at--;
    }
    return at;
  }

  private boolean isHeadline(int start) {
    return level(start) > 0;
  }

  /** Returns the number of stars of a line, 0 if it is no headline. */
  private int level(int start) {
    int at = start;
    while (at < limit() && text.charAt(at) == '*') {
      at++;
    }
    return at < limit() && text.charAt(at) == ' ' ? at - start : 0;
  }

  /** Returns the start of the headline of a line, or of the last one above it; -1 for none. */
  private int headlineAt(int at) {
    int line = lineStart(at);
    while (!isHeadline(line)) {
      if (line <= first) {
        return -1;
      }
      line = lineStart(line - 1);
    }
    return line;
  }

  /** Returns the start of the first headline below a line; -1 for none. */
  private int nextHeadline(int at) {
    for (int end = text.indexOf("\n", at);
        end >= 0 && end + 1 < limit();
        end = text.indexOf("\n", end + 1)) {
      if (isHeadline(end + 1)) {
        return end + 1;
      }
    }
    return -1;
  }

  /** Ends the last line of the file, or of what is seen, if it has no newline. */
  private void startLine() {
    if (point > first && text.charAt(point - 1) != '\n') {
      insert("\n");
    }
  }

  private void insert(String lines) {
    text.insert(point, lines);
    cut = Math.min(cut, point);
    point += lines.length();
  }

  /** Deletes what is between an offset and the point. */
  private void delete(int start) {
    text.delete(start, point);
    cut = Math.min(cut, start);
    point = start;
  }

  /** Returns the text as it becomes, for what must be counted in it; its lines end in newlines. */
  String result() {
    return text.toString();
  }

  /**
   * States the change.
   *
   * @param added the structure of the new entries
   * @param inside whether they go into the text of the entry above, instead of after it
   * @param syntax with which the document was parsed
   */
  void write(PlanBuilder plan, List<EntryOutline> added, boolean inside, SyntaxSettings syntax) {
    Document document = plan.document();
    List<Entry> entries = document.allEntries();
    int position = 0;
    while (position < entries.size() && entries.get(position).span().start() < place) {
      position++;
    }
    Scope above = position == 0 ? Scope.Place.ZEROTH_SECTION : new Scope.EntryText(position - 1);

    // The white space above the place, from the end of the last text before it.
    int start = place;
    while (start > textStart(source) && isWhitespace(start - 1)) {
      start--;
    }
    int unchanged = plain(source.text().substring(textStart(source), start)).length();
    if (cut < unchanged) {
      // Only a carriage return that is a character of its line is between the two.
      plan.refuse(Refusal.CARRIAGE_RETURN, start);
      return;
    }
    String changed = text.substring(unchanged, text.length() - below);
    int stars = 0;
    while (changed.charAt(stars) != '*') {
      stars++;
    }
    List<String> gap = new ArrayList<>(List.of(changed.substring(0, stars).split("\n", -1)));
    gap.removeLast();
    int firstLine = start;
    if (start > textStart(source)) {
      int end = contentEnd(start);
      if (gap.isEmpty() || !gap.getFirst().equals(source.text(new Span(start, end)))) {
        trimLine(plan, above, start, end, syntax);
      }
      if (!gap.isEmpty()) {
        gap.removeFirst();
      }
      firstLine = Math.min(Lines.end(source, start), place);
    }
    List<String> lines = new ArrayList<>(List.of(changed.substring(stars).split("\n", -1)));
    lines.removeLast();
    if (inside && isBlankTextKept(position - 1, document, firstLine, gap)) {
      // The blank lines below stay with the entry above, and the new one gets others.
      lines.addAll(gap);
      plan.addEntries(position, lines, added);
      return;
    }
    int at = firstLine;
    int same = 0;
    while (at < place
        && same < gap.size()
        && gap.get(same).equals(source.text(new Span(at, contentEnd(at))))) {
      at = Lines.end(source, at);
      same++;
    }
    plan.deleteLines(above, new Span(at, place));
    plan.insertLines(above, place, gap.subList(same, gap.size()));

    if (inside) {
      plan.insertLines(above, place, lines);
      int next = position;
      added.forEach(outline -> plan.entries(new EntryChange.Added(next, outline)));
    } else {
      plan.addEntries(position, lines, added);
    }
  }

  /**
   * Returns whether the entry above keeps its text to the letter although the headings go into it:
   * the blank lines written above them are the same as those that it loses.
   */
  private boolean isBlankTextKept(int entry, Document document, int firstLine, List<String> gap) {
    int end = document.allEntries().get(entry).ownSpan().end();
    String taken = plain(source.text(new Span(firstLine, end)));
    return !gap.isEmpty() && taken.equals(String.join("\n", gap) + "\n");
  }

  /** With the carriage return that is a character of its line in a file with mixed endings. */
  private int contentEnd(int at) {
    return source.lineContentEnd(source.positionAt(at).line());
  }

  private boolean isWhitespace(int at) {
    char c = source.charAt(at);
    return c == '\n'
        || OrgCharacters.isBlank(c)
        || c == '\r' && source.lineEndings().style() == LineEndings.Style.CRLF;
  }

  /** Removes the blanks at the end of the last line above the headings. */
  private void trimLine(PlanBuilder plan, Scope scope, int start, int end, SyntaxSettings syntax) {
    if (start == end) {
      return;
    }
    if (source
        .text(new Span(source.lineStart(source.positionAt(start).line()), start))
        .matches("\uFEFF?\\*+")) {
      // The headline has no title: without its space it would be none (Emacs breaks it).
      plan.refuse(Refusal.NO_LINE_FOR_HEADING, start);
      return;
    }
    if (scope instanceof Scope.EntryText(int entry)) {
      plan.trimEnd(entry, new Span(start, end), syntax);
      return;
    }
    int line = source.lineStart(source.positionAt(start).line());
    int content = Math.max(line, textStart(source));
    plan.insertLines(scope, content, List.of(source.text(new Span(content, start))));
    plan.deleteLines(scope, new Span(content, Lines.end(source, start)));
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "HeadingPlace[length=" + text.length() + "]";
  }
}
