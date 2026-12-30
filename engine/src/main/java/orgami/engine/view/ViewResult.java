package orgami.engine.view;

import java.util.List;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.GroupKey;
import orgami.engine.report.Report;
import orgami.engine.report.Total;

/**
 * A view on a given day, ready to be shown without a look at its definition. Immutable.
 *
 * @param blocks one for each block of the view, in order, those that have a problem included
 */
public record ViewResult(String name, List<Block> blocks) {
  public ViewResult {
    blocks = List.copyOf(blocks);
  }

  /**
   * One block.
   *
   * @param title may be empty
   * @param groups none is empty; without grouping there is one, or none if there is no row
   * @param sum the total of the block; nothing if the view adds nothing up
   * @param period what restricts the entries to some days, if the block has a valid one
   * @param problems what is wrong with the definition. After {@link ViewProblem.BadQuery} and
   *     {@link ViewProblem.BadPeriod} there is no group; after any other the rest of the definition
   *     applies.
   */
  public record Block(
      String title,
      List<Column> columns,
      List<Group> groups,
      Optional<Sum> sum,
      Optional<ViewPeriod> period,
      List<ViewProblem> problems) {
    public Block {
      columns = List.copyOf(columns);
      groups = List.copyOf(groups);
      problems = List.copyOf(problems);
    }

    /** Returns the totals alone, to be copied or exported; nothing if the block has none. */
    public Optional<Report> report() {
      return sum.map(whole ->
          new Report(
              groups.stream()
                  .map(group -> new Report.Line(group.key(), group.total().orElseThrow()))
                  .toList(),
              whole.total()));
    }
  }

  /**
   * A property shown for each row.
   *
   * @param key as the view writes it
   * @param label the name to show
   */
  public record Column(String key, String label, TypedProperty.Type type) {}

  /**
   * The total of a block. It counts an entry once, even if several groups have it.
   *
   * @param property what is added up; its label is the name to show
   */
  public record Sum(Column property, Total total) {
    /** Returns whether it is the clocked time, which has no label, and no property. */
    public boolean isClockedTime() {
      return property.key().equalsIgnoreCase(ViewPreferences.CLOCKED_TIME);
    }
  }

  /**
   * Rows that have something in common. A row with several tags is in several groups when they
   * group by tag.
   *
   * @param total of the property of the block, if the view adds one up
   */
  public record Group(GroupKey key, List<Row> rows, Optional<Total> total) {
    public Group {
      rows = List.copyOf(rows);
    }
  }

  /**
   * An entry.
   *
   * @param item why the agenda lists it; nothing in a block without agenda
   * @param cells one for each column, in order
   * @param blocked whether it is to look pale: the entry waits for another, or for a box
   */
  public record Row(EntryInfo entry, Optional<AgendaItem> item, List<Cell> cells, boolean blocked) {
    public Row {
      cells = List.copyOf(cells);
    }
  }

  /**
   * The value of a property, inherited if the preferences say so.
   *
   * @param text as written; nothing if the entry has no such property
   * @param value nothing if the text is empty or does not match the type
   */
  public record Cell(Optional<String> text, Optional<TypedValue> value) {
    /** Returns whether the text is shown with a notice (plan/CONFIG.md §6). */
    public boolean isInvalid() {
      return value.isEmpty() && text.filter(written -> !written.isEmpty()).isPresent();
    }

    /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Cell[present=" + text.isPresent() + ", valid=" + !isInvalid() + "]";
    }
  }
}
