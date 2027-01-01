package orgami.engine.settings.file;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Where paths are when folders are elsewhere. All of it is text: the paths may be those of another
 * system. Both {@code /} and {@code \} separate names, and the letter case counts.
 */
final class Rebasing {
  /** A folder and its new place, without a separator at their ends. */
  private record Move(String from, String to) {}

  /** The longest folder first: it is the one that is meant when one is under another. */
  private final List<Move> moves;

  private final String home;

  /**
   * @param folders the new place of each folder, which is a whole path
   * @param home the home directory here; a place at or under it is written with {@code ~}
   */
  Rebasing(Map<String, String> folders, String home) {
    this.home = trimmed(home);
    this.moves =
        folders.entrySet().stream()
            .map(one -> new Move(trimmed(one.getKey()), trimmed(one.getValue())))
            .sorted(Comparator.comparingInt((Move move) -> move.from().length()).reversed())
            .toList();
  }

  /**
   * Returns the new path of what is one of the folders or under it, with one kind of separator
   * behind the new place; nothing for any other path.
   */
  Optional<String> follow(String path) {
    return moves.stream()
        .filter(move -> isIn(path, move.from()))
        .findFirst()
        .map(move -> joined(move.to(), path.substring(move.from().length())));
  }

  private String joined(String folder, String rest) {
    if (isIn(folder, home) && !folder.startsWith("~")) {
      return "~" + separated(folder.substring(home.length()) + rest, '/');
    }
    char separator = folder.indexOf('\\') >= 0 || folder.matches("[A-Za-z]:.*") ? '\\' : '/';
    String joined = folder + separated(rest, separator);
    // The top of a disk is nothing without its separator.
    return joined.isEmpty() || joined.matches("[A-Za-z]:") ? joined + separator : joined;
  }

  private static String separated(String path, char separator) {
    return path.replace('/', separator).replace('\\', separator);
  }

  private static boolean isIn(String path, String folder) {
    return path.startsWith(folder)
        && (path.length() == folder.length() || isSeparator(path.charAt(folder.length())));
  }

  /** Tells whether two texts are one folder. */
  static boolean isSame(String one, String other) {
    return trimmed(one).equals(trimmed(other));
  }

  private static String trimmed(String path) {
    int end = path.length();
    while (end > 0 && isSeparator(path.charAt(end - 1))) {
      end--;
    }
    return path.substring(0, end);
  }

  private static boolean isSeparator(char c) {
    return c == '/' || c == '\\';
  }

  @Override
  public String toString() {
    return "Rebasing[" + moves.size() + "]";
  }
}
