package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;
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

  /** Does what a session does, on the thread of the test. */
  private static PreferencesEdit add(PreferencesFile preferences, ViewPreferences view)
      throws IOException {
    preferences.read();
    return preferences.edit(List.of(SavedView.added(preferences.document(), view)));
  }

  private String refusal(ViewPreferences view) throws IOException {
    PreferencesEdit edit =
        add(
            new PreferencesFile(directory, _ -> Optional.empty(), true, UnaryOperator.identity()),
            view);
    return assertInstanceOf(PreferencesEdit.Refused.class, edit).reason().english();
  }

  private String saved(String before, ViewPreferences view) throws IOException {
    Path file = directory.resolve("preferences.toml");
    Files.writeString(file, before);
    PreferencesFile preferences =
        new PreferencesFile(directory, _ -> Optional.empty(), true, UnaryOperator.identity());
    PreferencesEdit edit = add(preferences, view);
    PreferencesEdit.Done done = assertInstanceOf(PreferencesEdit.Done.class, edit);
    assertEquals(view, done.result().preferences().views().getLast());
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
  void aNameThatTheFileCannotHoldIsRefused() throws IOException {
    // Half a surrogate pair has no UTF-8 form: the file would hold another name than the one meant.
    // The check that reads the result back refuses it.
    Path file = directory.resolve("preferences.toml");
    Files.writeString(file, "[strange]\nkey = 1\n");
    assertFalse(refusal(view("Private\ud83d", "b", NamedGroup.NONE)).contains("Private"));
    assertEquals("[strange]\nkey = 1\n", Files.readString(file));
  }

  @Test
  void aMissingFileIsMade() throws IOException {
    add(
        new PreferencesFile(
            directory.resolve("new"), _ -> Optional.empty(), true, UnaryOperator.identity()),
        view("A", "b", NamedGroup.NONE));
    assertTrue(Files.readString(directory.resolve("new/preferences.toml")).contains("\"A\""));
  }

  @Test
  void aFileWithErrorsIsLeftAlone() throws IOException {
    Path file = directory.resolve("preferences.toml");
    Files.writeString(file, "[strange\n");
    assertFalse(refusal(view("Private", "x", NamedGroup.NONE)).contains("Private"));
    assertEquals("[strange\n", Files.readString(file));
  }

  @Test
  void aListOnOneLineTakesTheViewToo() throws IOException {
    String before = "# mine\nview = [{name = \"A\", block = [{query = \"b\"}]}] # own\n";
    String after = saved(before, view("B", "x", NamedGroup.NONE));
    assertTrue(
        after.startsWith("# mine\nview = [{name = \"A\", block = [{query = \"b\"}]}"), after);
    assertTrue(after.endsWith("] # own\n"), after);
  }

  /** What a saved search does not have would be lost without a word. */
  @Test
  void aViewWithMoreThanASearchIsNoSavedSearch() {
    ViewPreferences.Block block =
        new ViewPreferences.Block(
            "Title",
            "a",
            Optional.empty(),
            NamedGroup.NONE,
            List.of(),
            List.of(),
            Optional.empty());
    ViewPreferences view = new ViewPreferences("A", Optional.empty(), List.of(block));
    assertThrows(
        IllegalArgumentException.class, () -> SavedView.added(PreferencesDocument.EMPTY, view));
  }
}
