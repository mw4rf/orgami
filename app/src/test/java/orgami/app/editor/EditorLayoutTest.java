package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.editor.KeyStroke.Modifier.ALT;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;

import java.util.Comparator;
import java.util.List;
import javafx.event.Event;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.theme.Theme;
import orgami.engine.preferences.PreferencesReader;

/** What is laid out and when, wrapping, scrolling, and long lines. */
@ExtendWith(HeadlessFx.class)
class EditorLayoutTest {
  private static final int LINES = 5_000;

  private EditorDriver driver;
  private EditorControl editor;
  private Viewport viewport;

  private void show(String text) {
    driver = EditorDriver.show(text);
    editor = driver.editor;
    viewport = editor.viewport();
  }

  /** Lines filled with text and lines laid out, by all the rows since they exist. */
  private record Work(int layouts, int fills, int measures, int views, int nodes) {
    Work since(Work before) {
      return new Work(
          layouts - before.layouts,
          fills - before.fills,
          measures - before.measures,
          views - before.views,
          nodes - before.nodes);
    }
  }

  private Work work() {
    return HeadlessFx.call(() -> {
      List<RowView> rows = allRows();
      return new Work(
          viewport.layouts,
          rows.stream().mapToInt(row -> row.fills).sum(),
          rows.stream().mapToInt(row -> row.measures).sum(),
          viewport.createdViews,
          rows.stream().mapToInt(row -> row.getChildren().size()).sum());
    });
  }

  private List<RowView> allRows() {
    return viewport.getChildrenUnmodifiable().stream()
        .filter(javafx.scene.layout.Pane.class::isInstance)
        .flatMap(pane -> ((javafx.scene.layout.Pane) pane).getChildren().stream())
        .map(RowView.class::cast)
        .toList();
  }

  @Test
  void aKeyLaysOutItsOwnLineOnly() {
    show(SampleText.text(LINES));
    driver.moveTo(3_999, 0);
    // The caret appears: what the first key needs is not counted.
    driver.type("a");

    Work before = work();
    driver.type("bcd efg");
    assertEquals(new Work(7, 7, 7, 0, 0), work().since(before));

    before = work();
    driver.press(KeyCode.LEFT);
    assertEquals(new Work(1, 0, 0, 0, 0), work().since(before));
  }

  @Test
  void aNewLineMovesTheOthersWithoutLayingThemOut() {
    show(SampleText.text(LINES));
    driver.moveTo(3_999, 0);
    Work before = work();
    driver.press(KeyCode.ENTER);
    Work done = work().since(before);
    assertTrue(done.fills() <= 3 && done.measures() <= 3, done.toString());
  }

  @Test
  void onlyTheVisibleLinesHaveNodes() {
    show(SampleText.text(LINES));
    for (int line = 0; line < LINES; line += 97) {
      int target = line;
      HeadlessFx.run(() -> {
        editor.moveTo(new TextPoint(target, 0));
        viewport.refresh();
      });
    }
    Work work = work();
    assertTrue(work.views() < 150, work.toString());
    int visible = driver.rows().size();
    assertEquals(
        visible,
        (int)
            HeadlessFx.call(
                () -> (int) allRows().stream().filter(javafx.scene.Node::isVisible).count()));
  }

  /** Nothing of the window is laid out again for a key. */
  @Test
  void aKeyDoesNotLayOutTheWindow() {
    int[] layouts = new int[1];
    EditorControl own =
        HeadlessFx.call(() -> {
          EditorControl created = new EditorControl(Messages.load(Messages.Language.ENGLISH));
          created.load("one\ntwo");
          return created;
        });
    StackPane parent =
        HeadlessFx.call(() ->
            new StackPane(own) {
              @Override
              protected void layoutChildren() {
                layouts[0]++;
                super.layoutChildren();
              }
            });
    var scene = Snapshots.show(parent, 400, 300);
    HeadlessFx.run(own::requestFocus);
    HeadlessFx.awaitLayout(scene);
    int before = HeadlessFx.call(() -> layouts[0]);
    HeadlessFx.run(() -> own.type("x"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(before, HeadlessFx.call(() -> layouts[0]));
  }

  @Test
  void wrapsLongLines() {
    show("word ".repeat(200) + "\nlast");
    List<RowView> rows = driver.rows();
    HeadlessFx.run(() -> {
      assertTrue(rows.getFirst().visualLineCount() > 5);
      assertTrue(rows.getFirst().getWidth() < EditorDriver.WIDTH);
      assertTrue(rows.get(1).getLayoutY() >= rows.getFirst().getHeight());
    });

    driver.run(() -> editor.wrappingProperty().set(false));
    HeadlessFx.run(() -> {
      assertEquals(1, rows.getFirst().visualLineCount());
      assertTrue(rows.getFirst().getWidth() > EditorDriver.WIDTH);
      assertTrue(viewport.horizontalBar().isVisible());
    });
    driver.lineEnd();
    assertTrue(driver.caretBounds().getMaxX() < EditorDriver.WIDTH, "the caret is in view");
    assertTrue(driver.caretBounds().getMinX() > EditorDriver.WIDTH / 2.0);
    driver.lineStart();
    assertEquals(Viewport.PADDING, driver.caretBounds().getMinX(), 1);

    driver.run(() -> editor.wrappingProperty().set(true));
    assertFalse(HeadlessFx.call(() -> viewport.horizontalBar().isVisible()));
  }

  /** The end of a line of the screen is not the start of the next one, though it is one place. */
  @Test
  void theCaretStaysOnTheEndOfAWrappedLine() {
    show("word ".repeat(200));
    double first = driver.caretBounds().getMinY();
    driver.lineEnd();
    TextPoint end = driver.caret();
    assertTrue(end.column() > 20 && end.column() < 200);
    assertEquals(first, driver.caretBounds().getMinY());
    driver.lineEnd();
    assertEquals(end, driver.caret());

    driver.press(KeyCode.DOWN);
    assertTrue(driver.caretBounds().getMinY() > first);
    assertEquals(2 * end.column(), driver.caret().column(), 1);

    driver.moveTo(0, end.column());
    assertTrue(driver.caretBounds().getMinY() > first, "the same place, on the next line");
    driver.lineStart();
    assertEquals(end, driver.caret());
    driver.press(KeyCode.UP);
    assertEquals(TextPoint.START, driver.caret());
  }

  @Test
  void pagesOverlapByALineAndComeBack() {
    show(SampleText.text(LINES));
    driver.moveTo(1_000, 0);
    driver.press(KeyCode.PAGE_DOWN);
    TextPoint next = driver.caret();
    assertTrue(next.line() > 1_002, next.toString());
    driver.press(KeyCode.PAGE_UP);
    assertEquals(new TextPoint(1_000, 0), driver.caret());
    driver.press(KeyCode.PAGE_DOWN, SHIFT);
    assertEquals(new TextPoint(1_000, 0), driver.selection().anchor());
    assertEquals(next, driver.caret());

    TextPoint before = driver.caret();
    int top = driver.rows().getFirst().line();
    driver.press(KeyCode.PAGE_DOWN, ALT);
    assertEquals(before, driver.caret(), "scrolls only");
    assertTrue(driver.rows().getFirst().line() > top);
  }

  @Test
  void scrollsByPixelLineAndPage() {
    show(SampleText.text(LINES));
    driver.run(() -> editor.scrollByPixels(10_000));
    double y = firstY();
    int line = driver.rows().getFirst().line();
    assertTrue(line > 50);

    driver.run(() -> editor.scrollByPixels(1));
    assertEquals(y - 1, firstY(), 0.6);
    driver.run(() -> editor.scrollByPixels(-1));
    driver.run(() -> editor.scrollByPages(1));
    driver.run(() -> editor.scrollByPages(-1));
    driver.run(() -> editor.scrollByLines(3));
    driver.run(() -> editor.scrollByLines(-3));
    assertEquals(line, driver.rows().getFirst().line());
    assertEquals(y, firstY(), 1);

    driver.run(() -> editor.scrollByPixels(1e7));
    List<RowView> rows = driver.rows();
    assertEquals(LINES - 1, rows.getLast().line());
    double bottom = HeadlessFx.call(() -> rows.getLast().getLayoutY() + rows.getLast().getHeight());
    assertEquals(EditorDriver.HEIGHT - Viewport.PADDING, bottom, 1);
    driver.run(() -> editor.scrollByPixels(-1e7));
    assertEquals(0, driver.rows().getFirst().line());
    assertEquals(Viewport.PADDING, firstY());
  }

  private double firstY() {
    return HeadlessFx.call(() -> viewport.shown().getFirst().getLayoutY());
  }

  @Test
  void theWheelScrollsAndAShortTextDoesNot() {
    show(SampleText.text(LINES));
    wheel(-500);
    assertTrue(driver.rows().getFirst().line() > 0);
    show("one\ntwo");
    wheel(-500);
    assertEquals(Viewport.PADDING, firstY());
    assertFalse(HeadlessFx.call(() -> viewport.verticalBar().isVisible()));
  }

  private void wheel(double deltaY) {
    driver.run(() ->
        Event.fireEvent(
            editor,
            new ScrollEvent(
                ScrollEvent.SCROLL,
                10,
                10,
                10,
                10,
                false,
                false,
                false,
                false,
                true,
                false,
                0,
                deltaY,
                0,
                deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0,
                ScrollEvent.VerticalTextScrollUnits.NONE,
                0,
                0,
                new PickResult(editor, 10, 10))));
  }

  @Test
  void theScrollBarGoesFromTheFirstLineToTheLast() {
    show(SampleText.text(LINES));
    assertEquals(0, barValue());
    driver.run(() -> viewport.verticalBar().setValue(1));
    assertEquals(LINES - 1, driver.rows().getLast().line());
    assertEquals(1, barValue(), 0.001);
    driver.run(() -> viewport.verticalBar().setValue(0.5));
    assertEquals(LINES / 2, driver.rows().getFirst().line(), 60);
    assertEquals(0.5, barValue(), 0.01);
    driver.run(() -> viewport.verticalBar().setValue(0));
    assertEquals(0, driver.rows().getFirst().line());
  }

  private double barValue() {
    return HeadlessFx.call(() -> viewport.verticalBar().getValue());
  }

  @Test
  void anEditAboveLeavesTheVisibleTextInPlace() {
    show(SampleText.text(LINES));
    driver.moveTo(3_000, 0);
    driver.run(() -> editor.scrollByPixels(7));
    List<String> before = driver.displayed();
    double y = firstY();
    driver.replace(10, 0, 20, 0, "a\nb\n");
    assertEquals(before, driver.displayed());
    assertEquals(y, firstY());
  }

  @Test
  void aNewSizeOfTheTextOrOfTheWindowLaysOutAgain() {
    show("word ".repeat(200) + "\nlast");
    double height = HeadlessFx.call(() -> viewport.shown().getFirst().getHeight());
    driver.run(() -> driver.scene.getRoot().setStyle("-fx-font-size: 26px"));
    double larger = HeadlessFx.call(() -> viewport.shown().getFirst().getHeight());
    assertTrue(larger > 3 * height, height + " then " + larger);
    driver.run(() -> driver.scene.getWindow().setWidth(350));
    assertTrue(HeadlessFx.call(() -> viewport.shown().getFirst().getHeight()) > larger);
  }

  /** The caret is always in view after a key, wherever it goes. */
  @Test
  void theCaretStaysInView() {
    show(SampleText.text(400));
    List<Motion> motions = List.of(Motion.values());
    java.util.Random random = new java.util.Random(3);
    for (int i = 0; i < 400; i++) {
      Motion motion = motions.get(random.nextInt(motions.size()));
      boolean extend = random.nextInt(4) == 0;
      Rectangle2D caret =
          HeadlessFx.call(() -> {
            editor.move(motion, extend);
            return viewport.caretBounds();
          });
      assertTrue(
          caret.getHeight() > 0 && caret.getMinY() >= -1 && caret.getMaxY() <= 601,
          motion + " puts the caret at " + caret);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aLineOfAHundredThousandCharactersIsEdited(boolean wrap) {
    String line = "lorem ipsum ".repeat(8_334).substring(0, 100_000);
    show("first\n" + line + "\nlast");
    driver.run(() -> editor.wrappingProperty().set(wrap));
    driver.moveTo(1, 50_000);
    assertTrue(driver.caretBounds().getHeight() > 5);
    driver.type("x");
    driver.press(KeyCode.DOWN);
    driver.press(KeyCode.UP);
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("first\n" + line + "\nlast", driver.text());
    driver.textEnd();
    assertEquals(new TextPoint(2, 4), driver.caret());
    driver.press(KeyCode.PAGE_UP);
    driver.run(editor::selectAll);
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("", driver.text());
  }

  private record Lines(String family, double size, double wrapped, double step) {}

  /** What a change of the preferences does to an editor that is open. */
  private Lines lines(String keys) {
    driver.run(() ->
        Theme.apply(
            driver.scene,
            new PreferencesReader()
                .read("ui.fonts.interface = \"system\"\n" + keys)
                .preferences()
                .ui()));
    return HeadlessFx.call(() -> {
      List<RowView> rows =
          allRows().stream()
              .filter(Node::isVisible)
              .sorted(Comparator.comparingDouble(Node::getLayoutY))
              .toList();
      Text text = (Text) rows.getFirst().getChildren().getFirst();
      return new Lines(
          text.getFont().getFamily(),
          text.getFont().getSize(),
          rows.get(2).getHeight(),
          rows.get(1).getLayoutY() - rows.getFirst().getLayoutY());
    });
  }

  @Test
  void theFaceTheSizeAndTheSpaceAreThoseOfThePreferences() {
    show("one\ntwo\n" + "word ".repeat(40) + "\nfour\n");
    // Not the root, whose own size stands above the stylesheets.
    driver.run(() -> {
      driver.scene.setRoot(new StackPane());
      editor.setStyle("");
      ((StackPane) driver.scene.getRoot()).getChildren().add(editor);
    });
    Lines standard = lines("");
    assertEquals(Theme.FONT_SIZE, standard.size(), 0.01);

    assertEquals("Serif", lines("ui.fonts.editor = \"Serif\"").family());
    assertEquals(standard, lines("ui.fonts.editor = \"No such font\""));

    Lines large = lines("ui.fonts.editor_scale = 2");
    assertEquals(2 * Theme.FONT_SIZE, large.size(), 0.01);
    assertTrue(large.step() > 1.8 * standard.step(), large.toString());

    // Between the lines of the text and between those that one line is wrapped on.
    Lines airy = lines("ui.fonts.editor_line_spacing = 1");
    assertEquals(standard.step() + Theme.FONT_SIZE, airy.step(), 0.01);
    double wrapped = Math.round(standard.wrapped() / standard.step());
    assertTrue(wrapped > 1);
    assertEquals(standard.wrapped() + wrapped * Theme.FONT_SIZE, airy.wrapped(), 1);

    assertEquals(standard, lines(""));
  }
}
