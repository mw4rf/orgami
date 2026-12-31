package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;
import orgami.store.FaultyDrive;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * A stop of the program, or a power cut, at any call of the restoration of an entry. A failure of
 * each call is for {@link WriterFaultsTest}, the other restorations for the tests of the store.
 */
@ExtendWith(HeadlessFx.class)
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RestoreEntryStopTest {
  private static final Map<String, String> NOW = Map.of("a.org", "* A\n* B\nnew\n* C\n");
  private static final Map<String, String> THEN = Map.of("a.org", "* A\n* B\nold\n** B1\n* C\n");

  @Test
  void theFileHasTheOldTextOrTheNewOneAndTheRestorationCanBeMade() {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(NOW));
    WriteRequest request = desk.restoring("a.org", THEN.get("a.org"), 1);
    List<FaultyDrive> left = new ArrayList<>();
    desk.drive.beforeEachCall(_ -> {
      left.add(desk.drive.afterAStop());
      left.addAll(desk.drive.afterAPowerCut());
    });
    Outcome outcome = desk.ask(done -> desk.writer.restore(request.file(), request, done));
    assertInstanceOf(
        WriteResult.Written.class, assertInstanceOf(Outcome.Finished.class, outcome).result());
    assertEquals(THEN, desk.drive.texts());

    Set<Map<String, String>> found = new HashSet<>();
    for (FaultyDrive drive : left) {
      Map<String, String> texts = drive.texts();
      assertTrue(texts.equals(NOW) || texts.equals(THEN), "neither the one nor the other");
      found.add(texts);
      WriterDesk next = new WriterDesk(drive);
      assertEquals(texts, drive.texts(), "changed by the recovery");
      assertFalse(drive.hasTemporaryFile());
      WriteRequest again = next.restoring("a.org", THEN.get("a.org"), 1);
      next.<Outcome>ask(done -> next.writer.restore(again.file(), again, done));
      assertEquals(THEN, drive.texts());
    }
    assertEquals(Set.of(NOW, THEN), found);
  }
}
