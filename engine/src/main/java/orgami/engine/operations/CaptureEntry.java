package orgami.engine.operations;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.query.DateField;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.ZerothSection;

/**
 * Adds an entry to a file, as {@code org-capture} does with a template (plan/FIDELITY.md, F11).
 *
 * <p>The text of the parent stays with the parent. The statistics cookies above are brought up to
 * date. Making the same change again adds a second entry, unless the entry has an identifier: that
 * is refused then.
 *
 * <p>For a file that does not exist, use {@code OperationRequests.creating} with the target {@link
 * Target.TopLevel} or {@link Target.InDateTree}. {@link CaptureTemplates} makes this operation from
 * the preferences.
 */
public record CaptureEntry(Target target, Position position, NewEntry entry) implements Operation {
  /** Under what the entry goes. */
  public sealed interface Target {
    /** Nothing: it is of the first level. */
    record TopLevel() implements Target {}

    /**
     * A heading, by the titles from the top level down to it. Letter case and the cookies around
     * the titles do not matter.
     *
     * @param titles at least one
     */
    record UnderOutline(List<String> titles) implements Target {
      public UnderOutline {
        titles = List.copyOf(titles);
        if (titles.isEmpty()) {
          throw new IllegalArgumentException("no title");
        }
      }

      /** Describes nothing of the content. */
      @Override
      public String toString() {
        return "UnderOutline[titles=" + titles.size() + "]";
      }
    }

    /** The entry of the situation. */
    record UnderSelected() implements Target {}

    /**
     * A day of a date tree. The headings of the year, the month and the day are created where they
     * are missing.
     *
     * @param outline the titles down to the heading that has the tree; empty for the file, where
     *     Org takes the first heading that has the property {@code DATE_TREE}, if there is one
     */
    record InDateTree(LocalDate day, List<String> outline) implements Target {
      public InDateTree {
        Objects.requireNonNull(day);
        outline = List.copyOf(outline);
      }

      /** Describes nothing of the content. */
      @Override
      public String toString() {
        return "InDateTree[titles=" + outline.size() + "]";
      }
    }
  }

  /** Where the entry goes among those that are there. */
  public enum Position {
    FIRST,
    LAST,
    /**
     * Among the open entries, from the latest day to the earliest, before the closed ones. Entries
     * without date come first. One of the same day as others, or without date like others, goes
     * after them (plan/CONFIG.md §8).
     *
     * <p>The date of an entry is that of the first active timestamp: scheduled, deadline, then
     * those of its title and its text. Times of day do not count. The entries that are there stay
     * in their order, whatever it is.
     */
    BY_DATE_DESC
  }

  /**
   * What would be written, to show it before.
   *
   * @param created the headlines of a date tree that are created above the entry
   * @param lines those of the entry
   */
  public record Preview(List<String> created, List<String> lines) {
    public Preview {
      created = List.copyOf(created);
      lines = List.copyOf(lines);
    }

    /** Describes the sizes only. */
    @Override
    public String toString() {
      return "Preview[created=" + created.size() + ", lines=" + lines.size() + "]";
    }
  }

  private static final String DATE_TREE = "DATE_TREE";

  public CaptureEntry {
    Objects.requireNonNull(target);
    Objects.requireNonNull(position);
    Objects.requireNonNull(entry);
  }

  @Override
  public String name() {
    return "capture-entry";
  }

  @Override
  public Reach reach() {
    return target instanceof Target.UnderSelected ? Reach.SUBTREE : Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    draft(situation, plan).ifPresent(draft -> draft.write(position));
    return plan.build();
  }

  /**
   * Returns the lines that {@link #plan} would add, blank lines around them left out; empty when it
   * refuses, for the reason that it gives.
   */
  public Optional<Preview> preview(Situation situation) {
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    return draft(situation, plan)
        .filter(_ -> plan(situation) instanceof Outcome.Planned)
        .map(draft ->
            new Preview(
                draft.tree().stream()
                    .flatMap(tree -> tree.missing().stream())
                    .map(DateTree.Heading::text)
                    .toList(),
                draft.lines().lines()));
  }

  /** Finds the target and makes the text; empty if the plan is refused. */
  private Optional<Draft> draft(Situation situation, PlanBuilder plan) {
    Document document = plan.document();
    HeadingLevels levels = HeadingLevels.of(document);
    int parent = -1;
    Optional<DateTree> tree = Optional.empty();
    switch (target) {
      case Target.TopLevel() -> {}
      case Target.UnderSelected() -> parent = situation.target();
      case Target.UnderOutline(List<String> titles) -> parent = find(plan, levels, titles);
      case Target.InDateTree(LocalDate day, List<String> outline) -> {
        if (outline.isEmpty() && hasTreeProperty(document)) {
          // Emacs fails: there is no heading that has the tree.
          plan.refuse(Refusal.TARGET_NOT_FOUND, 0);
        }
        if (day.getYear() < 1000 || day.getYear() > 2999) {
          // Org does not find such a year again, and would add another tree each time.
          plan.refuse(Refusal.INVALID_DATE, 0);
        }
        if (!new Stamps(situation.preferences().format()).canWriteDayNames()) {
          plan.refuse(Refusal.DAY_NAMES_MISSING, 0);
        }
        Optional<Integer> base =
            outline.isEmpty() ? Optional.empty() : Optional.of(find(plan, levels, outline));
        if (!plan.isRefused()) {
          tree =
              Optional.of(
                  DateTree.find(
                      document, levels, base, day, situation.preferences().format().dayNames()));
          parent = tree.get().entry();
        }
      }
    }
    if (plan.isRefused()) {
      return Optional.empty();
    }
    int level =
        tree.map(one -> levels.below(one.level()))
            .orElse(parent < 0 ? 1 : levels.below(document.allEntries().get(parent).level()));
    EntryLines lines = new EntryLines(entry, level, situation.file(), situation.preferences());
    int offset = parent < 0 ? 0 : document.allEntries().get(parent).span().start();
    lines.refusal().ifPresent(reason -> plan.refuse(reason, offset));
    return plan.isRefused()
        ? Optional.empty()
        : Optional.of(new Draft(situation, plan, parent, tree, lines));
  }

  private static int find(PlanBuilder plan, HeadingLevels levels, List<String> titles) {
    return switch (OutlinePaths.find(plan.document(), levels, titles)) {
      case OutlinePaths.Found.At(int found) -> found;
      case OutlinePaths.Found.Not(Refusal reason, int offset) -> {
        plan.refuse(reason, offset);
        yield -1;
      }
    };
  }

  private static boolean hasTreeProperty(Document document) {
    SourceText source = document.source();
    return document.zerothSection().flatMap(ZerothSection::propertyDrawer).stream()
        .flatMap(drawer -> drawer.properties().stream())
        .flatMap(line -> line.name(source).stream())
        .anyMatch(name -> PropertyDrawer.isSameKey(source.text(name), DATE_TREE));
  }

  /**
   * An entry with its place.
   *
   * @param parent the heading that it goes under, or that the missing ones go under; -1 for none
   */
  private record Draft(
      Situation situation,
      PlanBuilder plan,
      int parent,
      Optional<DateTree> tree,
      EntryLines lines) {
    void write(Position position) {
      Document document = plan.document();
      List<Entry> entries = document.allEntries();
      SourceText source = document.source();
      List<DateTree.Heading> missing = tree.map(DateTree::missing).orElse(List.of());
      int next = missing.isEmpty() ? next(position) : entries.size();
      int offset =
          missing.isEmpty()
              ? next < entries.size()
                  ? Headline.place(source, entries.get(next)).start()
                  : source.length()
              : tree.get().place(document);
      HeadingPlace place =
          new HeadingPlace(source, offset, situation.preferences().format().blankBeforeNewEntry());
      if (!missing.isEmpty()) {
        tree.get().create(place, document);
        next =
            (int)
                entries.stream()
                    .takeWhile(entry -> Headline.place(source, entry).start() < offset)
                    .count();
      }
      place.capture(lines.lines());
      List<EntryOutline> added =
          Stream.concat(missing.stream().map(DateTree.Heading::outline), lines.outlines().stream())
              .toList();
      place.write(plan, added, false);
      if (plan.isRefused()) {
        return;
      }
      update(place.result(), next, next + missing.size());
    }

    /** Returns the entry before which the new one goes, or the number of entries. */
    private int next(Position position) {
      List<Entry> entries = plan.document().allEntries();
      int end = parent < 0 ? entries.size() : OutlinePaths.subtreeEnd(entries, parent);
      return switch (position) {
        case FIRST -> parent + 1;
        case LAST -> end;
        case BY_DATE_DESC -> byDate(end);
      };
    }

    private int byDate(int end) {
      List<EntryInfo> entries = FileOutline.of(situation.file()).entries();
      long day = day(alone());
      int child = parent + 1;
      while (child < end && !isClosed(entries.get(child)) && day(entries.get(child)) >= day) {
        child = OutlinePaths.subtreeEnd(plan.document().allEntries(), child);
      }
      return child;
    }

    private boolean isClosed(EntryInfo info) {
      return info.keyword().filter(situation.file().settings().keywords()::isDone).isPresent();
    }

    /** The new entry as if it were the only one of its file. */
    private EntryInfo alone() {
      OrgFile file = situation.file();
      SourceText text = SourceText.of(String.join("\n", lines.lines()) + "\n");
      Document document = OrgParser.parse(text, file.settings().syntax());
      return FileOutline.of(new OrgFile(file.path(), document, file.settings()))
          .entries()
          .getFirst();
    }

    /** Returns the day that decides on the order; what has none comes before all others. */
    private static long day(EntryInfo info) {
      return DateField.ACTIVE.stamps(info).stream()
          .flatMap(stamp -> date(stamp).flatMap(OrgDate::toLocalDate).stream())
          .mapToLong(LocalDate::toEpochDay)
          .findFirst()
          .orElse(Long.MAX_VALUE);
    }

    private static Optional<OrgDate> date(OrgTimestamp stamp) {
      return switch (stamp) {
        case DateStamp date -> Optional.of(date.date());
        case DateRange range -> Optional.of(range.start().date());
        default -> Optional.empty();
      };
    }

    /**
     * Fills the cookies above the new entry, which has a keyword or not (oracle {@code
     * capture-cookie-without-keyword}).
     *
     * @param next the number of entries above everything that is new
     * @param added the place of the new entry
     */
    private void update(String result, int next, int added) {
      OrgFile file = situation.file();
      OrgFile now =
          new SettingsReader(situation.preferences()).read(file.path(), SourceText.of(result));
      if (!now.settings().syntax().equals(file.settings().syntax())) {
        plan.refuse(Refusal.BODY_CHANGES_KEYWORDS, 0);
        return;
      }
      Map<Integer, Statistics.Count> counts =
          new Statistics(FileOutline.of(now))
              .above(added).entrySet().stream()
                  .filter(count -> count.getKey() < next)
                  .collect(
                      Collectors.toMap(
                          Map.Entry::getKey, Map.Entry::getValue, (a, _) -> a, TreeMap::new));
      SetState.updateAbove(situation, plan, counts);
    }
  }
}
