package orgami.app.model;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
   */
  record BlockTitle(int block, String title, List<Column> columns) implements ListItem {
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
   */
  record GroupTitle(int block, String name, int rows, String count, Optional<String> total)
      implements ListItem {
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
   * @param tags its own ones
   * @param category nothing when the title of the group already says it
   * @param dates one of each kind at most
   * @param cells one for each column of the block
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
      List<CellText> cells)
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
          && cells.equals(other.cells);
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
              tags.stream().map(TagMark::name),
              category.stream(),
              cells.stream().map(CellText::text))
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
   * The total of a block.
   *
   * @param notice what the total leaves out; may be empty
   */
  record TotalRow(int block, String label, String value, String notice) implements ListItem {
    @Override
    public String toString() {
      return "TotalRow[" + block + "]";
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

  /** The keyword of an entry with its colour. */
  record KeywordMark(String word, Tint tint, boolean done) {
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
   * @param text empty if there is none
   * @param invalid whether it does not match the type of the property
   */
  record CellText(String text, boolean number, boolean invalid) {
    @Override
    public String toString() {
      return "CellText[length=" + text.length() + ", invalid=" + invalid + "]";
    }
  }
}
