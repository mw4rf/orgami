package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.UnaryOperator;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.Trees;

/**
 * Gives the links of a file other paths, because the files that they lead to, or this one, get
 * another name. Nothing but these paths changes; the tags of a headline stay where they are.
 *
 * @param finder says which paths, in the text of the moment
 */
public record ChangePaths(Finder finder) implements Operation {
  /** Finds what is to be changed. Pure: the same file gives the same answer. */
  public interface Finder {
    List<NewText> changes(OrgFile file);

    /** Returns whether the links of the new text are those that were meant. */
    boolean isRight(OrgFile before, OrgFile after);
  }

  /**
   * A part of the text and what takes its place.
   *
   * @param place in a title, in the value of a keyword line or of a property, or in a text
   * @param text one line
   */
  public record NewText(Span place, String text) {
    public NewText {
      Objects.requireNonNull(place);
      Objects.requireNonNull(text);
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "NewText[" + place + "]";
    }
  }

  public ChangePaths {
    Objects.requireNonNull(finder);
  }

  @Override
  public String name() {
    return "change-paths";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    OrgFile file = situation.file();
    Document document = file.document();
    PlanBuilder plan = new PlanBuilder(document);
    List<NewText> changes =
        finder.changes(file).stream()
            .sorted(Comparator.comparingInt(change -> change.place().start()))
            .toList();
    List<Entry> entries = document.allEntries();
    int next = 0;
    for (int entry = -1; entry < entries.size(); entry++) {
      int end =
          entry + 1 < entries.size()
              ? entries.get(entry + 1).span().start()
              : document.source().length() + 1;
      List<NewText> own = new ArrayList<>();
      while (next < changes.size() && changes.get(next).place().start() < end) {
        own.add(changes.get(next++));
      }
      if (!own.isEmpty()) {
        change(
            plan,
            file,
            entry < 0 ? Part.beforeFirstHeadline(document) : Part.of(document, entry),
            own);
      }
    }
    Outcome outcome = plan.build();
    if (!(outcome instanceof Outcome.Planned(var edits))) {
      return outcome;
    }
    SourceText after = edits.apply(document.source()).text();
    OrgFile changed =
        new OrgFile(file.path(), OrgParser.parse(after, file.settings().syntax()), file.settings());
    return finder.isRight(file, changed)
        ? outcome
        : new Outcome.Refused(Refusal.LINK_READ_DIFFERENTLY, changes.getFirst().place().start());
  }

  private static void change(PlanBuilder plan, OrgFile file, Part part, List<NewText> changes) {
    Document document = file.document();
    SourceText source = document.source();
    OptionalInt entry = part.entry();
    Scope scope =
        entry.isPresent() ? new Scope.EntryText(entry.getAsInt()) : Scope.Place.ZEROTH_SECTION;
    Optional<Span> title =
        entry.isPresent()
            ? document.allEntries().get(entry.getAsInt()).headline().title()
            : Optional.empty();
    List<NewText> inTitle =
        changes.stream()
            .filter(change -> title.filter(span -> holds(span, change)).isPresent())
            .toList();
    if (!inTitle.isEmpty()) {
      headline(plan, file, entry.getAsInt(), title.get(), inTitle);
    }
    List<KeywordLine> keywords =
        part.section().map(section -> Trees.all(section, KeywordLine.class)).orElse(List.of());
    List<NodeProperty> properties =
        (entry.isPresent()
                ? document.allEntries().get(entry.getAsInt()).propertyDrawer()
                : document.zerothSection().flatMap(section -> section.propertyDrawer()))
            .map(PropertyDrawer::properties)
            .orElse(List.of());
    for (int i = 0; i < keywords.size(); i++) {
      int place = i;
      value(source, keywords.get(i).value(), changes)
          .ifPresent(value ->
              body(plan, entry, body -> body.withKeywords(with(body.keywords(), place, value))));
    }
    for (int i = 0; i < properties.size(); i++) {
      int place = i;
      value(source, properties.get(i).value(), changes)
          .ifPresent(value ->
              body(
                  plan, entry, body -> body.withProperties(with(body.properties(), place, value))));
    }
    for (NewText change : changes) {
      if (inTitle.contains(change)) {
        continue;
      }
      if (source.text(change.place()).indexOf('\n') < 0) {
        plan.withinLine(scope, change.place(), change.text());
      } else {
        plan.onOneLine(scope, change.place(), change.text());
      }
    }
  }

  private static void headline(
      PlanBuilder plan, OrgFile file, int entry, Span title, List<NewText> changes) {
    SourceText source = file.document().source();
    Entry old = file.document().allEntries().get(entry);
    int start = Headline.place(source, old).start();
    Headline line = Headline.of(source, old, file.settings().syntax());
    StringBuilder text = new StringBuilder(source.text(title));
    for (NewText change : changes.reversed()) {
      Span place = change.place();
      text.replace(place.start() - title.start(), place.end() - title.start(), change.text());
      line = line.changed(place.start() - start, place.end() - start, change.text());
    }
    plan.outline(entry, outline -> outline.withTitle(text.toString()));
    plan.headline(entry, line);
  }

  private static boolean holds(Span span, NewText change) {
    return span.start() <= change.place().start() && change.place().end() <= span.end();
  }

  /**
   * Returns a value with all the changes that are in it, which are in the order of the text;
   * nothing if none is.
   */
  private static Optional<String> value(
      SourceText source, Optional<Span> value, List<NewText> changes) {
    List<NewText> own =
        changes.stream()
            .filter(change -> value.filter(span -> holds(span, change)).isPresent())
            .toList();
    if (own.isEmpty()) {
      return Optional.empty();
    }
    int start = value.orElseThrow().start();
    StringBuilder text = new StringBuilder(source.text(value.orElseThrow()));
    for (NewText change : own.reversed()) {
      text.replace(change.place().start() - start, change.place().end() - start, change.text());
    }
    return Optional.of(text.toString());
  }

  private static List<Property> with(List<Property> all, int place, String value) {
    List<Property> changed = new ArrayList<>(all);
    changed.set(place, new Property(changed.get(place).key(), value));
    return changed;
  }

  private static void body(PlanBuilder plan, OptionalInt entry, UnaryOperator<BodyOutline> change) {
    if (entry.isPresent()) {
      plan.outline(entry.getAsInt(), outline -> outline.withBody(change.apply(outline.body())));
    } else {
      plan.zerothOutline(change);
    }
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "ChangePaths[]";
  }
}
