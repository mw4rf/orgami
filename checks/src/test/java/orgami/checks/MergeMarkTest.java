package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs {@link MergeMarkGuard} on the repository, and shows on small texts what it finds. */
class MergeMarkTest {
  // Not written out: this file is looked at too.
  private static final String OURS = "<".repeat(7);
  private static final String MIDDLE = "=".repeat(7);
  private static final String BASE = "|".repeat(7);
  private static final String THEIRS = ">".repeat(7);

  @TempDir private Path directory;

  @Test
  void noFileHasAMarkOfAMerge() throws IOException {
    MergeMarkGuard.Report report = MergeMarkGuard.scan(Repository.root());

    assertTrue(report.files() > 500, () -> "only " + report.files() + " files were looked at");
    assertEquals(List.of(), report.marks(), "marks of a merge that was not finished");
  }

  @Test
  void theMarksOfAConflictAreFound() {
    String conflict =
        String.join("\n", "a", OURS + " HEAD", "b", MIDDLE, "c", THEIRS + " 0a1b2c3 (d)", "e");

    assertEquals(List.of(2, 4, 6), MergeMarkGuard.lines(conflict));
    assertEquals(List.of(2, 4, 6), MergeMarkGuard.lines(conflict.replace("\n", "\r\n")));
    assertEquals(
        List.of(1, 3, 5, 7),
        MergeMarkGuard.lines(
            String.join("\n", OURS + " a", "", BASE + " b", "", MIDDLE, "", THEIRS)));
  }

  /** With a name or without, and whatever ends the lines. */
  @ParameterizedTest
  @ValueSource(strings = {"\n", "\r\n"})
  void aMarkMayBeAloneOnItsLine(String end) {
    for (String name : List.of("", " ", " HEAD", " 0a1b2c3 (A title)")) {
      assertEquals(List.of(1), MergeMarkGuard.lines(OURS + name + end));
      assertEquals(List.of(2), MergeMarkGuard.lines("a" + end + THEIRS + name + end + "b"));
      assertEquals(
          List.of(1, 2, 3),
          MergeMarkGuard.lines(OURS + name + end + BASE + name + end + MIDDLE + end));
      // Before an opening mark and after a closing one, they are text.
      assertEquals(
          List.of(3, 4),
          MergeMarkGuard.lines(
              String.join(end, MIDDLE, BASE + name, OURS + name, THEIRS + name, MIDDLE, BASE)));
    }
  }

  /** As when someone has taken out the others by hand. */
  @Test
  void oneThatIsLeftAloneIsFound() {
    assertEquals(List.of(1), MergeMarkGuard.lines(OURS + " HEAD"));
    assertEquals(List.of(2), MergeMarkGuard.lines("a\n" + THEIRS + " master\n"));
    assertEquals(List.of(1, 2), MergeMarkGuard.lines(OURS + " HEAD\n" + MIDDLE));
  }

  @Test
  void textAboutMarksAndUnderlinesAreNone() {
    for (String text :
        List.of(
            "help=The files between " + OURS + " and " + THEIRS + " are yours",
            "  " + OURS + " HEAD",
            OURS + "< HEAD",
            OURS + "HEAD",
            "Title\n" + MIDDLE,
            OURS.substring(1) + " HEAD")) {
      assertEquals(List.of(), MergeMarkGuard.lines(text));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "A.java",
        "m.properties",
        "a.css",
        "a.toml",
        "a/b.md",
        "c.gradle.kts",
        "a.sh",
        "a.el",
        "fixtures/a.org",
      })
  void everyKindOfTextIsLookedAt(String name) throws IOException {
    write(name);
    write("build/" + name);
    write(".git/" + name);
    write("image.png");

    assertEquals(
        new MergeMarkGuard.Report(1, List.of(name + ":2")), MergeMarkGuard.scan(directory));
  }

  private void write(String name) throws IOException {
    Path file = directory.resolve(name);
    Files.createDirectories(file.getParent());
    Files.writeString(file, "a\n" + OURS + " HEAD\n");
  }
}
