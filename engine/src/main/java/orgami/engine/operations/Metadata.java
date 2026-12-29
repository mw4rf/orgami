package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.StructureDigest.Planning;

/**
 * The lines between a headline and its body: the planning line, which this class rewrites as Org
 * does, and the property drawer, whose place it gives. Only one change of the planning line of an
 * entry can be made in one plan.
 */
final class Metadata {
  /** {@code org-keyword-time-not-clock-regexp}: where an item that Org sees starts. */
  private static final Pattern ITEM =
      Pattern.compile("\\b(?:SCHEDULED|DEADLINE|CLOSED): *[\\[<][^\\]>]+[\\]>]");

  private final PlanBuilder plan;
  private final int index;
  private final Entry entry;
  private final SourceText source;
  private final int underHeadline;
  private boolean planningLine;

  /**
   * @param adaptIndentation whether Org indents the text of an entry under its title
   */
  Metadata(PlanBuilder plan, int entry, boolean adaptIndentation) {
    this.plan = plan;
    this.index = entry;
    Document document = plan.document();
    this.entry = document.allEntries().get(entry);
    this.source = document.source();
    this.underHeadline = adaptIndentation ? this.entry.level() + 1 : 0;
    this.planningLine = this.entry.planning().isPresent();
  }

  /** Returns the offset after the planning line and the property drawer. */
  int end() {
    return entry.propertyDrawer().map(drawer -> drawer.span().end()).orElseGet(this::planningEnd);
  }

  /** Returns the offset after the headline and the planning line, where a property drawer goes. */
  int planningEnd() {
    return entry.planning().map(line -> line.span().end()).orElse(entry.headline().span().end());
  }

  /**
   * Returns the column that Org gives to a line written directly after the metadata: that of the
   * property drawer or planning line above, else the one under a headline (oracle {@code
   * todo-adapt-indentation}, {@code note-adapt-indentation}).
   */
  int indentation() {
    if (entry.propertyDrawer().isPresent()) {
      return Lines.indentation(source, entry.propertyDrawer().get().span().start());
    }
    return planningLine && entry.planning().isPresent()
        ? Lines.indentation(source, entry.planning().get().span().start())
        : underHeadline;
  }

  /**
   * Puts an item at the start of the planning line, which is created if there is none. The first
   * item of that kind goes away, and those of the other kinds given, with the free text after them
   * (oracle {@code todo-done-replaces-closed}, {@code schedule-add-to-closed}).
   */
  void add(PlanningKeyword what, OrgTimestamp stamp, PlanningKeyword... removed) {
    Planning item = new Planning(what, true, stamp.format());
    String text = what + ": " + item.timestamp();
    if (entry.planning().isEmpty()) {
      plan.insertLines(
          index, entry.headline().span().end(), List.of(" ".repeat(underHeadline) + text));
      plan.outline(index, outline -> outline.withPlanning(List.of(item)));
      return;
    }
    List<PlanningKeyword> kinds = new ArrayList<>(List.of(what));
    kinds.addAll(List.of(removed));
    if (!isUsual(entry.planning().get(), kinds)) {
      return;
    }
    Span place = place();
    String rest = without(source.text(place), kinds);
    int indentation = blanksEnd(rest);
    String line =
        rest.substring(0, indentation)
            + text
            + (rest.length() > indentation ? " " + rest.substring(indentation) : "");
    List<Planning> items = new ArrayList<>(List.of(item));
    items.addAll(remaining(kinds));
    rewrite(line, items);
  }

  /**
   * Removes the first item of a kind with the free text after it, as Org does when a task is opened
   * again, and the line if nothing remains (oracle {@code todo-reopen-*}). Blanks at the end of the
   * line go away in any case.
   */
  void remove(PlanningKeyword what) {
    if (entry.planning().isEmpty()) {
      return;
    }
    List<PlanningPair> pairs = entry.planning().get().pairs();
    if (pairs.stream().noneMatch(pair -> pair.keyword() == what)
        && !pairs.stream().allMatch(PlanningPair::inCapitals)) {
      // Org does not see a planning line there, and has nothing to remove.
      return;
    }
    if (!isUsual(entry.planning().get(), List.of(what))) {
      return;
    }
    String rest = without(source.text(place()), List.of(what));
    if (blanksEnd(rest) == rest.length()) {
      deleteLine();
    } else {
      rewrite(rest, remaining(List.of(what)));
    }
  }

  /**
   * Removes every item of a kind and leaves the free text, as Org does when the user removes a date
   * (oracle {@code schedule-remove-spaces}, {@code schedule-remove-keeps-others}); the line goes
   * away if nothing remains.
   */
  void removeDates(PlanningKeyword what) {
    if (entry.planning().isEmpty() || !isUsual(entry.planning().get(), List.of(what))) {
      return;
    }
    StringBuilder text = new StringBuilder(source.text(place()));
    List<Span> found = new ArrayList<>();
    Matcher items = Pattern.compile("\\b" + what + ": +<[^>\\n]+>[ \\t]*").matcher(text.toString());
    while (items.find()) {
      found.add(new Span(items.start(), items.end()));
    }
    for (Span item : found.reversed()) {
      text.delete(item.start(), item.end());
      String above = text.substring(0, item.start());
      if (!above.isBlank() && above.endsWith(" ")) {
        text.deleteCharAt(item.start() - 1);
      }
    }
    if (blanksEnd(text.toString()) == text.length()) {
      deleteLine();
    } else {
      rewrite(
          text.toString(),
          plan.outline(index).planning().stream().filter(item -> item.keyword() != what).toList());
    }
  }

  private Span place() {
    int start = entry.planning().orElseThrow().span().start();
    return new Span(start, Lines.contentEnd(source, start));
  }

  /**
   * Refuses a line on which orgami and Org would not see the same items: a word in lower case, an
   * item of a kind that changes without a timestamp of the right sort. No case shows these.
   */
  private boolean isUsual(PlanningLine line, List<PlanningKeyword> kinds) {
    for (PlanningPair pair : line.pairs()) {
      boolean closed = pair.keyword() == PlanningKeyword.CLOSED;
      String written = source.text(pair.span());
      boolean standard =
          pair.inCapitals()
              && (!kinds.contains(pair.keyword())
                  || (pair.timestamp().isPresent()
                      && written.matches(
                          "(?s)" + pair.keyword() + ": +" + (closed ? "\\[" : "<") + ".*")));
      if (!standard) {
        plan.refuse(Refusal.UNUSUAL_PLANNING_LINE, pair.span().start());
        return false;
      }
    }
    return true;
  }

  /** The line without the first item of each kind, from its word to that of the next item. */
  private static String without(String line, List<PlanningKeyword> kinds) {
    String text = line;
    for (PlanningKeyword kind : kinds) {
      String brackets = kind == PlanningKeyword.CLOSED ? "\\[[^\\]]+\\]" : "<[^>]+>";
      Matcher item = Pattern.compile("\\b" + kind + ": +" + brackets).matcher(text);
      if (item.find()) {
        Matcher next = ITEM.matcher(text);
        int end = next.find(item.end()) ? next.start() : text.length();
        text = text.substring(0, item.start()) + text.substring(end);
      }
    }
    int end = text.length();
    while (end > 0 && OrgCharacters.isBlank(text.charAt(end - 1))) {
      end--;
    }
    // The indentation stays when nothing else does.
    return text.substring(0, Math.max(end, blanksEnd(text)));
  }

  private List<Planning> remaining(List<PlanningKeyword> kinds) {
    List<Planning> items = new ArrayList<>(plan.outline(index).planning());
    for (PlanningKeyword kind : kinds) {
      items.stream().filter(item -> item.keyword() == kind).findFirst().ifPresent(items::remove);
    }
    return items;
  }

  private void rewrite(String line, List<Planning> items) {
    EntryOutline expected = plan.outline(index).withPlanning(items);
    if (!read(line).equals(items)) {
      plan.refuse(Refusal.PLANNING_READ_DIFFERENTLY, place().start());
      return;
    }
    plan.outline(index, _ -> expected);
    plan.withinLine(index, place(), line);
  }

  private void deleteLine() {
    Span line = entry.planning().orElseThrow().span();
    int next = line.end();
    if (next < entry.ownSpan().end()
        && !read(source.text(new Span(next, Lines.contentEnd(source, next)))).isEmpty()) {
      plan.refuse(Refusal.TEXT_BECOMES_PLANNING, next);
      return;
    }
    planningLine = false;
    plan.outline(index, outline -> outline.withPlanning(List.of()));
    plan.deleteLines(index, line);
  }

  /** Returns the items of a line if it is directly after a headline. */
  private static List<Planning> read(String line) {
    SourceText text = SourceText.of("* \n" + line + "\n");
    return OrgParser.parse(text, SyntaxSettings.DEFAULTS)
        .allEntries()
        .getFirst()
        .planning()
        .map(PlanningLine::pairs)
        .orElse(List.of())
        .stream()
        .map(pair ->
            new Planning(
                pair.keyword(),
                pair.inCapitals(),
                pair.timestamp().map(stamp -> text.text(stamp.span())).orElse("")))
        .toList();
  }

  private static int blanksEnd(String text) {
    int at = 0;
    while (at < text.length() && OrgCharacters.isBlank(text.charAt(at))) {
      at++;
    }
    return at;
  }
}
