package orgami.app.command;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javafx.scene.input.KeyCombination;
import orgami.app.model.NameMatch;

/**
 * A line of the command palette, as things are when the palette opens.
 *
 * @param key the characters that choose it when they are typed alone
 * @param place where a file or an entry is
 * @param reason why it is not available, if that is known
 */
public record PaletteItem(
    Kind kind,
    String title,
    Optional<KeyCombination> shortcut,
    Optional<String> key,
    Optional<String> place,
    boolean available,
    Optional<String> reason,
    Runnable action) {
  /** What a line leads to, in the order in which the palette shows them. */
  public enum Kind {
    ACTION,
    VIEW,
    FILE,
    ENTRY
  }

  public static PaletteItem of(Command command) {
    return new PaletteItem(
        Kind.ACTION,
        command.title(),
        command.shortcut(),
        Optional.empty(),
        Optional.empty(),
        !command.disabled().get(),
        command.disabledReason(),
        command::run);
  }

  /** Makes the line of a view. */
  public static PaletteItem ofView(String title, Optional<String> key, Runnable action) {
    return new PaletteItem(
        Kind.VIEW, title, Optional.empty(), key, Optional.empty(), true, Optional.empty(), action);
  }

  /**
   * Makes the line of a file or an entry.
   *
   * @param place empty if there is nothing to add to the name
   */
  public static PaletteItem ofName(Kind kind, String name, String place, Runnable action) {
    return new PaletteItem(
        kind,
        name,
        Optional.empty(),
        Optional.empty(),
        Optional.of(place).filter(text -> !text.isEmpty()),
        true,
        Optional.empty(),
        action);
  }

  /** Makes the line that says how many others there are: it leads nowhere. */
  public static PaletteItem ofMore(Kind kind, String text) {
    return new PaletteItem(
        kind,
        text,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        false,
        Optional.empty(),
        () -> {});
  }

  /** Whether it is a file or an entry, or tells of more of them. */
  public boolean isName() {
    return kind == Kind.FILE || kind == Kind.ENTRY;
  }

  /** What is shown beside the title: the shortcut, or the key to type here. */
  public String keys() {
    return shortcut.map(KeyCombination::getDisplayText).or(() -> key).orElse("");
  }

  /** Returns the items whose key starts with what is typed, the one that it is first. */
  public static List<PaletteItem> withKey(String typed, List<PaletteItem> items) {
    if (typed.isEmpty()) {
      return List.copyOf(items);
    }
    return items.stream()
        .filter(item -> item.key().filter(key -> key.startsWith(typed)).isPresent())
        .sorted(Comparator.comparing(item -> !item.isKey(typed)))
        .toList();
  }

  /** Whether what is typed is the key, or is in the title as more than letters in order. */
  public boolean isClose(String typed) {
    int rank = new NameMatch(typed).rank(NameMatch.plain(title));
    return isKey(typed) || rank != NameMatch.NONE && rank != NameMatch.LOOSE;
  }

  /** Whether what is typed is the key of this item. */
  public boolean isKey(String typed) {
    return key.filter(typed::equals).isPresent();
  }

  /**
   * Returns the items that match what is typed: first the one whose key it is, with its letter
   * case; then the actions, then the views, each in the order of {@link NameMatch#rank}. Among
   * equals, what is available comes first.
   */
  public static List<PaletteItem> matching(String typed, List<PaletteItem> items) {
    NameMatch match = new NameMatch(typed);
    if (match.length() == 0 && items.stream().noneMatch(item -> item.isKey(typed))) {
      return List.copyOf(items);
    }
    record Found(PaletteItem item, int kind, int rank) {}
    List<Found> found = new ArrayList<>();
    for (PaletteItem item : items) {
      int rank = match.rank(NameMatch.plain(item.title()));
      if (item.isKey(typed)) {
        found.add(new Found(item, -1, 0));
      } else if (rank != NameMatch.NONE) {
        found.add(new Found(item, item.kind().ordinal(), 2 * rank + (item.available() ? 0 : 1)));
      }
    }
    // The sort is stable.
    return found.stream()
        .sorted(Comparator.comparingInt(Found::kind).thenComparingInt(Found::rank))
        .map(Found::item)
        .toList();
  }

  /** Describes the kind only: names come from the files (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PaletteItem[kind=" + kind + "]";
  }
}
