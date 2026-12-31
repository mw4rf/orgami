package orgami.engine.git;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the answer of {@code git blame --incremental}. */
final class BlameReader {
  /** The commit, the first line there, the first line here, how many. */
  private static final Pattern GROUP =
      Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64}) [0-9]+ ([0-9]{1,9}) ([0-9]{1,9})");

  private static final String TIME = "author-time ";

  private record Group(String commit, int count) {}

  private BlameReader() {}

  /** Returns the age of every line of the file, in order. */
  static List<LineAge> parse(byte[] output) throws GitException {
    // Only the digits and the names of the fields are looked at.
    String[] lines = new String(output, StandardCharsets.UTF_8).split("\n");
    // The groups come in no order; the time of a commit is said with the first one only.
    TreeMap<Integer, Group> groups = new TreeMap<>();
    Map<String, Instant> times = new HashMap<>();
    int at = 0;
    while (at < lines.length && !lines[at].isEmpty()) {
      Matcher matcher = GROUP.matcher(lines[at]);
      if (!matcher.matches()) {
        throw unreadable();
      }
      Group group = new Group(matcher.group(1), Integer.parseInt(matcher.group(3)));
      groups.put(Integer.parseInt(matcher.group(2)), group);
      // "filename" ends a group. An author or a subject follows the name of its own field.
      for (at++; at < lines.length && !lines[at].startsWith("filename "); at++) {
        if (lines[at].startsWith(TIME)) {
          times.put(group.commit(), LogReader.instant(lines[at].substring(TIME.length())));
        }
      }
      if (at == lines.length) {
        throw unreadable();
      }
      at++;
    }
    int next = 1;
    LineAge[] ages = new LineAge[groups.values().stream().mapToInt(Group::count).sum()];
    for (Map.Entry<Integer, Group> entry : groups.entrySet()) {
      Group group = entry.getValue();
      Instant time = times.get(group.commit());
      if (entry.getKey() != next || time == null) {
        throw unreadable();
      }
      Arrays.fill(ages, next - 1, next - 1 + group.count(), new LineAge(group.commit(), time));
      next += group.count();
    }
    return List.of(ages);
  }

  private static GitException unreadable() {
    return new GitException(GitException.Kind.UNREADABLE_ANSWER);
  }
}
