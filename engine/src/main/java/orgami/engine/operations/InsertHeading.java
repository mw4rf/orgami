package orgami.engine.operations;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Inserts a heading as the commands {@code org-insert-heading}, {@code
 * org-insert-heading-respect-content}, {@code org-insert-subheading} and {@code
 * org-insert-todo-heading-respect-content} do (plan/FIDELITY.md, F11).
 *
 * <p>To add a first child or an entry of the first level, or anything with more than a title, use
 * {@link CaptureEntry}. Nothing is counted for a heading without keyword: Emacs updates the
 * statistics cookies above only for a task.
 *
 * @param child whether the heading is one level below the one that its place gives; after the
 *     subtree of an entry, it is then the last child
 * @param task whether it gets a keyword: that of the entry, or the first one of the file if the
 *     entry has none or is done
 * @param title one line; the blanks around it are left out
 */
public record InsertHeading(Place place, boolean child, boolean task, String title)
    implements Operation {
  /** Where the heading goes. The level is that of the entry of the situation. */
  public sealed interface Place {
    /** After the entry and all that it contains. */
    record AfterSubtree() implements Place {}

    /** After all that the parent of the entry contains; after the entry if there is no parent. */
    record AfterParent() implements Place {}

    /** Before the entry. */
    record Above() implements Place {}

    /**
     * After a line of the entry. What is below that line, children included, is then under the new
     * heading. That may be the property {@code ID}: use {@code EntryRef.captureByContent}.
     *
     * @param line 0 for the headline
     */
    record Below(int line) implements Place {
      public Below {
        if (line < 0) {
          throw new IllegalArgumentException("not a line: " + line);
        }
      }
    }

    /** Below the text at the start of the file, at the first level. */
    record BeforeFirstHeadline() implements Place {}
  }

  private static final BodyOutline EMPTY =
      new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of());

  /**
   * @throws IllegalArgumentException if the place has no entry to be a child of, or if a task goes
   *     elsewhere than after an entry
   */
  public InsertHeading {
    Objects.requireNonNull(title);
    if (child && place instanceof Place.BeforeFirstHeadline) {
      throw new IllegalArgumentException("a child needs an entry");
    }
    if (task && !(place instanceof Place.AfterSubtree)) {
      throw new IllegalArgumentException("a task goes after an entry");
    }
  }

  @Override
  public String name() {
    return "insert-heading";
  }

  @Override
  public Reach reach() {
    return switch (place) {
      case Place.AfterSubtree _, Place.Below _ -> Reach.SUBTREE;
      case Place.AfterParent _, Place.Above _, Place.BeforeFirstHeadline _ -> Reach.WHOLE_FILE;
    };
  }

  @Override
  public Outcome plan(Situation situation) {
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    if (PropertyRules.hasLineBreak(title)) {
      plan.refuse(Refusal.TITLE_OF_SEVERAL_LINES, 0);
      return plan.build();
    }
    Document document = plan.document();
    SourceText source = document.source();
    List<Entry> entries = document.allEntries();
    HeadingLevels levels = HeadingLevels.of(document);
    int target = place instanceof Place.BeforeFirstHeadline ? -1 : situation.target();
    int level = target < 0 ? 1 : entries.get(target).level();
    int own = child ? levels.below(level) : level;
    Optional<String> keyword = task ? keyword(situation, target) : Optional.empty();
    EntryOutline outline =
        new EntryOutline(
            own,
            keyword,
            Optional.empty(),
            false,
            PropertyDrawer.trimmed(title),
            List.of(),
            List.of(),
            EMPTY);
    String line = line(own, keyword);
    if (!isReadAs(line, outline, situation)) {
      plan.refuse(Refusal.HEADLINE_READ_DIFFERENTLY, 0);
      return plan.build();
    }

    int offset = offset(plan, target);
    if (plan.isRefused()) {
      return plan.build();
    }
    HeadingPlace at = place(situation, offset);
    if (!insert(at, line, source, entries, target)) {
      plan.refuse(Refusal.NO_LINE_FOR_HEADING, offset);
      return plan.build();
    }
    boolean inside = place instanceof Place.Below && offset < entries.get(target).ownSpan().end();
    at.write(
        plan,
        List.of(inside ? cut(situation, plan, outline, offset) : outline),
        inside,
        situation.file().settings().syntax());
    if (keyword.isPresent()) {
      update(situation, plan, target, line, offset);
    }
    return plan.build();
  }

  private String line(int level, Optional<String> keyword) {
    return "*".repeat(level)
        + " "
        + keyword.map(word -> word + " ").orElse("")
        + PropertyDrawer.trimmed(title);
  }

  private static boolean isReadAs(String line, EntryOutline outline, Situation situation) {
    SyntaxSettings syntax = situation.file().settings().syntax();
    Document document = OrgParser.parse(SourceText.of(line), syntax);
    return Headline.of(document.source(), document.allEntries().getFirst(), syntax)
        .matches(outline);
  }

  private static Optional<String> keyword(Situation situation, int entry) {
    TodoKeywords keywords = situation.file().settings().keywords();
    return FileOutline.of(situation.file())
        .entries()
        .get(entry)
        .keyword()
        .filter(word -> !keywords.isDone(word))
        .or(() -> keywords.words().stream().findFirst());
  }

  /** Returns where the heading goes: the start of a line, or the end of the file. */
  private int offset(PlanBuilder plan, int target) {
    SourceText source = plan.document().source();
    List<Entry> entries = plan.document().allEntries();
    return switch (place) {
      case Place.AfterSubtree() -> entries.get(target).span().end();
      case Place.AfterParent() -> entries.get(ancestor(entries, target)).span().end();
      case Place.Above() -> Headline.place(source, entries.get(target)).start();
      case Place.Below(int line) -> {
        Span own = entries.get(target).ownSpan();
        int first = source.positionAt(own.start()).line();
        if (first + line >= source.lineCount()
            || source.lineStart(first + line) >= own.end()
            || Lines.isBlank(source, source.lineStart(first + line))) {
          plan.refuse(Refusal.NO_LINE_FOR_HEADING, own.start());
          yield own.start();
        }
        yield source.lineEnd(first + line);
      }
      case Place.BeforeFirstHeadline() -> {
        int start =
            entries.isEmpty()
                ? source.length()
                : Headline.place(source, entries.getFirst()).start();
        if (!entries.isEmpty() && start == HeadingPlace.textStart(source)) {
          plan.refuse(Refusal.NO_TEXT_BEFORE_HEADLINES, 0);
        }
        yield start;
      }
    };
  }

  private static int ancestor(List<Entry> entries, int entry) {
    int above = entry - 1;
    while (above >= 0 && entries.get(above).level() >= entries.get(entry).level()) {
      above--;
    }
    return above < 0 ? entry : above;
  }

  private static HeadingPlace place(Situation situation, int offset) {
    return new HeadingPlace(
        situation.file().document().source(),
        offset,
        situation.preferences().format().blankBeforeNewEntry());
  }

  private boolean insert(
      HeadingPlace at, String line, SourceText source, List<Entry> entries, int target) {
    int headline = target < 0 ? -1 : Headline.place(source, entries.get(target)).start();
    switch (place) {
      case Place.AfterSubtree _, Place.AfterParent _, Place.BeforeFirstHeadline _ -> {
        return at.insertAfter(line, headline, place instanceof Place.AfterParent);
      }
      case Place.Above _ -> at.insertAbove(line);
      case Place.Below _ -> at.insertBelow(line, headline);
    }
    return true;
  }

  /**
   * States that the entry loses what is below a line, and returns the structure of the new one,
   * which gets it.
   */
  private EntryOutline cut(Situation situation, PlanBuilder plan, EntryOutline added, int offset) {
    int target = situation.target();
    SourceText source = plan.document().source();
    Span own = plan.document().allEntries().get(target).ownSpan();
    SyntaxSettings syntax = situation.file().settings().syntax();
    String below = source.text(new Span(offset, own.end()));
    EntryOutline before = plan.outline(target);
    EntryOutline above = read(source.text(new Span(own.start(), offset)), source, syntax);
    EntryOutline rest = read("* " + ending(source) + below, source, syntax);
    boolean whole = place.equals(new Place.Below(0));
    if (!whole
        && (above.body().unbalanced().size() + rest.body().unbalanced().size()
                > before.body().unbalanced().size()
            || !rest.planning().isEmpty()
            || !rest.body().properties().isEmpty()
            || !above.planning().equals(before.planning())
            || !above.body().properties().equals(before.body().properties()))) {
      plan.refuse(Refusal.HEADING_CUTS_TEXT, offset);
    }
    if (child && situation.preferences().format().adaptIndentation() && !below.isBlank()) {
      plan.refuse(Refusal.UNUSUAL_INDENTATION, offset);
    }
    plan.outline(target, _ -> above);
    return added.withPlanning(rest.planning()).withBody(rest.body());
  }

  private static String ending(SourceText source) {
    return source.lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
  }

  /** Reads an entry alone, its carriage returns being what they are in the file. */
  private static EntryOutline read(String text, SourceText source, SyntaxSettings syntax) {
    boolean mixed = source.lineEndings().style() == LineEndings.Style.MIXED;
    String both = mixed ? (text.endsWith("\n") ? "" : "\n") + "* z\n* z\r\n" : "";
    return DocumentOutline.of(OrgParser.parse(SourceText.of(text + both), syntax))
        .entries()
        .getFirst();
  }

  /**
   * Fills the cookies above the heading. Emacs counts a child as a sibling of the entry, and
   * updates the wrong cookies: that is not followed (oracle {@code heading-todo-child}).
   */
  private void update(Situation situation, PlanBuilder plan, int target, String line, int offset) {
    SourceText source = plan.document().source();
    List<Entry> entries = plan.document().allEntries();
    HeadingPlace at = place(situation, offset);
    at.insertAfter(line, Headline.place(source, entries.get(target)).start(), false);
    OrgFile now =
        new SettingsReader(situation.preferences())
            .read(situation.file().path(), SourceText.of(at.result()));
    SetState.updateAbove(
        situation,
        plan,
        new Statistics(FileOutline.of(now)).above(OutlinePaths.subtreeEnd(entries, target)));
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "InsertHeading[place=" + place + ", child=" + child + ", task=" + task + "]";
  }
}
