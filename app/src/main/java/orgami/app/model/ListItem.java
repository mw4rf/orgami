package orgami.app.model;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;
import orgami.engine.index.EntryInfo;

/**
 * One line of a list, with the texts that it shows. Everything is computed when the item is made,
 * in the background, so that showing it takes no parsing. The descriptions have no content: it
 * never reaches a log (plan/TESTING.md §7).
 */
public sealed interface ListItem {

  /**
   * The start of a block.
   *
   * @param block its number in the view
   * @param title may be empty
   * @param period the only days that the block is about, if it has such
   */
  record BlockTitle(int block, String title, List<Column> columns, Optional<PeriodMark> period)
      implements ListItem {
    public BlockTitle {
      columns = List.copyOf(columns);
    }

    @Override
    public String toString() {
      return "BlockTitle[" + block + "]";
    }
  }

  /**
   * The start of a group.
   *
   * @param rows how many entries the group has
   * @param count that number in words
   * @param total what the group adds up to, if its block adds something up
   * @param column the place, among the columns of the block, of the one that is added up
   * @param day what the group has in common, if that is a day
   */
  record GroupTitle(
      int block,
      String name,
      int rows,
      String count,
      Optional<String> total,
      OptionalInt column,
      Optional<LocalDate> day)
      implements ListItem {
    /** Returns the same title with another text for the number. */
    GroupTitle counting(String text) {
      return new GroupTitle(block, name, rows, text, total, column, day);
    }

    @Override
    public String toString() {
      return "GroupTitle[block=" + block + ", rows=" + rows + "]";
    }
  }

  /**
   * An entry. The same one may be in several groups, so a row is known by its place in the list and
   * not by its entry.
   *
   * @param priority as written in the cookie, without its brackets
   * @param title what is shown of it, in pieces
   * @param tags its own ones, unless the preferences say otherwise
   * @param category nothing when the title of the group already says it, or by the preferences
   * @param dates one of each kind at most
   * @param habit the graph, if the agenda lists the entry as a habit
   * @param cells one for each column of the block
   * @param branch its place in the hierarchy, if the list shows one
   * @param blocked whether it is pale: the task has to wait for another, or for a box
   */
  record EntryRow(
      EntryInfo entry,
      Optional<KeywordMark> keyword,
      Optional<PriorityLabel> priority,
      List<TitleRun> title,
      String plainTitle,
      List<TagMark> tags,
      Optional<String> category,
      List<DateMark> dates,
      Optional<HabitMark> habit,
      List<CellText> cells,
      Optional<Branch> branch,
      boolean blocked)
      implements ListItem {
    public EntryRow {
      title = List.copyOf(title);
      tags = List.copyOf(tags);
      dates = List.copyOf(dates);
      cells = List.copyOf(cells);
    }

    /** Whether another row looks the same, although its entry may be another one. */
    public boolean looksLike(EntryRow other) {
      return plainTitle.equals(other.plainTitle)
          && keyword.equals(other.keyword)
          && priority.equals(other.priority)
          && title.equals(other.title)
          && tags.equals(other.tags)
          && category.equals(other.category)
          && dates.equals(other.dates)
          && habit.equals(other.habit)
          && cells.equals(other.cells)
          && branch.equals(other.branch)
          && blocked == other.blocked;
    }

    /** Returns the same row at another place of the hierarchy, or folded otherwise. */
    EntryRow at(Branch place) {
      return new EntryRow(
          entry,
          keyword,
          priority,
          title,
          plainTitle,
          tags,
          category,
          dates,
          habit,
          cells,
          Optional.of(place),
          blocked);
    }

    public boolean done() {
      return keyword.filter(KeywordMark::done).isPresent();
    }

    /** Returns the date of a kind. */
    public Optional<DateMark> date(DateMark.Kind kind) {
      return dates.stream().filter(date -> date.kind() == kind).findFirst();
    }

    /** Returns what a screen reader says of the row. */
    public String description() {
      return Stream.of(
              keyword.map(KeywordMark::word).stream(),
              priority.map(PriorityLabel::text).stream(),
              Stream.of(plainTitle),
              dates.stream().map(DateMark::description),
              habit.stream().map(HabitMark::description),
              tags.stream().map(TagMark::name),
              category.stream(),
              cells.stream().map(CellText::description),
              branch.stream().map(Branch::description))
          .flatMap(texts -> texts)
          .filter(text -> !text.isEmpty())
          .collect(Collectors.joining(", "));
    }

    @Override
    public String toString() {
      return "EntryRow[" + entry + "]";
    }
  }

  /**
   * Where an entry is in the hierarchy of its file.
   *
   * @param depth how many entries it is in
   * @param context whether the entry is there only because of others in it, which a filter has
   *     found
   * @param description the same in words, for a screen reader
   */
  record Branch(int depth, State state, boolean context, String description) {
    /** Whether the entries in it are in sight. */
    public enum State {
      /** There are none. */
      LEAF,
      CLOSED,
      OPEN
    }
  }

  /** The start of the text of a file before its first entry. */
  record FileText(String title) implements ListItem {}

  /**
   * A line of the text of an entry, or of the file.
   *
   * @param depth that of the entry
   */
  record BodyLine(int depth, List<TitleRun> text) implements ListItem {
    public BodyLine {
      text = List.copyOf(text);
    }

    public String plain() {
      return TitleRuns.plain(text);
    }

    @Override
    public String toString() {
      return "BodyLine[depth=" + depth + "]";
    }
  }

  /**
   * The total of a block.
   *
   * @param notice what the total leaves out; may be empty
   * @param column the place, among the columns of the block, of the one that is added up
   */
  record TotalRow(int block, String label, String value, String notice, OptionalInt column)
      implements ListItem {
    @Override
    public String toString() {
      return "TotalRow[" + block + "]";
    }
  }

  /**
   * An event of the calendar of the system (DEC-040). It is read: it cannot be selected, and no
   * command applies to it.
   *
   * @param time what it has of the day
   * @param calendar the first of those that have it, and how many more there are
   * @param calendars the names of all of them; empty if there is one
   * @param description the whole of it, for a screen reader
   */
  record EventRow(
      SystemEvent event,
      String time,
      String title,
      CalendarsShort calendar,
      String calendars,
      Tint tint,
      String description)
      implements ListItem {
    @Override
    public String toString() {
      return "EventRow[" + event + "]";
    }
  }

  /**
   * A reminder of the system (DEC-052). It is read as an {@link EventRow} is: it cannot be selected
   * nor ticked, and no command applies to it. {@link ReminderRows} makes it.
   *
   * @param time what it has of the day, or its date; may be empty
   * @param lateness since when it is late, where that is why it is there; else empty
   * @param calendar the first of the lists that have it, and how many more there are
   * @param calendars the names of all of them; empty if there is one
   * @param description the whole of it, for a screen reader
   */
  record ReminderRow(
      SystemReminder reminder,
      String time,
      String title,
      String lateness,
      CalendarsShort calendar,
      String calendars,
      Tint tint,
      String description)
      implements ListItem {
    @Override
    public String toString() {
      return "ReminderRow[" + reminder + "]";
    }
  }

  /**
   * The start of a group of {@link ReminderRow}s: a list, or those that are done. {@link
   * ReminderGroups} makes it.
   *
   * @param tint that of the list; nothing for a group of several
   * @param count how many reminders the group has
   * @param description the whole of it, for a screen reader
   */
  record ReminderTitle(
      Optional<Tint> tint, String name, String count, Fold fold, String description)
      implements ListItem {
    /** Whether the reminders of the group are in the list. */
    public enum Fold {
      /** They always are. */
      NONE,
      OPEN,
      CLOSED
    }

    @Override
    public String toString() {
      return "ReminderTitle[" + fold + "]";
    }
  }

  /** Something to say of a block: a mistake in its definition, or that it is empty. */
  record Notice(int block, Kind kind, String text) implements ListItem {
    /** Whether something is wrong. */
    public enum Kind {
      EMPTY,
      PROBLEM
    }
  }

  /**
   * A property shown for each row of a block.
   *
   * @param key the property, which is also a criterion to sort by
   * @param number whether the values are aligned on the right
   */
  record Column(String key, String label, boolean number) {}

  /**
   * The keyword of an entry with its colour.
   *
   * @param key the character that chooses it, of the file or else of the preferences
   */
  record KeywordMark(String word, Tint tint, boolean done, Optional<String> key) {
    @Override
    public String toString() {
      return "KeywordMark[done=" + done + "]";
    }
  }

  /**
   * @param highest whether nothing is more urgent in the file
   */
  record PriorityLabel(String text, boolean highest) {}

  /** A tag with its colour. */
  record TagMark(String name, Tint tint) {
    @Override
    public String toString() {
      return "TagMark[length=" + name.length() + "]";
    }
  }

  /**
   * The value of a property.
   *
   * @param text what the column shows of it; empty if there is none
   * @param full all of it, with a notice if there is one
   * @param description the same with the name of the property, for a screen reader
   * @param invalid whether it does not match the type of the property
   * @param link whether it is an address
   */
  record CellText(
      String text, String full, String description, boolean number, boolean invalid, boolean link) {
    static CellText none(boolean number) {
      return new CellText("", "", "", number, false, false);
    }

    @Override
    public String toString() {
      return "CellText[length=" + text.length() + ", invalid=" + invalid + "]";
    }
  }
}
