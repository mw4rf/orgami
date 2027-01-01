package orgami.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();

  @Test
  void corpusRunsTheReport(@TempDir Path directory) {
    assertEquals(0, run("corpus", directory.toString()));
    assertTrue(out.toString(StandardCharsets.UTF_8).startsWith("Files" + System.lineSeparator()));
  }

  @Test
  void anythingElseIsRefused() {
    assertEquals(2, run());
    assertEquals(2, run("write"));
    assertEquals("", out.toString(StandardCharsets.UTF_8));
    String help = err.toString(StandardCharsets.UTF_8);
    for (String command : List.of("corpus", "apply", "history", "settings")) {
      assertTrue(help.contains("usage: " + command), command);
    }
  }

  @Test
  void settingsAreChecked(@TempDir Path directory) throws IOException {
    Path file = directory.resolve("settings.toml");
    Files.writeString(file, "[orgami_settings]\nformat = 1\n");
    assertEquals(0, run("settings", "check", file.toString()));
    assertTrue(out.toString(StandardCharsets.UTF_8).startsWith("format: 1"));
  }

  private int run(String... arguments) {
    return Main.run(
        List.of(arguments),
        new PrintStream(out, true, StandardCharsets.UTF_8),
        new PrintStream(err, true, StandardCharsets.UTF_8));
  }
}
