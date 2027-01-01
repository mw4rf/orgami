package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The preferences replaced as a whole; single changes are in {@link SavedViewTest}. */
class PreferencesFileTest {
  private static final String SEEN = "# mine\n[ui]\nfont_scale = 1.0\n";
  private static final String NEW = "# other\n[ui]\nfont_scale = 1.1";

  @TempDir private Path directory;
  private Path file;
  private PreferencesFile preferences;

  @BeforeEach
  void describe() {
    file = directory.resolve("preferences.toml");
    preferences =
        new PreferencesFile(directory, _ -> Optional.empty(), true, UnaryOperator.identity());
  }

  @Test
  void theFileThatWasSeenIsReplacedAsAWholeAndKnown() throws IOException {
    Files.writeString(file, SEEN);
    preferences.read();

    assertTrue(preferences.replace(NEW, Optional.of(SEEN)));

    assertEquals(NEW, Files.readString(file));
    assertTrue(preferences.isKnown(Optional.of(Files.readAllBytes(file))));
    assertEquals(NEW, preferences.document().text());
  }

  @Test
  void aFileIsMadeWhereThereWasNone() throws IOException {
    preferences.read();
    assertFalse(preferences.replace(NEW, Optional.of(SEEN)));
    assertFalse(Files.exists(file));
    assertTrue(preferences.replace(NEW, Optional.empty()));
    assertEquals(NEW, Files.readString(file));
  }

  /** The planted fault of M17-T05: a file that changed since the look is replaced. */
  @Test
  void aFileThatChangedSinceTheLookIsLeftAlone() throws IOException {
    Files.writeString(file, SEEN);
    preferences.read();
    String byHand = SEEN + "# by hand\n";
    Files.writeString(file, byHand);
    assertFalse(preferences.replace(NEW, Optional.of(SEEN)), "not read again");
    preferences.read();
    assertFalse(preferences.replace(NEW, Optional.of(SEEN)), "read again");
    assertFalse(preferences.replace(NEW, Optional.empty()), "made since");
    assertEquals(byHand, Files.readString(file));
  }

  /** What the session applies is of another content than what would be replaced. */
  @Test
  void aFileThatWasNotReadSinceItChangedIsLeftAlone() throws IOException {
    preferences.read();
    Files.writeString(file, SEEN);
    assertFalse(preferences.replace(NEW, Optional.of(SEEN)));
    assertEquals(SEEN, Files.readString(file));
  }

  @Test
  void preferencesWithErrorsAreNeverWritten() throws IOException {
    Files.writeString(file, SEEN);
    preferences.read();
    String message =
        assertThrows(
                IllegalArgumentException.class,
                () -> preferences.replace("[ui]\nfont_scale = \"zqx\"\n", Optional.of(SEEN)))
            .getMessage();
    assertFalse(message.contains("zqx"), message);
    assertEquals(SEEN, Files.readString(file));
  }
}
