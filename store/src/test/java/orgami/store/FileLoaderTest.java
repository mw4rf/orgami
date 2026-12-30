package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.FileLoader.LoadResult;
import orgami.store.ReadOnlyReason.Archive;
import orgami.store.ReadOnlyReason.Check;
import orgami.store.ReadOnlyReason.LoneCarriageReturns;
import orgami.store.ReadOnlyReason.NoFingerprint;
import orgami.store.ReadOnlyReason.NotLossless;
import orgami.store.ReadOnlyReason.NotUtf8;
import orgami.store.ReadOnlyReason.OutsideRoots;
import orgami.store.ReadOnlyReason.TooLarge;
import orgami.store.ReadOnlyReason.WriteProtected;

class FileLoaderTest {
  private static final Path ROOT = Path.of("/org").toAbsolutePath();
  private static final Path FILE = ROOT.resolve("notes.org");
  private static final String TEXT = "* TODO Water the plants\nBody\n";
  private static final long LIMIT = 1000;

  private Instant now = Instant.parse("2026-01-02T03:04:05Z");
  private final MemoryFileOps ops = new MemoryFileOps(() -> now = now.plusMillis(1));

  FileLoaderTest() {
    ops.putDirectory(ROOT);
  }

  private static WorkspaceSettings settings(Path root) {
    return new WorkspaceSettings(
        List.of(root), List.of("**/*.org"), List.of(), List.of("**/*.org_archive"), LIMIT);
  }

  private static FileLoader loader(FileOps ops) {
    return new FileLoader(ops, settings(ROOT), SyntaxResolver.DEFAULTS);
  }

  private static FileSnapshot load(FileLoader loader, Path path) {
    return assertInstanceOf(LoadResult.Loaded.class, loader.load(path, Optional.empty()))
        .snapshot();
  }

  private FileSnapshot load(Path path) {
    return load(loader(ops), path);
  }

  private FileSnapshot load(String content) {
    ops.putFile(FILE, bytes(content));
    return load(FILE);
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static void assertReadOnly(FileSnapshot snapshot, ReadOnlyReason... reasons) {
    assertEquals(List.of(reasons), snapshot.readOnlyReasons());
    assertEquals(Optional.empty(), snapshot.writable());
  }

  @Test
  void ordinaryFileIsWritableAndHoldsWhatWasRead() throws FileOpsException {
    FileSnapshot snapshot = load(TEXT);

    assertEquals(List.of(), snapshot.readOnlyReasons());
    OrgText content = snapshot.writable().orElseThrow();
    assertSame(content, snapshot.content());
    assertEquals(TEXT, content.source().text());
    assertEquals(TEXT, content.document().text());
    assertEquals(1, content.document().entries().size());
    assertEquals(SyntaxSettings.DEFAULTS, content.settings());
    assertEquals(Optional.of(Fingerprint.of(bytes(TEXT))), content.fingerprint());
    assertEquals(FILE, snapshot.path());
    assertEquals(Optional.of(FILE), snapshot.realPath());
    assertEquals(Optional.of(ops.stat(FILE)), snapshot.stat());
  }

  @Test
  void emptyFileAndEveryKindOfLineFeedAreWritable() {
    for (String text : List.of("", "x", "\uFEFF* A\n", "* A\r\nb\r\n", "* A\r\nb\nc\rd")) {
      FileSnapshot snapshot = load(text);
      assertEquals(text, snapshot.writable().orElseThrow().document().text());
    }
  }

  // The read-only conditions of plan/SAFETY.md §9, one test each.

  @Test
  void invalidUtf8IsShownAndCannotBeWritten() {
    ops.putFile(FILE, new byte[] {'*', ' ', 'c', 'a', 'f', (byte) 0xE9, '\n'});

    FileSnapshot snapshot = load(FILE);

    assertReadOnly(snapshot, new NotUtf8(5));
    DisplayText shown = assertInstanceOf(DisplayText.class, snapshot.content());
    assertEquals("* caf\uFFFD\n", shown.displayOnly());
  }

  @Test
  void parserThatChangesTheTextMakesReadOnly() {
    assertNotLossless(
        Check.TEXT, (source, settings) -> parse(source.text().stripTrailing(), settings));
  }

  @Test
  void parserThatLeavesTextOutOfTheTreeMakesReadOnly() {
    assertNotLossless(
        Check.TILING,
        (source, settings) -> new Document(source, Optional.empty(), Optional.empty(), List.of()));
  }

  @Test
  void parserThatFailsMakesReadOnly() {
    assertNotLossless(
        Check.PARSING,
        (source, settings) -> {
          throw new IllegalStateException("defect");
        });
  }

  @Test
  void textThatDoesNotEncodeToTheBytesIsNotLossless() {
    SourceText decoded = SourceText.of(TEXT);
    Document document = OrgParser.parse(decoded, SyntaxSettings.DEFAULTS);

    assertEquals(Optional.empty(), OrgText.firstFailure(bytes(TEXT), decoded, document));
    assertEquals(
        Optional.of(Check.ENCODING), OrgText.firstFailure(bytes(TEXT + " "), decoded, document));
  }

  private static Document parse(String text, SyntaxSettings settings) {
    return OrgParser.parse(SourceText.of(text), settings);
  }

  private void assertNotLossless(Check failed, OrgText.Parser parser) {
    ops.putFile(FILE, bytes(TEXT));

    FileSnapshot snapshot =
        load(new FileLoader(ops, settings(ROOT), SyntaxResolver.DEFAULTS, parser), FILE);

    assertReadOnly(snapshot, new NotLossless(failed));
    assertEquals(TEXT, assertInstanceOf(DisplayText.class, snapshot.content()).displayOnly());
  }

  @Test
  void fileLargerThanTheLimitIsShownReadOnly() {
    assertEquals(List.of(), load("x".repeat((int) LIMIT)).readOnlyReasons());

    FileSnapshot snapshot = load("x".repeat((int) LIMIT + 1));

    assertReadOnly(snapshot, new TooLarge(LIMIT + 1, LIMIT));
    assertInstanceOf(OrgText.class, snapshot.content());
  }

  @Test
  void hugeFileIsNotEvenRead() {
    ops.putFile(FILE, new byte[(int) FileLoader.ALWAYS_READ + 1]);
    FaultyFileOps recorded = new FaultyFileOps(ops, call -> Action.PASS);

    FileSnapshot snapshot = load(loader(recorded), FILE);

    assertReadOnly(snapshot, new TooLarge(FileLoader.ALWAYS_READ + 1, LIMIT));
    assertInstanceOf(UnreadContent.class, snapshot.content());
    assertFalse(recorded.calls().stream().anyMatch(call -> call.kind() == Kind.READ));
  }

  @Test
  void fileOutsideTheRootsIsReadOnly() {
    Path outside = Path.of("/elsewhere/notes.org").toAbsolutePath();
    ops.putDirectory(outside.getParent());
    ops.putFile(outside, bytes(TEXT));
    ops.putLink(FILE, outside);

    FileSnapshot snapshot = load(FILE);

    assertReadOnly(snapshot, new OutsideRoots(outside));
    assertInstanceOf(OrgText.class, snapshot.content());
  }

  @Test
  void rootThatIsLinkHoldsItsFiles() {
    Path real = Path.of("/volume/org").toAbsolutePath();
    ops.putDirectory(real);
    ops.putFile(real.resolve("notes.org"), bytes(TEXT));
    ops.putLink(Path.of("/link").toAbsolutePath(), real);

    FileSnapshot snapshot =
        load(
            new FileLoader(
                ops, settings(Path.of("/link").toAbsolutePath()), SyntaxResolver.DEFAULTS),
            Path.of("/link/notes.org").toAbsolutePath());

    assertTrue(snapshot.writable().isPresent());
    assertEquals(Optional.of(real.resolve("notes.org")), snapshot.realPath());
  }

  @Test
  void archiveIsReadOnlyEvenBehindLinkWithAnotherName() {
    Path archive = ROOT.resolve("notes.org_archive");
    ops.putFile(archive, bytes(TEXT));
    ops.putLink(FILE, archive);

    assertReadOnly(load(archive), new Archive());
    assertReadOnly(load(FILE), new Archive());
  }

  @Test
  void fileTheSystemRefusesToWriteIsReadOnly() throws FileOpsException {
    ops.putFile(FILE, bytes(TEXT));

    ops.setPermissions(FILE, PosixFilePermissions.fromString("r--r--r--"));
    assertReadOnly(load(FILE), new WriteProtected());

    ops.setPermissions(FILE, PosixFilePermissions.fromString("rw-r--r--"));
    ops.setPermissions(ROOT, PosixFilePermissions.fromString("r-xr-xr-x"));
    assertReadOnly(load(FILE), new WriteProtected());
  }

  @Test
  void fileThatCannotBeReadHasNoFingerprint() throws FileOpsException {
    ops.putFile(FILE, bytes(TEXT));
    ops.setPermissions(FILE, PosixFilePermissions.fromString("-w-------"));

    FileSnapshot snapshot = load(FILE);

    assertReadOnly(snapshot, new NoFingerprint("read " + FILE + ": access denied"));
    assertEquals(Optional.empty(), snapshot.content().fingerprint());
    assertEquals(Optional.empty(), snapshot.stat());
  }

  @Test
  void loneCarriageReturnsMakeReadOnly() {
    assertReadOnly(load("* A\r* B\r"), new LoneCarriageReturns(2));
  }

  @Test
  void everyReasonIsGiven() {
    ops.putFile(FILE, new byte[] {(byte) 0xFF});
    Path archive = ROOT.resolve("old.org_archive");
    ops.putFile(archive, new byte[] {(byte) 0xFF});

    assertReadOnly(load(archive), new NotUtf8(0), new Archive());
  }

  // The settings.

  @Test
  void settingsComeFromTheCaller() {
    ops.putFile(FILE, bytes("* WAIT x\n"));
    SyntaxSettings waiting = new SyntaxSettings(Set.of("WAIT"));
    SyntaxResolver resolver =
        (file, text) ->
            file.equals(FILE) && text.text().contains("WAIT") ? waiting : SyntaxSettings.DEFAULTS;

    OrgText content =
        load(new FileLoader(ops, settings(ROOT), resolver), FILE).writable().orElseThrow();

    assertEquals(waiting, content.settings());
    Document document = content.document();
    Span keyword = document.entries().getFirst().headline().keyword().orElseThrow();
    assertEquals("WAIT", document.source().text(keyword));
  }

  @Test
  void settingsThatCannotBeComputedMakeReadOnly() {
    ops.putFile(FILE, bytes(TEXT));
    SyntaxResolver failing = (file, text) -> new SyntaxSettings(Set.of(text.text()));

    for (SyntaxResolver resolver : List.of(failing, (SyntaxResolver) (file, text) -> null)) {
      assertReadOnly(
          load(new FileLoader(ops, settings(ROOT), resolver), FILE),
          new NotLossless(Check.SETTINGS));
    }
  }

  // Reading while other programs write.

  @Test
  void fileThatChangesWhileBeingReadIsReadAgain() {
    ops.putFile(FILE, bytes("old"));
    // The calls are: real path, stat, read, real path, stat.
    for (int moment : List.of(2, 4)) {
      FaultyFileOps interrupted =
          new FaultyFileOps(
              ops,
              call -> {
                if (call.index() == moment) {
                  ops.putFile(FILE, bytes("new, just before call " + moment));
                }
                return Action.PASS;
              });

      FileSnapshot snapshot = load(loader(interrupted), FILE);

      assertEquals(
          2, interrupted.calls().stream().filter(call -> call.kind() == Kind.READ).count());
      assertConsistent(snapshot, "new, just before call " + moment);
    }
  }

  @Test
  void changeJustAfterTheReadingStaysVisible() throws FileOpsException {
    ops.putFile(FILE, bytes("old"));
    FaultyFileOps interrupted =
        new FaultyFileOps(
            ops,
            call -> {
              if (call.index() == 5) {
                ops.putFile(FILE, bytes("new"));
              }
              return Action.PASS;
            });

    FileSnapshot snapshot = load(loader(interrupted), FILE);

    assertEquals("old", snapshot.writable().orElseThrow().source().text());
    assertNotEquals(Optional.of(ops.stat(FILE)), snapshot.stat());
  }

  @Test
  void linkThatChangesTargetWhileBeingReadIsReadAgain() throws FileOpsException {
    Path first = ROOT.resolve("first");
    Path second = ROOT.resolve("second");
    ops.putFile(first, bytes("one"));
    ops.putFile(second, bytes("two"));
    ops.putLink(FILE, first);
    FaultyFileOps interrupted =
        new FaultyFileOps(
            ops,
            call -> {
              if (call.kind() == Kind.READ && call.path().equals(first)) {
                ops.putLink(FILE, second);
              }
              return Action.PASS;
            });

    FileSnapshot snapshot = load(loader(interrupted), FILE);

    assertEquals("two", snapshot.writable().orElseThrow().source().text());
    assertEquals(Optional.of(ops.stat(second)), snapshot.stat());
  }

  private void assertConsistent(FileSnapshot snapshot, String text) {
    try {
      assertEquals(text, snapshot.writable().orElseThrow().source().text());
      assertEquals(Optional.of(Fingerprint.of(bytes(text))), snapshot.content().fingerprint());
      assertEquals(Optional.of(ops.stat(FILE)), snapshot.stat());
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void fileThatNeverStopsChangingGivesNoSnapshot() {
    ops.putFile(FILE, bytes("old"));
    int[] reads = {0};
    FaultyFileOps restless =
        new FaultyFileOps(
            ops,
            call -> {
              if (call.kind() == Kind.READ) {
                ops.putFile(FILE, bytes("version " + reads[0]++));
              }
              return Action.PASS;
            });

    assertInstanceOf(LoadResult.Unstable.class, loader(restless).load(FILE, Optional.empty()));
    assertEquals(FileLoader.ATTEMPTS, reads[0]);
  }

  @Test
  void whatIsNoRegularFileIsMissing() {
    ops.putLink(ROOT.resolve(".#notes.org"), Systems.lockTarget("user@host.1:2"));

    for (Path path : List.of(FILE, ROOT, ROOT.resolve(".#notes.org"))) {
      assertInstanceOf(LoadResult.Missing.class, loader(ops).load(path, Optional.empty()));
    }
  }

  @Test
  void sameBytesKeepTheParsedContent() throws FileOpsException {
    FileSnapshot first = load(TEXT);
    ops.putFile(FILE, bytes(TEXT));

    FileSnapshot touched =
        assertInstanceOf(LoadResult.Loaded.class, loader(ops).load(FILE, Optional.of(first)))
            .snapshot();

    assertSame(first.content(), touched.content());
    assertNotEquals(first.stat(), touched.stat());
    assertEquals(Optional.of(ops.stat(FILE)), touched.stat());
    assertNotSame(first.content(), load(FILE).content());
  }

  @Test
  void descriptionsHoldNoContent() {
    FileSnapshot valid = load("* secret\n");
    ops.putFile(FILE, new byte[] {'s', 'e', 'c', 'r', 'e', 't', (byte) 0xFF});

    for (FileSnapshot snapshot : List.of(valid, load(FILE))) {
      assertTrue(snapshot.toString().contains(FILE.toString()));
      assertFalse(snapshot.toString().contains("secret"));
    }
  }

  @Test
  void realFileIsLoaded(@TempDir Path directory) throws IOException {
    Systems.needPosix();
    Path file = directory.resolve("notes.org");
    Files.writeString(file, TEXT);
    FileLoader loader =
        new FileLoader(new RealFileOps(), settings(directory), SyntaxResolver.DEFAULTS);

    assertEquals(TEXT, load(loader, file).writable().orElseThrow().source().text());

    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--------"));
    assertReadOnly(load(loader, file), new WriteProtected());
    Files.write(directory.resolve("latin.org"), new byte[] {(byte) 0xE9});
    assertReadOnly(load(loader, directory.resolve("latin.org")), new NotUtf8(0));
  }
}
