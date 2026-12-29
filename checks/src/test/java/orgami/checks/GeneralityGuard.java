package orgami.checks;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds the names of a sample configuration in production code and resources (DEC-026).
 *
 * <p><b>What is read.</b> Every file below {@code <module>/src/main}, and its path: Java sources,
 * messages, style sheets, and any other text. See {@link Passage}.
 *
 * <p><b>The rule.</b> A name is found where it stands as a whole word, in the same letter case: the
 * characters around it are no letter, digit or underscore. So {@code LENT} is found in {@code
 * "todo:LENT"}, {@code tag-LENT} and {@code Keyword.LENT}, not in {@code SILENT} or {@code
 * LENT_AT}. A property key is also found in capitals, as the engine compares it. This holds in
 * code, literals, messages and comments alike, but for two reviewed exceptions:
 *
 * <ul>
 *   <li>a name that is also Org's vocabulary, or orgami's own, is allowed everywhere;
 *   <li>a name that is also a common word is allowed inside a sentence and in code. It is still
 *       found when it is the whole of a literal or of a message, or follows a colon, as in {@code
 *       "tag:urgent"} and {@code ":urgent:"}: there it is used as a name.
 * </ul>
 *
 * <p><b>Not found:</b> a name of one character, such as a selection key; a name inside a compound
 * Java identifier; a name put together at run time or broken over two lines.
 */
final class GeneralityGuard {
  /** Where a name of a sample may be all the same. */
  enum Where {
    /** It is Org's or orgami's own word. */
    EVERYWHERE,
    /** It is a common word: not as a whole literal or message, and not after a colon. */
    IN_SENTENCES
  }

  /**
   * An exception to the rule.
   *
   * @param reason why the name is not specific to the sample
   */
  record Allowed(String name, Where where, String reason) {}

  /**
   * One appearance of a name. It never shows the text of the file.
   *
   * @param file path below the root, separated by {@code /}
   * @param line line number, or 0 for the path itself
   */
  record Finding(String file, int line, Passage.Kind passage, SampleName name) {
    @Override
    public String toString() {
      return "%s:%d: %s: %s"
          .formatted(file, line, passage.name().toLowerCase(Locale.ROOT), name.label());
    }
  }

  /**
   * @param findings what is not allowed, by file and line
   * @param usedExceptions names of the exceptions without which there would be more findings
   */
  record Report(List<Finding> findings, Set<String> usedExceptions) {}

  private static final String SOURCES = "src/main";
  private static final String WORD = "[\\p{L}\\p{N}_]";

  private final Map<String, SampleName> names;
  private final Pattern anyName;
  private final Map<String, Allowed> allowed;

  /**
   * @param names a name given twice is reported as the first one, so public names come first
   */
  GeneralityGuard(List<SampleName> names, List<Allowed> allowed) {
    this.names = new LinkedHashMap<>();
    for (SampleName name : names) {
      if (name.text().codePointCount(0, name.text().length()) > 1) {
        this.names.putIfAbsent(name.text(), name);
      }
    }
    for (SampleName name : names) {
      if (name.kind().equals("property key") && this.names.containsKey(name.text())) {
        this.names.putIfAbsent(name.text().toUpperCase(Locale.ROOT), name);
      }
    }
    // Looks ahead without consuming, so that a name inside a longer one, such as a title of several
    // words, is found too. The longest name at a place comes first.
    this.anyName =
        Pattern.compile(
            this.names.keySet().stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote)
                .collect(Collectors.joining("|", "(?<!" + WORD + ")(?=(", ")(?!" + WORD + "))")));
    this.allowed = allowed.stream().collect(Collectors.toMap(Allowed::name, Function.identity()));
  }

  /**
   * Scans the production files of some modules.
   *
   * @param modules directories below {@code root}
   * @throws IOException if a module has no such directory, or a file cannot be read
   */
  Report scan(Path root, List<String> modules) throws IOException {
    List<Finding> findings = new ArrayList<>();
    Set<String> used = new HashSet<>();
    for (String module : modules) {
      Path sources = root.resolve(module).resolve(SOURCES);
      for (Path file : files(sources)) {
        scan(root, sources, file, findings, used);
      }
    }
    return new Report(List.copyOf(findings), Set.copyOf(used));
  }

  /**
   * Scans some files that belong to no module, such as the documentation.
   *
   * @param directory a directory below {@code root} that holds them
   * @throws IOException if a file cannot be read
   */
  Report scanFiles(Path root, Path directory, List<Path> files) throws IOException {
    List<Finding> findings = new ArrayList<>();
    Set<String> used = new HashSet<>();
    for (Path file : files) {
      scan(root, directory, file, findings, used);
    }
    return new Report(List.copyOf(findings), Set.copyOf(used));
  }

  private void scan(Path root, Path sources, Path file, List<Finding> findings, Set<String> used)
      throws IOException {
    String path = portable(root.relativize(file));
    // Bytes that are not UTF-8 are replaced: nothing in such a file is skipped.
    String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    for (Passage passage : Passage.of(portable(sources.relativize(file)), content)) {
      for (String text : new TreeSet<>(namesIn(passage, used))) {
        findings.add(new Finding(path, passage.line(), passage.kind(), names.get(text)));
      }
    }
  }

  private List<String> namesIn(Passage passage, Set<String> used) {
    List<String> found = new ArrayList<>();
    anyName
        .matcher(passage.text())
        .results()
        .forEach(match -> {
          String text = match.group(1);
          Allowed exception = allowed.get(text);
          if (exception == null) {
            found.add(text);
          } else if (exception.where() == Where.EVERYWHERE
              || !isUsedAsName(passage, match.start(), text)) {
            used.add(text);
          } else {
            found.add(text);
          }
        });
    return found;
  }

  private static boolean isUsedAsName(Passage passage, int start, String name) {
    return switch (passage.kind()) {
      case VALUE -> passage.text().strip().equals(name) || follows(passage.text(), start, ':');
      case COMMENT -> follows(passage.text(), start, ':');
      case CODE, PATH -> false;
    };
  }

  private static boolean follows(String text, int at, char before) {
    return at > 0 && text.charAt(at - 1) == before;
  }

  private static List<Path> files(Path directory) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      return files.filter(Files::isRegularFile).sorted().toList();
    }
  }

  private static String portable(Path path) {
    return path.toString().replace('\\', '/');
  }
}
