package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.operations.ArchiveRules.InheritedTags;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.store.PairResult;
import orgami.store.Refusal.ByOperation;
import orgami.store.Refusal.Step;
import orgami.store.Refusal.WriteFailed;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** What the cases do not show of archiving: the refusals, and what the disk decides. */
class ArchivingTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Path HOME = Path.of("/home/oracle").toAbsolutePath();
  private static final Path SOURCE = HOME.resolve("oracle/input.org");
  private static final Path ARCHIVE = HOME.resolve("oracle/archive.org");

  @TempDir Path directory;

  private static Preferences at(String location) {
    return at(location, "");
  }

  private static Preferences at(String location, String more) {
    return orgami.engine.Files.preferences("archive.location = \"" + location + "\"\n" + more);
  }

  private static Harness.Result refused(Refusal reason, int offset) {
    return new Harness.Result.Unwritten(new Outcome.Refused(reason, offset));
  }

  /** The first entry of a text, into an archive that has another one. */
  private static Harness.Result add(
      Preferences preferences, ArchiveRules rules, String source, String archive) {
    OrgFile file = Harness.file(preferences, SOURCE, source);
    var two =
        assertInstanceOf(
            Archiving.InTwoFiles.class, Archiving.of(file, 0, HOME, rules), "two files");
    return Harness.run(
        two.add(true), Harness.file(preferences, two.archive(), archive), -1, preferences, NOW);
  }

  private static Harness.Result add(Preferences preferences, String source, String archive) {
    return add(preferences, ArchiveRules.DEFAULTS, source, archive);
  }

  private static Harness.Result inFile(Preferences preferences, String text, int entry) {
    return Harness.run(
        new ArchiveInFile(HOME, ArchiveRules.DEFAULTS),
        Harness.file(preferences, SOURCE, text),
        entry,
        preferences,
        NOW);
  }

  @ParameterizedTest
  @CsvSource({
    "archive.org::, archive.org",
    "sub/../archive.org::, archive.org",
    "./%s_archive::, input.org_archive",
    "50%%.org::, 50%.org",
    "/tmp/%s::, /tmp/input.org",
    "~/x.org::, ../x.org",
    "::* A, input.org",
    "input.org::, input.org"
  })
  void findsTheFile(String location, String file) {
    assertEquals(
        SOURCE.resolveSibling(file).normalize(),
        ArchiveLocation.of(location, SOURCE, HOME).orElseThrow().file());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "archive.org",
        "%s%s::",
        "%d::",
        "%10s::",
        "50%::",
        "~other/a.org::",
        "~::",
        "sub/::",
        "a\tb::",
        "a.org::*",
        "a.org::* ",
        "a.org::*Finished",
        "a.org::* Finished ",
        "a.org::datetree/*",
        "a.org::datetree/** Finished"
      })
  void refusesALocation(String location) {
    assertEquals(Optional.empty(), ArchiveLocation.of(location, SOURCE, HOME));
  }

  /** Such a location is that of a file on macOS and Linux, and of none on Windows. */
  @ParameterizedTest
  @ValueSource(strings = {"a:b.org", "~/a?.org", "sub/*.org", "a|b/%s"})
  void aNameThatTheSystemDoesNotHaveIsRefused(String name) {
    // On Windows the first one is in the current directory of the drive "a", whatever that is.
    boolean here = orgami.engine.Files.canBeNamed(name) && Path.of(name).getRoot() == null;
    assertEquals(here, ArchiveLocation.of(name + "::", SOURCE, HOME).isPresent());
  }

  @Test
  void refusesTheArchiveItself() {
    var inside = refused(Refusal.ARCHIVE_INSIDE_ENTRY, 0);
    String text = "* Finished\n** a\n* b\n";
    assertEquals(inside, inFile(at("::* Finished"), text, 0), "the entry is the heading");
    assertEquals(inside, inFile(at("::** a"), text, 0), "the heading is in the entry");
    assertEquals(inside, inFile(at("::** x"), "* a\n", 0), "a new heading would be in the entry");
    assertEquals(inside, inFile(at("::datetree/"), "* 2024\n", 0), "the entry is the year");
    assertEquals(
        inside,
        Harness.run(
            new ArchiveToSibling(),
            Harness.file(Preferences.DEFAULTS, "* Archive :ARCHIVE:\n* b\n"),
            0,
            Preferences.DEFAULTS,
            NOW));
  }

  @Test
  void refusesWhenTheLocationIsNoLongerTheFile() {
    assertEquals(refused(Refusal.ARCHIVE_ELSEWHERE, 0), inFile(at("a.org::"), "* a\n", 0));
    assertEquals(
        refused(Refusal.ARCHIVE_LOCATION_INVALID, 21),
        inFile(Preferences.DEFAULTS, "#+ARCHIVE: a.org\n* a\n* b\n", 1));
    assertInstanceOf(
        Archiving.Impossible.class,
        Archiving.of(
            Harness.file(Preferences.DEFAULTS, SOURCE, "#+ARCHIVE: a.org\n* a\n"), 0, HOME));
  }

  @Test
  void refusesWhatNoCaseShows() {
    String source = "* a\n";
    Preferences plain = at("archive.org::");
    Preferences under = at("archive.org::* X");
    Preferences tree = at("archive.org::datetree/");
    assertEquals(
        refused(Refusal.CARRIAGE_RETURN, 0), add(plain, "* a\r\n* b\n", "* x\n"), "one of two");
    assertEquals(
        refused(Refusal.EMPTY_HEADLINE_BEFORE, 4), add(under, source, "* X\n** \n\n* Y\n"));
    assertEquals(refused(Refusal.ODD_LEVELS, 0), add(under, source, "#+STARTUP: odd\n* X\n"));
    assertEquals(refused(Refusal.ODD_LEVELS, 0), add(tree, source, "#+STARTUP: odd fold\n* X\n"));
    assertEquals(
        refused(Refusal.UNUSUAL_DATE_TREE, 0),
        add(tree, source, "* X\n:PROPERTIES:\n:DATE_TREE: t\n:END:\n"));
    for (String title : List.of("Goals of 2024", "2024 in short", "2023-01 January")) {
      assertEquals(
          refused(Refusal.UNUSUAL_DATE_TREE, 0), add(tree, source, "* " + title + "\n"), title);
    }
    assertEquals(
        refused(Refusal.UNUSUAL_PLANNING_LINE, 0),
        add(tree, "* DONE a\nCLOSED: <2024-02-01 Thu>\n", "* X\n"));
    assertEquals(
        refused(Refusal.INDENTED_TEXT, 0),
        add(at("archive.org::", "format.adapt_indentation = true"), "** a\n   b\n", "* x\n"));
    assertEquals(refused(Refusal.UNUSUAL_ARCHIVE_NAME, 0), add(at("%s.gpg::"), source, "* x\n"));
    assertEquals(
        refused(Refusal.FILE_HAS_TEXT, 0),
        Harness.run(
            ((Archiving.InTwoFiles) Archiving.of(Harness.file(plain, SOURCE, source), 0, HOME))
                .add(false),
            Harness.file(plain, ARCHIVE, "* x\n"),
            -1,
            plain,
            NOW));
  }

  /** A tag of the file that a headline cannot have would become text of the title. */
  @Test
  void refusesWhatWouldBeReadDifferently() {
    assertEquals(
        refused(Refusal.ARCHIVED_TEXT_READ_DIFFERENTLY, 18),
        inFile(at("::"), "#+FILETAGS: :a-b:\n* a\n* b\n", 0));
  }

  /** Found by the fuzzer (seeds 6000014827, 6000111841). */
  @Test
  void refusesToChangeTheHeadlineAbove() {
    for (String above : List.of("** TODO\t", "** a\r\t")) {
      assertEquals(
          refused(Refusal.HEADLINE_READ_DIFFERENTLY, 4),
          add(at("archive.org::* X"), "* a\n", "* X\n" + above + "\n"));
    }
  }

  @Test
  void refusesWithOtherRules() {
    ArchiveRules reversed =
        new ArchiveRules(true, false, InheritedTags.NEVER, true, ArchiveRules.DEFAULTS.context());
    ArchiveRules done =
        new ArchiveRules(false, true, InheritedTags.NEVER, true, ArchiveRules.DEFAULTS.context());
    assertEquals(
        refused(Refusal.ARCHIVE_PLACE, 0), add(at("archive.org::"), reversed, "* a\n", "text\n"));
    assertEquals(
        refused(Refusal.ARCHIVE_PLACE, 0), add(at("archive.org::* X"), reversed, "* a\n", "* X\n"));
    assertEquals(
        refused(Refusal.REPEATING_ENTRY, 0),
        add(at("archive.org::"), done, "* TODO a\n<2024-02-29 Thu +1w>\n", "* x\n"));
  }

  private static final Map<String, String> FILES =
      Map.of("input.org", "* a\n** b\ntext\n* c\n", "input.org_archive", "* x\n");

  private static PairResult archive(Session session, Archiving.InTwoFiles two, String then)
      throws IOException {
    boolean exists = Files.exists(two.archive());
    var requests = session.requests(NOW);
    var add =
        exists
            ? requests.onFile(two.add(true), two.archive())
            : requests.creating(two.add(false), two.archive());
    var remove = session.request(two.remove(), 0, NOW);
    Files.writeString(session.file, then);
    return session.coordinator.submitPair(add, remove).join();
  }

  private static Archiving.InTwoFiles displayed(Session session) {
    return assertInstanceOf(
        Archiving.InTwoFiles.class, Archiving.of(session.displayed(), 0, session.home));
  }

  /** What the archive received is the text as displayed: another one must not disappear. */
  @Test
  void aChildThatHasChangedStays() throws IOException {
    try (Session session =
        new Session(directory, Preferences.DEFAULTS, FILES, WritePolicy.ALWAYS)) {
      String changed = FILES.get("input.org").replace("text", "other text");
      var result =
          assertInstanceOf(
              PairResult.NothingDone.class, archive(session, displayed(session), changed));
      assertEquals(
          new WriteResult.Refused(List.of(new ByOperation("operation.archived-entry-changed"))),
          result.result());
      assertEquals(changed, Session.read(session.file));
      assertEquals("* x\n", Session.read(session.org.resolve("input.org_archive")));
    }
  }

  /** The rest of the file may change: the entry is found again. */
  @Test
  void anotherEntryMayChange() throws IOException {
    try (Session session =
        new Session(directory, Preferences.DEFAULTS, FILES, WritePolicy.ALWAYS)) {
      var done =
          assertInstanceOf(
              PairResult.Done.class,
              archive(session, displayed(session), "* new\n" + FILES.get("input.org")));
      assertEquals("* new\n* c\n", Session.read(session.file));
      assertInstanceOf(
          PairResult.Done.class,
          session.coordinator.undoPair(done.first().undo(), done.second().undo()).join());
      assertEquals("* new\n" + FILES.get("input.org"), Session.read(session.file));
      assertEquals("* x\n", Session.read(session.org.resolve("input.org_archive")));
    }
  }

  /** The bytes are those of Emacs; the coordinator does not create the directory. */
  @Test
  void aMissingDirectoryIsRefused() throws IOException {
    OperationCase one = OperationCase.all().get("archive-location-missing-directory");
    assertAsEmacs(one);
    try (Session session =
        new Session(directory, Preferences.DEFAULTS, one.files(), WritePolicy.ALWAYS)) {
      Map<String, String> before = Session.tree(session.home);
      var result =
          assertInstanceOf(
              PairResult.NothingDone.class,
              archive(session, displayed(session), one.files().get("input.org")));
      var reasons = assertInstanceOf(WriteResult.Refused.class, result.result()).reasons();
      var failed = assertInstanceOf(WriteFailed.class, reasons.getFirst());
      assertEquals(Step.LOCATE, failed.step());
      assertEquals(before, Session.tree(session.home));
    }
  }

  @Test
  void anExtensionInCapitalsIsTheSame() {
    assertAsEmacs(OperationCase.all().get("archive-location-org-extension-capitals"));
  }

  private static void assertAsEmacs(OperationCase one) {
    for (String profile : one.profiles()) {
      assertEquals(
          one.expectedFiles(profile),
          Replay.run(one, profile, one.files(), 0, OperationRegistry.COMMANDS).files());
    }
  }

  /** One entry disappears and one appears: nothing is lost, and the gate agrees. Shows the seed. */
  @Test
  void archivesInGeneratedFiles() {
    int written = 0;
    int runs = 3_000;
    for (int seed = 0; seed < runs; seed++) {
      Random random = new Random(seed);
      String location = F14Cases.LOCATIONS.get(random.nextInt(F14Cases.LOCATIONS.size()));
      Preferences preferences = at(location);
      OrgFile file = Harness.file(preferences, SOURCE, GeneratedFilesTest.text(random));
      int entries = file.document().allEntries().size();
      if (entries == 0) {
        continue;
      }
      int entry = random.nextInt(entries);
      var result =
          Harness.run(
              new ArchiveInFile(HOME, ArchiveRules.DEFAULTS), file, entry, preferences, NOW);
      assertFalse(result instanceof Harness.Result.Stopped, "seed " + seed + ": " + result);
      if (result instanceof Harness.Result.Written(var after, var _)) {
        written++;
        for (String line : file.document().source().text().split("[\r\n]+")) {
          assertTrue(
              line.replace("\uFEFF", "").startsWith("*") || after.text().contains(line.strip()),
              "seed " + seed);
        }
      }
    }
    assertTrue(written > runs / 4, written + " plans of " + runs);
  }

  @Test
  void onlyTheHalfThatAddsWritesArchives() {
    var two =
        assertInstanceOf(
            Archiving.InTwoFiles.class,
            Archiving.of(Harness.file(Preferences.DEFAULTS, SOURCE, "* a\n"), 0, HOME));
    assertTrue(two.add(true).writesArchives());
    assertFalse(two.remove().writesArchives());
    assertFalse(new ArchiveInFile(HOME, ArchiveRules.DEFAULTS).writesArchives());
  }

  @Test
  void describesNothingOfTheText() {
    OrgFile file = Harness.file(Preferences.DEFAULTS, SOURCE, "* secret\n");
    var two = assertInstanceOf(Archiving.InTwoFiles.class, Archiving.of(file, 0, HOME));
    for (Object one : List.of(two, two.add(true), two.add(false), two.remove())) {
      assertFalse(one.toString().contains("secret") || one.toString().contains("oracle"));
    }
  }
}
