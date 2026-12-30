package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.LinkMapView;
import orgami.app.i18n.Messages;
import orgami.app.links.MapPicture;
import orgami.app.links.MapPicture.Point;
import orgami.app.links.MapPicture.Scope;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.LinkMapPage;

/** The map of the links in the window. */
@ExtendWith(HeadlessFx.class)
class LinkMapPageTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.write("b.org", "#+title: Oak\n* One\n[[file:c.org::*Two]] [[file:c.org]]\n");
    files.write("c.org", "#+title: Pine\n* Two\n[[file:d.org]]\n");
    files.write("d.org", "#+title: Élan\n[[file:e.org]]\n");
    files.write("e.org", "#+title: Fir\n");
    files.write("f.org", "#+title: Alone\n* Three\n");
  }

  @AfterEach
  void close() {
    note.close();
    files.close();
  }

  /** The chain is Trees, Oak, Pine, Élan, Fir. */
  private void open(Messages.Language language) {
    note =
        new NoteWindow(
            files,
            "#+title: Trees\n* Zero\n[[file:b.org]]\n".getBytes(StandardCharsets.UTF_8),
            "",
            language);
    HeadlessFx.waitUntil(
        "links",
        () ->
            NoteWindow.fx(() ->
                note.workbench
                    .backlinks()
                    .found(note.session.stateProperty().get().content())
                    .isPresent()));
  }

  private void openMap() {
    open(Messages.Language.ENGLISH);
    note.run(CommandId.SHOW_LINK_MAP);
    awaitPoints(5);
  }

  private LinkMapPage page() {
    return note.workbench.linkMap();
  }

  private LinkMapView view() {
    return page().view();
  }

  private void awaitPoints(int count) {
    HeadlessFx.waitUntil("points", () -> view().picture().points().size() == count);
    HeadlessFx.awaitLayout(note.scene);
  }

  private String status() {
    return NoteWindow.fx(() -> ((Label) page().node().lookup(".map-status")).getText());
  }

  private List<String> names() {
    return NoteWindow.fx(() -> page().list().getItems().stream().map(Point::name).toList());
  }

  private int index(String name) {
    return NoteWindow.fx(
        () -> view().picture().points().stream().map(Point::name).toList().indexOf(name));
  }

  private String selected() {
    return NoteWindow.fx(() ->
        page()
            .selected()
            .map(file -> view().picture().points().get(view().picture().indexOf(file)).name())
            .orElse(""));
  }

  private void select(String name) {
    int index = index(name);
    HeadlessFx.run(() -> view().select(index));
  }

  private void key(KeyCode code, boolean shift, boolean shortcut) {
    HeadlessFx.run(() ->
        view()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED,
                    KeyEvent.CHAR_UNDEFINED,
                    "",
                    code,
                    shift,
                    shortcut && !HostKeys.COMMAND,
                    false,
                    shortcut && HostKeys.COMMAND)));
    HeadlessFx.awaitLayout(note.scene);
  }

  private void typed(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .forEach(c ->
                view()
                    .fireEvent(
                        new KeyEvent(
                            KeyEvent.KEY_TYPED,
                            Character.toString(c),
                            "",
                            KeyCode.UNDEFINED,
                            false,
                            false,
                            false,
                            false))));
  }

  /** Events have the coordinates of the scene. */
  private void mouse(EventType<MouseEvent> type, double left, double top, int clicks) {
    Point2D point = NoteWindow.fx(() -> view().localToScene(left, top));
    double x = point.getX();
    double y = point.getY();
    HeadlessFx.run(() ->
        Event.fireEvent(
            view(),
            new MouseEvent(
                type,
                x,
                y,
                x,
                y,
                MouseButton.PRIMARY,
                clicks,
                false,
                false,
                false,
                false,
                true,
                false,
                false,
                true,
                false,
                true,
                new PickResult(view(), x, y))));
  }

  private void click(String name, int clicks) {
    Point2D place = NoteWindow.fx(() -> view().place(view().picture().indexOf(file(name))));
    mouse(MouseEvent.MOUSE_PRESSED, place.getX(), place.getY(), clicks);
    mouse(MouseEvent.MOUSE_CLICKED, place.getX(), place.getY(), clicks);
  }

  private Path file(String name) {
    return NoteWindow.fx(() -> view().picture().points().get(index(name)).file());
  }

  // --- What is there ---------------------------------------------------------

  @Test
  void filesWithLinksArePointsAndTheOthersAreCounted() {
    openMap();
    assertEquals(List.of("Élan", "Fir", "Oak", "Pine", "Trees"), names());
    assertEquals(4, view().picture().map().edges().size());
    assertEquals("5 files · 5 links · 1 other file has no link", status());
    assertEquals(
        List.of(2, 1, 3, 3, 1),
        NoteWindow.fx(() -> page().list().getItems().stream().map(Point::links).toList()));
    assertTrue(NoteWindow.fx(() -> view().isFocused()));
  }

  @Test
  void aClickShowsTheFileInTheInspectorAndADoubleClickOpensIt() {
    openMap();
    click("Pine", 1);
    assertEquals("Pine", selected());
    assertEquals(
        "Pine", NoteWindow.fx(() -> page().list().getSelectionModel().getSelectedItem().name()));
    HeadlessFx.waitUntil(
        "what links to it", () -> note.workbench.backlinks().ofFile().shown().total() == 1);
    assertTrue(NoteWindow.fx(() -> note.workbench.backlinks().ofFile().isVisible()));

    click("Trees", 1);
    note.awaitSaid("backlinks.none");

    click("Pine", 2);
    HeadlessFx.waitUntil("the file", () -> NoteWindow.fx(() -> page().node().getScene() == null));
    HeadlessFx.waitUntil("its entry", () -> note.says("Two"));
  }

  @Test
  void aChoiceInTheListIsOneOnTheMap() {
    openMap();
    HeadlessFx.run(() -> page().list().getSelectionModel().select(1));
    assertEquals("Fir", selected());
    HeadlessFx.run(() ->
        page()
            .list()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false)));
    HeadlessFx.waitUntil("the file", () -> NoteWindow.fx(() -> page().node().getScene() == null));
  }

  // --- The keyboard ----------------------------------------------------------

  @Test
  void anArrowGoesToAPointOnThatSide() {
    openMap();
    Set<String> seen = new HashSet<>();
    key(KeyCode.RIGHT, false, false);
    assertNotEquals("", selected());
    Random random = new Random(4);
    for (int i = 0; i < 60; i++) {
      int before = index(selected());
      seen.add(selected());
      Point2D from = NoteWindow.fx(() -> view().place(before));
      KeyCode code =
          List.of(KeyCode.LEFT, KeyCode.RIGHT, KeyCode.UP, KeyCode.DOWN).get(random.nextInt(4));
      key(code, false, false);
      int after = index(selected());
      if (after != before) {
        Point2D to = NoteWindow.fx(() -> view().place(after)).subtract(from);
        double along =
            switch (code) {
              case LEFT -> -to.getX();
              case RIGHT -> to.getX();
              case UP -> -to.getY();
              default -> to.getY();
            };
        assertTrue(along > 0, code + " went to the other side");
      }
    }
    assertEquals(5, seen.size(), "all can be reached");
    key(KeyCode.ENTER, false, false);
    HeadlessFx.waitUntil("the file", () -> NoteWindow.fx(() -> page().node().getScene() == null));
  }

  @Test
  void typingGoesToAName() {
    openMap();
    typed("pi");
    assertEquals("Pine", selected());
    HeadlessFx.waitUntil(
        "a pause",
        new BooleanSupplier() {
          private final long start = System.nanoTime();

          @Override
          public boolean getAsBoolean() {
            return System.nanoTime() - start > 1_100_000_000L;
          }
        });
    typed("el");
    assertEquals("Élan", selected());
  }

  @Test
  void theScaleAndThePlaceChangeByKeyAndByPointer() {
    openMap();
    int oak = index("Oak");
    int fir = index("Fir");
    double wide = wide(oak, fir);
    key(KeyCode.PLUS, false, true);
    assertEquals(1.25, wide(oak, fir) / wide, 1e-6);
    key(KeyCode.MINUS, false, true);
    assertEquals(1, wide(oak, fir) / wide, 1e-6);

    Point2D before = place(oak);
    key(KeyCode.RIGHT, true, false);
    assertTrue(place(oak).getX() < before.getX(), "the map goes to the left");
    key(KeyCode.DIGIT0, false, true);
    assertEquals(before.getX(), place(oak).getX(), 1e-6);

    mouse(MouseEvent.MOUSE_PRESSED, 10, 10, 1);
    mouse(MouseEvent.MOUSE_DRAGGED, 40, 30, 1);
    mouse(MouseEvent.MOUSE_CLICKED, 40, 30, 1);
    assertEquals(before.getX() + 30, place(oak).getX(), 1e-6);
    assertEquals(before.getY() + 20, place(oak).getY(), 1e-6);

    double now = wide(oak, fir);
    Point2D there = place(oak);
    Point2D under = NoteWindow.fx(() -> view().localToScene(there));
    HeadlessFx.run(() ->
        view()
            .fireEvent(
                new ScrollEvent(
                    ScrollEvent.SCROLL,
                    under.getX(),
                    under.getY(),
                    under.getX(),
                    under.getY(),
                    false,
                    !HostKeys.COMMAND,
                    false,
                    HostKeys.COMMAND,
                    false,
                    false,
                    0,
                    100,
                    0,
                    100,
                    ScrollEvent.HorizontalTextScrollUnits.NONE,
                    0,
                    ScrollEvent.VerticalTextScrollUnits.NONE,
                    0,
                    0,
                    null)));
    assertTrue(wide(oak, fir) > now * 1.1);
    assertEquals(there.getX(), place(oak).getX(), 1e-3, "what is under the pointer stays");
  }

  private Point2D place(int index) {
    return NoteWindow.fx(() -> view().place(index));
  }

  private double wide(int one, int other) {
    return place(one).distance(place(other));
  }

  // --- Around a file ---------------------------------------------------------

  @Test
  void aPartOfTheMapIsAroundAFile() {
    openMap();
    select("Oak");
    ChoiceButton scopes =
        (ChoiceButton) NoteWindow.fx(() -> page().node().lookup(".choice-button"));
    HeadlessFx.run(() -> scopes.getItems().get(1).fire());
    awaitPoints(3);
    assertEquals(List.of("Oak", "Pine", "Trees"), names());
    assertEquals("Oak", selected());
    assertEquals("Around “Oak”: 1 link", scopes.getText());
    HeadlessFx.run(() -> scopes.getItems().get(2).fire());
    awaitPoints(4);

    select("Élan");
    note.press("map.center");
    HeadlessFx.waitUntil("around Élan", () -> names().contains("Fir"));
    assertEquals("Around “Élan”: 2 links", scopes.getText());

    HeadlessFx.run(() -> scopes.getItems().get(0).fire());
    awaitPoints(5);
    assertEquals("Élan", selected());
  }

  @Test
  void theFileThatWasShownIsSelected() {
    open(Messages.Language.ENGLISH);
    HeadlessFx.run(() -> note.workbench.openFile(files.root().resolve("d.org")));
    note.run(CommandId.SHOW_LINK_MAP);
    awaitPoints(5);
    HeadlessFx.waitUntil("selected", () -> selected().equals("Élan"));

    HeadlessFx.run(() -> page().choose(new Scope(Optional.of(files.root().resolve("d.org")), 1)));
    awaitPoints(3);
    HeadlessFx.run(() -> note.workbench.openFile(files.root().resolve("f.org")));
    note.run(CommandId.SHOW_LINK_MAP);
    note.awaitSaid("map.none.around.title");
  }

  // --- Changes ---------------------------------------------------------------

  @Test
  void theMapFollowsTheFiles() {
    openMap();
    select("Pine");
    MapPicture before = view().picture();
    files.write("f.org", "#+title: Alone\nno link, other text\n");
    files.refresh(note.session, files.root().resolve("f.org"));
    HeadlessFx.waitUntil("made again", () -> view().picture() != before);
    assertSame(before.layout(), view().picture().layout(), "the same links have the same picture");

    files.write("f.org", "#+title: Not Alone\n[[file:e.org]]\n");
    files.refresh(note.session, files.root().resolve("f.org"));
    awaitPoints(6);
    assertTrue(names().contains("Not Alone"));
    assertEquals("Pine", selected());
    assertEquals("6 files · 6 links", status());

    for (String name : List.of("a.org", "b.org", "c.org", "d.org", "f.org")) {
      files.write(name, "text\n");
      files.refresh(note.session, files.root().resolve(name));
    }
    awaitPoints(0);
    note.awaitSaid("map.none.title");
    assertEquals("", selected());
  }

  // --- How it looks, and how long it takes -----------------------------------

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void theMapIsReadable(Messages.Language language) {
    Random random = new Random(6);
    for (int i = 0; i < 60; i++) {
      StringBuilder text = new StringBuilder("#+title: Note " + i + "\n");
      for (int link = random.nextInt(4); link > 0; link--) {
        int to = (int) (60 * Math.pow(random.nextDouble(), 2));
        text.append("[[file:n").append(to).append(".org]]\n");
      }
      files.write("n" + i + ".org", text.toString());
    }
    open(language);
    note.run(CommandId.SHOW_LINK_MAP);
    HeadlessFx.waitUntil("points", () -> view().picture().points().size() > 40);
    select("Note 1");
    HeadlessFx.waitUntil("links", () -> note.workbench.backlinks().ofFile().shown().total() > 0);
    String name = language.name().toLowerCase(Locale.ROOT);
    Snapshots.save("link-map-" + name, note.scene);
    int center = index("Note 1");
    HeadlessFx.run(() ->
        page().choose(new Scope(Optional.of(view().picture().points().get(center).file()), 1)));
    HeadlessFx.waitUntil("a part", () -> !view().picture().scope().equals(Scope.WHOLE));
    Snapshots.save("link-map-around-" + name, note.scene);
  }

  /** Not a limit, but the numbers of the report of M10-T16. */
  @Test
  void costOfALargeMap() {
    Random random = new Random(1);
    List<StringBuilder> texts = new ArrayList<>();
    for (int i = 0; i < 2_000; i++) {
      texts.add(new StringBuilder("#+title: Note " + i + "\n"));
    }
    for (int i = 0; i < 10_000; i++) {
      int from = random.nextInt(2_000);
      int to = (int) (2_000 * Math.pow(random.nextDouble(), 2));
      texts.get(from).append("[[file:n").append(to).append(".org]]\n");
    }
    for (int i = 0; i < texts.size(); i++) {
      files.write("n" + i + ".org", texts.get(i).toString());
    }
    open(Messages.Language.ENGLISH);
    long start = System.nanoTime();
    HeadlessFx.run(note.window.commands().get(CommandId.SHOW_LINK_MAP)::run);
    long opened = System.nanoTime();
    long longest = 0;
    while (view().picture().points().size() < 1_990) {
      long asked = System.nanoTime();
      HeadlessFx.run(() -> {});
      longest = Math.max(longest, System.nanoTime() - asked);
    }
    long made = System.nanoTime();
    HeadlessFx.awaitLayout(note.scene);
    List<Long> frames = new ArrayList<>();
    for (int i = 0; i < 30; i++) {
      long frame =
          NoteWindow.fx(() -> {
            view().zoomIn();
            view().fit();
            long before = System.nanoTime();
            view().place(0);
            return System.nanoTime() - before;
          });
      frames.add(frame);
    }
    HeadlessFx.awaitLayout(note.scene);
    long painted = System.nanoTime();
    HeadlessFx.run(() -> note.scene.snapshot(null));
    painted = System.nanoTime() - painted;
    System.out.println(
        "map of "
            + view().picture().points().size()
            + " files and "
            + view().picture().map().edges().size()
            + " lines in the window: opened in "
            + (opened - start) / 1_000_000
            + " ms, there after "
            + (made - start) / 1_000_000
            + " ms, longest wait of the window "
            + longest / 1_000_000
            + " ms, commands of a frame "
            + frames.stream().sorted().toList().get(15) / 1_000
            + " us, picture of the window without a graphics card "
            + painted / 1_000_000
            + " ms");
    Snapshots.save("link-map-large", note.scene);
  }
}
