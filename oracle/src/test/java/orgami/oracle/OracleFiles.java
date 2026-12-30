package orgami.oracle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Location of the oracle directory, given by the build. */
final class OracleFiles {
  private static final String PROPERTY = "orgami.oracle.directory";

  /** Directory of the syntax family, which holds no {@link OracleCase}. */
  static final String SYNTAX = "cases/syntax";

  /** Directory of the agenda family, which holds no {@link OracleCase} either. */
  static final String AGENDA = "cases/agenda";

  /** Directory of the links family, which holds no {@link OracleCase} either. */
  static final String LINKS = "cases/links";

  /** Directory of the tasks family, which holds no {@link OracleCase} either. */
  static final String TASKS = "cases/tasks";

  /** Directory of the attachments family, which holds no {@link OracleCase} either. */
  static final String ATTACHMENTS = "cases/attachments";

  /** Directory of the groups family, which holds no {@link OracleCase} either. */
  static final String GROUPS = "cases/groups";

  private OracleFiles() {}

  static Path directory() {
    String value = System.getProperty(PROPERTY);
    if (value == null) {
      throw new IllegalStateException(PROPERTY + " is not set; run the tests with ./og");
    }
    return Path.of(value);
  }

  static List<OracleCase> cases() throws IOException {
    List<Path> families =
        Stream.of(SYNTAX, AGENDA, LINKS, TASKS, ATTACHMENTS, GROUPS)
            .map(directory()::resolve)
            .toList();
    try (Stream<Path> entries = Files.list(directory().resolve("cases"))) {
      return entries
          .filter(Files::isDirectory)
          .filter(entry -> !families.contains(entry))
          .sorted()
          .map(OracleCase::new)
          .toList();
    }
  }
}
