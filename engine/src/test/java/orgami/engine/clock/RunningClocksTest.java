package orgami.engine.clock;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;

class RunningClocksTest {
  private static FileIndex file(String path, String text) {
    return FileIndex.of(Files.file(path, "", text));
  }

  @Test
  void findsTheClocksOfEveryFile() {
    WorkspaceIndex index =
        WorkspaceIndex.of(
            List.of(
                file("b.org", "* x\n** y\n:LOGBOOK:\n  CLOCK: [2024-02-29 Thu 9:05] \t\n:END:\n"),
                file("a.org", "* secret\nCLOCK: [2024-02-28 10:00]\n"),
                file(
                    "c.org",
                    "* z\nCLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] => 1:00")));
    List<RunningClock> clocks = RunningClocks.of(index);
    assertEquals(
        List.of(Path.of("a.org"), Path.of("b.org")),
        clocks.stream().map(RunningClock::file).toList());
    assertEquals(
        List.of(LocalDateTime.of(2024, 2, 28, 10, 0), LocalDateTime.of(2024, 2, 29, 9, 5)),
        clocks.stream().map(RunningClock::start).toList());
    assertEquals("y", clocks.getLast().entry().title());
    assertEquals(1, clocks.getLast().index());
    assertEquals("RunningClock[entry=0]", clocks.getFirst().toString());
  }

  @Test
  void ignoresWhatIsNoClockOfAnEntry() {
    for (String text :
        List.of(
            "CLOCK: [2024-02-28 Wed 10:00]\n* a\n",
            "* a\n#+begin_example\nCLOCK: [2024-02-28 Wed 10:00]\n#+end_example\n",
            "* a\nCLOCK: [2024-02-28 Wed 10:00] text\n",
            "* a\nclock: [2024-02-28 Wed 10:00]\n",
            "* a\nCLOCK: [2024-02-28 Wed]\n")) {
      assertEquals(List.of(), RunningClocks.of(file("a.org", text).outline()));
    }
  }
}
