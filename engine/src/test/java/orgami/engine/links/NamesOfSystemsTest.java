package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.AttachmentFolder.Holder;
import orgami.engine.links.Resolution.Unresolved;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Links with names that some systems do not have: on Windows, those with a colon or a star for
 * example. A name with U+0000 is refused by every system, so the refusal is tested on all of them.
 */
class NamesOfSystemsTest {
  private static final Path HOME = Path.of("home").toAbsolutePath();
  private static final Path ROOT = HOME.resolve("org");
  private static final Path FILE = ROOT.resolve("a.org");
  private static final Path OTHER = ROOT.resolve("b.org");
  private static final String NOWHERE = "a\0b.png";
  private static final Holder NO_FOLDER = new Holder(Optional.empty(), Optional.empty());

  static Stream<String> names() {
    return Stream.of(
        "a:b.png",
        "a*.png",
        "a?.png",
        "<a>.png",
        "a|b.png",
        "a\"b.png",
        "a.png.",
        "a.png ",
        "c:/a.png",
        "C:\\a.png",
        "c:a.png",
        "z:a.png",
        "c:",
        "//host/share/a.png",
        "con.png",
        "a.org::*There",
        NOWHERE);
  }

  /** What this system makes of a path beside {@link #FILE}. */
  private static Optional<Path> onThisSystem(String name) {
    try {
      return Optional.of(ROOT.resolve(name).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  @Test
  void oneNameIsRefusedByEverySystem() {
    assertEquals(Optional.empty(), onThisSystem(NOWHERE));
  }

  @ParameterizedTest(name = "{index}")
  @MethodSource("names")
  void anAttachmentIsWhereTheSystemHasItOrNowhere(String name) {
    AttachmentFolder folders = new AttachmentFolder("data", HOME, _ -> false);

    assertEquals(onThisSystem(name), folders.file(FILE, NO_FOLDER, name));
    assertEquals(onThisSystem(name), AttachmentFolder.expand(ROOT, name, HOME));
  }

  /** The folder of an entry, that of the preferences, and an identifier. */
  @ParameterizedTest(name = "{index}")
  @MethodSource("names")
  void aFolderIsWhereTheSystemHasItOrNowhere(String name) {
    AttachmentFolder all = new AttachmentFolder("data", HOME, _ -> true);
    Holder named = new Holder(Optional.of(name), Optional.empty());
    Holder identified = new Holder(Optional.empty(), Optional.of("abcdef"));

    assertEquals(onThisSystem(name), all.folder(FILE, named));
    assertEquals(
        onThisSystem(name).orElse(ROOT.resolve("data")).resolve("ab").resolve("cdef"),
        new AttachmentFolder(name, HOME, _ -> true).folder(FILE, identified).orElseThrow());
    assertEquals(
        Optional.empty(),
        new AttachmentFolder("data", HOME, _ -> false)
            .folder(FILE, new Holder(Optional.empty(), Optional.of(name))));
  }

  private static LinkResolver resolver(String text) {
    return new LinkResolver(
        LinkIndex.of(
            WorkspaceIndex.of(
                List.of(
                    FileIndex.of(Files.file(FILE.toString(), "", text)),
                    FileIndex.of(Files.file(OTHER.toString(), "", "* There\n"))))),
        List.of(ROOT),
        HOME);
  }

  @ParameterizedTest(name = "{index}")
  @MethodSource("names")
  void aLinkToNoFileSaysSo(String name) {
    LinkResolver resolver = resolver("");
    // Without what is searched for, which is not a part of the path.
    Optional<Path> path = onThisSystem(name.split("::", 2)[0]);
    if (path.equals(Optional.of(FILE))) {
      return;
    }
    for (String slashes : List.of("", "///")) {
      if (!slashes.isEmpty() && !name.startsWith("c:/")) {
        continue;
      }
      SourceText source = SourceText.of(LinkWriter.text("file:" + slashes + name, ""));
      Link link = (Link) InlineParser.parse(source, new Span(0, source.length())).getFirst();

      Unresolved found = (Unresolved) resolver.resolve(FILE, source, link);
      assertEquals(path, found.path());
      assertEquals(
          path.isEmpty() || path.get().startsWith(ROOT)
              ? Unresolved.Reason.NOT_A_WORKSPACE_FILE
              : Unresolved.Reason.OUTSIDE_WORKSPACE,
          found.reason());
      assertEquals(Optional.empty(), resolver.otherName(FILE, source, link));
    }
  }

  /** A file moves; only the link to it changes, whatever is beside it. */
  @ParameterizedTest(name = "{index}")
  @MethodSource("names")
  void aMoveLeavesWhatTheSystemDoesNotHave(String name) {
    String link = LinkWriter.text("file:" + name, "");
    LinkResolver resolver =
        resolver(
            "#+INCLUDE: \""
                + name.replace("\"", "")
                + "\"\n#+ARCHIVE: "
                + name
                + "::\n"
                + link
                + " [[file:b.org]]\n");

    LinkChanges changes =
        LinkChanges.of(
            resolver, OtherNames.NONE, new FileMove(OTHER, ROOT.resolve("c.org")), _ -> true);

    assertEquals(1, changes.changed().get(FILE).links());
    assertEquals(0, changes.changed().get(FILE).locations());
    assertTrue(changes.left().isEmpty());
  }

  /** The paths of the file that moves are written again where the system has them. */
  @ParameterizedTest(name = "{index}")
  @MethodSource("names")
  void aFileWithSuchLinksMoves(String name) {
    String link = LinkWriter.text("file:" + name, "");
    LinkResolver resolver =
        resolver(
            "#+INCLUDE: " + name + "\n#+ARCHIVE: " + name + "::\n" + link + " [[file:b.org]]\n");

    LinkChanges changes =
        LinkChanges.of(
            resolver,
            OtherNames.NONE,
            new FileMove(FILE, ROOT.resolve("sub").resolve("a.org")),
            _ -> true);

    int links = changes.changed().get(FILE).links();
    assertTrue(name.equals(NOWHERE) ? links == 1 : links == 1 || links == 2, "links: " + links);
  }
}
