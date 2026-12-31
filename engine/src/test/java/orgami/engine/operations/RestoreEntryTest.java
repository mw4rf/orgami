package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.store.GateVerdict;
import orgami.store.Preview;
import orgami.store.Refusal.ByOperation;
import orgami.store.UndoToken;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** An entry of a version put back. No case of Emacs exists: Org has no such command. */
class RestoreEntryTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  @TempDir Path directory;

  private static Document read(String text) {
    return Harness.file(Preferences.DEFAULTS, text).document();
  }

  private static int entry(Document document, String title) {
    for (int i = 0; i < document.allEntries().size(); i++) {
      var found = document.allEntries().get(i).headline().title();
      if (found.map(document.source()::text).map(String::strip).filter(title::equals).isPresent()) {
        return i;
      }
    }
    throw new AssertionError("no such entry");
  }

  private static Harness.Result run(
      Preferences preferences, String version, String title, String now) {
    Document then = Harness.file(preferences, version).document();
    OrgFile file = Harness.file(preferences, now);
    return Harness.run(
        new RestoreEntry(then, entry(then, title), file.document()), file, -1, preferences, NOW);
  }

  private static void assertRestores(String version, String title, String now, String expected) {
    var written =
        assertInstanceOf(
            Harness.Result.Written.class, run(Preferences.DEFAULTS, version, title, now));
    assertEquals(expected, written.after().text());
    assertTrue(Harness.keepsTheRest(read(now).source(), written.after(), written.plan()));
    // The same again: it is there already.
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NoChange()),
        run(Preferences.DEFAULTS, version, title, expected));
  }

  private static void assertRefuses(
      Refusal reason, int offset, String version, String title, String now) {
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.Refused(reason, offset)),
        run(Preferences.DEFAULTS, version, title, now));
  }

  @Test
  void takesThePlaceOfTheEntryWithWhatIsUnderIt() {
    assertRestores(
        "* A\n* TODO B :x:\nold\n** B1\n\n* C\n",
        "B",
        "intro\n* A [1/2]\nnew\n* DONE B\nother\n** B2\n** B3\ntext\n* C\nnew too\n",
        "intro\n* A [1/2]\nnew\n* TODO B :x:\nold\n** B1\n\n* C\nnew too\n");
  }

  /** The regions are the replaced text and nothing else. */
  @Test
  void declaresTheReplacedRangeOnly() {
    String now = "* A\n* B\nnew\n** B1\n* C\n";
    var written =
        assertInstanceOf(
            Harness.Result.Written.class,
            run(Preferences.DEFAULTS, "* A\n* B\nold\n* C\n", "B", now));
    Span range = new Span(now.indexOf("* B"), now.indexOf("* C"));
    assertTrue(written.plan().regions().stream().allMatch(region -> range.contains(region.span())));
  }

  @Test
  void anEntryThatMovedIsReplacedWhereItIsAtItsLevel() {
    String id = ":PROPERTIES:\n:ID: b\n:END:\n";
    assertRestores(
        "* A\n* B\n" + id + "old\n** B1\n* C\n",
        "B",
        "* A\n* C\n** X\n*** B new\n" + id + "new\n** Y\n",
        "* A\n* C\n** X\n*** B\n" + id + "old\n**** B1\n** Y\n");
  }

  @Test
  void anEntryThatIsGoneComesBackWhereItStood() {
    String version = "* P\n** A\n*** A1\n** B\nold\n*** B1\n** C\n* Q\n";
    assertRestores(
        version,
        "B",
        "* P\n** A\n*** A1\n** C\n* Q\n",
        "* P\n** A\n*** A1\n** B\nold\n*** B1\n** C\n* Q\n");
    // After the nearest one before it that is left, or first of all.
    assertRestores(version, "C", "* P\n** A\n** N\n* Q\n", "* P\n** A\n** C\n** N\n* Q\n");
    assertRestores(
        version, "B", "* P\ntext\n** C\n* Q\n", "* P\ntext\n** B\nold\n*** B1\n** C\n* Q\n");
    // Its parent has another level.
    assertRestores(
        version, "B", "* O\n** P\n*** A\n* Q\n", "* O\n** P\n*** A\n*** B\nold\n**** B1\n* Q\n");
    // Its parent is gone.
    assertRestores(version, "B", "* Q\nx\n* Z\n", "* Q\nx\n* Z\n* B\nold\n** B1\n");
    assertRestores("* A\n* B\n", "A", "intro\n* B\n", "intro\n* A\n* B\n");
    assertRestores("* A\n* B\n", "B", "", "* B\n");
  }

  /** Neither does it go into its neighbour, nor do those after it go into it. */
  @Test
  void anEntryThatComesBackHasTheParentItHadAndNoChildOfOthers() {
    assertRestores(
        "* P\n*** A\n*** X\n",
        "X",
        "* P\n** A\n** N\nquite another text\n",
        "* P\n** A\n** X\n** N\nquite another text\n");
    assertRestores(
        "* P\n** X\n** B\n",
        "X",
        "* P\n**** N\nquite another text\n** B\n",
        "* P\n**** N\nquite another text\n** X\n** B\n");
  }

  @Test
  void linesGetTheEndingsOfTheFileAndTheFileItsFinalNewline() {
    assertRestores("* A\nold\n* B\n", "A", "* A\r\nnew\r\n* B\r\n", "* A\r\nold\r\n* B\r\n");
    assertRestores("* A\r\nold\r\n* B\r\n", "A", "* A\nnew\n* B\n", "* A\nold\n* B\n");
    assertRestores("* A\n* B\nold", "B", "* A\n* B\nnew", "* A\n* B\nold\n");
    assertRestores("* A\n* B\nold", "B", "* A", "* A\n* B\nold\n");
    assertRestores("* A\nold\n* B\n", "A", "* A\nnew\n* B", "* A\nold\n* B\n");
    // A carriage return is a character of a line where the endings are mixed.
    assertRestores(
        "* A\r\nold\r\n* B\n", "A", "* A\nnew\n* B\r\n* C\n", "* A\r\nold\r\n* B\r\n* C\n");
    assertRefuses(Refusal.CARRIAGE_RETURN, 0, "* A\r\nold\r\n* B\n", "A", "* A\nnew\n* B\n");
  }

  @Test
  void theByteOrderMarkStaysFirst() {
    String mark = "\uFEFF";
    assertRestores(mark + "* A\nold\n", "A", mark + "* A\nnew\n* B\n", mark + "* A\nold\n* B\n");
    assertRestores(mark + "* A\nold\n", "A", "* A\nnew\n", "* A\nold\n");
    assertRestores("* A\nold\n", "A", mark + "* A\nnew", mark + "* A\nold\n");
    assertRestores("* A\nold\n* B\n", "A", mark + "* B\n", mark + "* A\nold\n* B\n");
  }

  /** The keywords are those of the file now, whatever the version declared. */
  @Test
  void theEntryIsReadWithTheSettingsOfNow() {
    assertRestores("#+TODO: OPEN | SHUT\n* OPEN a\n* b\n", "b", "* OPEN a\n", "* OPEN a\n* b\n");
    assertRestores(
        "* SHUT a\nold\n",
        "SHUT a",
        "#+TODO: OPEN | SHUT\n* b\n",
        "#+TODO: OPEN | SHUT\n* SHUT a\nold\n* b\n");
  }

  @Test
  void refusesAnIdentifierThatWouldBeThereTwice() {
    String id = ":PROPERTIES:\n:ID: x\n:END:\n";
    String version = "* A\n** A1\n" + id + "* B\n";
    String moved = "* A\n* B\n** A1\n" + id;
    assertRefuses(Refusal.ID_ALREADY_USED, 0, version, "A", moved);
    // Of the file itself, and twice in the version.
    assertRefuses(Refusal.ID_ALREADY_USED, id.length(), version, "A", id + "* A\n* B\n");
    assertRefuses(Refusal.ID_ALREADY_USED, 0, "* A\n** A1\n" + id + "** A2\n" + id, "A", "* A\n");
    // The one that is replaced may have it.
    assertRestores("* A\n" + id + "old\n", "A", "* A\n" + id, "* A\n" + id + "old\n");
  }

  @Test
  void saysWhichIdentifiersComeBack() {
    String text = "* A\n:PROPERTIES:\n:ID: a\n:END:\n** B\n:PROPERTIES:\n:ID: b\n:END:\n* C\n";
    assertEquals(
        Set.of("b"),
        new RestoreEntry(read(text), 0, read("* A\n:PROPERTIES:\n:ID: a\n:END:\n")).identifiers());
  }

  @Test
  void refusesAFileThatIsNotTheOneCompared() {
    Document then = read("* A\nold\n");
    OrgFile now = Harness.file(Preferences.DEFAULTS, "* A\nnew\n* B\n");
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.Refused(Refusal.CHANGED_SINCE_COMPARISON, 0)),
        Harness.run(
            new RestoreEntry(then, 0, read("* A\nnew\n")), now, -1, Preferences.DEFAULTS, NOW));
    assertThrows(IllegalArgumentException.class, () -> new RestoreEntry(then, 1, then));
    assertThrows(IllegalArgumentException.class, () -> new RestoreEntry(then, -1, then));
    assertFalse(new RestoreEntry(then, 0, then).toString().contains("old"));
  }

  /** The gate lets every plan pass, and the rest of the file is what it was. */
  @Test
  void anyEntryOfAnyVersionPassesTheGateOrIsRefusedWithAReason() {
    int written = 0;
    for (int seed = 0; seed < 3_000; seed++) {
      Random random = new Random(seed);
      String version = text(random);
      String now = random.nextInt(8) == 0 ? text(random) : changed(version, random);
      Document then = read(version);
      for (int entry = 0; entry < then.allEntries().size(); entry++) {
        String story = "seed " + seed + ", entry " + entry;
        OrgFile file = Harness.file(Preferences.DEFAULTS, now);
        RestoreEntry restore = new RestoreEntry(then, entry, file.document());
        switch (Harness.run(restore, file, -1, Preferences.DEFAULTS, NOW)) {
          case Harness.Result.Written done -> {
            written++;
            assertTrue(
                Harness.keepsTheRest(file.document().source(), done.after(), done.plan()), story);
          }
          case Harness.Result.Unwritten(Outcome outcome) ->
              assertTrue(
                  outcome instanceof Outcome.NoChange
                      || outcome instanceof Outcome.Refused(Refusal reason, int _)
                          && Set.of(Refusal.ID_ALREADY_USED, Refusal.CARRIAGE_RETURN)
                              .contains(reason),
                  () -> story + ": " + outcome);
          case Harness.Result.Stopped(var failures) ->
              throw new AssertionError(story + ": " + failures);
        }
      }
    }
    assertTrue(written > 5_000, "written: " + written);
  }

  private static final List<String> LINES =
      List.of(
          "* a",
          "* b",
          "** c",
          "** TODO d :t:",
          "*** e",
          "**** f",
          "* g [0/1]",
          "** c",
          "text",
          "",
          "  - item",
          "#+begin_src x",
          "#+end_src",
          ":PROPERTIES:\n:ID: i\n:END:",
          ":PROPERTIES:\n:ID: j\n:END:",
          "SCHEDULED: <2024-02-29 Thu>",
          ":END:");

  private static String text(Random random) {
    StringBuilder text = new StringBuilder(random.nextInt(10) == 0 ? "\uFEFF" : "");
    for (int i = random.nextInt(14); i >= 0; i--) {
      text.append(LINES.get(random.nextInt(LINES.size()))).append('\n');
    }
    if (random.nextInt(4) == 0) {
      text.setLength(text.length() - 1);
    }
    String made = text.toString();
    return random.nextInt(5) == 0 ? made.replace("\n", "\r\n") : made;
  }

  /** Some lines go, some come, some change places. */
  private static String changed(String version, Random random) {
    String end = version.contains("\r\n") ? "\r\n" : "\n";
    StringBuilder text = new StringBuilder();
    for (String line : version.split(end, -1)) {
      switch (random.nextInt(8)) {
        case 0 -> {}
        case 1 -> text.append(line).append(end).append("more").append(end);
        case 2 -> text.append(line.startsWith("*") ? "*" + line : line).append(end);
        case 3 -> text.insert(text.indexOf("\uFEFF") + 1, line + end);
        default -> text.append(line).append(end);
      }
    }
    String made = text.toString();
    return made.lastIndexOf('\uFEFF') > 0 ? made.replace("\uFEFF", "") : made;
  }

  // --- Through the coordinator -----------------------------------------------

  private static final String VERSION = "* A\n* B\nold\n** B1\n* C\n";
  private static final String TEXT = "* A\n* B\nnew\n* C\n";

  private static WriteRequest request(Session session) {
    return session
        .requests(NOW)
        .onFile(new RestoreEntry(read(VERSION), 1, session.displayed().document()), session.file);
  }

  @Test
  void isUndoneAndRedone() {
    try (Session session = Session.of(directory, Preferences.DEFAULTS, TEXT)) {
      WriteRequest request = request(session);
      UndoToken done =
          assertInstanceOf(WriteResult.Written.class, session.coordinator.submit(request).join())
              .undo();
      assertEquals(VERSION, Session.read(session.file));
      // One comparison is for one write.
      assertEquals(
          new WriteResult.Refused(List.of(new ByOperation(Refusal.CHANGED_SINCE_COMPARISON.key()))),
          session.coordinator.submit(request).join());
      UndoToken undone =
          assertInstanceOf(WriteResult.Written.class, session.coordinator.undo(done).join()).undo();
      assertEquals(TEXT, Session.read(session.file));
      assertInstanceOf(WriteResult.Written.class, session.coordinator.undo(undone).join());
      assertEquals(VERSION, Session.read(session.file));
    }
  }

  @Test
  void writesNothingWhenTheFileChangedOrUnderADryRun() throws IOException {
    try (Session session = Session.of(directory, Preferences.DEFAULTS, TEXT)) {
      WriteRequest request = request(session);
      Map<String, String> before = Session.tree(directory);
      Preview.Change change =
          assertInstanceOf(Preview.Change.class, session.coordinator.dryRun(request).join());
      assertInstanceOf(GateVerdict.Passed.class, change.verdict());
      assertTrue(change.diff().lines().stream().anyMatch(line -> line.text().equals("old\n")));
      assertEquals(before, Session.tree(directory));

      Files.writeString(session.file, TEXT + "typed elsewhere\n");
      before = Session.tree(directory);
      assertInstanceOf(WriteResult.Refused.class, session.coordinator.submit(request).join());
      assertEquals(before, Session.tree(directory));
    }
  }
}
