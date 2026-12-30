package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.platform.FileRevealer.Answer;
import orgami.app.testing.Systems;

/** Nothing is started here: only the words of the command are looked at. */
class FileRevealerTest {
  @TempDir Path temporary;
  private Path folder;
  private Path file;
  private final List<List<String>> started = new ArrayList<>();

  @BeforeEach
  void makeFiles() throws IOException {
    folder = Files.createDirectory(temporary.toRealPath().resolve("some folder"));
    file = Files.writeString(folder.resolve("a.org"), "* A\n");
  }

  private Answer reveal(OperatingSystem system, Path path, boolean isFolder) {
    return FileRevealer.checked(system, started::add).reveal(path, isFolder);
  }

  @Test
  void eachSystemHasItsCommand() {
    assertEquals(Answer.SHOWN, reveal(OperatingSystem.MACOS, file, false));
    assertEquals(Answer.SHOWN, reveal(OperatingSystem.WINDOWS, file, false));
    assertEquals(Answer.SHOWN, reveal(OperatingSystem.LINUX, file, false));
    assertEquals(Answer.SHOWN, reveal(OperatingSystem.LINUX, folder, true));
    assertEquals(
        List.of(
            List.of("/usr/bin/open", "-R", file.toString()),
            List.of("explorer.exe", "/select,", file.toString()),
            List.of("xdg-open", folder.toString()),
            List.of("xdg-open", folder.toString())),
        started);
  }

  /** A program of the system would open the file that has taken the name. */
  @Test
  void aFileInThePlaceOfAFolderIsNotHandedOver() throws IOException {
    Path missing = folder.resolve("gone.org");
    for (OperatingSystem system : OperatingSystem.values()) {
      assertEquals(Answer.GONE, reveal(system, file, true));
      assertEquals(Answer.GONE, reveal(system, missing, true));
      assertEquals(Answer.GONE, reveal(system, missing, false));
    }
    Files.delete(file);
    Files.delete(folder);
    Files.writeString(folder, "#!/bin/sh\n");
    for (OperatingSystem system : OperatingSystem.values()) {
      assertEquals(Answer.GONE, reveal(system, folder, true));
      assertEquals(Answer.GONE, reveal(system, file, false));
    }
    assertEquals(List.of(), started);
  }

  @Test
  void aLinkToAFolderIsShownAsThatFolder() throws IOException {
    Path link = Systems.link(folder.resolveSibling("link"), folder);
    assertEquals(Answer.SHOWN, reveal(OperatingSystem.LINUX, link, true));
    assertEquals(List.of(List.of("xdg-open", folder.toString())), started);
    Path other = Systems.link(folder.resolveSibling("other"), file);
    assertEquals(Answer.GONE, reveal(OperatingSystem.LINUX, other, true));
  }

  @Test
  void whatCannotBeStartedIsSaid() {
    FileRevealer broken =
        FileRevealer.checked(
            OperatingSystem.LINUX,
            _ -> {
              throw new IOException("no such program");
            });
    assertEquals(Answer.NOT_STARTED, broken.reveal(file, false));
    assertEquals(Answer.NOT_STARTED, FileRevealer.NONE.reveal(file, false));
  }
}
