package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlainList;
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
 */
final class Logbook {
  /** The record of a state change, as {@code org-skip-over-state-notes} recognises it. */
  private static final Pattern STATE =
      Pattern.compile(
          "[ \\t]*- +State +(?:\"\\S+\")? +from +(?:\"\\S+\")? +\\[\\d{4}-\\d\\d-\\d\\d[^\\]\\n>]*\\].*");

  private static final Pattern DELIMITER = Pattern.compile("[ \\t]*:[^\\s:]+:[ \\t]*");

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
    BodyOutline written = outlineOf(record);
    if (written == null) {
      plan.refuse(Refusal.NOTE_READ_AS_STRUCTURE, entry.span().start());
      return;
    }
    if (rules.drawer().isEmpty()) {
      insert(bodyPlace(rules.newestFirst()), record, written);
      return;
    }
    String name = rules.drawer().get();
    if (name.isEmpty() || OrgCharacters.nameEnd(name, 0, name.length()) != name.length()) {
      plan.refuse(Refusal.INVALID_DRAWER_NAME, entry.span().start());
      return;
    }
    Optional<Drawer> drawer =
        all(Drawer.class).stream()
            .filter(one -> one.name().map(source::text).filter(name::equalsIgnoreCase).isPresent())
            .findFirst();
    if (drawer.isPresent()) {
      insert(drawerPlace(drawer.get(), rules.newestFirst()), record, written);
      return;
    }
    List<String> lines = new ArrayList<>();
    lines.add(":" + name + ":");
    lines.addAll(record);
    lines.add(":END:");
    Position place = new Position(metadata.end(), metadata.indentation());
    insert(place, lines, written);
    plan.outline(
        index,
        outline -> {
          List<String> drawers = new ArrayList<>(outline.body().drawers());
          drawers.add(countBefore(Drawer.class, place.offset()), name);
          return outline.withBody(outline.body().withDrawers(drawers));
        });
  }

  /** The start of a line, and the column of what is written there. */
  private record Position(int offset, int column) {}

  /** The existing records give their indentation (oracle {@code note-existing-indented}). */
  private Position drawerPlace(Drawer drawer, boolean newestFirst) {
    Span contents = drawer.contents();
    if (newestFirst || contents.isEmpty()) {
      return new Position(contents.start(), Lines.indentation(source, drawer.span().start()));
    }
    // Oracle note-existing-oldest-first, note-existing-clock-oldest-first.
    int last = contents.end();
    while (last > contents.start() && Lines.isBlank(source, startOfLineBefore(last))) {
      last = startOfLineBefore(last);
    }
    int lastLine = last > contents.start() ? startOfLineBefore(last) : contents.start();
    Span place = new Span(lastLine, lastLine);
    int column =
        drawer.elements().stream()
            .filter(PlainList.class::isInstance)
            .filter(list -> list.span().contains(place.start()))
            .map(Element::span)
            .findFirst()
            .map(list -> Lines.indentation(source, list.start()))
            .orElseGet(() -> Lines.indentation(source, lastLine));
    return new Position(contents.end(), column);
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
    if (newestFirst) {
      return new Position(text, metadata.indentation());
    }
    // Only records of states are skipped (oracle todo-marks-twice-oldest-first,
    // note-body-records-oldest-first). Without any, the blank lines are not skipped either.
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
      return new Position(start, metadata.indentation());
    }
    while (after > start && after > first && Lines.isBlank(source, startOfLineBefore(after))) {
      after = startOfLineBefore(after);
    }
    return new Position(after, Lines.indentation(source, first));
  }

  private void insert(Position place, List<String> lines, BodyOutline written) {
    String margin = " ".repeat(place.column());
    plan.insertLines(
        index,
        place.offset(),
        lines.stream().map(line -> line.isEmpty() ? "" : margin + line).toList());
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
  }

  /**
   * Returns the structure of a record, or null if its note has a line that would be read as a part
   * of the file: the delimiter of a drawer (oracle {@code note-drawer-like-line}, where Emacs lets
   * it close the logbook), a keyword line, half a block.
   */
  private static BodyOutline outlineOf(List<String> record) {
    String text = String.join("\n", record) + "\n";
    BodyOutline outline =
        DocumentOutline.of(OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS))
            .zerothSection();
    boolean plain =
        outline.drawers().isEmpty()
            && outline.keywords().isEmpty()
            && outline.unbalanced().isEmpty()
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
