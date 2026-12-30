package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.AttachmentFolder.Holder;
import orgami.engine.oracle.AttachmentsDump;
import orgami.engine.oracle.AttachmentsDump.Linked;
import orgami.engine.oracle.AttachmentsDump.Seen;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;

/** Attachments are where they are in Emacs, and the same links are shown as images. */
class AttachmentsDumpTest {
  /** The width of the text of Emacs without a window. */
  private static final int COLUMNS = 80;

  private static final String INHERITED =
      """
      [[property]]
      key = "DIR"
      inherit = true
      [[property]]
      key = "ID"
      inherit = true
      """;

  /** What orgami shows where it does not do what Emacs does, by file and place. */
  private static final Map<String, String> DEVIATIONS =
      new TreeMap<>(
          Map.of(
              // Only the four kinds of files that orgami can show.
              "links.org 5:83", "none",
              // A width of nothing would hide the image.
              "widths.org 61:1", "pic.png own",
              "widths.org 64:1", "pic.png own",
              // The widths of an export are not for the screen.
              "widths.org 167:1", "pic.png own",
              "widths.org 171:1", "pic.png own",
              "widths.org 176:1", "pic.png own"));

  private static OrgFile file(Seen seen, String preferences) throws IOException {
    return new SettingsReader(orgami.engine.Files.preferences(preferences))
        .read(seen.path(), SourceText.of(Files.readString(seen.path())));
  }

  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AttachmentsDump#all")
  void attachmentsAreWhereTheyAreInEmacs(AttachmentsDump dump) throws IOException {
    List<String> expected = new ArrayList<>();
    List<String> actual = new ArrayList<>();
    for (Seen seen : dump.files()) {
      for (Linked link : seen.links()) {
        if (link.type().equals("attachment")) {
          String usual = link.said("attached").orElseThrow();
          expected.add(
              String.join(
                  " | ",
                  usual,
                  link.said("inherited").orElse(usual),
                  link.said("store").orElse(usual)));
          actual.add(
              String.join(
                  " | ",
                  attached(seen, link, "", "data"),
                  attached(seen, link, INHERITED, "data"),
                  attached(seen, link, "", "store")));
        }
      }
    }
    assertEquals(String.join("\n", expected), String.join("\n", actual));
  }

  private static String attached(Seen seen, Linked link, String preferences, String directory)
      throws IOException {
    FileOutline outline = FileOutline.of(file(seen, preferences));
    int line = link.line() - 1;
    Optional<EntryInfo> entry =
        outline.entries().stream()
            .filter(one -> one.line() <= line)
            .reduce((first, second) -> second);
    // Emacs puts the whole text after the folder; what follows "::" is no part of the name here,
    // and
    // no name at all on Windows.
    int option = link.path().indexOf("::");
    String name = option < 0 ? link.path() : link.path().substring(0, option);
    return new AttachmentFolder(directory, AttachmentsDump.HOME, Files::isDirectory)
        .file(seen.path(), entry.map(Holder::of).orElseGet(() -> Holder.of(outline)), name)
        .map(file -> written(seen, file) + link.path().substring(name.length()))
        .orElseThrow();
  }

  private static String written(Seen seen, Path file) {
    return seen.path().getParent().relativize(file).toString().replace('\\', '/');
  }

  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AttachmentsDump#all")
  void theImagesAreThoseOfEmacs(AttachmentsDump dump) throws IOException {
    TreeSet<String> seenDeviations = new TreeSet<>();
    List<String> expected = new ArrayList<>();
    List<String> actual = new ArrayList<>();
    for (Seen seen : dump.files()) {
      Map<String, String> shown = shown(file(seen, ""));
      for (Linked link : seen.links()) {
        String name = seen.path().getFileName() + " " + link.place();
        String emacs =
            link.said("image")
                .map(image -> image + " " + link.said("width").orElse("own"))
                .orElse("none");
        String orgami = Optional.ofNullable(shown.remove(link.place())).orElse("none");
        if (DEVIATIONS.containsKey(name)) {
          assertEquals(DEVIATIONS.get(name), orgami, name);
          assertTrue(!emacs.equals(orgami), name + " does not differ any more");
          seenDeviations.add(name);
        } else {
          expected.add(name + " " + emacs);
          actual.add(name + " " + orgami);
        }
      }
      assertEquals(Map.of(), shown, "links that Emacs does not see in " + seen.path());
    }
    assertEquals(String.join("\n", expected), String.join("\n", actual));
    if (dump.name().equals("images")) {
      assertEquals(DEVIATIONS.keySet(), seenDeviations);
    }
  }

  /** The images whose file is there, by place, with their width in columns. */
  private static Map<String, String> shown(OrgFile file) {
    AttachmentFolder folders =
        new AttachmentFolder("data", AttachmentsDump.HOME, Files::isDirectory);
    FileOutline outline = FileOutline.of(file);
    SourceText source = file.document().source();
    ImageLinks links = new ImageLinks(file.document(), file.settings().linkAbbreviations());
    Map<String, String> shown = new TreeMap<>();
    for (ImageLink link : links.all()) {
      Holder holder =
          outline.entries().stream()
              .filter(entry -> entry.entry().span().start() <= link.span().start())
              .reduce((first, second) -> second)
              .map(Holder::of)
              .orElseGet(() -> Holder.of(outline));
      Path beside = file.path().getParent();
      Optional<Path> path =
          link.attached()
              ? folders.file(file.path(), holder, link.path())
              : AttachmentFolder.expand(beside, link.path(), AttachmentsDump.HOME);
      path.filter(Files::isRegularFile)
          .ifPresent(image ->
              shown.put(
                  place(source, link.span().start()),
                  beside.relativize(image).toString().replace('\\', '/')
                      + " "
                      + link.width().map(AttachmentsDumpTest::columns).orElse("own")));
    }
    return shown;
  }

  private static String columns(ImageLink.Width width) {
    return switch (width) {
      case ImageLink.Width.Points(int count) -> String.valueOf(count);
      case ImageLink.Width.Share(double part) -> String.valueOf(Math.round(part * COLUMNS));
    };
  }

  private static String place(SourceText source, int offset) {
    TextPosition position = source.positionAt(offset);
    String before = source.text(new Span(offset - position.column(), offset));
    return (position.line() + 1) + ":" + (before.codePointCount(0, before.length()) + 1);
  }

  /** Line by line the same links are found as in the whole text. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AttachmentsDump#all")
  void linesHaveTheImagesOfTheText(AttachmentsDump dump) throws IOException {
    for (Seen seen : dump.files()) {
      OrgFile file = file(seen, "");
      Map<String, String> abbreviations = file.settings().linkAbbreviations();
      ImageLinks byLine = new ImageLinks(file.document(), abbreviations);
      List<ImageLink> found = new ArrayList<>();
      for (int line = 0; line < file.document().source().lineCount(); line++) {
        found.addAll(byLine.endingOn(line));
      }
      assertEquals(new ImageLinks(file.document(), abbreviations).all(), found);
    }
  }

  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AttachmentsDump#all")
  void aFileSaysWhetherItsImagesAreShown(AttachmentsDump dump) throws IOException {
    for (Seen seen : dump.files()) {
      assertEquals(seen.shown(), file(seen, "").settings().imagesShown(), seen.path().toString());
    }
  }

  @Test
  void theDefaultsAreThoseOfOrg() {
    for (AttachmentsDump dump : AttachmentsDump.all()) {
      assertEquals(
          '"' + Preferences.DEFAULTS.attach().directory() + "/\"",
          dump.variables().get("org-attach-id-dir"));
      assertEquals("selective", dump.variables().get("org-attach-use-inheritance"));
      assertEquals("nil", dump.variables().get("org-startup-with-link-previews"));
    }
    assertEquals(EditorPreferences.InlineImages.FILE, Preferences.DEFAULTS.editor().inlineImages());
  }

  /** So that a change of the reader cannot make the comparisons empty. */
  @Test
  void theDumpsHaveLinksOfEachKind() {
    List<Linked> links =
        AttachmentsDump.all().stream()
            .flatMap(dump -> dump.files().stream())
            .flatMap(seen -> seen.links().stream())
            .toList();

    assertTrue(links.size() > 130, "links: " + links.size());
    for (String field : List.of("attached", "inherited", "store", "image", "width")) {
      assertTrue(links.stream().anyMatch(link -> link.said(field).isPresent()), field);
    }
  }
}
