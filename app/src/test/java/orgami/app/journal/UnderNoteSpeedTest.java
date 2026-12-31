package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.links.WorkspaceLinks;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.links.Backlinks;

/** What is under the note of a day of a workspace of 10,000 entries, off the JavaFX thread. */
@ExtendWith(HeadlessFx.class)
class UnderNoteSpeedTest {
  private static final LocalDate DAY = LocalDate.of(2027, 2, 3);

  /** In milliseconds, far above what is measured, so that a slow machine passes. */
  private static final double LIMIT = 1_500;

  @TempDir private Path directory;

  @Test
  void theListsOfTenThousandEntriesAreFast() {
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.today = DAY;
      files.preferences(
          "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n[workspace]\nroots = ["
              + TestWorkspace.quoted(files.root())
              + "]\n");
      for (int file = 0; file < 20; file++) {
        StringBuilder text = new StringBuilder("#+title: File " + file + "\n");
        for (int entry = 0; entry < 500; entry++) {
          LocalDate day = DAY.plusDays(entry / 5);
          text.append("* TODO Entry ").append(entry).append("\nSome words of a text ");
          text.append(
              switch (entry % 5) {
                case 0 -> "on [" + day + "]";
                case 1 -> "with [[" + day + "][a link]]";
                case 2 -> "that names " + day;
                default -> "alone";
              });
          text.append(".\n");
        }
        files.write("large" + file + ".org", text.toString());
      }
      for (int year = 2007; year <= 2027; year++) {
        files.write("days/" + year + "-02-03.org", "#+title: " + year + "-02-03\nA day.\n");
      }
      Session session = files.open();
      SessionState state = HeadlessFx.call(() -> session.stateProperty().get());
      Backlinks[] links = new Backlinks[1];
      HeadlessFx.run(() ->
          new WorkspaceLinks(files.home(), () -> state.preferences().notes())
              .find(
                  TestWorkspace.background().slot(),
                  state.content(),
                  found -> links[0] = found,
                  failure -> {
                    throw new AssertionError(failure);
                  }));
      HeadlessFx.waitUntil("links", () -> links[0] != null);
      Messages messages = Messages.load(Language.ENGLISH);
      UnderNote found = UnderNote.NONE;
      double first = 0;
      double last = 0;
      for (int round = 0; round < 15; round++) {
        long start = System.nanoTime();
        found = UnderNote.of(DAY, state, links[0], messages, () -> false);
        last = (System.nanoTime() - start) / 1e6;
        first = round == 0 ? last : first;
      }
      System.out.printf(
          Locale.ROOT,
          "MEASURE under the note of a day, 10,000 entries: %.1f ms, the first time %.1f ms%n",
          last,
          first);
      assertEquals(
          List.of(20, 20, 20), found.groups().stream().map(UnderNote.Group::total).toList());
      assertEquals(20, found.years().size());
      assertTrue(last < LIMIT, "" + last);
    }
  }
}
