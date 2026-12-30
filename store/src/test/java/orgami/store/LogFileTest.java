package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogFileTest {
  private static final Instant NOW = Instant.parse("2026-01-02T03:04:05.678901Z");
  private static final String START = "2026-01-02T03:04:05.678Z ";

  @TempDir private Path directory;

  private LogFile log(int maxSize) {
    return new LogFile(new RealFileOps(), logs(), () -> NOW, maxSize);
  }

  private Path logs() {
    return directory.resolve("data/logs");
  }

  private List<String> names() throws IOException {
    try (Stream<Path> files = Files.list(logs())) {
      return files.map(file -> file.getFileName().toString()).sorted().toList();
    }
  }

  private static String line(int number) {
    return START + "INFO orgami.x.Y: line %03d".formatted(number);
  }

  private static void write(LogFile log, int from, int to) {
    IntStream.range(from, to)
        .forEach(number -> log.accept(Level.INFO, "orgami.x.Y", "line %03d".formatted(number)));
  }

  @Test
  void linesAreAddedToAPrivateFileThatTheFirstOneMakes() throws IOException {
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      assertEquals(List.of(), log.tail(10).join());
      assertFalse(Files.exists(directory.resolve("data")));
      log.accept(Level.WARNING, "orgami.x.Y", "one");
    }
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      log.accept(Level.ERROR, "orgami.x.Y", "two");
    }

    Path file = logs().resolve("orgami.log");
    assertEquals(
        START + "WARNING orgami.x.Y: one\n" + START + "ERROR orgami.x.Y: two\n",
        Files.readString(file));
    if (Systems.POSIX) {
      assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
      assertEquals(
          "rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(logs())));
    }
  }

  /** Ten lines to a file: the names, the sizes, the order, and what is gone. */
  @Test
  void fiveFilesAreKeptAndTheOldestGoes() throws IOException {
    int size = line(0).length() + 1;
    try (LogFile log = log(10 * size)) {
      write(log, 0, 50);
      assertEquals(5, logFiles(log).size());
      write(log, 50, 73);

      assertEquals(
          List.of("orgami.1.log", "orgami.2.log", "orgami.3.log", "orgami.4.log", "orgami.log"),
          logFiles(log));
      assertLines("orgami.log", 70, 73);
      assertLines("orgami.1.log", 60, 70);
      assertLines("orgami.2.log", 50, 60);
      assertLines("orgami.3.log", 40, 50);
      assertLines("orgami.4.log", 30, 40);
      for (String name : names()) {
        assertTrue(Files.size(logs().resolve(name)) <= 10 * size);
      }
    }
  }

  @Test
  void theSizeOfTheApplicationIsAMegabyte() throws IOException {
    Files.createDirectories(logs());
    byte[] old = new byte[LogFile.MAX_SIZE - line(0).length() - 1];
    Files.write(logs().resolve("orgami.log"), old);
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      write(log, 0, 1);
      assertEquals(List.of("orgami.log"), logFiles(log));
      assertEquals(1_000_000, Files.size(logs().resolve("orgami.log")));
      write(log, 1, 2);
      assertEquals(List.of("orgami.1.log", "orgami.log"), logFiles(log));
    }
  }

  /** What there is once the lines before are written. */
  private List<String> logFiles(LogFile log) throws IOException {
    log.tail(1).join();
    return names();
  }

  private void assertLines(String name, int from, int to) throws IOException {
    assertEquals(
        IntStream.range(from, to).mapToObj(LogFileTest::line).toList(),
        Files.readAllLines(logs().resolve(name)));
  }

  @Test
  void theLastLinesAreThoseOfSeveralFilesAndOfNobodyElse() throws IOException {
    int size = line(0).length() + 1;
    try (LogFile log = log(10 * size)) {
      write(log, 0, 23);
      assertEquals(
          IntStream.range(8, 23).mapToObj(LogFileTest::line).toList(), log.tail(15).join());
      assertEquals(23, log.tail(100).join().size());

      Files.writeString(logs().resolve("orgami.log"), "* A title\n" + line(1) + "\nmore\n");
      assertEquals(List.of(line(19), line(1)), log.tail(2).join());
    }
  }

  @Test
  void aCutLeavesNoHalfOfACharacter() throws IOException {
    String start = START + "INFO orgami.x.Y: ";
    String fits = "x".repeat(8_000 - start.length() - 1);
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      log.accept(Level.INFO, "orgami.x.Y", fits + "\uD83D\uDE00 more");
      log.accept(Level.INFO, "orgami.x.Y", fits.substring(1) + "\uD83D\uDE00 more");
      assertEquals(
          List.of(start + fits, start + fits.substring(1) + "\uD83D\uDE00"), log.tail(5).join());
    }
  }

  @Test
  void aLineBreakIsWrittenAsASpace() throws IOException {
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      log.accept(Level.INFO, "orgami.x.Y", "a\nb\r\nc\rd\u2028e\u0085f");
      String line = START + "INFO orgami.x.Y: a b c d e f";
      assertEquals(List.of(line), log.tail(5).join());
      assertEquals(line + "\n", Files.readString(logs().resolve("orgami.log")));
    }
  }

  @Test
  void aLongLineIsCutAndTheNextOneIsWhole() throws IOException {
    String start = START + "INFO orgami.x.Y: ";
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      log.accept(Level.INFO, "orgami.x.Y", "x".repeat(8_000 - start.length()));
      log.accept(Level.INFO, "orgami.x.Y", "x".repeat(20_000));
      write(log, 0, 1);
      String cut = start + "x".repeat(8_000 - start.length());
      assertEquals(List.of(cut, cut, line(0)), log.tail(5).join());
      assertEquals(
          cut + "\n" + cut + "\n" + line(0) + "\n", Files.readString(logs().resolve("orgami.log")));
    }
  }

  /** It has a file of its own, and takes no more names than another line. */
  @Test
  void aLineLargerThanAFileIsWrittenOnce() throws IOException {
    int size = line(0).length() + 1;
    try (LogFile log = log(2 * size)) {
      write(log, 0, 2);
      log.accept(Level.INFO, "orgami.x.Y", "x".repeat(3 * size));
      write(log, 2, 4);

      assertEquals(List.of("orgami.1.log", "orgami.2.log", "orgami.log"), logFiles(log));
      assertLines("orgami.2.log", 0, 2);
      assertEquals(
          List.of(START + "INFO orgami.x.Y: " + "x".repeat(3 * size)),
          Files.readAllLines(logs().resolve("orgami.1.log")));
      assertLines("orgami.log", 2, 4);
    }
  }

  /** A disk that is full, or a directory that takes no file: one word on the console, no more. */
  @Test
  void aLogThatCannotBeWrittenIsSaidOnceAndStopsNothing() throws IOException {
    Systems.needPosix();
    List<String> said = new ArrayList<>();
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord entry) {
            said.add(entry.getLevel() + " " + entry.getMessage());
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    Logger console = Logger.getLogger(LogFile.class.getName());
    console.addHandler(handler);
    Files.createDirectories(logs());
    Files.setPosixFilePermissions(logs(), PosixFilePermissions.fromString("r-x------"));
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      write(log, 0, 3);
      assertEquals(List.of(), log.tail(10).join());
      assertEquals(List.of("WARNING The log cannot be written to its file: ACCESS_DENIED"), said);

      // There is room again.
      Files.setPosixFilePermissions(logs(), PosixFilePermissions.fromString("rwx------"));
      write(log, 3, 4);
      assertEquals(List.of(line(3)), log.tail(10).join());
      assertEquals(1, said.size());
    } finally {
      console.removeHandler(handler);
      Files.setPosixFilePermissions(logs(), PosixFilePermissions.fromString("rwx------"));
    }
  }

  @Test
  void whatIsLoggedAfterTheEndIsStillWritten() throws IOException {
    LogFile log = log(LogFile.MAX_SIZE);
    write(log, 0, 1);
    log.close();
    write(log, 1, 2);
    assertEquals(List.of(line(0), line(1)), log.tail(5).join());
    assertThrows(IllegalArgumentException.class, () -> new LogFile(Path.of("logs")));
  }

  @Test
  void aLineHasItsValuesInTheirPlacesAndNoDebugging() throws IOException {
    try (LogFile log = log(LogFile.MAX_SIZE)) {
      Log.sendTo(Optional.of(log));
      Log own = Log.of(LogFileTest.class);
      own.debug("not {0}", LogValue.number(1));
      own.info("{1} before {0}", LogValue.number(1), LogValue.duration(Duration.ofSeconds(2)));
      assertEquals(
          List.of(START + "INFO orgami.store.LogFileTest: 2000 ms before 1"), log.tail(5).join());
    } finally {
      Log.sendTo(Optional.empty());
    }
  }

  @Test
  void aValueNeverShowsAMessageAPathOrASentence() {
    Path secret = Path.of("/org/secret.org").toAbsolutePath();
    Exception failure =
        new IllegalStateException(
            "secret", new FileOpsException(FileOpsException.Kind.NOT_FOUND, "read", secret, "no"));

    assertEquals(
        "java.lang.IllegalStateException < orgami.store.FileOpsException NOT_FOUND",
        LogValue.type(failure).toString());
    String trace = LogValue.trace(failure).toString();
    assertTrue(trace.contains(" at orgami.store.LogFileTest.aValueNeverShows"), trace);
    assertFalse(trace.contains("secret"), trace);
    assertEquals(
        "#"
            + Fingerprint.of(secret.toString().getBytes(StandardCharsets.UTF_8))
                .sha256()
                .substring(0, 12),
        LogValue.hash(secret).toString());
    assertEquals("?", LogValue.key("two words").toString());
    assertEquals("?", LogValue.key("é").toString());
    assertEquals("?", LogValue.key("").toString());
    assertEquals("mark-done", LogValue.key("mark-done").toString());
  }
}
