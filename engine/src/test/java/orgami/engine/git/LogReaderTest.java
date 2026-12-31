package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The form of the answers of {@code git log}, as they come in pieces. */
class LogReaderTest {
  private static final String FIRST = ":1\0\0" + "7\0Ann\0one\0\nM\0a.org\0";
  private static final String SECOND = ":2\0" + "1\0" + "8\0Ann\0\0\0MM\0b.org\0";

  @Test
  void aCommitIsGivenBeforeTheNextOneIsFound() {
    assertTimeoutPreemptively(
        Duration.ofSeconds(20),
        () -> {
          try (PipedOutputStream git = new PipedOutputStream();
              PipedInputStream output = new PipedInputStream(git)) {
            LogReader reader = new LogReader(output, true);
            write(git, FIRST);
            CommitChanges first = reader.next().orElseThrow();
            assertEquals("one", first.commit().subject());
            assertEquals(List.of(Change.of(Change.Kind.MODIFIED, "a.org")), first.changes());

            // Git had more to say of the same commit.
            write(git, "A\0b.org\0");
            CommitChanges more = reader.next().orElseThrow();
            assertEquals(first.commit(), more.commit());
            assertEquals(List.of(Change.of(Change.Kind.ADDED, "b.org")), more.changes());

            write(git, SECOND);
            assertEquals("", reader.next().orElseThrow().commit().subject());
          }
        });
  }

  @Test
  void anAnswerThatEndsTooEarlyIsNotTakenForAWholeOne() throws Exception {
    LogReader whole = reader(FIRST + SECOND);
    assertEquals(1, whole.next().orElseThrow().changes().size());
    assertEquals(List.of("1"), whole.next().orElseThrow().commit().parents());
    assertEquals(Optional.empty(), whole.next());

    assertThrows(EOFException.class, reader(":1\0\0" + "7\0An")::next);
    assertThrows(EOFException.class, reader(FIRST.substring(0, FIRST.length() - 1))::next);
    assertThrows(GitException.class, reader("warning\0")::next);
    assertThrows(GitException.class, reader(FIRST + "\nnews\0a.org\0")::next);
  }

  private static LogReader reader(String text) {
    return new LogReader(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), false);
  }

  private static void write(PipedOutputStream git, String text) throws IOException {
    git.write(text.getBytes(StandardCharsets.UTF_8));
    git.flush();
  }
}
