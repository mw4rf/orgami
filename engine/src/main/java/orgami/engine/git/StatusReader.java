package orgami.engine.git;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The answer of {@code git status --porcelain=v2 --branch -z}.
 *
 * @param files what differs from the last commit, by its path from the top
 */
record StatusReader(
    Optional<String> head,
    Optional<String> branch,
    Optional<String> upstream,
    OptionalInt ahead,
    OptionalInt behind,
    Map<String, Uncommitted> files) {

  static StatusReader parse(List<String> fields) throws GitException {
    Optional<String> head = Optional.empty();
    Optional<String> branch = Optional.empty();
    Optional<String> upstream = Optional.empty();
    OptionalInt ahead = OptionalInt.empty();
    OptionalInt behind = OptionalInt.empty();
    Map<String, Uncommitted> files = new HashMap<>();
    for (Iterator<String> rest = fields.iterator(); rest.hasNext(); ) {
      String field = rest.next();
      switch (field.isEmpty() ? ' ' : field.charAt(0)) {
        case '#' -> {
          String[] words = field.split(" ", 3);
          if (words.length < 3) {
            throw unreadable();
          }
          String value = words[2];
          switch (words[1]) {
            case "branch.oid" -> head = Optional.of(value).filter(id -> !id.startsWith("("));
            case "branch.head" -> branch = Optional.of(value).filter(b -> !b.equals("(detached)"));
            case "branch.upstream" -> upstream = Optional.of(value);
            case "branch.ab" -> {
              String[] counts = value.split(" ");
              if (counts.length != 2) {
                throw unreadable();
              }
              ahead = count(counts[0]);
              behind = count(counts[1]);
            }
            default -> {}
          }
        }
        case '1' -> changed(files, field, 8);
        case '2' -> {
          // Not asked for (--no-renames); the former name follows.
          changed(files, field, 9);
          if (rest.hasNext()) {
            rest.next();
          }
        }
        case 'u' -> files.put(path(field, 10), Uncommitted.CONFLICT);
        case '?' ->
            // Taken out of the index, but still there: the last commit has it.
            files.merge(path(field, 1), Uncommitted.NEW, (_, _) -> Uncommitted.MODIFIED);
        default -> throw unreadable();
      }
    }
    return new StatusReader(head, branch, upstream, ahead, behind, files);
  }

  private static void changed(Map<String, Uncommitted> files, String field, int before)
      throws GitException {
    String path = path(field, before);
    // "1 XY …": X is the index against the commit, Y the file against the index.
    char index = field.charAt(2);
    char file = field.charAt(3);
    boolean isNew = index == 'A' || file == 'A';
    boolean isGone = file == 'D' || (index == 'D' && file == '.');
    if (!isNew) {
      files.put(path, isGone ? Uncommitted.DELETED : Uncommitted.MODIFIED);
    } else if (!isGone) {
      files.put(path, Uncommitted.NEW);
    }
  }

  /** The path is all that follows the words: it may have spaces. */
  private static String path(String field, int words) throws GitException {
    String[] parts = field.split(" ", words + 1);
    if (parts.length != words + 1 || (words > 1 && parts[1].length() < 2)) {
      throw unreadable();
    }
    return parts[words];
  }

  /** Reads {@code +2} or {@code -1}. */
  private static OptionalInt count(String text) throws GitException {
    try {
      return OptionalInt.of(Math.abs(Integer.parseInt(text)));
    } catch (NumberFormatException e) {
      throw unreadable();
    }
  }

  private static GitException unreadable() {
    return new GitException(GitException.Kind.UNREADABLE_ANSWER);
  }
}
