package orgami.engine.report;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.query.GroupKey;
import orgami.engine.query.Grouping;

/**
 * A property added up for each group of the entries that match a query. Immutable. The period, if
 * there is one, is a condition of the query: {@code closed:last-month}, {@code prop:Day=2026}.
 *
 * @param lines the groups, in the order of {@link GroupKey#ORDER}
 * @param total of all the entries. With a grouping by tag it is less than the sum of the lines when
 *     an entry has several tags.
 */
public record Report(List<Line> lines, Total total) {
  public Report {
    lines = List.copyOf(lines);
  }

  /** One group. */
  public record Line(GroupKey key, Total total) {}

  /**
   * Makes a report. Archived and commented entries are left out, as in the views.
   *
   * @param files those that contribute to lists; the caller leaves the others out
   * @param query for instance a {@link orgami.engine.query.QueryMatcher}
   * @param property the property to add up
   * @param type its type, which adds up
   */
  public static Report of(
      Collection<FileOutline> files,
      Predicate<EntryInfo> query,
      Grouping grouping,
      String property,
      Type type) {
    List<EntryInfo> entries =
        files.stream()
            .flatMap(file -> file.entries().stream())
            .filter(entry -> !entry.hidden() && query.test(entry))
            .toList();
    List<Line> lines = new ArrayList<>();
    Grouping.group(entries, grouping::keys)
        .forEach((key, members) -> lines.add(new Line(key, Total.of(property, type, members))));
    return new Report(lines, Total.of(property, type, entries));
  }
}
