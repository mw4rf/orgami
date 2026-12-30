package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.LinkChanges.Changed;
import orgami.engine.links.LinkChanges.Reason;
import orgami.engine.links.Resolution.Found;
import orgami.engine.operations.ChangePaths;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.FileCommand;
import orgami.store.FileLook;
import orgami.store.FileOperation;
import orgami.store.FileResult;
import orgami.store.OrgText;
import orgami.store.Refusal;
import orgami.store.Retention;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WorkspaceSnapshot;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** Links after a file or a folder has got another path, on real files (plan/M10.md, M10-T12). */
class LinkChangesTest {
  private static final OperationRequests REQUESTS =
      new OperationRequests(Preferences.DEFAULTS, Clock.systemUTC());

  @TempDir Path temporary;
  private Path home;
  private Path root;

  @BeforeEach
  void findHome() throws IOException {
    home = temporary.toRealPath();
    root = home.resolve("org");
  }

  /** An open workspace. */
  private final class Desk implements AutoCloseable {
    final WorkspaceSettings settings =
        new WorkspaceSettings(
            List.of(root), List.of("**/*.org"), List.of(), List.of("**/*.org_archive"), 1 << 20);
    final Workspace workspace;
    final WriteCoordinator coordinator;

    Desk(Map<String, String> files) throws IOException {
      for (Map.Entry<String, String> file : files.entrySet()) {
        Path path = root.resolve(file.getKey());
        Files.createDirectories(path.getParent());
        Files.writeString(path, file.getValue());
      }
      workspace =
          Workspace.open(settings, new SettingsReader(Preferences.DEFAULTS)::syntax, Runnable::run);
      coordinator =
          WriteCoordinator.open(
              workspace,
              home.resolve("application"),
              new Retention(30, 200),
              WritePolicy.ALWAYS,
              Runnable::run);
      assertEquals(Optional.empty(), coordinator.started().join().obstacle());
      workspace.refresh().join();
    }

    LinkResolver resolver() {
      WorkspaceSnapshot now = workspace.current();
      List<FileIndex> files = new ArrayList<>();
      SettingsReader reader = new SettingsReader(Preferences.DEFAULTS);
      now.files()
          .forEach((path, file) -> {
            var document = ((OrgText) file.content()).document();
            files.add(FileIndex.of(new OrgFile(path, document, reader.settings(document))));
          });
      return new LinkResolver(LinkIndex.of(WorkspaceIndex.of(files)), List.of(root), home);
    }

    OtherNames names() {
      return new OtherNames(FileLook.otherNames(settings));
    }

    LinkChanges changes(String from, String to) {
      return LinkChanges.of(
          resolver(),
          names(),
          new FileMove(root.resolve(from), root.resolve(to)),
          file -> workspace.current().files().get(file).readOnlyReasons().isEmpty());
    }

    FileCommand command(String from, String to) {
      Path place = root.resolve(from);
      FileOperation operation =
          Files.isDirectory(place)
              ? FileOperation.moveFolder(workspace.current(), place, root.resolve(to))
              : FileOperation.move(workspace.current().files().get(place), root.resolve(to))
                  .orElseThrow();
      return new FileCommand(operation, changes(from, to).writes(REQUESTS));
    }

    FileResult.Done move(String from, String to) {
      FileResult result = coordinator.submit(command(from, to)).join();
      return assertInstanceOf(FileResult.Done.class, result, () -> describe(result));
    }

    @Override
    public void close() {
      coordinator.shutDown().join();
    }
  }

  private static String describe(FileResult result) {
    return result instanceof FileResult.NothingDone nothing
        ? nothing.why().toString()
        : "" + result;
  }

  private Map<String, String> tree() throws IOException {
    Map<String, String> found = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : paths.toList()) {
        found.put(
            WrittenPath.of(root.relativize(path)),
            Files.isDirectory(path) ? "a folder" : Files.readString(path));
      }
    }
    return found;
  }

  /** Moves a file, checks the text of another one, and that Undo gives everything back. */
  private void check(String text, String expected, String from, String to) throws IOException {
    check("a.org", "a.org", text, expected, from, to);
  }

  private void check(
      String file, String after, String text, String expected, String from, String to)
      throws IOException {
    Map<String, String> files = new TreeMap<>();
    files.put("b.org", "* B\n");
    files.put("sub/c.org", "* C\n");
    files.put("other/d.org", "* D\n");
    files.put(file, text);
    try (Desk desk = new Desk(files)) {
      Map<String, String> before = tree();
      FileResult.Done done = desk.move(from, to);
      assertEquals(expected, tree().get(after));
      assertInstanceOf(FileResult.Done.class, desk.coordinator.undo(done.undo()).join());
      assertEquals(before, tree());
    }
  }

  @Test
  void everyFormKeepsItsStyle() throws IOException {
    String here = WrittenPath.of(root);
    String text =
        """
        [[file:b.org]] [[file:b.org][b.org]] [[./b.org]] [[file:./b.org::*B][_B_]]
        [[~/org/b.org::1]] [[file:~/org/b.org]] file:b.org, <file:b.org> file:b.org::*B
        [[file+sys:b.org]] [[file+emacs:b.org::#x]] [[FILE:other/../b.org]]
        [[HERE/b.org]] [[file:HERE/b.org][x]] [[file://HERE/b.org]]
        [[b.org]] [[file:sub/c.org]] =[[file:b.org]]= [[id:x][file:b.org]] [[file:b.org::*B][file:b.org]]
        # [[file:b.org]]
        * TODO See [[file:b.org][b]] and file:b.org :tag:
        - [[file:b.org]] :: x
        | [[file:b.org]] | y |
        """
            .replace("HERE", here);
    if (!here.startsWith("/")) {
      text =
          text.replace("file://" + here, "file:///" + here).replace("[[" + here, "[[file:" + here);
    }
    String moved =
        text.replace("other/../b.org", "b.org")
            .replaceAll(
                "(?<!id:x\\]\\[file:|\\]\\[|\\[\\[|B\\]\\[file:|=\\[\\[file:)b\\.org",
                "sub/new.org");
    check(text, moved, "b.org", "sub/new.org");
  }

  /** A path with blanks is a link only between brackets. */
  @Test
  void aPlainLinkGetsBracketsIfThePathWantsThem() throws IOException {
    check(
        "See file:b.org::*B, or <file:b.org>.\r\n",
        "See [[file:Un \u00E9t\u00E9 [1].org::*B]], or <file:Un \u00E9t\u00E9 [1].org>.\r\n"
            .replace("[1].org::*B]]", "\\[1\\].org::*B]]"),
        "b.org",
        "Un \u00E9t\u00E9 [1].org");
  }

  /** What is inside the moved file leads where it led. */
  @Test
  void theLinksOfAMovedFileFollowItsFolder() throws IOException {
    check(
        "a.org",
        "sub/deep.org",
        "[[file:b.org]] [[file:sub/c.org]] [[./pictures/x.png]] [[file:a.org::*T]] [[file:::*T]]\n"
            + "[[file:~/org/b.org]] [[https://a.example/b.org]] [[*T]]\n* T\n",
        "[[file:../b.org]] [[file:c.org]] [[../pictures/x.png]] [[file:deep.org::*T]] [[file:::*T]]\n"
            + "[[file:~/org/b.org]] [[https://a.example/b.org]] [[*T]]\n* T\n",
        "a.org",
        "sub/deep.org");
  }

  @Test
  void aFolderTakesTheLinksIntoItAlong() throws IOException {
    check(
        "[[file:sub/c.org]] [[file:sub/pic.png]] [[file:sub/]] [[file:subway.org]] [[./sub]]\n",
        "[[file:other/s/c.org]] [[file:other/s/pic.png]] [[file:other/s/]] [[file:subway.org]]"
            + " [[./other/s]]\n",
        "sub",
        "other/s");
    check(
        "sub/e.org",
        "other/s/e.org",
        "[[file:c.org]] [[../b.org]] [[file:../sub/c.org]]\n",
        "[[file:c.org]] [[../../b.org]] [[file:c.org]]\n",
        "sub",
        "other/s");
  }

  /** The rules are those of the archive commands; what is made of the own name is no name. */
  @Test
  void archiveLocationsThatNameTheFileFollowToo() throws IOException {
    check(
        "#+ARCHIVE: b.org::* Old\n#+ARCHIVE: %s_archive::\n* A\n"
            + ":PROPERTIES:\n:K: b.org\n:ARCHIVE:  ~/org/b.org::\n:END:\n",
        "#+ARCHIVE: sub/100%%.org::* Old\n#+ARCHIVE: %s_archive::\n* A\n"
            + ":PROPERTIES:\n:K: b.org\n:ARCHIVE:  ~/org/sub/100%.org::\n:END:\n"
                .replace("100%.", "100%%."),
        "b.org",
        "sub/100%.org");
  }

  @Test
  void aLinkOnTwoLinesGoesOnOne() throws IOException {
    check(
        "- see [[file:my\n  note.org][my\n  note]] there\n",
        "- see [[file:your note.org][my\n  note]] there\n",
        "my note.org",
        "your note.org",
        "my note.org");
  }

  /** A block that nothing closes is text for Org, with the links in its first line. */
  @Test
  void aLinkOnALineThatOpensABlockAloneFollows() throws IOException {
    String text =
        """
        #+begin_quote [[file:b.org][b]] and file:b.org::*B
        * A
        #+begin_example x
        #+begin_example* [[file:b.org]] =[[file:b.org]]=\t
        #+end_src <file:b.org>
        :x:
        #+begin_src org
        [[file:b.org]]
        #+end_src
        - item
          #+begin_quote file:b.org
        """;
    String moved =
        """
        #+begin_quote [[file:sub/new.org][b]] and file:sub/new.org::*B
        * A
        #+begin_example x
        #+begin_example* [[file:sub/new.org]] =[[file:b.org]]=\t
        #+end_src <file:sub/new.org>
        :x:
        #+begin_src org
        [[file:b.org]]
        #+end_src
        - item
          #+begin_quote file:sub/new.org
        """;
    check(text, moved, "b.org", "sub/new.org");
    check(text.replace("\n", "\r\n"), moved.replace("\n", "\r\n"), "b.org", "sub/new.org");
  }

  /** The line that opens the block goes on with what came after the path. */
  @Test
  void aLinkOnTwoLinesThatOpenABlockAloneGoesOnOne() throws IOException {
    check(
        "* A\n#+begin_quote [[file:my\n  note.org][x]] file:my \nand [[file:my\nnote.org]]\n",
        "* A\n#+begin_quote [[file:your note.org][x]] file:my \nand [[file:your note.org]]\n",
        "my note.org",
        "your note.org",
        "my note.org");
    check(
        "[[file:my\n#+end_quote\nnote.org]] x\n",
        "[[file:your note.org]] x\n",
        "my #+end_quote note.org",
        "your note.org",
        "my #+end_quote note.org");
  }

  /** The same beside the lines whose links Org does not see, and which Emacs opens. */
  @Test
  void linksBesideALineThatOpensABlockAloneFollowInEveryPlace() throws IOException {
    String text =
        """
        #+begin_example <LINK>
        #+DESCRIPTION: <LINK> <LINK>
        # <LINK>
        * A
        :PROPERTIES:
        :SEE: <LINK> <LINK>
        :END:
        #+begin_example <LINK>
        # <LINK>
        #+begin_quote
        #+CAPTION: <LINK> and <LINK>
        #+end_src <LINK>
        :NOTES:
        #+begin_verse <LINK>
        # <LINK>
        #+KEY: <LINK>
        :END:
        :x:
        #+begin_comment
        #+begin_comment <LINK>
        <LINK>
        #+end_comment
        #+end_comment <LINK>
        * B
        - item <LINK>
          #+begin_center <LINK>
          # <LINK>
        """;
    String moved = text.replace("<LINK>", "[[file:sub/new 1.org]]");
    text = text.replace("<LINK>", "[[file:b.org]]");
    check(text, moved, "b.org", "sub/new 1.org");
    check(text.replace("\n", "\r\n"), moved.replace("\n", "\r\n"), "b.org", "sub/new 1.org");
    // Org reads the inner opening as text of the comment, which ends where the first end is.
    check(
        "#+begin_comment\n#+begin_comment [[file:my\nnote.org]] x\n#+end_comment\n",
        "#+begin_comment\n#+begin_comment [[file:your note.org]] x\n#+end_comment\n",
        "my note.org",
        "your note.org",
        "my note.org");
  }

  /** Whatever stands around the links, the plan says all that a rename changes. */
  @Test
  void noLineThatOpensOrClosesAloneStopsARename() throws IOException {
    List<String> links =
        List.of(
            "[[file:my note.org]]",
            "[[file:my\nnote.org]]",
            "<file:my note.org>",
            "[[./my note.org][x]] [[file:my note.org]]");
    List<String> lines =
        List.of(
            "#+begin_example",
            "#+begin_example LINK",
            "#+end_example",
            "#+begin_quote LINK",
            "#+end_quote LINK",
            "#+begin_comment",
            "#+begin_comment LINK",
            "#+end_comment",
            "# LINK",
            "#+CAPTION: LINK",
            "#+KEY: LINK LINK",
            ":NOTES:",
            ":END:",
            "LINK",
            "- LINK",
            "  #+begin_quote LINK",
            "| LINK |",
            "",
            "* LINK",
            "* A\n:PROPERTIES:\n:SEE: [[file:my note.org]] [[file:my note.org]]\n:END:");
    int changed = 0;
    Path base = home;
    for (int seed = 0; seed < 150; seed++) {
      home = Files.createDirectory(base.resolve("w" + seed)).toRealPath();
      root = home.resolve("org");
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder();
      for (int i = 0; i < 14; i++) {
        String line = lines.get(random.nextInt(lines.size()));
        text.append(line.replace("LINK", links.get(random.nextInt(links.size())))).append('\n');
      }
      String made = random.nextInt(4) == 0 ? text.toString().replace("\n", "\r\n") : text + "";
      try (Desk desk = new Desk(Map.of("a.org", made, "my note.org", "* B\n"))) {
        Map<String, String> before = tree();
        FileResult result =
            desk.coordinator.submit(desk.command("my note.org", "your note.org")).join();
        FileResult.Done done = assertInstanceOf(FileResult.Done.class, result, "seed " + seed);
        changed += tree().get("a.org").equals(made) ? 0 : 1;
        assertInstanceOf(FileResult.Done.class, desk.coordinator.undo(done.undo()).join());
        assertEquals(before, tree(), "seed " + seed);
      }
    }
    assertTrue(changed > 100, "changed " + changed);
  }

  /** On one line, the path would make a property of what is a text in a drawer. */
  @Test
  void aLinkThatWouldMakeAPropertyRefusesTheWhole() throws IOException {
    String text = "* A\n:PROPERTIES:\n:SEE: [[file:my\nnote.org]]\n:END:\n";
    try (Desk desk = new Desk(Map.of("a.org", text, "my note.org", "* B\n"))) {
      Map<String, String> before = tree();
      FileResult result =
          desk.coordinator.submit(desk.command("my note.org", "your note.org")).join();
      assertEquals(
          new WriteResult.Refused(
              List.of(new Refusal.ByOperation("operation.link-read-differently"))),
          assertInstanceOf(FileResult.NothingDone.class, result).why());
      assertEquals(before, tree());
    }
  }

  private void check(String text, String expected, String from, String to, String extra)
      throws IOException {
    Files.createDirectories(root);
    Files.writeString(root.resolve(extra), "* X\n");
    check(text, expected, from, to);
  }

  @Test
  void whatCannotFollowIsSaidAndStays() throws IOException {
    String left =
        "#+LINK: doc file:~/org/%s\n#+INCLUDE: \"b.org::*B\" :lines 1\n#+SETUPFILE: b.org\n"
            + "#+SETUPFILE: https://a.example/b.org\n[[doc:b.org]] [[doc:sub/c.org]]\n";
    String archive = "[[file:b.org]] [[file:sub/c.org]]\n";
    try (Desk desk =
        new Desk(
            Map.of(
                "a.org",
                left + "[[file:b.org]]\n",
                "b.org",
                "* B\n",
                "sub/c.org",
                "* C\n",
                "a.org_archive",
                archive))) {
      LinkChanges changes = desk.changes("b.org", "new.org");
      assertEquals(Map.of(root.resolve("a.org"), new Changed(1, 0)), changes.changed());
      assertEquals(
          Map.of(
              root.resolve("a.org"),
              Map.of(Reason.ABBREVIATED, 1, Reason.INCLUDED, 2),
              root.resolve("a.org_archive"),
              Map.of(Reason.READ_ONLY, 1)),
          changes.left());
      assertFalse(changes.toString().contains("a.org"));
      desk.move("b.org", "new.org");
      assertEquals(left + "[[file:new.org]]\n", tree().get("a.org"));
      assertEquals(archive, tree().get("a.org_archive"));
      assertTrue(desk.changes("sub/c.org", "sub/x.org").changed().isEmpty());
    }
  }

  @Test
  void identifiersNeedNothing() throws IOException {
    String linked = "* B\n:PROPERTIES:\n:ID: one\n:END:\n";
    try (Desk desk = new Desk(Map.of("a.org", "[[id:one]]\n", "b.org", linked))) {
      assertTrue(desk.changes("b.org", "new.org").isEmpty());
      desk.move("b.org", "new.org");
      LinkResolver resolver = desk.resolver();
      FoundLink link = links(resolver, root.resolve("a.org")).getFirst();
      assertEquals(
          root.resolve("new.org"), assertInstanceOf(Found.class, resolver.resolve(link)).file());
      assertEquals(
          Map.of(root.resolve("a.org"), 1),
          LinkChanges.leadingTo(resolver, desk.names(), root.resolve("new.org")));
    }
  }

  @Test
  void theLinksToAFileAreCountedWhateverTheySearch() throws IOException {
    String text = "[[file:b.org::*B]] [[file:b.org::*None]] file:b.org [[file:a.org]] [[doc:x]]\n";
    try (Desk desk = new Desk(Map.of("a.org", text, "b.org", "* B\n[[file:b.org]]\n"))) {
      assertEquals(
          Map.of(root.resolve("a.org"), 3),
          LinkChanges.leadingTo(desk.resolver(), desk.names(), root.resolve("b.org")));
    }
  }

  @Test
  void theLinksIntoAFolderAreCountedFromOutsideOnly() throws IOException {
    String text = "[[file:sub/b.org]] [[file:sub/deep/c.png]] [[file:sub]] [[file:subject.org]]\n";
    try (Desk desk =
        new Desk(
            Map.of(
                "a.org",
                text,
                "sub/b.org",
                "[[file:d.org]]\n",
                "sub/d.org",
                "",
                "subject.org",
                ""))) {
      assertEquals(
          Map.of(root.resolve("a.org"), 3),
          LinkChanges.leadingTo(desk.resolver(), OtherNames.NONE, root.resolve("sub")));
    }
  }

  /** The names around a link may make something else of it: then nothing is done at all. */
  @Test
  void aLinkThatWouldBeReadOtherwiseRefusesTheWhole() throws IOException {
    if (!orgami.engine.Files.canBeNamed("x|y.org")) {
      return;
    }
    try (Desk desk =
        new Desk(
            Map.of("a.org", "| [[file:b.org]] |\n", "b.org", "* B\n", "c.org", "file:b.org"))) {
      Map<String, String> before = tree();
      FileResult result = desk.coordinator.submit(desk.command("b.org", "x|y.org")).join();
      assertEquals(
          new WriteResult.Refused(
              List.of(new Refusal.ByOperation("operation.link-read-differently"))),
          assertInstanceOf(FileResult.NothingDone.class, result).why());
      assertEquals(before, tree());
    }
  }

  // --- Where Org sees no objects ----------------------------------------------

  /** Emacs opens a link there too (oracle {@code links/places}). Several are in one value. */
  @Test
  void theLinksOfPropertiesKeywordLinesAndCommentsFollow() throws IOException {
    check(
        """
        #+DESCRIPTION: [[file:b.org][one]] and [[file:b.org][two]], =[[./b.org]]=  \s
        #+PROPERTY: SEE file:b.org
        * A
        :PROPERTIES:
        :SEE:   [[file:b.org]] [[file:b.org][two]] <file:b.org>
        :SEE+: file:b.org::*B
        :END:
        #+CAPTION: [[file:b.org]] and [[file:b.org][two]]
        [[file:b.org]]

        # [[file:b.org]], ~file:b.org~ [[file:b.org][on
        # two lines]]
        #+begin_comment
        file:b.org

        [[file:b.org]]
        #+end_comment
        """,
        """
        #+DESCRIPTION: [[file:sub/new 1.org][one]] and [[file:sub/new 1.org][two]], =[[./sub/new 1.org]]=  \s
        #+PROPERTY: SEE [[file:sub/new 1.org]]
        * A
        :PROPERTIES:
        :SEE:   [[file:sub/new 1.org]] [[file:sub/new 1.org][two]] <file:sub/new 1.org>
        :SEE+: [[file:sub/new 1.org::*B]]
        :END:
        #+CAPTION: [[file:sub/new 1.org]] and [[file:sub/new 1.org][two]]
        [[file:sub/new 1.org]]

        # [[file:sub/new 1.org]], ~[[file:sub/new 1.org]]~ [[file:sub/new 1.org][on
        # two lines]]
        #+begin_comment
        [[file:sub/new 1.org]]

        [[file:sub/new 1.org]]
        #+end_comment
        """,
        "b.org",
        "sub/new 1.org");
  }

  @Test
  void anArchiveLocationAndTheLinksOfItsHeadingFollowTogether() throws IOException {
    check(
        "#+ARCHIVE: b.org::* [[file:b.org][x]] file:b.org\r\n* A\r\n:PROPERTIES:\r\n"
            + ":ARCHIVE: b.org::* [[file:b.org]]\r\n:END:\r\n",
        "#+ARCHIVE: new.org::* [[file:new.org][x]] file:new.org\r\n* A\r\n:PROPERTIES:\r\n"
            + ":ARCHIVE: new.org::* [[file:new.org]]\r\n:END:\r\n",
        "b.org",
        "new.org");
  }

  /** Emacs opens nothing there. */
  @Test
  void codeAndTheAttributesOfAnElementStayUnsaid() throws IOException {
    String text =
        """
        * A
        #+ATTR_HTML: :title [[file:b.org]]
        #+NAME: [[file:b.org]]
        #+CAPTION: =[[file:b.org]]=
        | a |
        #+TBLFM: $1=[[file:b.org]]

        : [[file:b.org]]
        #+begin_src org
        [[file:b.org]]
        # [[file:b.org]]
        #+end_src
        #+CALL: x([[file:b.org]])
        """;
    try (Desk desk = new Desk(Map.of("a.org", text, "b.org", "* B\n"))) {
      assertTrue(desk.changes("b.org", "new.org").isEmpty());
      assertEquals(
          Map.of(), LinkChanges.leadingTo(desk.resolver(), desk.names(), root.resolve("b.org")));
    }
  }

  @Test
  void whatCannotFollowThereIsSaid() throws IOException {
    String text =
        """
        #+LINK: doc file:b.org::
        #+INCLUDE: file:b.org
        #+CAPTION[[[file:b.org]]]: x
        [[file:c.org]]
        * A
        :PROPERTIES:
        :CUSTOM_ID: file:b.org
        :ARCHIVE: c.org::* file:b.org
        :END:
        """;
    try (Desk desk =
        new Desk(
            Map.of(
                "a.org",
                text,
                "b.org",
                "* B\n",
                "c.org",
                "*C\n",
                "d.org_archive",
                "# file:b.org"))) {
      LinkChanges changes = desk.changes("b.org", "50%.org");
      assertEquals(Map.of(), changes.changed());
      assertEquals(
          Map.of(
              root.resolve("a.org"),
              Map.of(Reason.ABBREVIATED, 1, Reason.INCLUDED, 1, Reason.NOT_WRITABLE, 3),
              root.resolve("d.org_archive"),
              Map.of(Reason.READ_ONLY, 1)),
          changes.left());
      assertEquals(
          Map.of(root.resolve("a.org"), 5, root.resolve("d.org_archive"), 1),
          LinkChanges.leadingTo(desk.resolver(), desk.names(), root.resolve("b.org")));
      desk.move("b.org", "50%.org");
      assertEquals(text, tree().get("a.org"));
    }
  }

  // --- In code and in formulas ------------------------------------------------

  /** Moves b.org, and checks a text and how many of its links stay for the sake of the code. */
  private void checkCode(String text, String expected, String to, int left) throws IOException {
    try (Desk desk = new Desk(Map.of("a.org", text, "b.org", "* B\n"))) {
      LinkChanges changes = desk.changes("b.org", to);
      Path file = root.resolve("a.org");
      assertEquals(
          left == 0 ? Map.of() : Map.of(file, Map.of(Reason.IN_CODE, left)), changes.left(), text);
      FileResult.Done done = desk.move("b.org", to);
      assertEquals(expected, tree().get("a.org"));
      assertInstanceOf(FileResult.Done.class, desk.coordinator.undo(done.undo()).join());
      assertEquals(text, tree().get("a.org"));
    }
  }

  private static final String IN_CODE =
      """
      * T src_sh{cat file:b.org}
      A src_sh[:x y]{cat file:b.org} call_f("file:b.org") @@html:file:b.org@@ $f(file:b.org)$.
      [cite:see file:b.org @k] \\(file:b.org\\) $$ file:b.org $$ src_sh{<file:b.org> [[file:b.org]]}

      %%(f "file:b.org")
      \\begin{x}
      file:b.org
      \\end{x}
      #+DESCRIPTION: src_sh{cat file:b.org}
      """;

  @Test
  void aLinkInCodeFollowsIfOnlyItsPathChanges() throws IOException {
    checkCode(IN_CODE, IN_CODE.replace("b.org", "c.org"), "c.org", 0);
  }

  /** Brackets around the link would be a part of the code. */
  @Test
  void aLinkInCodeGetsNoBrackets() throws IOException {
    String to = "new name.org";
    checkCode(
        IN_CODE + "See file:b.org.\n",
        IN_CODE.replace("<file:b.org> [[file:b.org]]", "<file:" + to + "> [[file:" + to + "]]")
            + "See [[file:"
            + to
            + "]].\n",
        to,
        11);
  }

  @Test
  void noNameEndsOrOpensWhatIsAroundALink() throws IOException {
    checkCode(
        "src_sh{cat file:b.org} [[file:b.org]]\n",
        "src_sh{cat file:b.org} [[file:a}b.org]]\n",
        "a}b.org",
        1);
    checkCode("src_sh{cat file:b.org}\n", "src_sh{cat file:a{b}.org}\n", "a{b}.org", 0);
    checkCode("$f(file:b.org)$ file:b.org\n", "$f(file:b.org)$ file:a$b.org\n", "a$b.org", 1);
    checkCode(
        "@@html:file:b.org@@ file:b.org\n", "@@html:file:b.org@@ file:a@@b.org\n", "a@@b.org", 1);
    // It is text before, and would be a formula with the dollar of the name.
    checkCode("For $5 file:b.org\n", "For $5 file:b.org\n", "a$.org", 1);
    checkCode("For 5 file:b.org\n", "For 5 file:a$.org\n", "a$.org", 0);
    // One link of two would do harm; the formula within a link is none.
    checkCode(
        "[[file:b.org][$x$]] and $5 file:b.org\n",
        "[[file:a$.org][$x$]] and $5 file:b.org\n",
        "a$.org",
        1);
  }

  /** The places outside the links, by their texts, with one letter for each link. */
  private static List<String> places(FileOutline outline) {
    SourceText source = outline.file().document().source();
    List<Span> links = FoundLink.all(outline).stream().map(one -> one.link().span()).toList();
    List<String> found = new ArrayList<>();
    List<EntryInfo> entries = outline.entries();
    for (int i = 0; i < entries.size(); i++) {
      List<Span> objects =
          new ArrayList<>(entries.get(i).entry().headline().title().stream().toList());
      var section = entries.get(i).entry().section();
      section.ifPresent(body -> objects.addAll(ObjectTexts.of(body)));
      for (Span place :
          UnreadPlaces.each(source.text(), section.map(body -> body.span()), objects)) {
        if (links.stream()
            .noneMatch(link -> link.start() <= place.start() && place.end() <= link.end())) {
          found.add(
              i
                  + " "
                  + masked(source, new Span(0, place.start()), links).length()
                  + " "
                  + masked(source, place, links));
        }
      }
    }
    return found;
  }

  private static String masked(SourceText source, Span part, List<Span> links) {
    StringBuilder text = new StringBuilder();
    int at = part.start();
    for (Span link : links) {
      if (link.start() >= at && link.end() <= part.end()) {
        text.append(source.text(), at, link.start()).append('L');
        at = link.end();
      }
    }
    return text.append(source.text(), at, part.end()).toString();
  }

  @Test
  void aRenameNeverChangesWhatIsCode() throws IOException {
    List<String> around =
        List.of(
            "src_sh{",
            "}",
            "{",
            "call_f(",
            ")",
            "$",
            "$$",
            "\\(",
            "\\)",
            "@@html:",
            "@@",
            "[cite:",
            "@k",
            "]",
            "\n%%(f ",
            "\n\\begin{x}\n",
            "\n\\end{x}\n",
            "\n\n* ",
            "\\alpha{",
            "=",
            "~",
            "5",
            ".",
            " ",
            " ",
            " ",
            " ",
            "x",
            "\n- ",
            "\n\n");
    List<String> links =
        List.of("file:b.org", "<file:b.org>", "[[file:b.org]]", "[[./b.org][$x$ y]]");
    List<String> names =
        List.of(
            "c",
            "new name",
            "a}b",
            "a{b",
            "a$b",
            "a$",
            "$a",
            "a$$b",
            "a@@b",
            "@@x-a",
            "a)b",
            "a]b");
    int followed = 0;
    int left = 0;
    int refused = 0;
    for (int seed = 0; seed < 150; seed++) {
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder("* T\n");
      for (int i = 0; i < 40; i++) {
        List<String> from = random.nextInt(4) == 0 ? links : around;
        text.append(from.get(random.nextInt(from.size())));
      }
      root = home.resolve("w" + seed);
      String name = names.get(random.nextInt(names.size())) + ".org";
      try (Desk desk = new Desk(Map.of("a.org", text + "\n", "b.org", "* B\n"))) {
        LinkChanges changes = desk.changes("b.org", name);
        FileOutline before = outline(desk, "a.org");
        if (desk.coordinator.submit(desk.command("b.org", name)).join()
            instanceof FileResult.Done) {
          assertEquals(places(before), places(outline(desk, "a.org")), "seed " + seed);
          followed += changes.changed().values().stream().mapToInt(Changed::links).sum();
          left +=
              changes.left().values().stream()
                  .mapToInt(reasons -> reasons.getOrDefault(Reason.IN_CODE, 0))
                  .sum();
        } else {
          refused++;
        }
      }
    }
    assertTrue(followed > 150 && left > 50, followed + " " + left + " " + refused);
    assertTrue(refused < 15, "refused " + refused);
  }

  private FileOutline outline(Desk desk, String name) {
    return desk.resolver().index().workspace().file(root.resolve(name)).orElseThrow().outline();
  }

  // --- Folders with two names -------------------------------------------------

  private void checkNames(String text, String expected, String from, String to) throws IOException {
    try (Desk desk =
        new Desk(Map.of("a.org", text, "real/t.org", "* T\n[[file:../a.org]]\n", "x.org", ""))) {
      assertEquals(Map.of(), desk.changes(from, to).left());
      FileResult.Done done = desk.move(from, to);
      assertEquals(expected, Files.readString(root.resolve("a.org")));
      assertInstanceOf(FileResult.Done.class, desk.coordinator.undo(done.undo()).join());
      assertEquals(text, Files.readString(root.resolve("a.org")));
    }
  }

  private void link(String name, Path target) throws IOException {
    Files.createDirectories(root.resolve("real"));
    try {
      Files.createSymbolicLink(root.resolve(name), target);
    } catch (FileSystemException e) {
      abort("this account may make no symbolic link");
    }
  }

  @Test
  void aLinkThroughAFolderThatIsALinkFollows() throws IOException {
    link("ln", Path.of("real"));
    checkNames(
        "[[file:ln/t.org]] [[file:real/t.org]] [[file:ln/none.org]]\n",
        "[[file:ln/u.org]] [[file:real/u.org]] [[file:ln/none.org]]\n",
        "real/t.org",
        "real/u.org");
    checkNames(
        "[[~/org/ln/t.org][x]]\n# file:ln/t.org\n",
        "[[~/org/u.org][x]]\n# file:u.org\n",
        "real/t.org",
        "u.org");
    // The folder itself: its other name leads nowhere then.
    checkNames(
        "[[file:ln/t.org]] [[file:real/t.org]] [[file:ln/pic.png]]\n",
        "[[file:new/t.org]] [[file:new/t.org]] [[file:new/pic.png]]\n",
        "real",
        "new");
    assertEquals(1, linkedByTheOtherName("[[file:ln/t.org]]\n"));
  }

  private int linkedByTheOtherName(String text) throws IOException {
    try (Desk desk = new Desk(Map.of("a.org", text))) {
      return LinkChanges.leadingTo(desk.resolver(), desk.names(), root.resolve("real/t.org"))
          .getOrDefault(root.resolve("a.org"), 0);
    }
  }

  @Test
  void aFileWithTwoNamesFollowsToo() throws IOException {
    link("t.org", Path.of("real/t.org"));
    checkNames("[[file:t.org::*T]]\n", "[[file:real/u.org::*T]]\n", "real/t.org", "real/u.org");
  }

  /** The workspace is opened by a link; its real path is the other name. */
  @Test
  void aLinkToTheRealPlaceOfTheWorkspaceFollows() throws IOException {
    link("../other", root);
    root = home.resolve("other");
    checkNames(
        "[[~/org/real/t.org]] [[file:../org/real/t.org]] [[file:~/other/real/t.org]]\n",
        "[[~/org/real/u.org]] [[file:../org/real/u.org]] [[file:~/other/real/u.org]]\n",
        "real/t.org",
        "real/u.org");
  }

  // --- The acceptance ---------------------------------------------------------

  private static final List<String> FOLDERS =
      List.of("", "sub", "sub/deep", "Mes id\u00E9es", "a [b]", "=x=");
  private static final List<String> NAMES =
      List.of(
          "one", "deux mots", "\u00E9t\u00E9", "e\u0301te\u0301 2", "x-(1)", "50%", "a_b", "~t");

  private static String at(String folder, String name) {
    return folder.isEmpty() ? name : folder + "/" + name;
  }

  private static List<FoundLink> links(LinkResolver resolver, Path file) {
    return FoundLink.all(resolver.index().workspace().file(file).orElseThrow().outline());
  }

  /** Where a link leads: what it names, and where in it. */
  private static String place(LinkResolver resolver, FoundLink link, FileMove move) {
    SourceText source =
        resolver
            .index()
            .workspace()
            .file(link.file())
            .orElseThrow()
            .outline()
            .file()
            .document()
            .source();
    Resolution found = resolver.resolve(link);
    Path named =
        found instanceof Found place
            ? place.file()
            : resolver.named(link.file(), source, link.link()).map(it -> it.file()).orElse(null);
    return found.getClass().getSimpleName()
        + " "
        + (named == null ? "" : move.follow(named))
        + " "
        + (found instanceof Found place ? place.offset() : "");
  }

  private String link(Random random, String from, String to) {
    Path file = root.resolve(from);
    String relative = LinkWriter.relative(file, root.resolve(to));
    String home = "~/org/" + to;
    String whole = WrittenPath.of(root.resolve(to));
    String search = List.of("", "", "::*T", "::2", "::#none").get(random.nextInt(5));
    String typed =
        List.of(
                "file:" + relative,
                "file:" + home,
                "file:" + whole,
                "file+sys:" + relative,
                "file+emacs:" + whole,
                "file:./" + relative)
            .get(random.nextInt(6));
    String bare = List.of("./" + relative, home).get(random.nextInt(2));
    String shown = List.of("", "text", to.replace("]", ""), "d *b*").get(random.nextInt(4));
    return switch (random.nextInt(6)) {
      case 0 -> to.chars().noneMatch(c -> " ()[]".indexOf(c) >= 0) ? typed : "<" + typed + ">";
      case 1 -> "<" + typed + ">";
      case 2 -> LinkWriter.text(bare + search, shown);
      default -> LinkWriter.text(typed + search, shown);
    };
  }

  private Map<String, String> workspace(Random random) {
    List<String> files = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      String file =
          at(
              FOLDERS.get(random.nextInt(FOLDERS.size())),
              NAMES.get(random.nextInt(NAMES.size())) + ".org");
      if (files.stream().noneMatch(other -> other.equalsIgnoreCase(file))) {
        files.add(file);
      }
    }
    Map<String, String> texts = new TreeMap<>();
    for (String file : files) {
      StringBuilder text = new StringBuilder("#+TITLE: x\n");
      for (int i = random.nextInt(8); i >= 0; i--) {
        String link = link(random, file, files.get(random.nextInt(files.size())));
        String other =
            List.of("[[https://a.example/one.org]]", "[[file:missing.org]]", "[[one]]", "word")
                .get(random.nextInt(4));
        text.append(
            switch (random.nextInt(6)) {
              case 0 -> "* T " + link + " :t:\n";
              case 1 -> "- " + link + " :: " + other + "\n";
              case 2 -> "| " + link + " | " + other + " |\n";
              case 3 -> "=" + link + "= " + other + "\n";
              default -> "See " + link + " and " + other + ".\n";
            });
      }
      String made = text.toString();
      texts.put(file, random.nextInt(4) == 0 ? made.replace("\n", "\r\n") : made);
    }
    return texts;
  }

  @Test
  void everyLinkLeadsWhereItLedAndUndoGivesAllBack() throws IOException {
    int rewritten = 0;
    int followed = 0;
    Path base = home;
    for (int seed = 0; seed < 60; seed++) {
      home = Files.createDirectory(base.resolve("w" + seed)).toRealPath();
      root = home.resolve("org");
      Random random = new Random(seed);
      Map<String, String> texts = workspace(random);
      try (Desk desk = new Desk(texts)) {
        String from = List.copyOf(texts.keySet()).get(random.nextInt(texts.size()));
        String to =
            at(
                FOLDERS.get(random.nextInt(FOLDERS.size())),
                "new " + random.nextInt(9) + "\u00E8.org");
        int folder = from.lastIndexOf('/');
        if (folder > 0 && random.nextInt(3) == 0) {
          from = from.substring(0, folder);
          to = "moved " + random.nextInt(9);
        }
        Files.createDirectories(root.resolve(to).getParent());
        Map<String, String> before = tree();
        FileMove move = new FileMove(root.resolve(from), root.resolve(to));
        LinkResolver old = desk.resolver();
        LinkChanges changes = desk.changes(from, to);
        assertEquals(Map.of(), changes.left(), "seed " + seed);
        FileResult.Done done = desk.move(from, to);
        LinkResolver now = desk.resolver();
        for (String name : texts.keySet()) {
          Path file = root.resolve(name);
          SourceText source =
              old.index().workspace().file(file).orElseThrow().outline().file().document().source();
          List<FoundLink> links = links(old, file);
          List<FoundLink> after = links(now, move.follow(file));
          assertEquals(links.size(), after.size(), "seed " + seed);
          SourceText changed =
              now.index()
                  .workspace()
                  .file(move.follow(file))
                  .orElseThrow()
                  .outline()
                  .file()
                  .document()
                  .source();
          for (int i = 0; i < links.size(); i++) {
            FoundLink one = links.get(i);
            FoundLink other = after.get(i);
            // The offset of a place may have moved with the links before it.
            assertEquals(
                place(old, one, move).replaceAll("\\d*$", ""),
                place(now, other, new FileMove(root.resolve("-"), root)).replaceAll("\\d*$", ""),
                "seed " + seed);
            assertEquals(
                one.link().description().map(source::text),
                other.link().description().map(changed::text));
            if (source.text(one.link().span()).equals(changed.text(other.link().span()))) {
              followed++;
            } else {
              rewritten++;
              assertTrue(
                  move.moves(file) || place(old, one, move).contains(move.to().toString()),
                  "a link that leads elsewhere changed, seed " + seed);
            }
          }
          // Outside the links, not a byte is another one.
          assertEquals(without(source, links), without(changed, after), "seed " + seed);
        }
        assertInstanceOf(FileResult.Done.class, desk.coordinator.undo(done.undo()).join());
        assertEquals(before, tree(), "seed " + seed);
      }
    }
    assertTrue(rewritten > 150 && followed > 150, rewritten + " " + followed);
  }

  private static String without(SourceText source, List<FoundLink> links) {
    StringBuilder text = new StringBuilder();
    int at = 0;
    for (FoundLink link : links) {
      text.append(source.text(), at, link.link().span().start());
      at = link.link().span().end();
    }
    return text.append(source.text().substring(at)).toString();
  }

  /** One file that refuses, and none has another name or another byte. */
  @Test
  void ifOneFileRefusesNothingIsRenamed() throws IOException {
    try (Desk desk =
        new Desk(Map.of("a.org", "[[file:b.org]]\n", "b.org", "* B\n", "c.org", "file:b.org\n"))) {
      FileCommand command = desk.command("b.org", "new.org");
      assertEquals(2, command.writes().size());
      Path refusing = root.resolve("c.org");
      Files.delete(refusing);
      Map<String, String> before = tree();
      FileResult result = desk.coordinator.submit(command).join();
      assertEquals(refusing, assertInstanceOf(FileResult.NothingDone.class, result).file());
      assertEquals(before, tree());
    }
  }

  @Test
  void aNewTitleIsInTheSameStep() throws IOException {
    String text = "#+title:  Old one\n[[file:a.org]] [[file:b.org]]\n";
    try (Desk desk = new Desk(Map.of("a.org", text, "b.org", "[[file:a.org]]\n"))) {
      Map<String, String> before = tree();
      LinkChanges changes = desk.changes("a.org", "new.org");
      FileOperation operation =
          FileOperation.move(
                  desk.workspace.current().files().get(root.resolve("a.org")),
                  root.resolve("new.org"))
              .orElseThrow();
      FileResult result =
          desk.coordinator
              .submit(new FileCommand(operation, changes.writes(REQUESTS, "New one")))
              .join();
      assertEquals("#+title:  New one\n[[file:new.org]] [[file:b.org]]\n", tree().get("new.org"));
      assertEquals("[[file:new.org]]\n", tree().get("b.org"));
      desk.coordinator.undo(assertInstanceOf(FileResult.Done.class, result).undo()).join();
      assertEquals(before, tree());
    }
  }

  @Test
  void aTitleIsOneLineWithoutLinks() {
    assertEquals(Optional.of("Old"), title("#+TITLE: Old\n"));
    assertEquals(Optional.empty(), title("#+TITLE: Old\n#+TITLE: one\n"));
    assertEquals(Optional.empty(), title("#+TITLE: [[file:b.org]]\n"));
    assertEquals(Optional.empty(), title("* Old\n"));
  }

  private static Optional<String> title(String text) {
    return LinkChanges.title(
        FileOutline.of(
            new SettingsReader(Preferences.DEFAULTS)
                .read(Path.of("a.org").toAbsolutePath(), SourceText.of(text))));
  }

  /** The change is planned on the text of the moment: a new link in the file follows too. */
  @Test
  void aLinkWrittenMeanwhileFollows() throws IOException {
    try (Desk desk = new Desk(Map.of("a.org", "[[file:b.org]]\n", "b.org", "* B\n"))) {
      FileCommand command = desk.command("b.org", "new.org");
      Files.writeString(root.resolve("a.org"), "file:b.org\n[[file:b.org]]\n");
      assertInstanceOf(FileResult.Done.class, desk.coordinator.submit(command).join());
      assertEquals("file:new.org\n[[file:new.org]]\n", tree().get("a.org"));
      assertEquals("ChangePaths[]", new ChangePaths(desk.changes("a.org", "x.org").finder()) + "");
    }
  }
}
