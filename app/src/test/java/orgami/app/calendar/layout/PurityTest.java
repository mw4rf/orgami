package orgami.app.calendar.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The layout is plain computation: it knows neither JavaFX nor files, locale or clock. */
class PurityTest {
  @Test
  void theLayoutUsesOnlyTimesAndCollections() throws IOException {
    List<Path> sources;
    try (Stream<Path> files = Files.walk(Path.of("src/main/java/orgami/app/calendar/layout"))) {
      sources = files.filter(file -> file.toString().endsWith(".java")).toList();
    }
    assertFalse(sources.isEmpty());

    for (Path source : sources) {
      String code = Files.readString(source);
      assertFalse(code.contains("javafx."), source::toString);
      assertFalse(code.contains("java.util.Locale"), source::toString);
      assertFalse(code.contains(".now("), source::toString);
      List<String> foreign =
          code.lines()
              .filter(line -> line.startsWith("import "))
              .filter(line -> !line.matches("import java\\.(time|util)\\..*"))
              .toList();
      assertEquals(List.of(), foreign, source::toString);
    }
  }
}
