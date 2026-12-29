package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** A search saved as a view of {@code preferences.toml}. */
class SavedViewTest {
  @TempDir private Path directory;

  private static ViewPreferences view(String name, String query, NamedGroup group, String... sort) {
    return new ViewPreferences(
        name,
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "", query, Optional.empty(), group, List.of(sort), List.of(), Optional.empty())));
  }

  private String saved(String before, ViewPreferences view) throws IOException {
    Path file = directory.resolve("preferences.toml");
    Files.writeString(file, before);
    PreferencesFile preferences = new PreferencesFile(directory);
    PreferencesFile.Loaded loaded = preferences.addView(view);
    assertEquals(view, loaded.result().preferences().views().getLast());
    byte[] written = Files.readAllBytes(file);
    assertTrue(preferences.isKnown(Optional.of(written)));
    return new String(written, StandardCharsets.UTF_8);
  }

  @Test
  void theViewComesAfterWhatWasThereWhichStays() throws IOException {
    String before =
        """
        # mine
        [strange]
        key = 1  # kept

        [[view]]
        name = "One"
          [[view.block]]
          query = "done"
        """;
    String after = saved(before, view("Two", "tag:a not done", NamedGroup.CATEGORY, "-title"));
    assertEquals(
        before
            + """

            [[view]]
            name = "Two"

              [[view.block]]
              query = "tag:a not done"
              group_by = "category"
              sort = ["-title"]
            """,
        after);
  }

  @Test
  void anyTextIsWrittenSoThatItIsReadBack() throws IOException {
    String after =
        saved("", view("a \"b\" \\ é\t\u007f", "\"it's \\\"so\\\"\" \\ x", NamedGroup.NONE));
    assertTrue(after.startsWith("[[view]]\n"));
    assertFalse(after.contains("group_by"));
  }

  @Test
  void theEndsOfTheLinesAreThoseOfTheFile() throws IOException {
    String after = saved("[strange]\r\nkey = 1", view("A", "b", NamedGroup.NONE));
    assertEquals(after.replace("\r\n", "").indexOf('\n'), -1);
    assertTrue(after.startsWith("[strange]\r\nkey = 1\r\n"));
  }

  @Test
  void aMissingFileIsMade() throws IOException {
    new PreferencesFile(directory.resolve("new")).addView(view("A", "b", NamedGroup.NONE));
    assertTrue(Files.readString(directory.resolve("new/preferences.toml")).contains("\"A\""));
  }

  @Test
  void aFileWithErrorsOrWrittenOtherwiseIsLeftAlone() throws IOException {
    Path file = directory.resolve("preferences.toml");
    for (String text :
        List.of("[strange\n", "view = [{name = \"A\", block = [{query = \"b\"}]}]\n")) {
      Files.writeString(file, text);
      IOException refused =
          assertThrows(
              IOException.class,
              () -> new PreferencesFile(directory).addView(view("Private", "x", NamedGroup.NONE)));
      assertFalse(refused.getMessage().contains("Private"));
      assertEquals(text, Files.readString(file));
    }
  }
}
