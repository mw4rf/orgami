package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.GitPreferences;

class CommitMessageTest {
  private static String of(String text) {
    return new CommitMessage(text, () -> LocalDateTime.of(2026, 10, 24, 9, 5), () -> "herons")
        .of(3);
  }

  /** The message without the key is what it was before the changes were summed up. */
  @Test
  void theDefaultIsAnUpdate() {
    assertEquals("update", of(GitPreferences.DEFAULTS.commitMessage()));
  }

  @Test
  void theSummaryStandsBesideTheOtherWords() {
    assertEquals("herons 09:05: update (3)", of("{host} {HH}:{mm}: {summary} ({count})"));
  }
}
