package orgami.engine.operations;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import orgami.engine.clock.RunningClocks;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Trees;

/**
 * Writes a record where {@code org-log-beginning} and {@code org-store-log-note} do.
 *
 * <p>Into a drawer: the first one of that name in the text of the entry, whatever its letter case
 * and place (oracle {@code note-two-logbooks}, {@code note-existing-lower-case}, {@code
 * todo-hostile-logbook-after-text}); else a new one directly after the metadata, before blank lines
 * and other drawers. Only a drawer of the tree counts, where Emacs takes a line of a block for one
 * (plan/FIDELITY.md, "Where orgami does not follow Emacs").
 *
 * <p>Into the body: after the metadata and the blank lines that follow it (oracle {@code
 * todo-mark-blank-lines-then-headline}).
 *
 * <p>A blank line at the place of the record goes away: Org writes the record on it (oracle {@code
 * note-existing-blank-first}, {@code note-body-blank-line-oldest-first}).
 */
final class Logbook {
  /** The record of a state change, as {@code org-skip-over-state-notes} recognises it. */
  private static final Pattern STATE =
      Pattern.compile(
          "[ \\t]*- +State +(?:\"\\S+\")? +from +(?:\"\\S+\")? +\\[\\d{4}-\\d\\d-\\d\\d[^\\]\\n>]*\\].*");

  private static final Pattern DELIMITER = Pattern.compile("[ \\t]*:[^\\s:]+:[ \\t]*");

  /** Two entries that make a text one with mixed line endings. */
  private static final String MIXED_ENTRIES = "* \r\n* \n";

  /** The structure of a clock line. */
  private static final BodyOutline NOTHING =
      new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of());

  private final PlanBuilder plan;
  private final int index;
  private final Entry entry;
  private final SourceText source;
  private final Metadata metadata;

  Logbook(PlanBuilder plan, int entry, Metadata metadata) {
    this.plan = plan;
    this.index = entry;
    this.entry = plan.document().allEntries().get(entry);
    this.source = plan.document().source();
    this.metadata = metadata;
  }

  /**
   * Adds a record. The change of the planning line, if there is one, comes first.
   *
   * @param record the lines of {@link LogText}
   */
  void add(List<String> record, LogRules rules) {
    BodyOutline written = checked(record);
    if (written == null) {
      return;
    }
    if (rules.drawer().isEmpty()) {
      insert(bodyPlace(rules.newestFirst()), record, written);
      return;
    }
    String name = rules.drawer().get();
    if (!isDrawerName(name)) {
      plan.refuse(Refusal.INVALID_DRAWER_NAME, entry.span().start());
      return;
    }
    Optional<Drawer> drawer = drawer(name);
    if (drawer.isPresent()) {
      insert(drawerPlace(drawer.get(), rules.newestFirst()), record, written);
      return;
    }
    addDrawer(name, record, written);
  }

  /** Returns the structure of a record that can be written; null if it is refused. */
  private BodyOutline checked(List<String> record) {
    if (!record.stream().allMatch(StandardCharsets.UTF_8.newEncoder()::canEncode)) {
      plan.refuse(Refusal.NOTE_NOT_ENCODABLE, entry.span().start());
      return null;
    }
    BodyOutline written = outlineOf(record);
    if (written == null) {
      plan.refuse(Refusal.NOTE_READ_AS_STRUCTURE, entry.span().start());
    }
    return written;
  }

  private Optional<Drawer> drawer(String name) {
    return all(Drawer.class).stream()
        .filter(one -> one.name().map(source::text).filter(name::equalsIgnoreCase).isPresent())
        .findFirst();
  }

  private void addDrawer(String name, List<String> record, BodyOutline written) {
    List<String> lines = new ArrayList<>();
    lines.add(":" + name + ":");
    lines.addAll(record);
    lines.add(":END:");
    // The blank lines that follow stay (oracle todo-mark-blank-line-follows).
    Position place = new Position(metadata.end(), metadata.end(), metadata.indentation());
    plan.outline(
        index,
        outline -> {
          List<String> drawers = new ArrayList<>(outline.body().drawers());
          drawers.add(countBefore(Drawer.class, place.offset()), name);
          return outline.withBody(outline.body().withDrawers(drawers));
        });
    insert(place, lines, written);
  }

  /**
   * Adds the line of a clock that starts, as {@code org-clock-find-position} places it: in the
   * drawer, at its start or its end; else in a new drawer; else in the body beside the clock lines
   * that are there, or after the metadata. No blank line goes away for it.
   *
   * <p>Where Emacs gathers the clock lines of the body in the new drawer, they stay where they are
   * (plan/FIDELITY.md, "Where orgami does not follow Emacs").
   */
  void addClock(String line, ClockRules rules) {
    List<String> lines = List.of(line);
    Optional<String> name = rules.drawer();
    if (name.isPresent() && !isDrawerName(name.get())) {
      plan.refuse(Refusal.INVALID_DRAWER_NAME, entry.span().start());
      return;
    }
    Optional<Drawer> drawer = name.flatMap(this::drawer);
    if (drawer.isPresent()) {
      Span contents = drawer.get().contents();
      boolean atStart =
          rules.newestFirst()
              || drawer.get().elements().stream().allMatch(BlankLines.class::isInstance);
      int offset = atStart ? contents.start() : contents.end();
      insert(clockPlace(offset, drawer.get().elements(), columnOf(drawer.get())), lines, NOTHING);
      return;
    }
    List<Clock> clocks = all(Clock.class);
    if (name.isPresent() && clocks.size() + 1 >= rules.fromLine()) {
      addDrawer(name.get(), lines, NOTHING);
    } else if (clocks.isEmpty()) {
      insert(new Position(metadata.end(), metadata.end(), metadata.indentation()), lines, NOTHING);
    } else {
      // Oracle clock-in-existing-lines-*, clock-in-one-line-not-reversed-drawer-false.
      besideClock(rules.newestFirst() ? clocks.getFirst() : clocks.getLast(), lines);
    }
  }

  /** Puts a clock line above another one, which is in the text of the entry or in a drawer. */
  private void besideClock(Clock other, List<String> lines) {
    List<Element> body = entry.section().map(Section::elements).orElse(List.of());
    Optional<Drawer> around = drawerAround(other.span().start());
    int offset = other.span().start();
    if (body.contains(other)) {
      insert(clockPlace(offset, body, metadata.indentation()), lines, NOTHING);
    } else if (around.isPresent() && around.get().elements().contains(other)) {
      insert(clockPlace(offset, around.get().elements(), columnOf(around.get())), lines, NOTHING);
    } else {
      plan.refuse(Refusal.UNUSUAL_INDENTATION, offset);
    }
  }

  private int columnOf(Drawer drawer) {
    return Lines.indentation(source, drawer.span().start());
  }

  /** Returns the drawer that holds an offset; drawers are never one in another. */
  private Optional<Drawer> drawerAround(int offset) {
    return all(Drawer.class).stream()
        .filter(drawer -> drawer.contents().contains(offset))
        .findFirst();
  }

  /**
   * Gives a line the indentation that {@code org-indent-line} does: that of the first line of the
   * element above it, else the one of what contains it (oracle {@code clock-in-lines-below-*},
   * {@code clock-in-logbook-*}). Refuses below an element of which no case shows it.
   *
   * @param siblings the elements among which it goes
   */
  private Position clockPlace(int offset, List<Element> siblings, int column) {
    List<Element> above =
        siblings.stream()
            .filter(element -> element.span().start() < offset)
            .filter(element -> !(element instanceof BlankLines))
            .toList();
    if (above.isEmpty()) {
      return new Position(offset, offset, column);
    }
    Element last = above.getLast();
    int indentation = Lines.indentation(source, last.span().start());
    // A keyword line may be the first line of the element below it.
    boolean named =
        above.size() > 1
            && above.get(above.size() - 2) instanceof KeywordLine keyword
            && Lines.indentation(source, keyword.span().start()) != indentation;
    if (last instanceof KeywordLine || last instanceof FootnoteDefinition || named) {
      plan.refuse(Refusal.UNUSUAL_INDENTATION, offset);
    }
    return new Position(offset, offset, indentation);
  }

  /**
   * Adds a note below a clock line, with its indentation (oracle {@code clock-out-note-*}).
   *
   * @param offset in the line
   * @param record possibly empty
   */
  void addBelow(int offset, List<String> record) {
    if (record.isEmpty()) {
      return;
    }
    Document note =
        OrgParser.parse(SourceText.of(String.join("\n", record)), SyntaxSettings.DEFAULTS);
    if (!Trees.all(note, Clock.class).isEmpty()) {
      // It would be another clock of the entry.
      plan.refuse(Refusal.NOTE_READ_AS_STRUCTURE, entry.span().start());
      return;
    }
    BodyOutline written = checked(record);
    if (written != null) {
      int below = Lines.end(source, offset);
      insert(new Position(below, below, Lines.indentation(source, offset)), record, written);
    }
  }

  /**
   * Removes a clock line, and the drawer around it if it then has blank lines only (oracle {@code
   * clock-cancel-blank-logbook}). Refuses if the text below would become another thing.
   *
   * @param offset in the line
   * @param goes whether a drawer of some name may go too
   */
  void removeClock(int offset, Predicate<String> goes) {
    Span line =
        new Span(source.lineStart(source.positionAt(offset).line()), Lines.end(source, offset));
    Optional<Drawer> drawer =
        drawerAround(offset)
            .filter(around ->
                around.elements().stream()
                    .allMatch(element ->
                        element instanceof BlankLines || element.span().contains(offset)))
            .filter(around -> around.name().map(source::text).filter(goes).isPresent())
            .filter(around -> all(Clock.class).stream().anyMatch(around.elements()::contains));
    Span removed = drawer.map(Drawer::span).orElse(line);
    if (drawer.isPresent()) {
      if (all(KeywordLine.class).stream().anyMatch(key -> key.span().end() == removed.start())) {
        // Org may take the keyword for a part of the drawer, and remove it too.
        plan.refuse(Refusal.LOG_READ_DIFFERENTLY, removed.start());
        return;
      }
      plan.outline(
          index,
          outline -> {
            List<String> drawers = new ArrayList<>(outline.body().drawers());
            drawers.remove(countBefore(Drawer.class, removed.start()));
            return outline.withBody(outline.body().withDrawers(drawers));
          });
    }
    plan.deleteLines(index, removed);
    List<EntryOutline> read = read(new Position(removed.start(), removed.end(), 0), List.of());
    EntryOutline stated = plan.outline(index);
    if (!read.getFirst().planning().equals(stated.planning())) {
      plan.refuse(Refusal.TEXT_BECOMES_PLANNING, removed.start());
    } else if (!read.getFirst().body().properties().equals(stated.body().properties())) {
      plan.refuse(Refusal.TEXT_BECOMES_PROPERTIES, removed.start());
    } else if (!isAsStated(read)) {
      plan.refuse(Refusal.LOG_READ_DIFFERENTLY, removed.start());
    }
  }

  /** The two names that have a meaning of their own would make another structure. */
  private static boolean isDrawerName(String name) {
    return !name.isEmpty()
        && OrgCharacters.nameEnd(name, 0, name.length()) == name.length()
        && !name.equalsIgnoreCase("END")
        && !name.equalsIgnoreCase("PROPERTIES");
  }

  /**
   * Where the lines go.
   *
   * @param offset the start of a line
   * @param end the end of the blank line there, whose place they take; else the offset
   * @param column of what is written
   */
  private record Position(int offset, int end, int column) {}

  private Position onLine(int offset, int column) {
    boolean within = offset < entry.ownSpan().end();
    if (within && isCarriageReturn(offset)) {
      plan.refuse(Refusal.CARRIAGE_RETURN, offset);
    }
    boolean blank = within && Lines.isBlank(source, offset);
    return new Position(offset, blank ? Lines.end(source, offset) : offset, column);
  }

  /**
   * Returns whether a line holds a carriage return and blanks only, as an empty line of the other
   * kind does in a file with mixed line endings. Org would not see it as other text, and no case
   * shows where the record then goes.
   */
  private boolean isCarriageReturn(int offset) {
    int end = source.lineContentEnd(source.positionAt(offset).line());
    String line = source.text(new Span(offset, end));
    return line.indexOf('\r') >= 0 && line.isBlank();
  }

  /** The existing records give their indentation (oracle {@code note-existing-indented}). */
  private Position drawerPlace(Drawer drawer, boolean newestFirst) {
    Span contents = drawer.contents();
    int last = contents.end();
    while (last > contents.start() && Lines.isBlank(source, startOfLineBefore(last))) {
      last = startOfLineBefore(last);
    }
    // Oracle note-existing-items-indented, note-existing-blank-only-oldest-first.
    if (newestFirst || last == contents.start()) {
      return onLine(contents.start(), Lines.indentation(source, drawer.span().start()));
    }
    // Oracle note-existing-*-oldest-first.
    int lastLine = startOfLineBefore(last);
    Span place = new Span(lastLine, lastLine);
    int column =
        drawer.elements().stream()
            .filter(PlainList.class::isInstance)
            .filter(list -> list.span().contains(place.start()))
            .map(Element::span)
            .findFirst()
            .map(list -> Lines.indentation(source, list.start()))
            .orElseGet(() -> Lines.indentation(source, lastLine));
    return onLine(contents.end(), column);
  }

  private int startOfLineBefore(int lineStart) {
    return source.lineStart(source.positionAt(lineStart - 1).line());
  }

  private Position bodyPlace(boolean newestFirst) {
    int start = metadata.end();
    int limit = entry.ownSpan().end();
    int text = start;
    while (text < limit && Lines.isBlank(source, text)) {
      text = Lines.end(source, text);
    }
    if (text > start && source.charAt(text - 1) != '\n') {
      // Blanks end the file without a newline: the record takes their place too (oracle
      // note-body-blanks-end-unfinished).
      text = source.lineStart(source.positionAt(text).line());
    }
    if (newestFirst) {
      return onLine(text, metadata.indentation());
    }
    // Only records of states are skipped (oracle todo-marks-twice-oldest-first,
    // note-body-records-oldest-first). Without any, the blank lines are not skipped either
    // (oracle note-body-blank-lines-oldest-first).
    int first = text;
    Optional<PlainList> list =
        all(PlainList.class).stream().filter(one -> one.span().start() == first).findFirst();
    int after = start;
    for (ListItem item : list.map(PlainList::items).orElse(List.of())) {
      int line = item.span().start();
      if (!STATE.matcher(source.text(new Span(line, Lines.contentEnd(source, line)))).matches()) {
        break;
      }
      after = item.span().end();
    }
    if (after == start) {
      return onLine(start, metadata.indentation());
    }
    while (after > start && after > first && Lines.isBlank(source, startOfLineBefore(after))) {
      after = startOfLineBefore(after);
    }
    return onLine(after, Lines.indentation(source, first));
  }

  private void insert(Position place, List<String> lines, BodyOutline written) {
    List<String> indented = lines.stream().map(line -> indented(line, place.column())).toList();
    plan.deleteLines(index, new Span(place.offset(), place.end()));
    plan.insertLines(index, place.offset(), indented);
    if (!written.blocks().isEmpty()) {
      plan.outline(
          index,
          outline -> {
            BodyOutline body = outline.body();
            List<String> blocks = new ArrayList<>(body.blocks());
            blocks.addAll(countBefore(Block.class, place.offset()), written.blocks());
            return outline.withBody(
                new BodyOutline(
                    body.properties(), body.drawers(), blocks, body.keywords(), body.unbalanced()));
          });
    }
    if (!isAsStated(read(place, indented))) {
      plan.refuse(Refusal.LOG_READ_DIFFERENTLY, place.offset());
    }
  }

  /**
   * Org indents with tabs, and the text of a note apart from the blanks that it starts with (oracle
   * {@code note-adapt-indentation-deep}, {@code note-adapt-indentation-tab-in-note}, {@code
   * note-existing-tab}).
   */
  private static String indented(String line, int column) {
    if (line.isEmpty()) {
      return "";
    }
    int own = line.startsWith(LogText.CONTINUED) ? LogText.CONTINUED.length() : 0;
    return Metadata.margin(column + own) + line.substring(own);
  }

  /**
   * Returns the structure of the text of the entry once lines are written at a place, followed by
   * that of the entries that {@link #isAsStated} expects after it.
   */
  private List<EntryOutline> read(Position place, List<String> lines) {
    LineEndings.Style style = source.lineEndings().style();
    String ending = style == LineEndings.Style.CRLF ? "\r\n" : "\n";
    Span own = entry.ownSpan();
    StringBuilder text =
        new StringBuilder(terminated(source.text(new Span(own.start(), place.offset())), ending));
    lines.forEach(line -> text.append(line).append(ending));
    text.append(terminated(source.text(new Span(place.end(), own.end())), ending));
    if (style == LineEndings.Style.MIXED) {
      // The carriage returns of the entry are then characters of its lines here too.
      text.append(MIXED_ENTRIES);
    }
    return DocumentOutline.of(
            OrgParser.parse(SourceText.of(text.toString()), SyntaxSettings.DEFAULTS))
        .entries();
  }

  /**
   * Returns whether the text of the entry has the structure stated once the lines are there. A
   * record takes the indented lines below it as its own, and with them half of a block or drawer.
   */
  private boolean isAsStated(List<EntryOutline> entries) {
    int others = source.lineEndings().style() == LineEndings.Style.MIXED ? 2 : 0;
    BodyOutline read = entries.getFirst().body();
    BodyOutline stated = plan.outline(index).body();
    return entries.size() == 1 + others
        && read.drawers().equals(stated.drawers())
        && read.blocks().equals(stated.blocks())
        && read.keywords().equals(stated.keywords())
        && read.unbalanced().equals(stated.unbalanced());
  }

  private static String terminated(String text, String ending) {
    return text.isEmpty() || text.endsWith("\n") ? text : text + ending;
  }

  /**
   * Returns the structure of a record, or null if its note has a line that would be read as a part
   * of the file: the delimiter of a drawer (oracle {@code note-drawer-like-line}, where Emacs lets
   * it close the logbook), a keyword line, half a block, a clock that runs ({@code
   * note-clock-like-line}: the entry would have one that nobody started).
   */
  private static BodyOutline outlineOf(List<String> record) {
    String text = String.join("\n", record) + "\n";
    Document read = OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);
    BodyOutline outline = DocumentOutline.of(read).zerothSection();
    boolean plain =
        outline.drawers().isEmpty()
            && outline.keywords().isEmpty()
            && outline.unbalanced().isEmpty()
            && Trees.all(read, Clock.class).stream()
                .allMatch(clock -> RunningClocks.start(clock, read.source()).isEmpty())
            && text.indexOf('\r') < 0
            && record.stream().noneMatch(line -> DELIMITER.matcher(line).matches());
    return plain ? outline : null;
  }

  private <T extends Node> List<T> all(Class<T> kind) {
    return entry.section().map(section -> Trees.all(section, kind)).orElse(List.of());
  }

  private int countBefore(Class<? extends Node> kind, int offset) {
    return (int) all(kind).stream().filter(node -> node.span().start() < offset).count();
  }
}
