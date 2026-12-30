package orgami.app.testing;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;
import orgami.app.platform.OperatingSystem;

/**
 * The findings of {@link AccessibilityAudit} that are known and wait for their correction, in the
 * files next to the resource {@code accessibility/names.txt}: sorted lines without any text of a
 * file. A test fails on a finding that is not there. One that is corrected fails nothing: take its
 * line away then.
 *
 * <p>Every run writes what it finds in {@code app/build/accessibility}. To record a baseline again,
 * put the lines of all the files of a kind together, sorted and once each.
 */
public final class AccessibilityBaseline {
  private static final Path DIRECTORY = Path.of("build", "accessibility");

  private AccessibilityBaseline() {}

  /**
   * Writes the findings of a test, and fails if some are new.
   *
   * @param test what was looked at, for the names of the files
   */
  public static void check(String test, AccessibilityAudit audit) {
    List<String> news =
        Stream.of(
                news("names", test, audit.names()),
                news("keys", test, audit.keys()),
                news("sizes", test, audit.sizes()),
                news("contrast", test, audit.contrast()))
            .flatMap(List::stream)
            .toList();
    if (!news.isEmpty()) {
      throw new AssertionError("New findings:\n" + String.join("\n", news));
    }
  }

  /**
   * The sizes and the contrasts were recorded with the fonts of macOS; those of another system draw
   * other ones. There they are only written in the files.
   */
  private static boolean isRecordedHere(String kind) {
    return OperatingSystem.current() == OperatingSystem.MACOS
        || !Set.of("sizes", "contrast").contains(kind);
  }

  private static List<String> news(String kind, String test, SortedSet<String> findings) {
    try {
      Files.createDirectories(DIRECTORY);
      Files.write(DIRECTORY.resolve(kind + "-" + test + ".txt"), findings);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (!isRecordedHere(kind)) {
      return List.of();
    }
    SortedSet<String> known = read(kind);
    return findings.stream().filter(finding -> !isKnown(finding, known)).toList();
  }

  private static boolean isKnown(String finding, SortedSet<String> known) {
    if (known.contains(finding)) {
      return true;
    }
    Optional<Double> ratio = ratio(finding);
    return ratio.isPresent()
        && known.stream()
            .filter(line -> what(line).equals(what(finding)))
            .flatMap(line -> ratio(line).stream())
            // Fonts are drawn a little differently from one machine to another.
            .anyMatch(before -> ratio.get() >= before - AccessibilityAudit.TOLERANCE);
  }

  /** Finds the contrast that ends a line, as in {@code 3.91:1}. */
  private static Optional<Double> ratio(String finding) {
    String last = finding.substring(finding.lastIndexOf(' ') + 1);
    return last.endsWith(":1")
        ? Optional.of(Double.valueOf(last.substring(0, last.length() - 2)))
        : Optional.empty();
  }

  private static String what(String finding) {
    return finding.substring(0, finding.lastIndexOf(' ') + 1);
  }

  private static SortedSet<String> read(String kind) {
    String name = "/orgami/app/accessibility/" + kind + ".txt";
    try (InputStream stream = AccessibilityBaseline.class.getResourceAsStream(name)) {
      if (stream == null) {
        throw new IllegalArgumentException("Missing resource " + name);
      }
      return new TreeSet<>(
          new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
