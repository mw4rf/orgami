package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.Preferences;
import orgami.store.Refusal.Plain;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** What the cases do not show of a new file. */
class CreateFileTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  @TempDir Path directory;

  private static Harness.Result run(String file, String old, String text) {
    return Harness.run(
        new CreateFile(text),
        Harness.file(Preferences.DEFAULTS, Path.of(file), old),
        -1,
        Preferences.DEFAULTS,
        NOW);
  }

  private static void refuses(Refusal reason, String file, String old, String text) {
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.Refused(reason, 0)), run(file, old, text));
  }

  @Test
  void refuses() {
    refuses(Refusal.FILE_HAS_TEXT, "a.org", "\n", "* a\n");
    refuses(Refusal.NOT_AN_ORG_NAME, "a.org_archive", "", "* a\n");
    refuses(Refusal.NOT_AN_ORG_NAME, "a.txt", "", "* a\n");
    refuses(Refusal.NO_FINAL_NEWLINE, "a.org", "", "* a");
    refuses(Refusal.NO_FINAL_NEWLINE, "a.org", "", "");
    refuses(Refusal.UNUSUAL_NEW_TEXT, "a.org", "", "* a\r\n");
    refuses(Refusal.UNUSUAL_NEW_TEXT, "a.org", "", "\uFEFF* a\n");
    refuses(Refusal.UNUSUAL_NEW_TEXT, "a.org", "", "* a\n#+begin_src x\n");
    refuses(Refusal.UNUSUAL_NEW_TEXT, "a.org", "", ":END:\n* a\n");
  }

  @Test
  void writesTheTextAsGiven() {
    for (String text :
        List.of(
            "\n",
            "text\n",
            "#+title: x\n\n* TODO a :b:\n:PROPERTIES:\n:ID: x\n:END:\n** b\n\n\n",
            "#+TODO: OPEN | SHUT\n* SHUT a\n")) {
      var written = assertInstanceOf(Harness.Result.Written.class, run("a.org", "", text));
      assertEquals(text, written.after().text());
    }
  }

  private void refusedByTheStore(Plain reason, String place, String file) {
    Map<String, String> files = Map.of("input.org", "* A\n");
    try (Session session =
        new Session(directory.resolve(place), Preferences.DEFAULTS, files, WritePolicy.ALWAYS)) {
      Map<String, String> before = Session.tree(session.home);
      WriteResult result =
          session
              .coordinator
              .submit(
                  session
                      .requests(NOW)
                      .creating(new CreateFile("* a\n"), session.org.resolve(file)))
              .join();
      assertEquals(new WriteResult.Refused(List.of(reason)), result);
      assertEquals(before, Session.tree(session.home));
    }
  }

  @Test
  void theStoreKnowsTheDisk() {
    refusedByTheStore(Plain.FILE_EXISTS, "exists", "input.org");
    // Oracle capture-new-file-in-new-directory: Emacs asks, orgami does not create it.
    refusedByTheStore(Plain.DIRECTORY_NOT_FOUND, "directory", "sub/new.org");
    refusedByTheStore(Plain.NOT_IN_WORKSPACE, "outside", "../new.org");
  }

  @Test
  void describesNothingOfTheText() {
    assertFalse(new CreateFile("secret\n").toString().contains("secret"));
  }
}
