package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.StructureDigest.Planning;
import orgami.orgcore.tree.TimestampNode;

/**
 * The lines between a headline and its body: the planning line, which this class rewrites as Org
 * does, and the property drawer, whose place it gives.
 *
 * <p>Any number of changes of the planning line can follow each other; each works on the result of
 * the one before. {@link #write} then puts the line into the plan, once: before a {@link Logbook}
 * adds a record, and whatever the changes were.
 *
 * <p>The commands of Org that change a state see the words of the line in capitals only, those that
 * set a date see them in any letter case. So there are two ways to make this object: the
 * constructor for the first, {@link #forDates} for the second.
 */
final class Metadata {
  /** The {@code tab-width} of Emacs. */
  private static final int TAB_WIDTH = 8;

  /** {@code org-keyword-time-not-clock-regexp}: where an item that Org sees starts. */
  private static final Pattern ITEM =
      ignoringCase("\\b(?:SCHEDULED|DEADLINE|CLOSED): *[\\[<][^\\]>]+[\\]>]");

  /** What a line is read after. */
  private static final String HEADLINE = "* \n";

  /** An empty body: what a line that is only text must be. */
  private static final BodyOutline PLAIN =
      new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of());

  private final PlanBuilder plan;
  private final int index;
  private final Entry entry;
  private final SourceText source;
  private final int underHeadline;
  private final boolean dates;

  /** The planning line as it is after the changes so far; empty if there is none. */
  private Optional<String> line;

  private boolean pending;

  /**
   * @param adaptIndentation whether Org indents the text of an entry under its title
   */
  Metadata(PlanBuilder plan, int entry, boolean adaptIndentation) {
    this(plan, entry, adaptIndentation, false);
  }

  private Metadata(PlanBuilder plan, int entry, boolean adaptIndentation, boolean dates) {
    this.plan = plan;
    this.index = entry;
    Document document = plan.document();
    this.entry = document.allEntries().get(entry);
    this.source = document.source();
    this.underHeadline = adaptIndentation ? this.entry.level() + 1 : 0;
    this.dates = dates;
    this.line = this.entry.planning().map(_ -> source.text(place()));
  }

  /**
   * Returns one that finds the words in any letter case, as {@code org-schedule} does (oracle
   * {@code schedule-lower-case-*}), and that refuses to lose the text between two items (oracle
   * {@code schedule-change-text-between}, plan/FIDELITY.md, "Where orgami does not follow Emacs").
   */
  static Metadata forDates(PlanBuilder plan, int entry, boolean adaptIndentation) {
    return new Metadata(plan, entry, adaptIndentation, true);
  }

  /** Returns the offset after the planning line and the property drawer. */
  int end() {
    int planningEnd = planningEnd();
    return entry.propertyDrawer().map(drawer -> drawer.span().end()).orElse(planningEnd);
  }

  /** Returns the offset after the headline and the planning line, where a property drawer goes. */
  int planningEnd() {
    if (pending) {
      throw new IllegalStateException("the planning line is not written yet");
    }
    // What is left of the line may be text of the body (oracle schedule-remove-text-after).
    return entry
        .planning()
        .filter(_ -> line.isEmpty() || isPlanning(line.get()))
        .map(planning -> planning.span().end())
        .orElse(entry.headline().span().end());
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
    return line.filter(Metadata::isPlanning).isPresent() && entry.planning().isPresent()
        ? Lines.indentation(source, entry.planning().get().span().start())
        : underHeadline;
  }

  /**
   * Returns the blanks that Org writes up to a column: tabs as far as they go, then spaces (oracle
   * {@code schedule-indented-deep}, {@code schedule-indented-tab-stop}, {@code
   * todo-done-indented-deep}). A line that is there keeps its own (oracle {@code
   * schedule-log-indented-deep}).
   */
  static String margin(int column) {
    return "\t".repeat(column / TAB_WIDTH) + " ".repeat(column % TAB_WIDTH);
  }

  /** Returns the items of the line after the changes so far, in text order. */
  List<Planning> items() {
    return line.map(Metadata::read).orElse(List.of());
  }

  /**
   * Returns the timestamp of a kind as written. When a kind is repeated the last item is the one
   * that Org reads, while a change replaces the first (oracle {@code schedule-hostile-two-items}).
   */
  Optional<String> stamp(PlanningKeyword what) {
    return items().stream()
        .filter(item -> item.keyword() == what)
        .reduce((_, last) -> last)
        .map(Planning::timestamp)
        .filter(text -> !text.isEmpty());
  }

  /** See {@link #add(PlanningKeyword, String, PlanningKeyword...)}. */
  void add(PlanningKeyword what, OrgTimestamp stamp, PlanningKeyword... removed) {
    add(what, stamp.format(), removed);
  }

  /**
   * Puts an item at the start of the planning line, which is created if there is none. The first
   * item of that kind goes away, and those of the other kinds given (oracle {@code
   * todo-done-replaces-closed}, {@code schedule-add-to-closed}). Refuses if free text follows one
   * of them: Emacs removes it with the item (plan/FIDELITY.md, "Where orgami does not follow
   * Emacs").
   */
  void add(PlanningKeyword what, String stamp, PlanningKeyword... removed) {
    Planning item = new Planning(what, true, stamp);
    String text = what + ": " + stamp;
    if (line.isEmpty()) {
      change(Optional.of(margin(underHeadline) + text), List.of(item));
      return;
    }
    List<PlanningKeyword> kinds = new ArrayList<>(List.of(what));
    kinds.addAll(List.of(removed));
    if (!isUsual(kinds)) {
      return;
    }
    String rest = without(line.get(), kinds);
    int indentation = blanksEnd(rest);
    List<Planning> items = new ArrayList<>(List.of(item));
    items.addAll(remaining(kinds));
    change(
        Optional.of(
            rest.substring(0, indentation)
                + text
                + (rest.length() > indentation ? " " + rest.substring(indentation) : "")),
        items);
  }

  /**
   * Removes the first item of a kind with the free text after it, as Org does when a task is opened
   * again, and the line if nothing remains (oracle {@code todo-reopen-*}). Blanks at the end of the
   * line go away in any case.
   */
  void remove(PlanningKeyword what) {
    if (line.isEmpty()) {
      return;
    }
    List<Planning> items = items();
    boolean hidden = !items.isEmpty() && !items.getFirst().inCapitals();
    boolean absent = items.stream().noneMatch(item -> item.keyword() == what);
    if (!dates && (hidden || absent && !items.stream().allMatch(Planning::inCapitals))) {
      // Org does not see a planning line there, or no such item, and has nothing to remove
      // (oracle todo-reopen-lower-case-closed).
      return;
    }
    if (!isUsual(List.of(what))) {
      return;
    }
    String rest = without(line.get(), List.of(what));
    boolean empty = blanksEnd(rest) == rest.length();
    change(empty ? Optional.empty() : Optional.of(rest), remaining(List.of(what)));
  }

  /**
   * Removes every item of a kind and leaves the free text, as Org does when the user removes a date
   * (oracle {@code schedule-remove-spaces}, {@code schedule-remove-two-items}); the line goes away
   * if nothing remains. Refuses if words would be joined (oracle {@code
   * schedule-remove-text-joined}).
   */
  void removeDates(PlanningKeyword what) {
    if (line.isEmpty() || !isUsual(List.of(what))) {
      return;
    }
    StringBuilder text = new StringBuilder(line.get());
    List<Span> found = new ArrayList<>();
    Matcher items = ignoringCase("\\b" + what + ": +<[^>\\n]+>[ \\t]*").matcher(line.get());
    while (items.find()) {
      found.add(new Span(items.start(), items.end()));
    }
    for (Span item : found.reversed()) {
      text.delete(item.start(), item.end());
      int at = item.start();
      if (!text.substring(0, at).isBlank() && text.charAt(at - 1) == ' ') {
        text.deleteCharAt(--at);
      }
      if (joinsWords(text.toString(), at)) {
        refuse(Refusal.PLANNING_TEXT_LOST, 0);
        return;
      }
    }
    List<Planning> others = items().stream().filter(item -> item.keyword() != what).toList();
    boolean empty = blanksEnd(text.toString()) == text.length();
    change(empty ? Optional.empty() : Optional.of(text.toString()), others);
  }

  /** Two items may touch, as Emacs leaves them (oracle {@code schedule-remove-between-others}). */
  private static boolean joinsWords(String text, int at) {
    if (at == 0
        || at == text.length()
        || OrgCharacters.isBlank(text.charAt(at - 1))
        || OrgCharacters.isBlank(text.charAt(at))) {
      return false;
    }
    List<PlanningPair> pairs = pairs(text);
    return pairs.stream().noneMatch(pair -> pair.span().start() == at)
        || pairs.stream().noneMatch(pair -> pair.span().end() == at);
  }

  /**
   * Gives an item another timestamp where it is, and leaves its word and the blanks (oracle {@code
   * move-day-scheduled}).
   *
   * @param item its place in {@link #items}
   */
  void restamp(int item, String stamp) {
    PlanningPair pair = pairs(line.orElseThrow()).get(item);
    Span old = pair.timestamp().orElseThrow().span();
    replace(item, old, stamp, new Planning(pair.keyword(), pair.inCapitals(), stamp));
  }

  /**
   * Writes an item again where it is, its word in capitals and one space after it (oracle {@code
   * deadline-warning-prompt}).
   *
   * @param item its place in {@link #items}
   */
  void rewrite(int item, String stamp) {
    PlanningPair pair = pairs(line.orElseThrow()).get(item);
    PlanningKeyword word = pair.keyword();
    replace(item, pair.span(), word + ": " + stamp, new Planning(word, true, stamp));
  }

  private void replace(int item, Span place, String text, Planning now) {
    List<Planning> items = new ArrayList<>(items());
    items.set(item, now);
    String old = line.orElseThrow();
    change(Optional.of(old.substring(0, place.start()) + text + old.substring(place.end())), items);
  }

  /**
   * Puts the line into the plan. To be called once, after the last change; without any change it
   * does nothing.
   */
  void write() {
    if (!pending) {
      return;
    }
    pending = false;
    if (entry.planning().isEmpty()) {
      line.ifPresent(text -> plan.insertLines(index, entry.headline().span().end(), List.of(text)));
    } else if (line.isEmpty()) {
      Span old = entry.planning().get().span();
      int next = old.end();
      if (next < entry.ownSpan().end()
          && isPlanning(source.text(new Span(next, Lines.contentEnd(source, next))))) {
        plan.refuse(Refusal.TEXT_BECOMES_PLANNING, next);
        return;
      }
      plan.deleteLines(index, old);
    } else {
      if (!isPlanning(line.get()) && !canBeBody(line.get())) {
        refuse(Refusal.PLANNING_READ_DIFFERENTLY, 0);
        return;
      }
      plan.withinLine(index, place(), line.get());
    }
    List<Planning> items = items();
    plan.outline(index, outline -> outline.withPlanning(items));
  }

  /** A property drawer counts only directly after the planning line or the headline. */
  private boolean canBeBody(String text) {
    Document alone = OrgParser.parse(SourceText.of(text + "\n"), SyntaxSettings.DEFAULTS);
    return entry.propertyDrawer().isEmpty()
        && alone.allEntries().isEmpty()
        && DocumentOutline.of(alone).zerothSection().equals(PLAIN);
  }

  private Span place() {
    int start = entry.planning().orElseThrow().span().start();
    return new Span(start, Lines.contentEnd(source, start));
  }

  /** Returns where the planning line starts in the file, or the entry if there is none. */
  int lineStart() {
    return entry.planning().map(old -> old.span().start()).orElse(entry.span().start());
  }

  private void refuse(Refusal reason, int at) {
    int start = lineStart();
    plan.refuse(reason, Math.min(start + at, Lines.contentEnd(source, start)));
  }

  /**
   * Refuses a line on which orgami and Org would not see the same items: an item of a kind that
   * changes without a timestamp of the right sort, and for a change of state a word in lower case.
   */
  private boolean isUsual(List<PlanningKeyword> kinds) {
    for (PlanningPair pair : pairs(line.orElseThrow())) {
      boolean closed = pair.keyword() == PlanningKeyword.CLOSED;
      String brackets = closed ? "\\[.*\\]" : "<.*>";
      String written = line.get().substring(pair.span().start(), pair.span().end());
      boolean standard =
          !kinds.contains(pair.keyword())
              || pair.timestamp().map(TimestampNode::value).filter(this::isExpected).isPresent()
                  && ignoringCase(pair.keyword() + ": +" + brackets).matcher(written).matches();
      if (!standard || !dates && !pair.inCapitals()) {
        refuse(Refusal.UNUSUAL_PLANNING_LINE, pair.span().start());
        return false;
      }
    }
    return true;
  }

  /** Org would take the first date of a range for the item, and the other one for text. */
  private boolean isExpected(OrgTimestamp stamp) {
    return !dates || stamp instanceof DateStamp;
  }

  /** The line without the first item of each kind, from its word to that of the next item. */
  private String without(String text, List<PlanningKeyword> kinds) {
    String rest = text;
    for (PlanningKeyword kind : kinds) {
      String brackets = kind == PlanningKeyword.CLOSED ? "\\[[^\\]]+\\]" : "<[^>]+>";
      Matcher item = ignoringCase("\\b" + kind + ": +" + brackets).matcher(rest);
      if (item.find()) {
        Matcher next = ITEM.matcher(rest);
        boolean last = !next.find(item.end());
        int end = last ? rest.length() : next.start();
        // Emacs loses this text (oracle schedule-change-text-between,
        // schedule-change-double-spaces, todo-hostile-planning-text-reopen).
        if (!rest.substring(item.end(), end).isBlank()) {
          refuse(Refusal.PLANNING_TEXT_LOST, 0);
        }
        rest = rest.substring(0, item.start()) + rest.substring(end);
      }
    }
    int end = rest.length();
    while (end > 0 && OrgCharacters.isBlank(rest.charAt(end - 1))) {
      end--;
    }
    // The indentation stays when nothing else does.
    return rest.substring(0, Math.max(end, blanksEnd(rest)));
  }

  private List<Planning> remaining(List<PlanningKeyword> kinds) {
    List<Planning> items = new ArrayList<>(items());
    for (PlanningKeyword kind : kinds) {
      items.stream().filter(item -> item.keyword() == kind).findFirst().ifPresent(items::remove);
    }
    return items;
  }

  /** Takes a new line, if it has the items that are meant. */
  private void change(Optional<String> text, List<Planning> items) {
    if (!text.map(Metadata::read).orElse(List.of()).equals(items)) {
      refuse(Refusal.PLANNING_READ_DIFFERENTLY, 0);
      return;
    }
    line = text;
    pending = true;
  }

  private static boolean isPlanning(String text) {
    return parsed(text).isPresent();
  }

  /** Returns the items of a line if it is directly after a headline. */
  private static List<Planning> read(String text) {
    return pairs(text).stream()
        .map(pair ->
            new Planning(
                pair.keyword(),
                pair.inCapitals(),
                pair.timestamp()
                    .map(stamp -> text.substring(stamp.span().start(), stamp.span().end()))
                    .orElse("")))
        .toList();
  }

  /** Returns the items of a line, with their offsets in it. */
  private static List<PlanningPair> pairs(String text) {
    return parsed(text).map(PlanningLine::pairs).orElse(List.of()).stream()
        .map(pair -> moved(pair, -HEADLINE.length()))
        .toList();
  }

  private static Optional<PlanningLine> parsed(String text) {
    return OrgParser.parse(SourceText.of(HEADLINE + text + "\n"), SyntaxSettings.DEFAULTS)
        .allEntries()
        .getFirst()
        .planning();
  }

  private static PlanningPair moved(PlanningPair pair, int by) {
    return new PlanningPair(
        moved(pair.span(), by),
        pair.keyword(),
        pair.inCapitals(),
        pair.timestamp().stream()
            .flatMap(
                stamp -> Stream.<Node>of(new TimestampNode(moved(stamp.span(), by), stamp.value())))
            .toList());
  }

  private static Span moved(Span span, int by) {
    return new Span(span.start() + by, span.end() + by);
  }

  private static Pattern ignoringCase(String expression) {
    return Pattern.compile(expression, Pattern.CASE_INSENSITIVE);
  }

  private static int blanksEnd(String text) {
    int at = 0;
    while (at < text.length() && OrgCharacters.isBlank(text.charAt(at))) {
      at++;
    }
    return at;
  }
}
