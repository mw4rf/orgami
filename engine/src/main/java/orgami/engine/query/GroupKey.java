package orgami.engine.query;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.properties.TypedValue;

/**
 * What the entries of a group have in common. The interface gives it a name: nothing here is a text
 * to show, except {@link Named}.
 */
public sealed interface GroupKey {
  /**
   * The order of groups: days and months in time, numbers by size, words whatever their letter
   * case. What is missing comes last.
   */
  Comparator<GroupKey> ORDER =
      Comparator.comparingInt(GroupKey::rank).thenComparing(GroupKey::compareAlike);

  /** The only group of a list that is not grouped. */
  record Everything() implements GroupKey {}

  record Day(LocalDate date) implements GroupKey {}

  record Month(YearMonth month) implements GroupKey {}

  /**
   * The value of a property. Two spellings of a value are one group: {@code 90} and {@code 1:30}.
   */
  record Value(TypedValue value) implements GroupKey {}

  /** A category, a keyword, a tag, or the value of a property that does not match its type. */
  record Named(String name) implements GroupKey {
    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Named[length=" + name.length() + "]";
    }
  }

  record InFile(Path path) implements GroupKey {}

  /** The entry that directly contains those of the group. */
  record Under(EntryInfo parent) implements GroupKey {}

  /** No day, no keyword, no tag, no parent. */
  record Missing() implements GroupKey {}

  /** Returns the month of a day; any other key as it is. */
  default GroupKey byMonth() {
    return this instanceof Day(LocalDate date) ? new Month(YearMonth.from(date)) : this;
  }

  private int rank() {
    return switch (this) {
      case Everything _ -> 0;
      case Day _ -> 1;
      case Month _ -> 2;
      case Value _ -> 3;
      case Named _ -> 4;
      case InFile _ -> 5;
      case Under _ -> 6;
      case Missing _ -> 7;
    };
  }

  private static int compareAlike(GroupKey one, GroupKey other) {
    return switch (one) {
      case Day(LocalDate date) when other instanceof Day(LocalDate that) -> date.compareTo(that);
      case Month(YearMonth month) when other instanceof Month(YearMonth that) ->
          month.compareTo(that);
      case Value(TypedValue value) when other instanceof Value(TypedValue that) ->
          compareValues(value, that);
      case Named(String name) when other instanceof Named(String that) -> compareWords(name, that);
      case InFile(Path path) when other instanceof InFile(Path that) ->
          path.toString().compareTo(that.toString());
      case Under(EntryInfo parent) when other instanceof Under(EntryInfo that) ->
          Comparator.comparing((EntryInfo entry) -> entry.file().path().toString())
              .thenComparing(entry -> entry.entry().span().start())
              .compare(parent, that);
      default -> 0;
    };
  }

  /** Numbers and durations go by size, everything else by its text, which sorts dates too. */
  private static int compareValues(TypedValue value, TypedValue other) {
    Optional<BigDecimal> quantity = Quantity.of(value);
    Optional<BigDecimal> otherQuantity = Quantity.of(other);
    if (quantity.isPresent() && otherQuantity.isPresent()) {
      return quantity.get().compareTo(otherQuantity.get());
    }
    return quantity.isPresent() || otherQuantity.isPresent()
        ? Boolean.compare(otherQuantity.isPresent(), quantity.isPresent())
        : compareWords(value.format(), other.format());
  }

  private static int compareWords(String word, String other) {
    return String.CASE_INSENSITIVE_ORDER
        .thenComparing(Comparator.<String>naturalOrder())
        .compare(word, other);
  }

  /** Returns the key as the only one of an entry. */
  default List<GroupKey> alone() {
    return List.of(this);
  }
}
