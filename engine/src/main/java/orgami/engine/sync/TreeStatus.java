package orgami.engine.sync;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The answer of {@code git status --porcelain=v2 --branch -z}.
 *
 * @param commit the one checked out; none before the first commit
 * @param branch none if a commit is checked out instead of a branch
 * @param ahead how many commits the upstream branch does not have, if that is known
 * @param behind how many commits it has that are not here, if that is known
 */
record TreeStatus(
    Optional<String> commit,
    Optional<String> branch,
    boolean hasUpstream,
    OptionalInt ahead,
    OptionalInt behind,
    List<Entry> entries) {

  /**
   * A path that is not as in the last commit, or not known to git.
   *
   * @param path relative to the top directory, with {@code /}
   * @param line all that git says of it, to compare two answers
   */
  record Entry(Kind kind, String path, String line) {}

  enum Kind {
    /** The working tree has a change that the index does not have: there is something to add. */
    UNSTAGED,
    /** The index has the whole change. */
    STAGED,
    /** In conflict. */
    UNMERGED
  }

  TreeStatus {
    entries = List.copyOf(entries);
  }

  List<Entry> unmerged() {
    return entries.stream().filter(entry -> entry.kind() == Kind.UNMERGED).toList();
  }

  static TreeStatus parse(List<String> lines) throws GitFailure {
    Optional<String> commit = Optional.empty();
    Optional<String> branch = Optional.empty();
    boolean upstream = false;
    OptionalInt ahead = OptionalInt.empty();
    OptionalInt behind = OptionalInt.empty();
    List<Entry> entries = new ArrayList<>();
    for (Iterator<String> rest = lines.iterator(); rest.hasNext(); ) {
      String line = rest.next();
      switch (line.isEmpty() ? ' ' : line.charAt(0)) {
        case '#' -> {
          String[] words = line.split(" ", 3);
          String value = words.length == 3 ? words[2] : "";
          switch (words[1]) {
            case "branch.oid" -> commit = Optional.of(value).filter(id -> !id.startsWith("("));
            case "branch.head" -> branch = Optional.of(value).filter(b -> !b.equals("(detached)"));
            case "branch.upstream" -> upstream = true;
            case "branch.ab" -> {
              ahead = count(value, 0);
              behind = count(value, 1);
            }
            default -> {}
          }
        }
        case '1' -> entries.add(changed(line, 8));
        case '2' -> {
          // Not asked for (--no-renames); the former name follows.
          entries.add(changed(line, 9));
          if (rest.hasNext()) {
            rest.next();
          }
        }
        case 'u' -> entries.add(new Entry(Kind.UNMERGED, path(line, 10), line));
        case '?' -> entries.add(new Entry(Kind.UNSTAGED, path(line, 1), line));
        default -> throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
      }
    }
    return new TreeStatus(commit, branch, upstream, ahead, behind, entries);
  }

  private static Entry changed(String line, int fields) throws GitFailure {
    String path = path(line, fields);
    // "1 XY …": Y is the working tree, "." without change.
    return new Entry(line.charAt(3) == '.' ? Kind.STAGED : Kind.UNSTAGED, path, line);
  }

  /** The path is all that follows the fields: it may have spaces. */
  private static String path(String line, int fields) throws GitFailure {
    String[] parts = line.split(" ", fields + 1);
    if (parts.length != fields + 1) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    return parts[fields];
  }

  /** Reads one of the two numbers of {@code +2 -1}. */
  private static OptionalInt count(String value, int place) throws GitFailure {
    try {
      return OptionalInt.of(Math.abs(Integer.parseInt(value.split(" ", 2)[place])));
    } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
  }
}
