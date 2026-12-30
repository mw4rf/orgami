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
import orgami.app.session.FilesOnDisk;

/** The order of the notes or of the files of the sidebar. Their folders are before them. */
public enum SidebarOrder {
  TITLE("title"),
  TITLE_DESCENDING("title-descending"),
  /** The one that changed last at the end. */
  CHANGED("changed"),
  CHANGED_DESCENDING("changed-descending"),
  /** By the name of the file, whatever its title; the two are one where files have no title. */
  NAME("name"),
  NAME_DESCENDING("name-descending"),
  /** The one that was made last at the end. */
  MADE("made"),
  MADE_DESCENDING("made-descending");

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

  /** Returns which times of the files it needs, if any. */
  public Optional<FilesOnDisk.Time> time() {
    return switch (this) {
      case TITLE, TITLE_DESCENDING, NAME, NAME_DESCENDING -> Optional.empty();
      case CHANGED, CHANGED_DESCENDING -> Optional.of(FilesOnDisk.Time.CHANGED);
      case MADE, MADE_DESCENDING -> Optional.of(FilesOnDisk.Time.MADE);
    };
  }

  /**
   * Returns files in this order. Those with the same time or name are in the order of their titles;
   * one without a time is the oldest.
   *
   * @param byTitle the files in the order of their titles, then of their paths
   */
  <T> List<T> files(List<T> byTitle, Function<T, Path> path, FilesOnDisk disk) {
    Map<Path, Instant> times = time().map(disk::times).orElse(Map.of());
    Comparator<T> byTime =
        Comparator.comparing(file -> times.getOrDefault(path.apply(file), Instant.MIN));
    Comparator<T> byName =
        Comparator.comparing(file -> SidebarModel.name(path.apply(file)), SidebarModel.BY_NAME);
    // A sort keeps the order of what is equal.
    return switch (this) {
      case TITLE, TITLE_DESCENDING -> folders(byTitle);
      case NAME -> byTitle.stream().sorted(byName).toList();
      case NAME_DESCENDING -> byTitle.stream().sorted(byName.reversed()).toList();
      case CHANGED, MADE -> byTitle.stream().sorted(byTime).toList();
      case CHANGED_DESCENDING, MADE_DESCENDING ->
          byTitle.stream().sorted(byTime.reversed()).toList();
    };
  }

  /** Returns folders in this order: they have a name only. */
  <T> List<T> folders(List<T> byName) {
    return this == TITLE_DESCENDING || this == NAME_DESCENDING
        ? new ArrayList<>(byName).reversed()
        : byName;
  }
}
