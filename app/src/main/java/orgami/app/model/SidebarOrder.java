package orgami.app.model;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/** The order of the notes or of the files of the sidebar. Their folders are before them. */
public enum SidebarOrder {
  TITLE("title"),
  TITLE_DESCENDING("title-descending"),
  /** The one that changed last at the end. */
  CHANGED("changed"),
  CHANGED_DESCENDING("changed-descending");

  private final String word;

  SidebarOrder(String word) {
    this.word = word;
  }

  /** Returns the name by which the state of the window has it. */
  public String word() {
    return word;
  }

  /** Returns the order of a name, if there is one. */
  public static Optional<SidebarOrder> of(String word) {
    return Stream.of(values()).filter(order -> order.word.equals(word)).findFirst();
  }

  /** Whether it needs the times of the files. */
  public boolean isByTime() {
    return this == CHANGED || this == CHANGED_DESCENDING;
  }

  /**
   * Returns files in this order. Those with the same time are in the order of their titles; one
   * without a time is the oldest.
   *
   * @param byTitle the files in the order of their titles, then of their paths
   */
  <T> List<T> files(List<T> byTitle, Function<T, Path> path, Map<Path, Instant> changed) {
    Comparator<T> byTime =
        Comparator.comparing(file -> changed.getOrDefault(path.apply(file), Instant.MIN));
    // A sort keeps the order of what is equal.
    return switch (this) {
      case TITLE, TITLE_DESCENDING -> folders(byTitle);
      case CHANGED -> byTitle.stream().sorted(byTime).toList();
      case CHANGED_DESCENDING -> byTitle.stream().sorted(byTime.reversed()).toList();
    };
  }

  /** Returns folders in this order: they have a name only. */
  <T> List<T> folders(List<T> byName) {
    return this == TITLE_DESCENDING ? new ArrayList<>(byName).reversed() : byName;
  }
}
