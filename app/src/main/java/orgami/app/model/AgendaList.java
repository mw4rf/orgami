package orgami.app.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.KeywordMark;
import orgami.engine.index.EntryInfo;

/**
 * What an agenda list shows: the lines of a view from its first to its last one. Immutable. It also
 * knows what the layout needs of the whole list, so that every row aligns with the others and
 * nothing is measured again while the list scrolls.
 */
public final class AgendaList {
  public static final AgendaList EMPTY = new AgendaList(List.of());

  private static final Pattern DIGIT = Pattern.compile("[0-9]");

  private final List<ListItem> items;

  /** For each item, the place of the title of its group, or of its block; -1 without any. */
  private final int[] titles;

  private final int rows;
  private final List<Boolean> columns;
  private final List<Integer> columnLengths;
  private final int longestCategory;
  private final int longestHabit;
  private final Set<String> dateShapes;
  private final Set<DateMark.Kind> dates = EnumSet.noneOf(DateMark.Kind.class);
  private final Set<KeywordMark> keywords = new LinkedHashSet<>();
  private final boolean priorities;

  public AgendaList(List<ListItem> items) {
    this.items = List.copyOf(items);
    this.titles = new int[items.size()];
    int title = -1;
    int rowCount = 0;
    List<Boolean> numbers = new ArrayList<>();
    List<Integer> lengths = new ArrayList<>();
    int category = 0;
    int habit = 0;
    Set<String> dateTexts = new HashSet<>();
    boolean anyPriority = false;
    for (int i = 0; i < titles.length; i++) {
      switch (this.items.get(i)) {
        case BlockTitle block -> {
          title = i;
          for (int c = 0; c < block.columns().size(); c++) {
            boolean number = block.columns().get(c).number();
            if (c == numbers.size()) {
              numbers.add(number);
              lengths.add(0);
            } else {
              numbers.set(c, numbers.get(c) && number);
            }
            lengths.set(c, Math.max(lengths.get(c), block.columns().get(c).label().length()));
          }
        }
        case GroupTitle group -> {
          title = i;
          group.total().ifPresent(total -> widen(lengths, group.column(), total));
        }
        case ListItem.ReminderTitle _ -> title = i;
        case EntryRow row -> {
          rowCount++;
          category = Math.max(category, row.category().map(String::length).orElse(0));
          habit = Math.max(habit, row.habit().map(mark -> mark.graph().days().size()).orElse(0));
          anyPriority |= row.priority().isPresent();
          row.keyword().ifPresent(keywords::add);
          for (int c = 0; c < row.cells().size(); c++) {
            lengths.set(c, Math.max(lengths.get(c), row.cells().get(c).text().length()));
          }
          for (DateMark mark : row.dates()) {
            dates.add(mark.kind());
            dateTexts.add(mark.text());
          }
        }
        // They belong to the block, not to its last group.
        case ListItem.TotalRow total -> {
          title = -1;
          widen(lengths, total.column(), total.value());
        }
        // Under the title of its day or of the block, if there is one.
        case ListItem.EventRow _, ListItem.ReminderRow _ -> {}
        case ListItem.Notice _, ListItem.FileText _, ListItem.BodyLine _ -> title = -1;
      }
      titles[i] = title;
    }
    this.rows = rowCount;
    this.columns = List.copyOf(numbers);
    this.columnLengths = List.copyOf(lengths);
    this.longestCategory = category;
    this.longestHabit = habit;
    this.dateShapes =
        dateTexts.stream()
            .map(text -> DIGIT.matcher(text).replaceAll("0"))
            .collect(Collectors.toUnmodifiableSet());
    this.priorities = anyPriority;
  }

  /**
   * Makes a list of some lines of another one, with the columns of that one, so that they stay
   * where they are when the lines in sight change. The lines are under no title.
   */
  AgendaList(List<ListItem> items, AgendaList measures) {
    this.items = List.copyOf(items);
    this.titles = new int[items.size()];
    Arrays.fill(titles, -1);
    this.rows = (int) this.items.stream().filter(EntryRow.class::isInstance).count();
    this.columns = measures.columns;
    this.columnLengths = measures.columnLengths;
    this.longestCategory = measures.longestCategory;
    this.longestHabit = measures.longestHabit;
    this.dateShapes = measures.dateShapes;
    this.dates.addAll(measures.dates);
    this.keywords.addAll(measures.keywords);
    this.priorities = measures.priorities;
  }

  /** A total stands in the column that it adds up; it is bold, which takes some more room. */
  private static void widen(List<Integer> lengths, OptionalInt column, String total) {
    column.ifPresent(c -> lengths.set(c, Math.max(lengths.get(c), total.length() + 1)));
  }

  public List<ListItem> items() {
    return items;
  }

  public int size() {
    return items.size();
  }

  /** Returns how many entries are shown; one that is in two groups counts twice. */
  public int rows() {
    return rows;
  }

  public boolean isRow(int index) {
    return index >= 0 && index < items.size() && items.get(index) instanceof EntryRow;
  }

  /** Returns the first row from an index on, going up or down, or -1. */
  public int nextRow(int from, int step) {
    int index = from;
    while (index >= 0 && index < items.size()) {
      if (items.get(index) instanceof EntryRow) {
        return index;
      }
      index += step;
    }
    return -1;
  }

  /** Returns how many rows above an index show the same entry, which may be in several groups. */
  public int occurrence(int index) {
    EntryInfo entry = ((EntryRow) items.get(index)).entry();
    int before = 0;
    for (int i = 0; i < index; i++) {
      before += items.get(i) instanceof EntryRow row && row.entry() == entry ? 1 : 0;
    }
    return before;
  }

  /** Returns the row that shows an entry after so many others, else its last one, or -1. */
  public int indexOf(EntryInfo entry, int occurrence) {
    int found = -1;
    int before = 0;
    for (int i = 0; i < items.size() && before <= occurrence; i++) {
      if (items.get(i) instanceof EntryRow row && row.entry() == entry) {
        found = i;
        before++;
      }
    }
    return found;
  }

  /** Returns the index of the title whose reminders can be folded, or -1. */
  public int foldingTitle() {
    for (int i = 0; i < items.size(); i++) {
      if (items.get(i) instanceof ListItem.ReminderTitle title
          && title.fold() != ListItem.ReminderTitle.Fold.NONE) {
        return i;
      }
    }
    return -1;
  }

  /** Returns the index of the title that stays in sight above an item, or -1. */
  public int titleOf(int index) {
    return titles[index];
  }

  /** Returns the title of the block that an item belongs to; nothing if the block has no title. */
  public Optional<BlockTitle> blockAt(int index) {
    for (int i = Math.min(index, items.size() - 1); i >= 0; i--) {
      if (items.get(i) instanceof BlockTitle block) {
        return Optional.of(block);
      }
    }
    return Optional.empty();
  }

  /** Returns the columns of the block that an item belongs to. */
  public List<ListItem.Column> columnsAt(int index) {
    for (int i = index; i >= 0; i--) {
      if (items.get(i) instanceof BlockTitle block) {
        return block.columns();
      }
    }
    return List.of();
  }

  /** For each column that some block has, whether it holds numbers only. */
  public List<Boolean> numberColumns() {
    return columns;
  }

  /** For each of these columns, the number of characters of its longest value, or of its name. */
  public List<Integer> columnLengths() {
    return columnLengths;
  }

  /** Returns the number of characters of the longest category shown, 0 if there is none. */
  public int longestCategory() {
    return longestCategory;
  }

  /** Returns the number of days of the graphs of habits, 0 if no row has one. */
  public int longestHabit() {
    return longestHabit;
  }

  /**
   * Returns the texts of the dates shown with 0 for every digit: there are few of them, however
   * long the list is, and the widest one is as wide as the widest date.
   */
  public Set<String> dateShapes() {
    return dateShapes;
  }

  public boolean hasPriorities() {
    return priorities;
  }

  /** Returns the kinds of dates that some row has. */
  public Set<DateMark.Kind> dates() {
    return Set.copyOf(dates);
  }

  /** Returns the different keywords of the rows. */
  public Set<KeywordMark> keywords() {
    return Set.copyOf(keywords);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "AgendaList[items=" + items.size() + ", rows=" + rows + "]";
  }
}
