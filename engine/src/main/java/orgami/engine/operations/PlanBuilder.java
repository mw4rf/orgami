package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Collects the edits of one operation and makes an {@link EditPlan} of them. Used by one thread.
 *
 * <p>Text and structure are stated apart, because the gate compares one with the other: a method
 * that edits says nothing of the structure, and {@link #outline} says what the entry must be after
 * the change. Never derive the second from the new text.
 *
 * <p>Offsets are always those of the text before the change. Edits may come in any order; two
 * insertions at one place keep the order of the calls. Lines are given without line ending: they
 * get that of the file, {@code \n} in a file with mixed ones. A missing final newline is added and
 * declared here, as Emacs adds it when it saves a change; no operation has to think of it.
 */
final class PlanBuilder {
  /** An insertion of whole lines, or a replacement of characters. */
  private record Change(int start, int end, String text) {}

  private final Document document;
  private final SourceText source;
  private final String lineEnding;
  private final DocumentOutline before;

  private final List<Change> changes = new ArrayList<>();
  private final Set<Region> regions = new LinkedHashSet<>();
  private final Set<Scope> touched = new LinkedHashSet<>();
  private final TreeMap<Integer, EntryOutline> outlines = new TreeMap<>();
  private final List<EntryChange> others = new ArrayList<>();
  private Optional<BodyOutline> zerothSection = Optional.empty();
  private Optional<Outcome.Refused> refusal = Optional.empty();

  PlanBuilder(Document document) {
    this.document = document;
    this.source = document.source();
    this.lineEnding = source.lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
    this.before = DocumentOutline.of(document);
  }

  Document document() {
    return document;
  }

  /** Makes the outcome a refusal, whatever else is asked. The first reason counts. */
  void refuse(Refusal reason, int offset) {
    if (refusal.isEmpty()) {
      refusal = Optional.of(new Outcome.Refused(reason, offset));
    }
  }

  boolean isRefused() {
    return refusal.isPresent();
  }

  /** Returns the structure that an entry has after the changes stated so far. */
  EntryOutline outline(int entry) {
    return outlines.getOrDefault(entry, before.entries().get(entry));
  }

  /**
   * Returns whether the line of an offset opens or closes a drawer or a block without the other
   * half. The gate wants such lines unchanged, down to the text after the delimiter.
   */
  boolean isLoneDelimiter(Part part, int offset) {
    BodyOutline body =
        part.entry().isPresent()
            ? outline(part.entry().getAsInt()).body()
            : zerothSection.orElse(before.zerothSection());
    String line = part.line(source.positionAt(offset).line());
    int start = 0;
    int end = line.length();
    while (start < end && OrgCharacters.isBlank(line.charAt(start))) {
      start++;
    }
    while (end > start && OrgCharacters.isBlank(line.charAt(end - 1))) {
      end--;
    }
    return body.unbalanced().contains(line.substring(start, end));
  }

  /** States a change of the structure of an entry. */
  void outline(int entry, UnaryOperator<EntryOutline> change) {
    outlines.put(entry, change.apply(outline(entry)));
  }

  /** States a change of the structure of the text before the first headline. */
  void zerothOutline(UnaryOperator<BodyOutline> change) {
    zerothSection = Optional.of(change.apply(zerothSection.orElse(before.zerothSection())));
  }

  /** States that an entry disappears, or that one appears. Its text is given apart. */
  void entries(EntryChange change) {
    others.add(change);
  }

  /**
   * Replaces the headline of an entry, whose new structure has been stated before. Refuses if the
   * new line does not read as stated.
   */
  void headline(int entry, Headline line) {
    Span place = Headline.place(source, document.allEntries().get(entry));
    if (!line.matches(outline(entry))) {
      refuse(Refusal.HEADLINE_READ_DIFFERENTLY, place.start());
    }
    withinLine(entry, place, line.text());
  }

  /**
   * Removes the blanks at the end of a line of an entry, as Emacs does above what it inserts.
   * Refuses if the headline would then be read as another one: {@code * TODO} followed by a tab is
   * a title, and a task without the tab (oracle {@code capture-datetree-tab-after-keyword}, {@code
   * archive-location-heading-tab-after-keyword}).
   *
   * @param syntax with which the document was parsed
   */
  void trimEnd(int entry, Span blanks, SyntaxSettings syntax) {
    Entry old = document.allEntries().get(entry);
    Span place = Headline.place(source, old);
    if (blanks.start() <= place.end()) {
      Headline trimmed =
          Headline.of(source, old, syntax)
              .changed(blanks.start() - place.start(), blanks.end() - place.start(), "");
      if (!trimmed.matches(outline(entry))) {
        refuse(Refusal.HEADLINE_READ_DIFFERENTLY, place.start());
        return;
      }
    }
    withinLine(entry, blanks, "");
  }

  /**
   * Gives a part of a line another content.
   *
   * @param place what may change: the whole of what the operation is allowed to rewrite, without
   *     the line ending
   */
  void withinLine(int entry, Span place, String text) {
    withinLine(new Scope.EntryText(entry), place, text);
  }

  /** Does the same for a line of any part of the file. */
  void withinLine(Scope scope, Span place, String text) {
    String old = source.text(place);
    int limit = Math.min(old.length(), text.length());
    int head = 0;
    while (head < limit && old.charAt(head) == text.charAt(head)) {
      head++;
    }
    head -= splitsCharacter(old, head) || splitsCharacter(text, head) ? 1 : 0;
    int tail = 0;
    while (tail < limit - head
        && old.charAt(old.length() - 1 - tail) == text.charAt(text.length() - 1 - tail)) {
      tail++;
    }
    tail -=
        splitsCharacter(old, old.length() - tail) || splitsCharacter(text, text.length() - tail)
            ? 1
            : 0;
    if (head + tail == Math.max(old.length(), text.length())) {
      return;
    }
    int start = place.start() + head;
    int end = place.end() - tail;
    if (end > 0 && source.charAt(end - 1) == '\r' && source.text().startsWith("\n", end)) {
      refuse(Refusal.CARRIAGE_RETURN, end - 1);
    }
    int before = place.start() - 1;
    boolean returns =
        text.isEmpty() ? before >= 0 && source.charAt(before) == '\r' : text.endsWith("\r");
    boolean endsLine = place.end() == source.length() || source.charAt(place.end()) == '\n';
    if (returns && endsLine && !old.endsWith("\r")) {
      // What was between the carriage return and the newline goes away.
      refuse(Refusal.CARRIAGE_RETURN, place.end());
    }
    add(
        new Region(place, scope, Region.Extent.WITHIN_LINE),
        new Change(start, end, text.substring(head, text.length() - tail)));
  }

  /** Gives a part of a text that goes over several lines another content, on one line. */
  void onOneLine(Scope scope, Span place, String text) {
    add(
        new Region(place, scope, Region.Extent.LINES),
        new Change(place.start(), place.end(), text));
  }

  private static boolean splitsCharacter(String text, int at) {
    return at > 0
        && at < text.length()
        && Character.isSurrogatePair(text.charAt(at - 1), text.charAt(at));
  }

  /** Inserts whole lines before the line that starts at an offset, or at the end of the text. */
  void insertLines(Scope scope, int offset, List<String> lines) {
    StringBuilder text = new StringBuilder();
    lines.forEach(line -> text.append(line).append(lineEnding));
    if (!lines.isEmpty()) {
      add(
          new Region(new Span(offset, offset), scope, Region.Extent.LINES),
          new Change(offset, offset, text.toString()));
    }
  }

  void insertLines(int entry, int offset, List<String> lines) {
    insertLines(new Scope.EntryText(entry), offset, lines);
  }

  /**
   * Adds entries before another one, or at the end of the file, and states them.
   *
   * @param position the entry that they come before, or the number of entries
   * @param lines their text
   * @param added their structure, in the order of the text; not derived from {@code lines}, which
   *     the gate compares with it
   */
  void addEntries(int position, List<String> lines, List<EntryOutline> added) {
    int offset =
        position < before.entries().size()
            ? document.allEntries().get(position).span().start()
            : source.length();
    Scope scope = position == 0 ? Scope.Place.ZEROTH_SECTION : new Scope.EntryText(position - 1);
    StringBuilder text = new StringBuilder();
    lines.forEach(line -> text.append(line).append(lineEnding));
    // Not a change of the text of the entry before them, which only gives them a place.
    regions.add(new Region(new Span(offset, offset), scope, Region.Extent.LINES));
    changes.add(new Change(offset, offset, text.toString()));
    added.forEach(outline -> others.add(new EntryChange.Added(position, outline)));
  }

  /** Removes whole lines, their endings included. */
  void deleteLines(Scope scope, Span lines) {
    if (!lines.isEmpty()) {
      add(
          new Region(lines, scope, Region.Extent.LINES),
          new Change(lines.start(), lines.end(), ""));
    }
  }

  void deleteLines(int entry, Span lines) {
    deleteLines(new Scope.EntryText(entry), lines);
  }

  private void add(Region region, Change change) {
    regions.add(region);
    touched.add(region.scope());
    changes.add(change);
  }

  /** Returns whether the text of an entry changes. */
  boolean changes(int entry) {
    return touched.contains(new Scope.EntryText(entry));
  }

  /** Returns the outcome: the refusal, no change if there is no edit, else the plan. */
  Outcome build() {
    if (refusal.isPresent()) {
      return refusal.get();
    }
    if (changes.isEmpty()) {
      return new Outcome.NoChange();
    }
    List<Change> ordered =
        changes.stream()
            .sorted(Comparator.comparingInt(Change::start).thenComparingInt(Change::end))
            .toList();
    boolean unfinished = FinalNewline.between(source.text(), "\n") == FinalNewline.ADDED;
    List<TextEdit> edits = new ArrayList<>();
    if (unfinished && source.charAt(source.length() - 1) == '\r') {
      // The newline would make one line ending of the two characters.
      return new Outcome.Refused(Refusal.CARRIAGE_RETURN, source.length() - 1);
    }
    boolean open = unfinished && !endIsRemoved(ordered);
    for (Change change : ordered) {
      boolean atEnd = open && change.start() == source.length() && change.text().endsWith("\n");
      // The last line has no ending yet: the new lines come after one, and leave theirs to the end.
      String text =
          atEnd
              ? lineEnding
                  + change.text().substring(0, change.text().length() - lineEnding.length())
              : change.text();
      edits.add(new TextEdit(change.start(), change.end(), text));
    }
    List<Region> allowed = new ArrayList<>(regions);
    if (open) {
      edits.add(TextEdit.insert(source.length(), lineEnding));
      allowed.add(Region.endOfFile(source.length()));
    }
    EditPlan plan =
        new EditPlan(edits, allowed, delta(unfinished ? FinalNewline.ADDED : FinalNewline.KEPT));
    if (source.lineEndings().style() == LineEndings.Style.MIXED
        && plan.apply(source).text().lineEndings().style() != LineEndings.Style.MIXED) {
      // The last line of its kind goes away: the carriage returns of all the others change meaning.
      return new Outcome.Refused(Refusal.CARRIAGE_RETURN, ordered.getFirst().start());
    }
    return new Outcome.Planned(plan);
  }

  /** Returns whether the last line goes away, so that the text ends with the line before it. */
  private boolean endIsRemoved(List<Change> ordered) {
    return ordered.stream()
        .anyMatch(change ->
            change.end() == source.length()
                && change.start() < change.end()
                && change.text().isEmpty()
                && (change.start() == 0
                    || source.charAt(change.start() - 1) == '\n'
                    || change.start() == 1 && source.charAt(0) == '\uFEFF'));
  }

  private StructuralDelta delta(FinalNewline finalNewline) {
    TreeMap<Integer, EntryOutline> modified = new TreeMap<>(outlines);
    // Stated and equal: the text of the entry may still be the same.
    modified
        .entrySet()
        .removeIf(entry -> entry.getValue().equals(before.entries().get(entry.getKey())));
    for (Scope scope : touched) {
      if (scope instanceof Scope.EntryText(int entry) && !isRemoved(entry)) {
        modified.put(entry, outline(entry));
      }
    }
    if (touched.contains(Scope.Place.ZEROTH_SECTION) && zerothSection.isEmpty()) {
      zerothSection = Optional.of(before.zerothSection());
    }
    List<EntryChange> entries = new ArrayList<>(others);
    modified.forEach((entry, outline) -> entries.add(new EntryChange.Modified(entry, outline)));
    entries.sort(Comparator.comparingInt(PlanBuilder::order));
    return new StructuralDelta(zerothSection, entries, finalNewline);
  }

  private boolean isRemoved(int entry) {
    return others.contains(new EntryChange.Removed(entry));
  }

  /** What is added before an entry comes before what happens to it. */
  private static int order(EntryChange change) {
    return switch (change) {
      case EntryChange.Added(int position, EntryOutline _) -> 2 * position;
      case EntryChange.Modified(int entry, EntryOutline _) -> 2 * entry + 1;
      case EntryChange.Removed(int entry) -> 2 * entry + 1;
    };
  }
}
