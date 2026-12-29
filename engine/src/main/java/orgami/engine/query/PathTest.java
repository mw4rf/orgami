package orgami.engine.query;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares the path of a file with that of a filter, name by name and whatever the letter case: see
 * {@link Query.InFile}.
 */
final class PathTest {
  private final List<String> names;
  private final boolean directory;

  PathTest(String filter) {
    this.names =
        List.of(filter.split("/")).stream()
            .filter(name -> !name.isEmpty())
            .map(PathTest::fold)
            .toList();
    this.directory = filter.endsWith("/");
  }

  boolean matches(Path path) {
    List<String> found = new ArrayList<>();
    for (Path name : path) {
      found.add(fold(name.toString()));
    }
    if (!directory) {
      return matchesAt(found, found.size() - names.size());
    }
    for (int at = 0; at + names.size() < found.size(); at++) {
      if (matchesAt(found, at)) {
        return true;
      }
    }
    return false;
  }

  private boolean matchesAt(List<String> found, int start) {
    if (start < 0 || names.isEmpty()) {
      return false;
    }
    for (int i = 0; i < names.size(); i++) {
      String name = found.get(start + i);
      boolean file = start + i == found.size() - 1;
      if (!matches(names.get(i), name)
          && !(file && matches(names.get(i), withoutExtension(name)))) {
        return false;
      }
    }
    return true;
  }

  private static String withoutExtension(String name) {
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  /** Each star takes as little as it can, which is enough as nothing else is variable. */
  private static boolean matches(String pattern, String name) {
    int star = -1;
    int resume = 0;
    int p = 0;
    int n = 0;
    while (n < name.length()) {
      if (p < pattern.length() && pattern.charAt(p) == '*') {
        star = p++;
        resume = n;
      } else if (p < pattern.length() && pattern.charAt(p) == name.charAt(n)) {
        p++;
        n++;
      } else if (star >= 0) {
        p = star + 1;
        n = ++resume;
      } else {
        return false;
      }
    }
    while (p < pattern.length() && pattern.charAt(p) == '*') {
      p++;
    }
    return p == pattern.length();
  }

  private static String fold(String name) {
    return name.toLowerCase(Locale.ROOT);
  }
}
