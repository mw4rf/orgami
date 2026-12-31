package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.operations.Checklists.Item;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Trees;

/**
 * Checks or unchecks a list item (plan/FIDELITY.md, F18), as {@code org-toggle-checkbox} does: the
 * boxes above it follow, those of its whole list that disagree with their children are corrected,
 * and every statistics cookie of the entry that counts boxes is brought up to date.
 *
 * <p>On the headline, every box of the text gets the state opposite to that of the first item.
 *
 * @param item the line of the item, or of the headline
 * @param everyLevel whether cookies count the items of every level, as {@code
 *     org-checkbox-hierarchical-statistics} at {@code nil}; Org's default is that they do not
 */
public record ToggleCheckbox(ItemPlace item, Change change, boolean everyLevel)
    implements Operation {
  private static final String ORDERED = "ORDERED";

  private static final Pattern RADIO =
      Pattern.compile(".* :radio (\\S+).*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  private static final Pattern AFFILIATED =
      Pattern.compile("name|caption(?:\\[.*])?|header|plot|attr_.*", Pattern.CASE_INSENSITIVE);

  private static final Pattern LATEX_BEGIN = Pattern.compile("[ \\t]*\\\\begin\\{.*");

  /** What happens to the box. */
  public enum Change {
    /** An empty or partial box is checked, a checked one emptied; an item without box has none. */
    TOGGLE,
    /** The box goes away, or an empty one comes: the prefix {@code C-u}. */
    PRESENCE,
    /** The box becomes {@code [-]}: the prefix {@code C-u C-u}. */
    PARTIAL
  }

  public ToggleCheckbox {
    Objects.requireNonNull(item);
    Objects.requireNonNull(change);
  }

  /** Checks or unchecks an item, under Org's defaults. */
  public ToggleCheckbox(ItemPlace item) {
    this(item, Change.TOGGLE, false);
  }

  @Override
  public String name() {
    return "toggle-checkbox";
  }

  @Override
  public Reach reach() {
    return item.beforeFirstHeadline() ? Reach.WHOLE_FILE : Reach.ENTRY;
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    Part part =
        item.beforeFirstHeadline()
            ? Part.beforeFirstHeadline(document)
            : Part.of(document, situation.target());
    int line = part.firstLine() + item.line();
    if (line >= part.endLine()
        || !withoutReturn(part.line(line)).equals(withoutReturn(item.text()))) {
      return new Outcome.Refused(Refusal.LINE_CHANGED, part.span().start());
    }
    Checklists lists = Checklists.of(part);
    Properties properties = Properties.of(situation, part);
    Optional<Outcome.Refused> refusal =
        part.entry().isPresent() && item.line() == 0
            ? changeAll(lists, properties)
            : changeOne(lists, line, properties);
    if (refusal.isPresent()) {
      return refusal.get();
    }
    return written(situation, lists, properties);
  }

  /** In a file with mixed line endings the carriage return is a character of the line. */
  private static String withoutReturn(String line) {
    return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
  }

  /** What the drawer of the entry, or of the file, says. */
  record Properties(boolean ordered, Optional<String> cookieData) {
    static Properties of(Situation situation, Part part) {
      FileOutline outline = FileOutline.of(situation.file());
      return new Properties(
          value(outline, part, ORDERED).isPresent(), value(outline, part, Statistics.COOKIE_DATA));
    }

    private static Optional<String> value(FileOutline outline, Part part, String name) {
      return part.entry().isPresent()
          ? outline
              .entries()
              .get(part.entry().getAsInt())
              .ownProperty(name)
              .map(PropertyValue::text)
          : outline.property(name);
    }
  }

  private Optional<Outcome.Refused> changeOne(Checklists lists, int line, Properties properties) {
    Part part = lists.part();
    Optional<Item> found = lists.itemAt(line);
    if (found.isEmpty()) {
      return refused(Refusal.NOT_AN_ITEM, part.lineStart(line));
    }
    Item one = found.get();
    if (!lists.isReadBy(new EmacsList(part), one) || hasLatexAbove(part, line)) {
      return refused(Refusal.UNUSUAL_LIST, part.lineStart(line));
    }
    Radio radio = radio(lists, one);
    if (radio != Radio.NO) {
      if (radio == Radio.UNCLEAR || change != Change.TOGGLE || properties.ordered()) {
        return refused(Refusal.UNUSUAL_LIST, part.lineStart(line));
      }
      choose(lists, one);
      return Optional.empty();
    }
    char state = target(one);
    if (one.state() != Checklists.NONE || change == Change.PRESENCE) {
      one.setState(state);
    }
    Optional<Item> blocking = lists.fix(lists.structure(one), properties.ordered());
    return blocking
        .filter(item -> item.line() < line)
        .flatMap(item -> refused(Refusal.EARLIER_BOX_UNCHECKED, part.lineStart(item.line())));
  }

  private static Optional<Outcome.Refused> refused(Refusal reason, int offset) {
    return Optional.of(new Outcome.Refused(reason, offset));
  }

  private char target(Item reference) {
    return switch (change) {
      case PARTIAL -> Checklists.PARTIAL;
      case PRESENCE -> reference.state() == Checklists.NONE ? Checklists.EMPTY : Checklists.NONE;
      case TOGGLE ->
          reference.state() == Checklists.CHECKED ? Checklists.EMPTY : Checklists.CHECKED;
    };
  }

  /** The parser here reads the lines of a LaTeX environment as any other; Org does not. */
  static boolean hasLatexAbove(Part part, int line) {
    for (int at = part.firstLine(); at < line; at++) {
      if (LATEX_BEGIN.matcher(part.line(at)).lookingAt()) {
        return true;
      }
    }
    return false;
  }

  private enum Radio {
    NO,
    YES,
    UNCLEAR
  }

  /**
   * Returns whether a line {@code #+attr_org: :radio t} belongs to the list of an item: it is
   * directly above, among lines of that kind.
   */
  private static Radio radio(Checklists lists, Item one) {
    SourceText source = lists.part().source();
    boolean clear = true;
    for (KeywordLine line : keywordsAbove(lists.part(), one.list()).reversed()) {
      String key = line.key().map(source::text).orElse("");
      clear &= AFFILIATED.matcher(key).matches();
      Matcher radio =
          RADIO.matcher(
              source.text().substring(line.key().orElseThrow().end() + 1, line.span().end()));
      if (key.equalsIgnoreCase("attr_org") && radio.matches()) {
        if (!clear) {
          return Radio.UNCLEAR;
        }
        return radio.group(1).equals("nil") ? Radio.NO : Radio.YES;
      }
    }
    return Radio.NO;
  }

  private static List<KeywordLine> keywordsAbove(Part part, PlainList list) {
    List<KeywordLine> above = new ArrayList<>();
    Trees.walk(
        part.section().orElseThrow(),
        node -> {
          if (node instanceof Container container && above.isEmpty()) {
            List<? extends Node> children = container.children();
            int at = 0;
            while (at < children.size() && children.get(at) != list) {
              at++;
            }
            while (at > 0
                && at < children.size()
                && children.get(at - 1) instanceof KeywordLine line) {
              above.addFirst(line);
              at--;
            }
          }
          return above.isEmpty();
        });
    return above;
  }

  /**
   * Checks an item of a radio list, or unchecks it. All items of that list get a box (oracle {@code
   * checkbox-radio-list-without-box}).
   */
  private static void choose(Checklists lists, Item one) {
    boolean checked = one.state() == Checklists.CHECKED;
    lists.structure(one).stream()
        .filter(item -> item.list() == one.list())
        .forEach(item -> item.setState(Checklists.EMPTY));
    one.setState(checked ? Checklists.EMPTY : Checklists.CHECKED);
    lists.fix(lists.structure(one), false);
  }

  /**
   * Changes every box of the text (oracle {@code checkbox-on-headline-several-lists}). In an
   * ordered entry the boxes after an empty one are emptied, and nothing is refused.
   */
  private Optional<Outcome.Refused> changeAll(Checklists lists, Properties properties) {
    Part part = lists.part();
    if (change != Change.TOGGLE) {
      return refused(Refusal.NOT_ON_HEADLINE, part.span().start());
    }
    EmacsList reader = new EmacsList(part);
    int first = lineAfterMetadata(part);
    Optional<Character> state = Optional.empty();
    int line = first;
    while (line < part.endLine()) {
      if (!reader.isItem(line)) {
        line++;
        continue;
      }
      Optional<Item> found = lists.itemAt(line);
      if (found.isEmpty() || !lists.isReadBy(reader, found.get()) || hasLatexAbove(part, line)) {
        return refused(Refusal.UNUSUAL_LIST, part.lineStart(line));
      }
      char wanted = state.orElse(target(found.get()));
      state = Optional.of(wanted);
      List<Item> structure = lists.structure(found.get());
      structure.stream()
          .filter(item -> item.line() >= first && item.state() != Checklists.NONE)
          .forEach(item -> item.setState(wanted));
      lists.fix(structure, properties.ordered());
      line = part.source().positionAt(lists.structureEnd(found.get()) - 1).line() + 1;
    }
    return state.isEmpty() ? refused(Refusal.NOT_AN_ITEM, part.span().start()) : Optional.empty();
  }

  /** Returns the line after the drawers, the clock lines and the blank lines under the headline. */
  private static int lineAfterMetadata(Part part) {
    if (part.section().isEmpty()) {
      return part.endLine();
    }
    Span section = part.section().get().span();
    int end = section.start();
    for (Node element : part.section().get().children()) {
      if (!(element instanceof Drawer
          || element instanceof Clock
          || element instanceof BlankLines)) {
        break;
      }
      end = element.span().end();
    }
    return end == section.end() ? part.endLine() : part.source().positionAt(end).line();
  }

  private Outcome written(Situation situation, Checklists lists, Properties properties) {
    Part part = lists.part();
    PartEdits edits = new PartEdits(part);
    lists.write(edits);
    PlanBuilder plan = new PlanBuilder(part.document());
    fillCookies(situation, lists, properties, everyLevel, plan, edits);
    return outcome(part, plan, edits);
  }

  /** Brings the cookies of a text up to date, as {@code org-update-checkbox-count}. */
  static Outcome cookies(Situation situation, Part part) {
    PartEdits edits = new PartEdits(part);
    PlanBuilder plan = new PlanBuilder(part.document());
    fillCookies(situation, Checklists.of(part), Properties.of(situation, part), false, plan, edits);
    return outcome(part, plan, edits);
  }

  private static void fillCookies(
      Situation situation,
      Checklists lists,
      Properties properties,
      boolean everyLevel,
      PlanBuilder plan,
      PartEdits edits) {
    if (!Statistics.countsTasksOnly(properties.cookieData())
        && CheckboxCookies.mayHaveSome(lists.part())) {
      new CheckboxCookies(
              lists,
              everyLevel
                  || Statistics.countsEveryBox(properties.cookieData(), situation.preferences()))
          .fill(plan, edits, situation);
    }
  }

  private static Outcome outcome(Part part, PlanBuilder plan, PartEdits edits) {
    if (part.entry().isEmpty()) {
      return plan.isRefused() ? plan.build() : edits.addTo(plan.build());
    }
    edits.addTo(plan);
    return plan.build();
  }
}
