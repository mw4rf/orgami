package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Nothing is started here: only the words of the command are looked at. */
class FileRevealerTest {
  private static final Path FILE = Path.of("some folder", "a.org").toAbsolutePath();

  @Test
  void eachSystemHasItsCommand() {
    assertEquals(
        List.of("/usr/bin/open", "-R", FILE.toString()),
        FileRevealer.command(OperatingSystem.MACOS, FILE, false));
    assertEquals(
        List.of("explorer.exe", "/select,", FILE.toString()),
        FileRevealer.command(OperatingSystem.WINDOWS, FILE, false));
    assertEquals(
        List.of("xdg-open", FILE.getParent().toString()),
        FileRevealer.command(OperatingSystem.LINUX, FILE, false));
    assertEquals(
        List.of("xdg-open", FILE.toString()),
        FileRevealer.command(OperatingSystem.LINUX, FILE, true));
  }

  @Test
  void nothingIsShownByDefault() {
    assertFalse(FileRevealer.NONE.reveal(FILE, false));
  }
}
