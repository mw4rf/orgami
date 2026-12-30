package orgami.engine.operations;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Document;

/**
 * Creates the heading of a week, a month or a year in the date tree of a file, below that of its
 * year, as {@code org-datetree-find-create-entry} does for {@code (year week)}, {@code (year
 * month)} and {@code (year)} (oracle {@code datetree-period-*}). Nothing changes if it is there.
 *
 * <p>The tree of months may be under the first heading that has the property {@code DATE_TREE}, as
 * that of days. Org looks for no property for the two others: their years are at the top level.
 *
 * @param day any day of the period
 */
public record CreatePeriod(NotePeriod period, LocalDate day) implements Operation {
  public CreatePeriod {
    Objects.requireNonNull(period);
    Objects.requireNonNull(day);
  }

  /**
   * Returns the heading of a period, as its place in {@code Document.allEntries}; empty if this
   * operation would create it, or refuse to.
   */
  public static OptionalInt find(OrgFile file, NotePeriod period, LocalDate day) {
    Document document = file.document();
    if (hasProperty(period) && DateTree.hasFileProperty(document)) {
      return OptionalInt.empty();
    }
    DateTree tree = DateTree.find(document, HeadingLevels.of(document), period, day, Locale.ROOT);
    return tree.missing().isEmpty() ? OptionalInt.of(tree.entry()) : OptionalInt.empty();
  }

  private static boolean hasProperty(NotePeriod period) {
    return period == NotePeriod.MONTH;
  }

  @Override
  public String name() {
    return "create-period";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    var format = situation.preferences().format();
    // The year of a week is that of its Thursday.
    LocalDate inYear = period == NotePeriod.WEEK ? day.with(DayOfWeek.THURSDAY) : day;
    Optional<Refusal> obstacle = DateTree.obstacle(document, inYear, format, hasProperty(period));
    if (obstacle.isPresent()) {
      PlanBuilder plan = new PlanBuilder(document);
      plan.refuse(obstacle.get(), 0);
      return plan.build();
    }
    return DateTree.find(document, HeadingLevels.of(document), period, day, format.dayNames())
        .plan(situation);
  }
}
