package orgami.app.command;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import javafx.scene.input.KeyCombination;
import orgami.app.model.TypeAhead;

/**
 * A line of the command palette, as things are when the palette opens.
 *
 * @param key the characters that choose it when they are typed alone
 * @param reason why it is not available, if that is known
 */
public record PaletteItem(
    String title,
    Optional<KeyCombination> shortcut,
    Optional<String> key,
    boolean available,
    Optional<String> reason,
    Runnable action) {
  private static final Pattern BETWEEN_WORDS = Pattern.compile("[^\\p{L}\\p{N}]+");

  public static PaletteItem of(Command command) {
    return new PaletteItem(
        command.title(),
        command.shortcut(),
        Optional.empty(),
        !command.disabled().get(),
        command.disabledReason(),
        command::run);
  }

  /** Makes the line of a view. */
  public static PaletteItem ofView(String title, Optional<String> key, Runnable action) {
    return new PaletteItem(title, Optional.empty(), key, true, Optional.empty(), action);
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

  /** Whether what is typed is the key of this item. */
  public boolean isKey(String typed) {
    return key.filter(typed::equals).isPresent();
  }

  /**
   * Returns the items that match what is typed: first the one whose key it is, with its letter
   * case; then, whatever the letter case and the accents, those whose title starts with it, then
   * those with a word that does, those with words that start with each of its words, those that
   * contain it, and those that have its letters in order. Among equals, what is available comes
   * first.
   */
  public static List<PaletteItem> matching(String typed, List<PaletteItem> items) {
    String wanted = plain(typed);
    if (wanted.isEmpty() && items.stream().noneMatch(item -> item.isKey(typed))) {
      return List.copyOf(items);
    }
    record Found(PaletteItem item, int rank) {}
    List<Found> found = new ArrayList<>();
    for (PaletteItem item : items) {
      int rank = rank(wanted, plain(item.title()));
      if (item.isKey(typed)) {
        found.add(new Found(item, -1));
      } else if (rank >= 0) {
        found.add(new Found(item, 2 * rank + (item.available() ? 0 : 1)));
      }
    }
    // The sort is stable.
    return found.stream().sorted(Comparator.comparingInt(Found::rank)).map(Found::item).toList();
  }

  private static int rank(String wanted, String title) {
    if (wanted.isEmpty()) {
      return 0;
    }
    if (title.startsWith(wanted)) {
      return 0;
    }
    if (title.contains(" " + wanted)) {
      return 1;
    }
    if (hasStartsInOrder(title, wanted)) {
      return 2;
    }
    if (title.contains(wanted)) {
      return 3;
    }
    return hasInOrder(title, wanted.replace(" ", "")) ? 4 : -1;
  }

  private static boolean hasStartsInOrder(String title, String wanted) {
    String[] starts = wanted.split(" ");
    int next = 0;
    for (String word : title.split(" ")) {
      if (next < starts.length && word.startsWith(starts[next])) {
        next++;
      }
    }
    return next == starts.length;
  }

  private static boolean hasInOrder(String title, String letters) {
    int next = 0;
    for (int i = 0; i < title.length() && next < letters.length(); i++) {
      if (title.charAt(i) == letters.charAt(next)) {
        next++;
      }
    }
    return next == letters.length();
  }

  /** Words between single spaces: nobody types the apostrophe or the ellipsis of a title. */
  private static String plain(String text) {
    return BETWEEN_WORDS.matcher(TypeAhead.folded(text)).replaceAll(" ").strip();
  }
}
