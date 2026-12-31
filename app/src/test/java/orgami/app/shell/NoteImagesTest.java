package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.note.Passage;
import orgami.app.platform.LinkOpener;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PngEncoder;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;

/** The images below the lines of the note editor, and the files that are attached to an entry. */
@ExtendWith(HeadlessFx.class)
class NoteImagesTest {
  private static final Path ORACLE = Path.of("..", "oracle", "cases", "attachments");

  /** The words before the path in a line {@code link:} of a dump. */
  private static final int WORDS = 5;

  @TempDir private Path directory;
  private final List<Path> opened = new CopyOnWriteArrayList<>();
  private TestWorkspace files;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  private void open(String text) {
    open(text, "");
  }

  private void open(String text, String settings) {
    note =
        new NoteWindow(
            files, text.getBytes(StandardCharsets.UTF_8), settings, Messages.Language.ENGLISH);
    edit(note.file);
  }

  private void edit(Path file) {
    HeadlessFx.run(() -> {
      note.workbench.setLinkOpener(
          new LinkOpener() {
            @Override
            public void open(URI address) {}

            @Override
            public void openFile(Path path) {
              opened.add(path);
            }
          });
      note.workbench.edit(
          Passage.wholeFile(
              note.session.stateProperty().get().content().outline(file).orElseThrow()));
    });
    HeadlessFx.awaitLayout(note.scene);
  }

  private void image(String name, int width, int height) {
    int[] pixels = new int[width * height];
    Arrays.fill(pixels, 0xFF3070B0);
    files.write(files.root().resolve(name), PngEncoder.encode(width, height, pixels));
  }

  private List<ImageView> images() {
    return NoteWindow.fx(() ->
        note.control().lookupAll(".picture").stream()
            .filter(node -> node.getParent().isVisible())
            .map(ImageView.class::cast)
            .sorted(Comparator.comparingDouble(NoteImagesTest::top))
            .toList());
  }

  private static double top(Node node) {
    return node.localToScene(node.getLayoutBounds()).getMinY();
  }

  private List<String> told() {
    return NoteWindow.fx(() ->
        note.control().lookupAll(".picture-told").stream()
            .sorted(Comparator.comparingDouble(NoteImagesTest::top))
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private void awaitImages(int count) {
    HeadlessFx.waitUntil(count + " images", () -> images().size() == count && told().isEmpty());
    HeadlessFx.awaitLayout(note.scene);
  }

  private void awaitTold(String... texts) {
    HeadlessFx.waitUntil("told", () -> told().equals(List.of(texts)));
  }

  private boolean areShown() {
    return NoteWindow.fx(() -> note.editor().imagesShownProperty().get());
  }

  /** {@code editor.image_width}: for the images whose link says none, at most that of the text. */
  @Test
  void theImagesHaveTheWidthOfThePreferencesUnlessTheLinkSaysOne() {
    image("pic.png", 300, 200);
    String text = "* a\n[[file:pic.png]]\n#+ATTR_ORG: :width 60\n[[./pic.png]]\n";
    open(text, "[editor]\ninline_images = \"always\"\nimage_width = 120\n");
    awaitImages(2);
    assertEquals(List.of(120.0, 60.0), images().stream().map(ImageView::getFitWidth).toList());

    setWidth(4000);
    HeadlessFx.waitUntil("wide", () -> images().getFirst().getFitWidth() > 300);
    assertTrue(images().getFirst().getFitWidth() <= note.control().getWidth());
    setWidth(0);
    HeadlessFx.waitUntil("their own", () -> images().getFirst().getFitWidth() == 300);
    assertEquals(60, images().getLast().getFitWidth());
  }

  private void setWidth(int width) {
    String old = files.read(files.preferencesFile());
    files.preferences(old.replaceFirst("image_width = \\d+", "image_width = " + width));
    note.session.refresh();
  }

  @Test
  void showingAndHidingImagesNeverChangesTheFile() {
    image("pic.png", 300, 200);
    String text =
        "#+title: T\r\n[[file:pic.png]] \t\r\nmixed\n* One\r\n[[./pic.png]]\n\n\n* Two\nThe end.\n";
    open(text);
    byte[] before = text.getBytes(StandardCharsets.UTF_8);
    assertEquals(List.of(), images());
    TextPoint caret =
        NoteWindow.fx(() -> {
          note.control().moveTo(new TextPoint(2, 3));
          return note.control().selection().caret();
        });

    note.run(CommandId.TOGGLE_IMAGES);
    awaitImages(2);
    assertEquals(caret, note.caret());
    assertFalse(note.isEnabled(CommandId.SAVE), "nothing to save");
    assertArrayEquals(before, note.bytes());

    // A change is saved, and nothing else than the change.
    note.typeKeys("x");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    byte[] changed = text.replace("mixed", "mixxed").getBytes(StandardCharsets.UTF_8);
    assertArrayEquals(changed, note.bytes());

    note.run(CommandId.TOGGLE_IMAGES);
    assertEquals(List.of(), images());
    assertFalse(note.isEnabled(CommandId.SAVE), "nothing to save");
    assertArrayEquals(changed, note.bytes());
  }

  @ParameterizedTest
  @CsvSource({
    "'', '', false",
    "'#+STARTUP: inlineimages', '', true",
    "'#+STARTUP: noinlineimages', '', false",
    "'#+STARTUP: noinlineimages', always, true",
    "'#+STARTUP: inlineimages', never, false",
    "'#+STARTUP: inlineimages', file, true",
  })
  void thePreferenceAndTheFileSayWhetherTheyAreShown(String line, String value, boolean shown) {
    image("pic.png", 30, 20);
    open(
        line + "\n* One\n[[file:pic.png]]\n",
        value.isEmpty() ? "" : "[editor]\ninline_images = \"" + value + "\"\n");

    assertEquals(
        shown,
        areShown(),
        () -> note.session.stateProperty().get().preferences().editor().toString());
    if (shown) {
      awaitImages(1);
    }
    note.run(CommandId.TOGGLE_IMAGES);
    assertEquals(!shown, areShown());
  }

  @Test
  void anImageHasItsSizeUpToTheWidthOfTheText() throws IOException {
    image("small.png", 60, 40);
    image("wide.png", 4000, 100);
    open(
        """
        #+STARTUP: inlineimages
        * One
        [[file:small.png]]
        #+ATTR_ORG: :width 30
        [[file:small.png]]
        #+ATTR_ORG: :width 120px
        [[file:small.png]]

        [[file:wide.png]]
        #+ATTR_ORG: :width 50%
        [[file:wide.png]]
        """);
    awaitImages(5);

    List<ImageView> images = images();
    assertEquals(
        List.of(60.0, 30.0, 120.0), images.stream().limit(3).map(ImageView::getFitWidth).toList());
    assertEquals(20, images.get(1).getFitHeight());
    double text = images.get(3).getFitWidth();
    assertTrue(text < NoteWindow.fx(() -> note.control().getWidth()), "in the text");
    assertEquals(text / 2, images.get(4).getFitWidth(), 0.01);
    assertTrue(images.get(3).getImage().getWidth() < 4000, "decoded at its size");
    assertEquals("Image: small.png", images.getFirst().getAccessibleText());
    assertTrue(Files.size(Snapshots.save("note-images", note.scene).light()) > 0);
  }

  @Test
  void whatCannotBeShownSaysSoInItsPlace() throws IOException {
    files.write("broken.png", "not an image");
    files.write(files.home().getParent().resolve("outside.png"), new byte[] {1});
    byte[] header = PngEncoder.encode(1, 1, new int[1]);
    // The size of the image, which nobody decodes: 65 536 by 65 536.
    header[17] = 1;
    header[21] = 1;
    header[19] = 0;
    header[23] = 0;
    files.write(files.root().resolve("huge.png"), header);
    Files.createDirectory(files.root().resolve("folder.png"));
    open(
        """
        #+STARTUP: inlineimages
        * One
        [[file:none.png]]
        [[file:broken.png]]
        [[file:../outside.png]]
        [[file:huge.png]]
        [[file:folder.png]]
        """);

    awaitTold(
        "Image not found: none.png",
        "This image cannot be read: broken.png",
        "This image is outside your folders and is not read: ../outside.png",
        "This image is too large to be shown: huge.png",
        "This image cannot be read: folder.png");
  }

  @Test
  void aLinkOfTheSystemOutOfTheFoldersIsNotFollowed() throws IOException {
    Path outside =
        files.write(
            files.home().getParent().resolve("outside.png"), PngEncoder.encode(1, 1, new int[1]));
    Files.createDirectories(files.root());
    Systems.link(files.root().resolve("in.png"), outside);
    open("#+STARTUP: inlineimages\n* One\n[[file:in.png]]\n");

    awaitTold("This image is outside your folders and is not read: in.png");
  }

  @Test
  void anImageThatIsReplacedIsReadAgain() {
    image("pic.png", 30, 20);
    open("#+STARTUP: inlineimages\n* One\n[[file:pic.png]]\n");
    awaitImages(1);

    image("pic.png", 50, 20);
    HeadlessFx.run(() -> note.editor().follow(note.session.stateProperty().get()));

    HeadlessFx.waitUntil(
        "the other image", () -> images().size() == 1 && images().getFirst().getFitWidth() == 50);
  }

  @Test
  void aFoldedSectionHidesItsImages() {
    image("pic.png", 30, 20);
    open("#+STARTUP: inlineimages\n* One\n[[file:pic.png]]\n* Two\nText\n");
    awaitImages(1);
    String all = note.text();

    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 0)));
    tab();
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(List.of(), images());

    tab();
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(1, images().size());
    assertEquals(all, note.text());
  }

  private void tab() {
    HeadlessFx.run(() -> key(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.TAB));
  }

  /** On the JavaFX Application Thread. */
  private void key(EventType<KeyEvent> type, String character, KeyCode code) {
    note.control().fireEvent(new KeyEvent(type, character, "", code, false, false, false, false));
  }

  /** An entry alone has the folder that its place in the file gives it. */
  @Test
  void anEntryAloneShowsItsAttachments() {
    image("mine/pic.png", 30, 20);
    note =
        new NoteWindow(
            files,
            "#+STARTUP: inlineimages\n* One\n:PROPERTIES:\n:DIR: mine\n:END:\n[[attachment:pic.png]]\n",
            "");

    note.edit("One");

    awaitImages(1);
  }

  /** The folder that Emacs gives, which is in the dump, is the one that orgami opens. */
  @Test
  void anAttachedFileIsTheOneOfEmacs() throws IOException {
    Path cases = ORACLE.resolve("folders");
    try (Stream<Path> all = Files.walk(cases)) {
      for (Path file : all.filter(Files::isRegularFile).toList()) {
        Path copy =
            files.write(
                files.root().resolve(cases.relativize(file).toString()), Files.readAllBytes(file));
        if (Files.readString(copy).contains("~/attachments/folders/")) {
          // The home directory of this test is beside the folder of the files.
          String here = "~/../" + files.root().getFileName() + "/";
          files.write(
              copy,
              Files.readString(copy)
                  .replace("~/attachments/folders/", here)
                  .getBytes(StandardCharsets.UTF_8));
        }
      }
    }
    open("* A\n");
    int followed = 0;
    int missing = 0;
    Path current = null;
    for (String block : Files.readString(ORACLE.resolve("folders.attachments")).split("\n\n")) {
      List<String> lines = block.lines().toList();
      if (lines.getFirst().startsWith("file: ")) {
        current = files.root().resolve(lines.getFirst().substring("file: ".length()));
        edit(current);
        continue;
      }
      String[] link = lines.getFirst().split(" ", WORDS);
      if (!link[0].equals("link:") || !link[3].equals("attachment")) {
        continue;
      }
      String[] place = link[1].split(":");
      // What follows "::" is no part of the name, and no name at all on Windows.
      String attached = lines.get(1).substring("attached: ".length()).split("::", 2)[0];
      Path expected = current.resolveSibling(attached).normalize();
      opened.clear();
      HeadlessFx.run(() -> {
        int line = Integer.parseInt(place[0]) - 1;
        String text = note.control().document().line(line);
        // Columns of the dump are code points.
        int column = text.offsetByCodePoints(0, Integer.parseInt(place[1]) - 1);
        note.control().moveTo(new TextPoint(line, column + 2));
        note.editor().followLink();
      });
      String at = current.getFileName() + " " + link[1];
      if (Files.isRegularFile(expected)) {
        HeadlessFx.waitUntil(at, () -> !opened.isEmpty());
        assertEquals(List.of(expected.toRealPath()), opened, at);
        followed++;
      } else {
        String name =
            link[4].contains("::") ? link[4].substring(0, link[4].indexOf("::")) : link[4];
        String key =
            expected.startsWith(files.root())
                ? "editor.link.attached.missing"
                : "editor.link.attached.outside";
        HeadlessFx.waitUntil(at, () -> note.says(note.messages.text(key, name)));
        assertEquals(List.of(), opened, at);
        missing++;
      }
    }
    assertTrue(followed > 15 && missing > 5, followed + " and " + missing);
  }

  @Test
  void onlyDocumentsOfTheFoldersAreOpened() throws IOException {
    for (String name : List.of("paper.pdf", "run.command", "page.html", "x.svg", "none")) {
      files.write(files.root().resolve("mine").resolve(name), new byte[] {1});
    }
    Files.createDirectory(files.root().resolve("mine").resolve("folder.pdf"));
    files.write(files.home().getParent().resolve("out").resolve("paper.pdf"), new byte[] {1});
    open(
        """
        * One
        :PROPERTIES:
        :DIR: mine
        :END:
        [[attachment:paper.pdf][the paper]]
        [[attachment:page.html]]
        [[attachment:run.command]]
        [[attachment:x.svg]]
        [[attachment:none]]
        [[attachment:folder.pdf]]
        * Two
        :PROPERTIES:
        :DIR: ../out
        :END:
        [[attachment:paper.pdf]]
        """,
        "[attach]\nopen_extensions = [\"html\"]\n");

    follow(4, 3);
    HeadlessFx.waitUntil("opened", () -> opened.size() == 1);
    assertTrue(opened.getFirst().endsWith(Path.of("mine", "paper.pdf")));
    note.awaitSaid("editor.link.opened", "paper.pdf");
    follow(5, 3);
    HeadlessFx.waitUntil("opened by the preference", () -> opened.size() == 2);

    follow(6, 3);
    note.awaitSaid("editor.link.attached.program", "run.command", "command");
    follow(7, 3);
    note.awaitSaid("editor.link.attached.not-allowed", "x.svg", "svg");
    assertTrue(note.says("attach.open_extensions"), "the key that would allow it");
    follow(8, 3);
    note.awaitSaid("editor.link.attached.no-extension", "none");
    follow(9, 3);
    note.awaitSaid("editor.link.attached.no-file", "folder.pdf");
    follow(14, 3);
    note.awaitSaid("editor.link.attached.outside", "paper.pdf");
    assertEquals(2, opened.size());
  }

  /** A name that only some systems have is that of a file that is not there, on all of them. */
  @Test
  void aNameThatTheSystemMayNotHaveIsMissing() {
    String name = "a:b*?<x>|\"y";
    open(
        """
        #+STARTUP: inlineimages
        * One
        [[file:NAME.png]]
        [[attachment:NAME.png]]
        [[attachment:NAME.pdf]]
        [[attachment:NAME.org::*There]]
        [[file:NAME.org::*There]]
        """
            .replace("NAME", name));

    awaitTold("Image not found: " + name + ".png", "Image not found: " + name + ".png");
    follow(4, 3);
    note.awaitSaid("editor.link.attached.missing", name + ".pdf");
    follow(5, 3);
    note.awaitSaid("editor.link.attached.missing", name + ".org");
    follow(6, 3);
    HeadlessFx.waitUntil(
        "a link that leads nowhere",
        () ->
            !note.says(note.messages.text("editor.link.failed"))
                && !note.says(note.messages.text("editor.link.attached.missing", name + ".org")));
    assertEquals(List.of(), opened);
  }

  private void follow(int line, int column) {
    HeadlessFx.run(() -> {
      note.control().moveTo(new TextPoint(line, column));
      note.editor().followLink();
    });
  }

  /** An attached note is one of the files of orgami. */
  @Test
  void anAttachedOrgFileIsOpenedHere() {
    Path other = files.write("mine/other.org", "* Oak\n");
    open("* One\n:PROPERTIES:\n:DIR: mine\n:END:\n[[attachment:other.org]]\n");

    follow(4, 3);

    HeadlessFx.waitUntil(
        "the other file",
        () -> note.editor().passage().map(passage -> passage.path().equals(other)).orElse(false));
    assertEquals(List.of(), opened);
  }

  /** The time of the JavaFX thread for a key, while the image is decoded and when it is shown. */
  @Test
  void aVeryLargeImageDoesNotStopTyping() {
    ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    image("large.png", 5000, 4000);
    open("#+STARTUP: inlineimages\n* One\n[[file:large.png]]\n" + "Some words.\n".repeat(30));
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 0)));

    List<Double> times = new ArrayList<>();
    boolean wasLoading = false;
    for (int i = 0; i < 2 || images().isEmpty() || times.size() < 40; i++) {
      wasLoading |= images().isEmpty();
      double time =
          NoteWindow.fx(() -> {
            long start = threads.getCurrentThreadCpuTime();
            note.control().moveTo(new TextPoint(3, 4));
            key(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.UNDEFINED);
            key(KeyEvent.KEY_TYPED, "x", KeyCode.UNDEFINED);
            note.scene.getRoot().applyCss();
            note.scene.getRoot().layout();
            return (threads.getCurrentThreadCpuTime() - start) / 1e6;
          });
      times.add(time);
    }
    assertTrue(wasLoading, "typed while it was read");
    double longest = times.stream().skip(3).mapToDouble(Double::doubleValue).max().orElseThrow();
    double median = times.stream().sorted().toList().get(times.size() / 2);
    System.out.printf(
        Locale.ROOT,
        "MEASURE a key with an image of 20 megapixels: median %.2f ms, longest %.2f ms, %d keys%n",
        median,
        longest,
        times.size());
    // Far above what is expected, for a busy machine; decoding it takes longer.
    assertTrue(median < 50, "median " + median + " ms");
    assertTrue(images().getFirst().getImage().getWidth() <= 1024, "decoded at its size");
  }
}
