package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.CheckboxState;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * Brings statistics cookies up to date (plan/FIDELITY.md, F17), as {@code
 * org-update-statistics-cookies} does.
 *
 * <p>For one entry, its cookies count its checkboxes if it has any and does not say otherwise in
 * {@code COOKIE_DATA}, else its tasks. The cookies of list items are F18: until then, an entry that
 * has some is refused when its checkboxes are to be counted.
 *
 * @param everywhere whether every headline of the file is updated, or only the entry
 */
public record UpdateCookies(boolean everywhere) implements Operation {
  /** How {@code org-update-statistics-cookies} finds out whether an entry has checkboxes. */
  private static final Pattern CHECKBOX =
      Pattern.compile("(?m)^[ \\t]*(?:[-+*]|[0-9]+[.)]) \\[[- Xx]\\]");

  @Override
  public String name() {
    return "update-cookies";
  }

  @Override
  public Reach reach() {
    return everywhere ? Reach.WHOLE_FILE : Reach.ENTRY;
  }

  @Override
  public Outcome plan(Situation situation) {
    return everywhere ? everyEntry(situation) : oneEntry(situation);
  }

  private static Outcome oneEntry(Situation situation) {
    int target = situation.target();
    Document document = situation.file().document();
    SourceText source = document.source();
    List<EntryInfo> entries = FileOutline.of(situation.file()).entries();
    EntryInfo entry = entries.get(target);
    Statistics statistics = new Statistics(FileOutline.of(situation.file()));
    PlanBuilder plan = new PlanBuilder(document);

    boolean looksLikeCheckboxes = CHECKBOX.matcher(source.text(entry.entry().ownSpan())).find();
    if (looksLikeCheckboxes && !statistics.countsTasksOnly(target)) {
      if (!hasCheckboxes(entry)) {
        plan.refuse(Refusal.CHECKBOX_IN_LITERAL_TEXT, entry.entry().span().start());
      }
      refuseCookiesInBody(plan, source, entry);
      Headline line = headline(situation, target);
      replace(plan, target, line, countCheckboxes(line, target, entries, statistics, situation));
    } else if (!entry.entry().entries().isEmpty()) {
      SetState.updateAbove(situation, plan, statistics.above(target + 1));
    } else {
      // Oracle cookie-command-no-children. The source of Org does not move the tags there.
      Headline line = headline(situation, target);
      replace(
          plan,
          target,
          line,
          line.withCookieShapes(cookie -> cookie.percentage() ? "[100%]" : "[0/0]"));
    }
    return plan.isRefused() || plan.changes(target) ? plan.build() : new Outcome.NoChange();
  }

  /** Oracle {@code cookie-command-all}: first the checkboxes, then the tasks where there are. */
  private static Outcome everyEntry(Situation situation) {
    Document document = situation.file().document();
    FileOutline outline = FileOutline.of(situation.file());
    Statistics statistics = new Statistics(outline);
    PlanBuilder plan = new PlanBuilder(document);
    if (document.zerothSection().filter(part -> hasCookies(document.source(), part)).isPresent()) {
      plan.refuse(Refusal.COOKIES_IN_BODY, 0);
    }
    List<Headline> lines = new ArrayList<>();
    for (int i = 0; i < outline.entries().size(); i++) {
      EntryInfo entry = outline.entries().get(i);
      refuseCookiesInBody(plan, document.source(), entry);
      Headline line = headline(situation, i);
      lines.add(
          statistics.countsTasksOnly(i)
              ? line
              : countCheckboxes(line, i, outline.entries(), statistics, situation));
    }
    if (plan.isRefused()) {
      return plan.build();
    }
    for (int i = 0; i < lines.size(); i++) {
      if (hasCookiesAbove(outline.entries().get(i))) {
        for (Map.Entry<Integer, Statistics.Count> above : statistics.above(i).entrySet()) {
          int ancestor = above.getKey();
          lines.set(ancestor, SetState.filled(lines.get(ancestor), above.getValue(), situation));
        }
      }
    }
    for (int i = 0; i < lines.size(); i++) {
      replace(plan, i, headline(situation, i), lines.get(i));
    }
    return plan.build();
  }

  /** Whether counting can change anything: most entries are under no cookie at all. */
  private static boolean hasCookiesAbove(EntryInfo entry) {
    return Stream.iterate(entry.parent(), above -> above.isPresent(), above -> above.get().parent())
        .anyMatch(above -> above.get().title().indexOf('[') >= 0);
  }

  private static Headline countCheckboxes(
      Headline line,
      int index,
      List<EntryInfo> entries,
      Statistics statistics,
      Situation situation) {
    if (!line.hasCookies()) {
      return line;
    }
    Statistics.Count count = checkboxes(entries.get(index), statistics.isRecursive(index));
    return line.withCookies(count::fill).aligned(situation.preferences().tags().column());
  }

  private static void replace(PlanBuilder plan, int index, Headline old, Headline line) {
    if (!line.text().equals(old.text())) {
      plan.outline(index, outline -> outline.withTitle(line.title()));
      plan.headline(index, line);
    }
  }

  private static Headline headline(Situation situation, int entry) {
    Document document = situation.file().document();
    return Headline.of(
        document.source(), document.allEntries().get(entry), situation.file().settings().syntax());
  }

  private static boolean hasCheckboxes(EntryInfo entry) {
    return items(entry, true).stream().anyMatch(item -> item.checkbox().isPresent());
  }

  /** Without {@code recursive}, only the items at the top of a list count. */
  private static Statistics.Count checkboxes(EntryInfo entry, boolean recursive) {
    SourceText source = entry.file().document().source();
    List<CheckboxState> states =
        items(entry, recursive).stream()
            .flatMap(item -> item.checkboxState(source).stream())
            .toList();
    int done = (int) states.stream().filter(state -> state == CheckboxState.CHECKED).count();
    return new Statistics.Count(done, states.size());
  }

  private static List<ListItem> items(EntryInfo entry, boolean nested) {
    if (entry.entry().section().isEmpty()) {
      return List.of();
    }
    List<PlainList> lists = Trees.all(entry.entry().section().get(), PlainList.class);
    return lists.stream()
        .filter(list ->
            nested
                || lists.stream()
                    .noneMatch(other -> other != list && other.span().contains(list.span())))
        .flatMap(list -> list.items().stream())
        .toList();
  }

  private static void refuseCookiesInBody(PlanBuilder plan, SourceText source, EntryInfo entry) {
    if (entry.entry().section().filter(part -> hasCookies(source, part)).isPresent()) {
      plan.refuse(Refusal.COOKIES_IN_BODY, entry.entry().span().start());
    }
  }

  private static boolean hasCookies(SourceText source, Container part) {
    Stream<Span> texts =
        Stream.of(
                Trees.all(part, Paragraph.class).stream().map(Paragraph::span),
                Trees.all(part, ListItem.class).stream().flatMap(item -> item.term().stream()),
                Trees.all(part, TableRow.class).stream().flatMap(row -> row.cells().stream()))
            .flatMap(spans -> spans);
    return texts
        .flatMap(text -> InlineParser.all(source, text).stream())
        .anyMatch(StatisticsCookie.class::isInstance);
  }
}
