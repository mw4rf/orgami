package orgami.engine.operations;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.TreeMap;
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

  /**
   * Returns every period that {@link #find} finds with its heading, by its first day, in one pass
   * over the file.
   */
  public static SortedMap<LocalDate, Integer> all(OrgFile file, NotePeriod period) {
    SortedMap<LocalDate, Integer> periods = new TreeMap<>();
    if (!hasProperty(period) || !DateTree.hasFileProperty(file.document())) {
      DateTree.all(file.document(), period)
          .forEach((number, entry) -> {
            try {
              String day =
                  switch (period) {
                    case WEEK -> number + "-1";
                    case MONTH -> number + "-01";
                    case YEAR -> number + "-01-01";
                  };
              periods.put(
                  LocalDate.parse(
                      day,
                      period == NotePeriod.WEEK
                          ? DateTimeFormatter.ISO_WEEK_DATE
                          : DateTimeFormatter.ISO_LOCAL_DATE),
                  entry);
            } catch (DateTimeParseException e) {
              // Such as a 13th month: no period has this heading.
            }
          });
    }
    return periods;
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
