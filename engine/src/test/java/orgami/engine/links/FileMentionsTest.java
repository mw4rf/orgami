package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.PreferencesDocument;

class FileMentionsTest {
  private static final Path HOME = Path.of("").toAbsolutePath().resolve("home");
  private static final Path ROOT = HOME.resolve("org");
  private static final List<Path> FILES =
      Stream.of("inbox.org", "log/tree.org", "days/2024-02-29.org", "work/a.org", "b.org")
          .map(ROOT::resolve)
          .toList();
  private static final PreferencesDocument DOCUMENT =
      PreferencesDocument.of(
          """
          [workspace]
          roots = ["~/org"]
          [[workspace.area]]
          name = "Work"
          paths = ["work/**"]
          [notes]
          roots = ["ideas", "days"]
          [notes.daily]
          mode = "file-per-day"
          directory = "days"
          file_name = "{yyyy}-{MM}-{dd}.org"
          [notes.weekly]
          mode = "datetree"
          datetree_file = "log/tree.org"
          [[capture.template]]
          name = "Task"
          target = { file = "inbox.org" }
          [[capture.template]]
          name = "Log"
          target = { datetree = "log/tree.org" }
          [archive]
          location = "~/org/work/old.org::"
          [calendar]
          ics = ["~/org/work/holidays.ics", "~/other.ics"]
          """
              .getBytes(StandardCharsets.UTF_8));

  @Test
  void theFileOfThisTestIsRight() {
    assertEquals(List.of(), DOCUMENT.result().problems());
  }

  private static List<String> moved(String from, String to) {
    return FileMentions.of(
        DOCUMENT, List.of(ROOT), HOME, FILES, new FileMove(ROOT.resolve(from), ROOT.resolve(to)));
  }

  private static List<String> gone(String file) {
    return FileMentions.of(DOCUMENT, List.of(ROOT), HOME, ROOT.resolve(file));
  }

  @Test
  void aFileIsNamedByItsPath() {
    assertEquals(List.of("capture.template[0].target.file"), moved("inbox.org", "in.org"));
    assertEquals(
        List.of("capture.template[1].target.datetree", "notes.weekly.datetree_file"),
        moved("log/tree.org", "tree.org"));
    assertEquals(List.of("capture.template[0].target.file"), gone("inbox.org"));
    assertEquals(List.of(), moved("b.org", "c.org"));
  }

  @Test
  void aFolderIsNamedByWhatIsInIt() {
    assertEquals(
        List.of("archive.location", "calendar.ics", "workspace.area[0].paths"),
        moved("work", "job"));
    assertEquals(
        List.of("notes.roots", "notes.daily.directory", "notes.daily.file_name"),
        moved("days", "diary"));
  }

  @Test
  void aFormNamesAFileThatNoLongerHasIt() {
    assertEquals(List.of("workspace.area[0].paths"), moved("work/a.org", "a.org"));
    assertEquals(List.of(), moved("work/a.org", "work/b.org"));
    assertEquals(List.of("notes.daily.file_name"), moved("days/2024-02-29.org", "days/leap.org"));
    assertEquals(List.of(), moved("days/2024-02-29.org", "days/2024-03-01.org"));
    assertEquals(List.of(), gone("days/2024-02-29.org"));
  }

  /** U+0000 is in no name of any system; the preferences say it elsewhere. */
  @Test
  void aNameThatTheSystemDoesNotHaveIsNoMention() {
    PreferencesDocument document =
        PreferencesDocument.of(
            """
            [workspace]
            roots = ["~/a\\u0000", "\\u0000"]
            [[capture.template]]
            name = "Task"
            target = { file = "a\\u0000.org" }
            [archive]
            location = "~/a\\u0000.org::"
            [calendar]
            ics = ["~/a\\u0000.ics"]
            """
                .getBytes(StandardCharsets.UTF_8));

    assertEquals(List.of(), FileMentions.of(document, List.of(ROOT), HOME, ROOT.resolve("b.org")));
  }
}
