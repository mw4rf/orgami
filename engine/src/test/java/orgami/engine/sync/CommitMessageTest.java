package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.GitPreferences;
import orgami.store.JournaledWrite;

class CommitMessageTest {
  private static final Path FILE = Path.of("/org/a.org");
  private static final String TEXT = "{host} {HH}:{mm}: {summary} ({count})";

  private static CommitMessage message(
      String text, Supplier<Optional<List<JournaledWrite>>> writes) {
    return new CommitMessage(
        text, () -> LocalDateTime.of(2026, 10, 24, 9, 5), () -> "herons", writes);
  }

  /** Without the writes, the message is what it was before the changes were summed up. */
  @Test
  void theDefaultIsAnUpdateWhenTheWritesAreNotKnown() {
    CommitMessage message = message(GitPreferences.DEFAULTS.commitMessage(), Optional::empty);
    assertEquals("update", message.of(3));
    assertEquals("update", message.of(List.of(FILE)));
  }

  @Test
  void theSummaryStandsBesideTheOtherWords() {
    JournaledWrite write =
        new JournaledWrite("set-state", FILE, Optional.empty(), Instant.EPOCH, Optional.empty());
    CommitMessage message = message(TEXT, () -> Optional.of(List.of(write)));
    assertEquals(
        "herons 09:05: 1 state, 1 changed elsewhere (2)",
        message.of(List.of(FILE, Path.of("/org/b.org"))));
    assertEquals("herons 09:05: update (3)", message.of(3));
  }

  @Test
  void theWritesAreAskedForOnlyIfTheTextWantsThem() {
    CommitMessage message =
        message(
            "{count}",
            () -> {
              throw new AssertionError("asked");
            });
    assertEquals("1", message.of(List.of(FILE)));
  }
}
