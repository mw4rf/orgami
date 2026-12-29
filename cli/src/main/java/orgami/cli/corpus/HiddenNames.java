package orgami.cli.corpus;

import java.util.HashSet;
import java.util.Set;

/**
 * Names found in files that must not be printed: how many times there was one, and how many
 * different ones there were. There is no way to get them back.
 */
final class HiddenNames {
  private final Set<String> names = new HashSet<>();
  private long occurrences;

  void add(String name) {
    names.add(name);
    occurrences++;
  }

  long occurrences() {
    return occurrences;
  }

  int distinct() {
    return names.size();
  }
}
