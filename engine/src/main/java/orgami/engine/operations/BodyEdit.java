package orgami.engine.operations;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.ReplaceBody.Problem;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings.Style;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.Trees;

/**
 * The place of a text that {@link ReplaceBody} replaces, and the plan to do so.
 *
 * <p>The structure that the plan states is read from the new text alone, under the lines that stay
 * above it. The gate compares it with what it reads in the whole new file: a text that would change
 * anything around it is thus refused there, if it was not here.
 */
final class BodyEdit {
  private static final String STANDARD_LOG = "LOGBOOK";
  private static final String BYTE_ORDER_MARK = "\uFEFF";

  /** Two entries that make a text one with mixed line endings, and end what is before them. */
  private static final String MIXED_END = "* \r\n* \n";

  private static final int MIXED_END_ENTRIES = 2;

  private final OrgFile file;
  private final Preferences preferences;
  private final SourceText source;
  private final Style style;
  private final String lineEnding;
  private final Extent extent;
  private final int target;
  private final Optional<String> log;
  private final int entryStart;
  private final Span place;

  BodyEdit(OrgFile file, Preferences preferences, int target, Extent extent) {
    this.file = file;
    this.preferences = preferences;
    this.source = file.document().source();
    this.style = source.lineEndings().style();
    this.lineEnding = style == Style.CRLF ? "\r\n" : "\n";
    this.extent = extent;
    this.target = target;
    if (isOfFile()) {
      Span top = Part.beforeFirstHeadline(file.document()).span();
      this.log = Optional.empty();
      this.entryStart = 0;
      this.place = extent == Extent.WHOLE_FILE ? new Span(top.start(), source.length()) : top;
    } else {
      Entry entry = file.document().allEntries().get(target);
      this.log = LogRules.of(FileOutline.of(file).entries().get(target)).drawer();
      this.entryStart = entry.span().start();
      Span whole = extent == Extent.SUBTREE ? entry.span() : entry.ownSpan();
      this.place = new Span(bodyStart(source, entry), whole.end());
    }
  }

  /** Whether the text belongs to the file and not to an entry. */
  private boolean isOfFile() {
    return extent == Extent.BEFORE_FIRST_HEADLINE || extent == Extent.WHOLE_FILE;
  }

  /** Returns the offset after the metadata of an entry and the drawer of its log. */
  private int bodyStart(SourceText text, Entry entry) {
    int metadata =
        entry
            .propertyDrawer()
            .map(drawer -> drawer.span().end())
            .or(() -> entry.planning().map(line -> line.span().end()))
            .orElse(entry.headline().span().end());
    return entry
        .section()
        .filter(section -> !section.children().isEmpty())
        .map(section -> section.children().getFirst())
        .filter(first -> first instanceof Drawer drawer && isLog(text, drawer))
        .map(drawer -> drawer.span().end())
        .orElse(metadata);
  }

  private boolean isLog(SourceText text, Drawer drawer) {
    String name = drawer.name().map(text::text).orElse("");
    return name.equalsIgnoreCase(STANDARD_LOG) || log.filter(name::equalsIgnoreCase).isPresent();
  }

  static String body(OrgFile file, int target, Extent extent) {
    return new BodyEdit(file, Preferences.DEFAULTS, target, extent).body();
  }

  static Span span(OrgFile file, int target, Extent extent) {
    return new BodyEdit(file, Preferences.DEFAULTS, target, extent).place;
  }

  private String body() {
    String text = source.text(place);
    return style == Style.CRLF ? text.replace("\r\n", "\n") : text;
  }

  /** The plan, or what is wrong with the new text. */
  private record Answer(Outcome outcome, Optional<Problem> problem) {}

  Outcome plan(String before, String after) {
    return answer(before, after).outcome();
  }

  Optional<Problem> problem(String before, String after) {
    return answer(before, after).problem();
  }

  private Answer refused(Refusal reason, int offset) {
    return new Answer(
        new Outcome.Refused(reason, place.start()), Optional.of(new Problem(reason, offset)));
  }

  private Answer answer(String before, String after) {
    if (!before.equals(body())) {
      return refused(Refusal.BODY_CHANGED, 0);
    }
    if (after.equals(before)) {
      return new Answer(new Outcome.NoChange(), Optional.empty());
    }
    if (hasCarriageReturnBeforeEnding() || isUnfinished() && source.text().endsWith("\r")) {
      return refused(Refusal.CARRIAGE_RETURN, 0);
    }
    OptionalInt invalid = invalidCharacter(after);
    if (invalid.isPresent()) {
      return refused(Refusal.INVALID_CHARACTER, invalid.getAsInt());
    }
    String old = virtual().substring(virtualStart(), virtualEnd());
    String text = stored(old, after);
    if (text.equals(old)) {
      return new Answer(new Outcome.NoChange(), Optional.empty());
    }
    Reading reading = new Reading(head() + text);
    Optional<Problem> problem = reading.problem(after);
    return problem.isPresent()
        ? refused(problem.get().reason(), problem.get().offset())
        : write(old, text, after, reading);
  }

  /**
   * In a file with {@code \r\n} endings, a line may still end with a carriage return of its own.
   */
  private boolean hasCarriageReturnBeforeEnding() {
    return style == Style.CRLF && body().contains("\r\n");
  }

  private boolean isUnfinished() {
    return FinalNewline.between(source.text(), "\n") == FinalNewline.ADDED;
  }

  /** Returns the text of the file with the final newline that any change adds. */
  private String virtual() {
    return isUnfinished() ? source.text() + lineEnding : source.text();
  }

  private int virtualStart() {
    return isUnfinished() && place.start() == source.length() ? virtual().length() : place.start();
  }

  private int virtualEnd() {
    return place.end() == source.length() ? virtual().length() : place.end();
  }

  /** Returns the lines of the entry that stay above the text. */
  private String head() {
    return virtual().substring(entryStart, virtualStart());
  }

  /**
   * Finds what no text of an Org file has: a null, half of a character, a byte order mark that
   * would be that of the file, a carriage return in a line that was not there before.
   */
  private OptionalInt invalidCharacter(String after) {
    if (isOfFile() && after.startsWith(BYTE_ORDER_MARK)) {
      return OptionalInt.of(0);
    }
    for (int at = 0; at < after.length(); at++) {
      char c = after.charAt(at);
      if (c == 0 || Character.isLowSurrogate(c)) {
        return OptionalInt.of(at);
      }
      if (Character.isHighSurrogate(c)) {
        if (at + 1 == after.length() || !Character.isLowSurrogate(after.charAt(at + 1))) {
          return OptionalInt.of(at);
        }
        at++;
      }
    }
    if (after.indexOf('\r') < 0) {
      return OptionalInt.empty();
    }
    Set<String> known = new HashSet<>(lines(body()));
    int start = 0;
    for (String line : lines(after)) {
      int found = line.indexOf('\r');
      boolean ending = found == line.length() - 1 && start + line.length() < after.length();
      if (found >= 0 && !ending && !known.contains(line)) {
        return OptionalInt.of(start + found);
      }
      start += line.length() + 1;
    }
    return OptionalInt.empty();
  }

  private static List<String> lines(String text) {
    return List.of(text.split("\n", -1));
  }

  /** Returns the new text as the file has it. */
  private String stored(String old, String after) {
    if (after.isEmpty()) {
      int start = old.length();
      while (start > 0) {
        int line = old.lastIndexOf('\n', start - 2) + 1;
        if (!old.substring(line, start).isBlank()) {
          return old.substring(start);
        }
        start = line;
      }
      return "";
    }
    String text = after.endsWith("\n") ? after : after + "\n";
    if (style == Style.MIXED) {
      // The final newline that is added is of the kind that ends no line with a carriage return.
      boolean added = isUnfinished() && place.end() == source.length();
      return added && text.endsWith("\r\n") ? withoutEnding(text) + lineEnding : text;
    }
    String plain = text.replace("\r\n", "\n");
    return style == Style.CRLF ? plain.replace("\n", "\r\n") : plain;
  }

  /** The new text as the parser reads it, under the lines of the entry that stay. */
  private final class Reading {
    private final Document document;
    private final DocumentOutline outline;
    private final int count;

    Reading(String text) {
      boolean mixed = style == Style.MIXED;
      this.document =
          OrgParser.parse(SourceText.of(mixed ? text + MIXED_END : text), file.settings().syntax());
      this.outline = DocumentOutline.of(document);
      this.count = document.allEntries().size() - (mixed ? MIXED_END_ENTRIES : 0);
    }

    /** Returns the entries: that of the text first, unless the text is that of the file. */
    List<EntryOutline> entries() {
      return outline.entries().subList(0, count);
    }

    BodyOutline zerothSection() {
      return outline.zerothSection();
    }

    String zerothText() {
      return document.source().text(OwnSpans.of(document).zerothSection());
    }

    String text(int entry) {
      return document.source().text(document.allEntries().get(entry).ownSpan());
    }

    Optional<Problem> problem(String after) {
      int first = isOfFile() ? 0 : 1;
      for (int i = first; i < count && extent != Extent.WHOLE_FILE; i++) {
        if (extent != Extent.SUBTREE || entries().get(i).level() <= entries().getFirst().level()) {
          int at = document.allEntries().get(i).span().start();
          return Optional.of(new Problem(Refusal.BODY_HAS_HEADLINE, offset(after, at)));
        }
      }
      if (first == 1
          && bodyStart(document.source(), document.allEntries().getFirst()) != head().length()) {
        return Optional.of(new Problem(Refusal.BODY_READ_AS_METADATA, 0));
      }
      return firstUnbalanced().map(at -> new Problem(Refusal.BODY_UNBALANCED, offset(after, at)));
    }

    /** Returns the start, in the text that was typed, of the line of an offset. */
    private int offset(String after, int at) {
      int above = document.source().positionAt(head().length()).line();
      int line = document.source().positionAt(at).line() - above;
      int start = 0;
      for (; line > 0; line--) {
        start = after.indexOf('\n', start) + 1;
      }
      return start;
    }

    /**
     * Returns where a line opens or closes a drawer or a block without the other half. The text may
     * have had such lines before; it may not get more of them.
     */
    private Optional<Integer> firstUnbalanced() {
      List<String> found = new ArrayList<>(unbalanced(newBodies()));
      unbalanced(oldBodies()).forEach(found::remove);
      if (found.isEmpty()) {
        return Optional.empty();
      }
      List<Integer> places = new ArrayList<>();
      for (Entry entry : document.allEntries().subList(0, count)) {
        entry.section().ifPresent(section -> collect(section, found, places));
      }
      document.zerothSection().ifPresent(section -> collect(section, found, places));
      return Optional.of(places.stream().min(Integer::compare).orElseGet(() -> firstLine(found)));
    }

    private void collect(Container section, List<String> found, List<Integer> places) {
      Trees.walk(
          section,
          node -> {
            if (node instanceof Paragraph(Span span)) {
              SourceText text = document.source();
              int line = text.positionAt(span.start()).line();
              for (; line < text.lineCount() && text.lineStart(line) < span.end(); line++) {
                if (isOneOf(line, found)) {
                  places.add(text.lineStart(line));
                }
              }
            }
            return true;
          });
    }

    /** For a line in a block, or a drawer that only a second end line closes. */
    private int firstLine(List<String> found) {
      SourceText text = document.source();
      int line = text.positionAt(head().length()).line();
      while (line < text.lineCount() - 1 && !isOneOf(line, found)) {
        line++;
      }
      return text.lineStart(line);
    }

    private boolean isOneOf(int line, List<String> found) {
      SourceText text = document.source();
      String content = text.text(new Span(text.lineStart(line), text.lineContentEnd(line))).strip();
      return found.stream().anyMatch(content::equalsIgnoreCase);
    }

    private List<BodyOutline> newBodies() {
      Stream<BodyOutline> bodies = entries().stream().map(EntryOutline::body);
      return switch (extent) {
        case BEFORE_FIRST_HEADLINE -> List.of(zerothSection());
        case WHOLE_FILE -> Stream.concat(Stream.of(zerothSection()), bodies).toList();
        case SECTION, SUBTREE -> bodies.toList();
      };
    }
  }

  private List<BodyOutline> oldBodies() {
    DocumentOutline outline = DocumentOutline.of(file.document());
    return switch (extent) {
      case BEFORE_FIRST_HEADLINE -> List.of(outline.zerothSection());
      case WHOLE_FILE ->
          Stream.concat(
                  Stream.of(outline.zerothSection()),
                  outline.entries().stream().map(EntryOutline::body))
              .toList();
      case SECTION, SUBTREE ->
          outline.entries().subList(target, entriesEnd()).stream().map(EntryOutline::body).toList();
    };
  }

  /**
   * Two lines {@code :END:} make a drawer of that name for the parser: both lack their other half.
   */
  private static List<String> unbalanced(List<BodyOutline> bodies) {
    List<String> lines = new ArrayList<>();
    for (BodyOutline body : bodies) {
      lines.addAll(body.unbalanced());
      body.drawers().stream()
          .filter("END"::equalsIgnoreCase)
          .forEach(_ -> lines.addAll(List.of(":END:", ":END:")));
    }
    return lines;
  }

  /** Returns the place after the last entry of the text. */
  private int entriesEnd() {
    if (extent == Extent.SECTION) {
      return target + 1;
    }
    List<Entry> entries = file.document().allEntries();
    if (extent == Extent.WHOLE_FILE) {
      return entries.size();
    }
    int end = target + 1;
    while (end < entries.size() && entries.get(end).span().start() < place.end()) {
      end++;
    }
    return end;
  }

  private Answer write(String old, String text, String after, Reading reading) {
    int limit = Math.min(old.length(), text.length());
    int head = 0;
    while (head < limit && old.charAt(head) == text.charAt(head)) {
      head++;
    }
    head = old.lastIndexOf('\n', head - 1) + 1;
    int tail = 0;
    while (tail < limit - head
        && old.charAt(old.length() - 1 - tail) == text.charAt(text.length() - 1 - tail)) {
      tail++;
    }
    while (!isLineStart(old, old.length() - tail) || !isLineStart(text, text.length() - tail)) {
      tail--;
    }
    List<TextEdit> edits =
        edits(
            virtualStart() + head,
            virtualStart() + old.length() - tail,
            text.substring(head, text.length() - tail));
    if (style == Style.MIXED && !keepsLineEndings(edits)) {
      return refused(Refusal.CARRIAGE_RETURN, 0);
    }
    EditPlan plan = new EditPlan(edits, regions(edits), delta(reading));
    return changesKeywords(plan.apply(source).text())
        ? refused(Refusal.BODY_CHANGES_KEYWORDS, firstDifference(body(), after))
        : new Answer(new Outcome.Planned(plan), Optional.empty());
  }

  /**
   * Returns whether a line {@code #+TODO} came or went that makes another headline of some line.
   * The gate reads the new file with the keywords of the old one, and does not see it.
   */
  private boolean changesKeywords(SourceText text) {
    SyntaxSettings old = file.settings().syntax();
    SyntaxSettings now = new SettingsReader(preferences).syntax(file.path(), text);
    return !now.equals(old)
        && !DocumentOutline.of(OrgParser.parse(text, now))
            .equals(DocumentOutline.of(OrgParser.parse(text, old)));
  }

  /** Returns the start of the first line of a text that differs from another. */
  private static int firstDifference(String old, String text) {
    int at = 0;
    while (at < old.length() && at < text.length() && old.charAt(at) == text.charAt(at)) {
      at++;
    }
    return text.lastIndexOf('\n', at - 1) + 1;
  }

  private static boolean isLineStart(String text, int at) {
    return at == 0 || text.charAt(at - 1) == '\n';
  }

  /** Returns the change of whole lines, given in the text with its final newline. */
  private List<TextEdit> edits(int start, int end, String lines) {
    if (!isUnfinished()) {
      return List.of(new TextEdit(start, end, lines));
    }
    int length = source.length();
    TextEdit newline = TextEdit.insert(length, lineEnding);
    if (start > length) {
      return List.of(TextEdit.insert(length, lineEnding + withoutEnding(lines)), newline);
    }
    if (end <= length) {
      return List.of(new TextEdit(start, end, lines), newline);
    }
    return lines.isEmpty()
        ? List.of(new TextEdit(start, length, ""))
        : List.of(new TextEdit(start, length, withoutEnding(lines)), newline);
  }

  private static String withoutEnding(String lines) {
    return lines.substring(0, lines.length() - (lines.endsWith("\r\n") ? 2 : 1));
  }

  private List<Region> regions(List<TextEdit> edits) {
    List<Region> regions = new ArrayList<>(Region.covering(OwnSpans.of(file.document()), place));
    if (extent == Extent.SUBTREE
        && file.document().allEntries().get(target).ownSpan().end() == place.start()
        && !place.isEmpty()) {
      // The entry has no text of its own yet.
      regions.addFirst(Region.lines(target, new Span(place.start(), place.start())));
    }
    if (isUnfinished() && edits.getLast().equals(TextEdit.insert(source.length(), lineEnding))) {
      regions.add(Region.endOfFile(source.length()));
    }
    return regions;
  }

  /**
   * In a file with mixed line endings, lines are added or removed, or replaced by some with the
   * same endings; and lines remain that keep the others from being read otherwise (plan/SAFETY.md
   * §2).
   */
  private boolean keepsLineEndings(List<TextEdit> edits) {
    String text =
        new EditPlan(edits, List.of(), StructuralDelta.of(FinalNewline.KEPT))
            .apply(source)
            .text()
            .text();
    return SourceText.of(text).lineEndings().style() != Style.CRLF
        && edits.stream()
            .allMatch(
                edit -> isPart(endings(source.text(edit.span())), endings(edit.replacement())));
  }

  private static String endings(String text) {
    return text.replace("\r\n", "\u0001").replaceAll("[^\u0001\n]", "");
  }

  private static boolean isPart(String one, String other) {
    String few = one.length() <= other.length() ? one : other;
    String many = few == one ? other : one;
    int next = 0;
    for (int at = 0; at < many.length() && next < few.length(); at++) {
      next += many.charAt(at) == few.charAt(next) ? 1 : 0;
    }
    return next == few.length();
  }

  private StructuralDelta delta(Reading reading) {
    FinalNewline end = isUnfinished() ? FinalNewline.ADDED : FinalNewline.KEPT;
    return switch (extent) {
      case BEFORE_FIRST_HEADLINE ->
          new StructuralDelta(Optional.of(reading.zerothSection()), List.of(), end);
      case WHOLE_FILE ->
          new StructuralDelta(changedZerothSection(reading), entryChanges(reading), end);
      case SECTION, SUBTREE -> new StructuralDelta(Optional.empty(), entryChanges(reading), end);
    };
  }

  /** Returns what the text before the first headline becomes, if it is another one. */
  private Optional<BodyOutline> changedZerothSection(Reading reading) {
    List<Entry> entries = file.document().allEntries();
    String old =
        entries.isEmpty()
            ? virtual()
            : virtual().substring(0, OwnSpans.of(file.document()).zerothSection().end());
    return old.equals(reading.zerothText())
        ? Optional.empty()
        : Optional.of(reading.zerothSection());
  }

  /**
   * Compares the entries: those at the start and at the end with the same text are kept; the others
   * are changed one by one, and what is over is removed or added.
   */
  private List<EntryChange> entryChanges(Reading reading) {
    List<EntryOutline> now = reading.entries();
    List<String> old = new ArrayList<>();
    int first = Math.max(target, 0);
    for (Entry entry : file.document().allEntries().subList(first, entriesEnd())) {
      Span own = entry.ownSpan();
      old.add(
          virtual()
              .substring(
                  own.start(), own.end() == source.length() ? virtual().length() : own.end()));
    }
    int limit = Math.min(old.size(), now.size());
    int head = 0;
    while (head < limit && old.get(head).equals(reading.text(head))) {
      head++;
    }
    int tail = 0;
    while (tail < limit - head
        && old.get(old.size() - 1 - tail).equals(reading.text(now.size() - 1 - tail))) {
      tail++;
    }
    List<EntryChange> changes = new ArrayList<>();
    for (int i = head; i < limit - tail; i++) {
      if (!old.get(i).equals(reading.text(i))) {
        changes.add(new EntryChange.Modified(first + i, now.get(i)));
      }
    }
    for (int i = limit - tail; i < old.size() - tail; i++) {
      changes.add(new EntryChange.Removed(first + i));
    }
    for (int i = limit - tail; i < now.size() - tail; i++) {
      changes.add(new EntryChange.Added(first + old.size() - tail, now.get(i)));
    }
    return changes;
  }
}
