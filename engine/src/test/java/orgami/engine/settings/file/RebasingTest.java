package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RebasingTest {
  private static final String HOME = "/home/ada";

  private static String moved(String from, String to, String home, String path) {
    return new Rebasing(Map.of(from, to), home).follow(path).orElse("-");
  }

  @ParameterizedTest
  @CsvSource({
    // Under the home, with the tilde, or not.
    "~/org, /home/ada/work/org, ~/org/a/b.org, ~/work/org/a/b.org",
    "~/org, /home/ada, ~/org/a.org, ~/a.org",
    "~/org, /home/ada, ~/org, ~",
    "~/org, ~/work, ~/org/a.org, ~/work/a.org",
    "~/org, /data/org, ~/org/a.org, /data/org/a.org",
    "/data/org, /home/ada/org, /data/org/a.org, ~/org/a.org",
    "~/org, /home/adam/org, ~/org, /home/adam/org",
    // The folder itself, with separators at the ends.
    "~/org/, /data/org/, ~/org, /data/org",
    "~/org, /data/org, ~/org/, /data/org/",
    "~, /data, ~/a.org, /data/a.org",
    "/, /data, /a.org, /data/a.org",
    "/data, /, /data, /",
    "/data, /, /data/a.org, /a.org",
    // What only begins alike, or differs by the letter case, is elsewhere.
    "~/org, /data/org, ~/organs/a.org, -",
    "~/org, /data/org, ~/Org/a.org, -",
    "~/org, /data/org, org/a.org, -",
    // From Windows, and to it.
    "C:\\Users\\ada\\org, /data/org, C:\\Users\\ada\\org\\a\\b.org, /data/org/a/b.org",
    "C:\\Users\\ada\\org, /home/ada/org, C:/Users/ada/org/a.org, -",
    "C:/Users/ada/org, /home/ada/org, C:/Users/ada/org\\a.org, ~/org/a.org",
    "/data/org, D:\\org, /data/org/a/b.org, D:\\org\\a\\b.org",
    "/data/org, D:\\, /data/org, D:\\",
    "/data/org, D:\\, /data/org/a.org, D:\\a.org",
    "/data/org, \\\\server\\org, /data/org/a.org, \\\\server\\org\\a.org",
  })
  void aPathFollowsItsFolder(String from, String to, String path, String expected) {
    assertEquals(expected, moved(from, to, HOME, path));
  }

  @Test
  void theHomeOfWindowsIsWrittenWithATildeAndSlashes() {
    String home = "C:\\Users\\ada";
    assertEquals("~/Org/a/b.org", moved("~/org", "C:\\Users\\ada\\Org", home, "~/org/a/b.org"));
    assertEquals("~/a.org", moved("/data", home + "\\", home, "/data/a.org"));
  }

  @Test
  void theLongestFolderWins() {
    Map<String, String> folders = Map.of("~/org", "/one", "~/org/work", "/two", "~/o", "/three");
    Rebasing rebasing = new Rebasing(folders, HOME);
    assertEquals(Optional.of("/two/a.org"), rebasing.follow("~/org/work/a.org"));
    assertEquals(Optional.of("/one/workshop/a.org"), rebasing.follow("~/org/workshop/a.org"));
    assertEquals(Optional.of("/one"), rebasing.follow("~/org"));
    assertEquals("Rebasing[3]", rebasing.toString());
  }
}
