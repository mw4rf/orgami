package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SearchPathTest {
  @Test
  void theFirstDirectoryWithTheProgramIsTaken() {
    Set<String> files = Set.of("/opt/bin/git", "/usr/bin/git");
    assertEquals(
        Optional.of("/opt/bin/git"),
        SearchPath.find("git", "/bin:/opt/bin:/usr/bin", ":", files::contains));
  }

  @Test
  void onWindowsItIsFoundWithItsExtensionAndBetweenQuotationMarks() {
    Set<String> files = Set.of("C:\\Program Files\\Git\\cmd/git.exe");
    assertEquals(
        Optional.of("C:\\Program Files\\Git\\cmd/git.exe"),
        SearchPath.find(
            "git", "C:\\Windows;\"C:\\Program Files\\Git\\cmd\";", ";", files::contains));
  }

  @Test
  void itIsNotFoundWhereThereIsNone() {
    assertEquals(Optional.empty(), SearchPath.find("git", null, ":", _ -> true));
    assertEquals(Optional.empty(), SearchPath.find("git", ":", ":", _ -> true));
    assertEquals(Optional.empty(), SearchPath.find("git", "/bin:/usr/bin", ":", _ -> false));
    assertEquals(
        Optional.empty(), SearchPath.find("orgami-has-no-such-program", System.getenv("PATH")));
  }
}
