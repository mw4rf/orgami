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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The form of the answers of {@code git log}, as they come in pieces. */
class LogReaderTest {
  private static final String OLD = "0".repeat(39) + "1";
  private static final String NEW = "0".repeat(39) + "2";
  private static final String FIRST = "@1\0\0" + "7\0Ann\0one\0\0\n" + file("M") + "\0a.org\0";
  private static final String SECOND =
      "@2\0" + "1\0" + "8\0Ann\0\0\0\0" + merged("MM") + "\0b.org\0";

  @Test
  void aCommitIsGivenBeforeTheNextOneIsFound() {
    assertTimeoutPreemptively(
        Duration.ofSeconds(20),
        () -> {
          try (PipedOutputStream git = new PipedOutputStream();
              PipedInputStream output = new PipedInputStream(git)) {
            LogReader reader = new LogReader(output, true);
            write(git, FIRST);
            LogReader.CommitFiles first = reader.next().orElseThrow();
            assertEquals("one", first.commit().subject());
            assertEquals(
                List.of(Change.of(Change.Kind.MODIFIED, "a.org")), first.changes().changes());

            // Git had more to say of the same commit.
            write(git, file("A") + "\0b.org\0");
            LogReader.CommitFiles more = reader.next().orElseThrow();
            assertEquals(first.commit(), more.commit());
            assertEquals(List.of(Change.of(Change.Kind.ADDED, "b.org")), more.changes().changes());

            write(git, SECOND);
            assertEquals("", reader.next().orElseThrow().commit().subject());
          }
        });
  }

  @Test
  void anAnswerThatEndsTooEarlyIsNotTakenForAWholeOne() throws Exception {
    LogReader whole = reader(FIRST + SECOND);
    assertEquals(1, whole.next().orElseThrow().files().size());
    assertEquals(List.of("1"), whole.next().orElseThrow().commit().parents());
    assertEquals(Optional.empty(), whole.next());

    assertThrows(EOFException.class, reader("@1\0\0" + "7\0An")::next);
    assertThrows(EOFException.class, reader(FIRST.substring(0, FIRST.length() - 1))::next);
    assertThrows(GitException.class, reader("warning\0")::next);
    assertThrows(GitException.class, reader(FIRST + "\nnews\0a.org\0")::next);
    // One parent, and the modes of two; an identifier that git made short.
    String two = merged("M").substring(1);
    assertThrows(GitException.class, reader(FIRST + two + "\0a.org\0")::next);
    String cut = file("M").replace(NEW, NEW.substring(0, 7));
    assertThrows(GitException.class, reader(FIRST + cut + "\0a.org\0")::next);
  }

  @Test
  void aMarkHasTheValueOfOrgamiAmongThoseOfItsTrailer() throws Exception {
    LogReader reader =
        reader(
            "@1\0\0007\0Ann\0one\0orgami\0"
                + "@2\0\0007\0Ann\0two\0other\n orgami\0\n"
                + file("M")
                + "\0a.org\0"
                + "@3\0\0007\0Ann\0orgami\0orgami too\0"
                + "@4\0\0007\0Ann\0orgami\0\0");
    List<Boolean> marks = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      marks.add(reader.next().orElseThrow().commit().isMark());
    }
    assertEquals(List.of(true, true, false, false), marks);
    assertEquals(Optional.empty(), reader.next());
  }

  @Test
  void theBlobIsTheOneAfterTheChange() throws Exception {
    LogReader reader =
        reader(
            FIRST
                + SECOND
                + ("@3\0" + "2\0" + "9\0Ann\0three\0\0\n")
                + (file("R090") + "\0a.org\0c.org\0")
                + (file("D").replace(NEW, "0".repeat(40)) + "\0d.org\0")
                + (file("M").replace("100755", "160000") + "\0e\0"));
    for (String path : List.of("a.org", "b.org")) {
      LogReader.ChangedFile file = reader.next().orElseThrow().files().getFirst();
      assertEquals(Change.of(Change.Kind.MODIFIED, path), file.change());
      assertEquals(Optional.of(NEW), file.blob());
    }
    assertEquals(
        List.of(
            new LogReader.ChangedFile(
                new Change(Change.Kind.RENAMED, "c.org", Optional.of("a.org")), Optional.of(NEW)),
            new LogReader.ChangedFile(Change.of(Change.Kind.DELETED, "d.org"), Optional.empty()),
            new LogReader.ChangedFile(Change.of(Change.Kind.MODIFIED, "e"), Optional.empty())),
        reader.next().orElseThrow().files());
  }

  /** What git says of a file before its path. */
  private static String file(String letters) {
    return ":100644 100755 " + OLD + " " + NEW + " " + letters;
  }

  /** The same in a merge of two commits. */
  private static String merged(String letters) {
    return "::100644 100644 100755 " + OLD + " " + OLD + " " + NEW + " " + letters;
  }

  private static LogReader reader(String text) {
    return new LogReader(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), false);
  }

  private static void write(PipedOutputStream git, String text) throws IOException {
    git.write(text.getBytes(StandardCharsets.UTF_8));
    git.flush();
  }
}
