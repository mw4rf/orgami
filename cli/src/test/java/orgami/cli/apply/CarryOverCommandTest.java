package orgami.cli.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CarryOverCommandTest {
  @TempDir Path place;

  private ApplyFiles files;
  private String preferences;

  @BeforeEach
  void makeFiles() throws IOException {
    files = new ApplyFiles(place);
    preferences("");
    files.write("2024-02-10.org", "* TODO Oldest\n");
    files.write("2024-02-27.org", "* TODO Walk\nPlain words.\n* Rest\n");
    files.write("2024-02-28.org", "* TODO Dated\nSCHEDULED: <2024-03-01 Fri>\n* TODO Run\n");
  }

  private void preferences(String daily) throws IOException {
    Path file = files.place.resolve("p.toml");
    Files.writeString(file, "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"\"\n" + daily);
    preferences = file.toString();
  }

  private int write(String... more) {
    return files.runAndWrite(
        ApplyFiles.with(new String[] {"carry-over", "--preferences", preferences}, more));
  }

  private void assertDryRun(int status, String... more) throws IOException {
    files.assertDryRun(
        status, ApplyFiles.with(new String[] {"carry-over", "--preferences", preferences}, more));
  }

  @Test
  void aDryRunSaysWhatWouldBeWrittenAndNoContent() throws IOException {
    assertDryRun(0);
    assertTrue(files.out.contains("tasks to carry over: 3\n"), files.out);
    assertTrue(files.out.contains("dry run: nothing is written\ncreate-file\n"), files.out);
    assertTrue(files.out.contains("all would be written, in this order\n"), files.out);
    for (String word : new String[] {"Oldest", "Walk", "words", "Run", "Dated"}) {
      assertFalse(files.out.contains(word), word);
    }
    assertDryRun(0, "--diff");
    assertTrue(files.out.contains("Plain words."), files.out);
  }

  @Test
  void allIsWrittenToANewNote() throws IOException {
    assertEquals(0, write(), () -> files.out + files.err);
    assertFalse(files.out.contains("Walk"), files.out);
    assertEquals(
        Map.of(
            "2024-02-10.org", "",
            "2024-02-27.org", "* Rest\n",
            "2024-02-28.org", "* TODO Dated\nSCHEDULED: <2024-03-01 Fri>\n",
            "2024-02-29.org",
                "#+title: 2024-02-29\n* TODO Oldest\n* TODO Walk\nPlain words.\n* TODO Run\n"),
        files.texts());
    assertEquals(0, write());
    assertTrue(files.out.contains("tasks to carry over: 0\n"), files.out);
  }

  @Test
  void theDaysAndTheDayCanBeChosen() throws IOException {
    files.write("2024-02-29.org", "* Morning\n");
    assertEquals(0, write("--days", "2"), () -> files.out + files.err);
    assertEquals("* TODO Oldest\n", files.read("2024-02-10.org"));
    assertEquals(
        "* Morning\n* TODO Walk\nPlain words.\n* TODO Run\n", files.read("2024-02-29.org"));
    assertDryRun(0, "--now", "2024-02-10T08:00");
    assertTrue(files.out.contains("tasks to carry over: 0\n"), files.out);
  }

  /** The note of today has no heading: found for the first task, before any write. */
  @Test
  void aRefusalWritesNothing() throws IOException {
    preferences("entry_under = \"first-heading\"\n");
    files.write("2024-02-29.org", "#+title: x\n");
    assertDryRun(1);
    assertTrue(files.out.contains("nothing would be written"), files.out);
    Map<String, String> before = files.texts();
    assertEquals(1, write());
    assertEquals(before, files.texts());
    assertTrue(files.out.contains("file     2024-02-29.org"), files.out);
    assertTrue(files.out.contains("refused TARGET_NOT_FOUND"), files.out);
    assertTrue(files.out.contains("nothing was written"), files.out);
  }

  /** The application asks before it makes one; here nobody is asked. */
  @Test
  void aMissingFolderIsNotMade() throws IOException {
    preferences("file_name = \"{MM}/{yyyy}-{MM}-{dd}.org\"\n");
    Files.createDirectory(files.org.resolve("01"));
    files.write("01/2024-01-31.org", "* TODO Last month\n");
    Map<String, String> before = files.texts();
    assertEquals(1, write());
    assertTrue(files.out.contains("tasks to carry over: 1\n"), files.out);
    assertTrue(files.out.contains("nothing was written"), files.out);
    assertEquals(before, files.texts());
    assertFalse(Files.exists(files.org.resolve("02")));
  }

  /** The preference is about what the window offers. */
  @Test
  void theCommandIsRunEvenIfTheOfferIsOff() throws IOException {
    preferences("carry_over = \"off\"\n");
    assertEquals(0, write());
    assertEquals("", files.read("2024-02-10.org"));
  }

  @Test
  void aFileThatEmacsHoldsStopsAll() throws IOException {
    Files.writeString(
        files.place.resolve("p.toml"),
        "[emacs]\nlock_files = \"refuse\"\n",
        StandardOpenOption.APPEND);
    Files.createSymbolicLink(files.org.resolve(".#2024-02-28.org"), Path.of("anna@home.1:1"));
    Map<String, String> before = files.texts();
    assertEquals(1, write());
    assertEquals(before, files.texts());
    assertTrue(files.out.contains("file     2024-02-28.org"), files.out);
    assertTrue(files.out.contains("refused BY_POLICY"), files.out);
    assertEquals(0, write("--despite-lock"), () -> files.out + files.err);
  }

  @Test
  void wrongArgumentsAreRefused() throws IOException {
    assertDryRun(2, "--days", "0");
    assertDryRun(2, "--days", "3661");
    assertDryRun(2, "--days", "x");
    assertDryRun(2, "2024-02-28.org");
    preferences("mode = \"off\"\n");
    assertDryRun(1);
  }

  @Test
  void theHelpNamesIt() {
    assertEquals(0, files.runAsWritten(List.of("--help")));
    assertTrue(files.out.contains("  carry-over\n"), files.out);
  }
}
