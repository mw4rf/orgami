package orgami.engine.query;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import orgami.engine.index.EntryInfo;

/**
 * What the entries of a group have in common. The interface gives it a name: nothing here is a text
 * to show, except {@link Named}.
 */
public sealed interface GroupKey {
  /** The order of groups: days, words whatever their letter case, files; what is missing last. */
  Comparator<GroupKey> ORDER =
      Comparator.comparingInt(GroupKey::rank).thenComparing(GroupKey::compareAlike);

  /** The only group of a list that is not grouped. */
  record Everything() implements GroupKey {}

  record Day(LocalDate date) implements GroupKey {}

  /** A category, a keyword or a tag. */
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

  private int rank() {
    return switch (this) {
      case Everything _ -> 0;
      case Day _ -> 1;
      case Named _ -> 2;
      case InFile _ -> 3;
      case Under _ -> 4;
      case Missing _ -> 5;
    };
  }

  private static int compareAlike(GroupKey one, GroupKey other) {
    return switch (one) {
      case Day(LocalDate date) when other instanceof Day(LocalDate that) -> date.compareTo(that);
      case Named(String name) when other instanceof Named(String that) ->
          String.CASE_INSENSITIVE_ORDER
              .thenComparing(Comparator.<String>naturalOrder())
              .compare(name, that);
      case InFile(Path path) when other instanceof InFile(Path that) ->
          path.toString().compareTo(that.toString());
      case Under(EntryInfo parent) when other instanceof Under(EntryInfo that) ->
          Comparator.comparing((EntryInfo entry) -> entry.file().path().toString())
              .thenComparing(entry -> entry.entry().span().start())
              .compare(parent, that);
      default -> 0;
    };
  }

  /** Returns the key as the only one of an entry. */
  default List<GroupKey> alone() {
    return List.of(this);
  }
}
