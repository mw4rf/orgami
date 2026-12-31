package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * Brings statistics cookies up to date (plan/FIDELITY.md, F17), as {@code
 * org-update-statistics-cookies} does.
 *
 * <p>For one entry, its cookies count its checkboxes if it has any and does not say otherwise in
 * {@code COOKIE_DATA}, else its tasks. With the checkboxes, the cookies of its text and of its list
 * items are updated too (oracle {@code cookie-command-items}); no box changes.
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
    FileOutline outline = FileOutline.of(situation.file());
    EntryInfo entry = outline.entries().get(target);
    Statistics statistics = new Statistics(outline);
    PlanBuilder plan = new PlanBuilder(document);

    boolean looksLikeCheckboxes = CHECKBOX.matcher(source.text(entry.entry().ownSpan())).find();
    if (looksLikeCheckboxes && !statistics.countsTasksOnly(target)) {
      Part part = Part.of(document, target);
      Checklists lists = Checklists.of(part);
      if (lists.items().stream().allMatch(item -> item.state() == Checklists.NONE)) {
        plan.refuse(Refusal.CHECKBOX_IN_LITERAL_TEXT, entry.entry().span().start());
      }
      PartEdits edits = new PartEdits(part);
      boolean recursive =
          Statistics.countsEveryBox(statistics.cookieData(target), situation.preferences());
      new CheckboxCookies(lists, recursive).fill(plan, edits, situation);
      edits.addTo(plan);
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

  /**
   * Oracle {@code cookie-command-all}, {@code cookie-command-all-items}: first the checkboxes, then
   * the tasks where there are.
   */
  private static Outcome everyEntry(Situation situation) {
    Document document = situation.file().document();
    FileOutline outline = FileOutline.of(situation.file());
    Statistics statistics = new Statistics(outline);
    PlanBuilder plan = new PlanBuilder(document);

    Part start = Part.beforeFirstHeadline(document);
    PartEdits beforeEntries = new PartEdits(start);
    boxes(situation, start, outline.property(Statistics.COOKIE_DATA))
        .ifPresent(cookies -> cookies.fillText(plan, beforeEntries));
    List<Headline> lines = new ArrayList<>();
    for (int i = 0; i < outline.entries().size(); i++) {
      Part part = Part.of(document, i);
      Headline line = headline(situation, i);
      Optional<CheckboxCookies> cookies = boxes(situation, part, statistics.cookieData(i));
      if (cookies.isPresent()) {
        PartEdits edits = new PartEdits(part);
        cookies.get().fillText(plan, edits);
        edits.addTo(plan);
        line = cookies.get().filled(plan, line, situation);
      }
      lines.add(line);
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
    return beforeEntries.addTo(plan.build());
  }

  /** Returns what fills the cookies that count checkboxes, if there can be any. */
  private static Optional<CheckboxCookies> boxes(
      Situation situation, Part part, Optional<String> cookieData) {
    return Statistics.countsTasksOnly(cookieData) || !CheckboxCookies.mayHaveSome(part)
        ? Optional.empty()
        : Optional.of(
            new CheckboxCookies(
                Checklists.of(part),
                Statistics.countsEveryBox(cookieData, situation.preferences())));
  }

  /** Whether counting can change anything: most entries are under no cookie at all. */
  private static boolean hasCookiesAbove(EntryInfo entry) {
    return Stream.iterate(entry.parent(), above -> above.isPresent(), above -> above.get().parent())
        .anyMatch(above -> above.get().title().indexOf('[') >= 0);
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
}
