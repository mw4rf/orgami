package orgami.engine.sync;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.store.JournaledWrite;

/**
 * What a commit has, in counts: {@code 3 states, 1 capture, 2 notes edited}. It stands for {@code
 * {summary}} in the message of a commit and goes to a remote with it. So it is made of numbers and
 * of the words below, in English, and of nothing else: no name of a file, no text, not even the
 * name of an operation.
 */
public final class CommitSummary {
  /** What is said when nothing is known. */
  static final String UNKNOWN = "update";

  private static final String ELSEWHERE = " changed elsewhere";

  private CommitSummary() {}

  /** What an operation counts as, in the order in which it is said. */
  private enum Kind {
    STATE("state", "states"),
    DATE("date", "dates"),
    CAPTURE("capture", "captures"),
    REFILE("refile", "refiles"),
    ARCHIVE("archived", "archived"),
    TAGS("tag change", "tag changes"),
    PROPERTIES("property change", "property changes"),
    CLOCK("clock", "clocks"),
    /** Counts files, not writes: a text that is written in place is saved many times. */
    EDITED("note edited", "notes edited"),
    RESTORED("restored", "restored"),
    FILES("file operation", "file operations"),
    OTHER("other change", "other changes");

    private final String one;
    private final String several;

    Kind(String one, String several) {
      this.one = one;
      this.several = several;
    }

    static Kind of(String operation) {
      return switch (operation) {
        case "set-state", "set-state-with-properties" -> STATE;
        case "set-planning-date", "remove-planning-date", "set-warning", "move-timestamp" -> DATE;
        case "capture-entry" -> CAPTURE;
        case "refile-entry", "refile-add", "refile-remove" -> REFILE;
        case "archive-in-file", "archive-to-sibling", "archive-add", "archive-remove" -> ARCHIVE;
        case "set-tags", "rename-tag", "remove-tag", "toggle-archive-tag" -> TAGS;
        case "set-property", "delete-property", "ensure-id", "ensure-ids" -> PROPERTIES;
        case "clock-in", "clock-out", "clock-cancel" -> CLOCK;
        case "edit-body",
            "set-title",
            "insert-heading",
            "add-note",
            "toggle-checkbox",
            "create-period",
            "change-paths" ->
            EDITED;
        case "restore-backup",
            "restore-version",
            "restore-entry",
            "restore-file",
            "restore-deleted-file",
            "restore-folder" ->
            RESTORED;
        case "create-file",
            "create-day",
            "create-folder",
            "rename-file",
            "rename-folder",
            "move-file",
            "move-folder",
            "trash-file",
            "trash-folder" ->
            FILES;
        default -> OTHER;
      };
    }

    String counted(int count) {
      return count + " " + (count == 1 ? one : several);
    }
  }

  /**
   * Sums up a commit. A write counts if one of the files of the commit has it: one that was undone
   * since, or that is in the commit before, does not. The two writes of a pair count as one. A file
   * without any write of orgami is one that was changed elsewhere.
   *
   * @param writes those since the commit before, in their order
   * @param changed the files that the commit changes, adds or removes, links resolved
   */
  public static String of(List<JournaledWrite> writes, Collection<Path> changed) {
    Set<Path> files = new HashSet<>();
    changed.forEach(file -> files.add(composed(file)));
    Set<Path> followed = new HashSet<>(files);
    Set<Path> elsewhere = new HashSet<>(files);
    // What is counted, by what tells one from another.
    Map<Kind, Set<Object>> counted = new EnumMap<>(Kind.class);
    // From the last one: a file had its former name in the writes before it got the present one.
    for (JournaledWrite write : writes.reversed()) {
      Path file = composed(write.file());
      List<Path> places =
          Stream.concat(Stream.of(file), write.movedTo().map(CommitSummary::composed).stream())
              .toList();
      if (places.stream().noneMatch(place -> isAmong(place, followed))) {
        continue;
      }
      if (write.movedTo().isPresent()) {
        followed.add(file);
      }
      elsewhere.removeIf(one -> places.stream().anyMatch(one::startsWith));
      Kind kind = Kind.of(write.operation());
      Object identity =
          kind == Kind.EDITED ? file : write.pair().map(Object.class::cast).orElseGet(Object::new);
      counted.computeIfAbsent(kind, _ -> new HashSet<>()).add(identity);
    }
    List<String> parts = new ArrayList<>();
    counted.forEach((kind, them) -> parts.add(kind.counted(them.size())));
    if (!elsewhere.isEmpty()) {
      parts.add(elsewhere.size() + ELSEWHERE);
    }
    return parts.isEmpty() ? UNKNOWN : String.join(", ", parts);
  }

  /**
   * A regular expression for all that {@link #of} may say, whatever the writes. It takes the parts
   * in any order: an earlier orgami may have had another one.
   */
  static String expression() {
    Stream<String> words =
        Stream.of(Kind.values()).flatMap(kind -> Stream.of(" " + kind.one, " " + kind.several));
    String part =
        Stream.concat(words, Stream.of(ELSEWHERE))
            .distinct()
            .map(Pattern::quote)
            .collect(Collectors.joining("|", "[0-9]+(?:", ")"));
    return "(?:" + Pattern.quote(UNKNOWN) + "|" + part + "(?:, " + part + ")*)";
  }

  /** Whether a place is one of these, a folder around one of them, or in a folder among them. */
  private static boolean isAmong(Path place, Set<Path> followed) {
    return followed.stream().anyMatch(one -> one.startsWith(place) || place.startsWith(one));
  }

  /** On macOS git composes the letters of a name that the disk may have decomposed. */
  private static Path composed(Path path) {
    return Path.of(Normalizer.normalize(path.toString(), Normalizer.Form.NFC));
  }
}
