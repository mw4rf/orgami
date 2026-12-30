package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.util.Locale;
import java.util.Map;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateWords;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** What gives way in the header when there is not room for all of it. */
@ExtendWith(HeadlessFx.class)
class HeaderFitTest {
  private MainWindow window;
  private Scene scene;

  @AfterEach
  void close() {
    HeadlessFx.run(window.stage()::hide);
  }

  private void open(Layout layout, Language language, double scale) {
    Messages messages = Messages.load(language);
    InterfacePreferences usual = InterfacePreferences.DEFAULTS;
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              new InterfacePreferences(
                  usual.theme(),
                  usual.userStylesheet(),
                  usual.language(),
                  usual.density(),
                  layout,
                  scale,
                  usual.menuBarItem(),
                  usual.notifications(),
                  usual.globalCaptureShortcut(),
                  usual.sidebar(),
                  usual.strip()),
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      // With the button that is there for daily notes only.
      window.commands().presentWhile(CommandId.SHOW_DAY_NOTE, new SimpleBooleanProperty(true));
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = fx(() -> window.stage().getScene());
  }

  private void width(double width) {
    HeadlessFx.run(() -> window.stage().setWidth(width));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
    HeadlessFx.awaitLayout(scene);
  }

  private void title(String text) {
    HeadlessFx.run(() -> window.showTitle(text, CommandId.SHOW_DAY));
    HeadlessFx.awaitLayout(scene);
  }

  private Labeled title() {
    return (Labeled) scene.lookup(".view-title");
  }

  private Bounds place() {
    return fx(() -> {
      Node choice = scene.lookup(".view-switcher");
      return choice.localToScene(choice.getLayoutBounds());
    });
  }

  private boolean isOffered() {
    return fx(() -> EntryWindow.isInSight(scene.lookup(".view-switcher")));
  }

  private static boolean isCut(Labeled text) {
    return !((Text) text.lookup(".text")).getText().equals(text.getText());
  }

  /** The parts are beside each other in the window, and no text but the title is cut. */
  private void assertInOrder(double width) {
    HeadlessFx.run(() -> {
      Region header = (Region) scene.lookup(".window-header");
      double end = 0;
      for (Node node : header.getChildrenUnmodifiable()) {
        if (node.isManaged()) {
          Bounds bounds = node.localToScene(node.getLayoutBounds());
          assertTrue(bounds.getMinX() >= end, node + " at " + width);
          end = bounds.getMaxX();
        }
      }
      assertTrue(end <= width, "ends at " + end + " of " + width);
      EntryWindow.all(header)
          .filter(node -> node instanceof Labeled && EntryWindow.isInSight(node))
          .map(Labeled.class::cast)
          .filter(text -> text != title() && text.lookup(".text") != null)
          .forEach(text -> assertFalse(isCut(text), text.getText() + " at " + width));
      Region search = (Region) scene.lookup(".search-field");
      assertTrue(search.getWidth() >= search.minWidth(-1), search.getWidth() + " at " + width);
    });
  }

  @ParameterizedTest
  @CsvSource({
    "PANES, ENGLISH, 1.0",
    "PANES, ENGLISH, 1.25",
    "PANES, FRENCH, 1.0",
    "PANES, FRENCH, 1.25",
    "PLANNER, ENGLISH, 1.0",
    "PLANNER, ENGLISH, 1.25",
    "PLANNER, FRENCH, 1.0",
    "PLANNER, FRENCH, 1.25",
  })
  void theChoiceOfTheViewGivesWayBeforeTheTitle(Layout layout, Language language, double scale) {
    open(layout, language, scale);
    String longest =
        fx(() ->
            DateWords.widestTitle(
                Messages.load(language),
                text -> {
                  Text measured = new Text(text);
                  measured.setFont(title().getFont());
                  return measured.getLayoutBounds().getWidth();
                }));
    double first = 0;
    for (double width = 640; width <= 1400; width += 20) {
      width(width);
      title(longest);
      assertInOrder(width);
      boolean offered = isOffered();
      if (offered && first == 0) {
        first = width;
        Snapshots.save(
            ("header-" + layout + "-" + language + "-" + (scale > 1 ? "large" : "usual"))
                .toLowerCase(Locale.ROOT),
            scene);
      }
      assertEquals(first > 0, offered, "once there is room it stays, at " + width);
      Region search = fx(() -> (Region) scene.lookup(".search-field"));
      if (offered) {
        assertFalse(fx(() -> isCut(title())), longest + " at " + width);
      } else if (fx(() -> isCut(title()))) {
        assertEquals(fx(() -> search.minWidth(-1)), search.getWidth(), 1, "nothing else gives way");
      }
      // The choice does not come and go from one day to another.
      Bounds before = place();
      title("May");
      assertEquals(offered, isOffered(), "with a short title at " + width);
      if (offered) {
        assertEquals(before, place(), "it does not move either, at " + width);
      }
    }
    System.out.println(
        "Header, " + layout + ", " + language + ", " + scale + ": the views from " + first);
    assertTrue(first > 0);
  }

  /** A file may have a longer name than any day. */
  @Test
  void aLongerTitleTakesTheRoomOfTheChoiceToo() {
    open(Layout.PANES, Language.ENGLISH, 1);
    width(1040);
    title("May");
    assertTrue(isOffered());
    title("minutes-of-the-garden-club-and-of-its-reading-room-since-the-summer.org");
    assertFalse(isOffered());
    assertFalse(fx(() -> isCut(title())));
    title("May");
    assertTrue(isOffered());
  }

  /** Where nothing else can give way, as in the strip. */
  @Test
  void theTitleIsShortenedLast() {
    open(Layout.FOCUS, Language.FRENCH, 1);
    width(640);
    title("minutes-of-the-garden-club-and-of-its-reading-room-since-the-summer.org");
    assertInOrder(640);
    assertTrue(fx(() -> isCut(title())));
    assertTrue(fx(() -> ((Text) title().lookup(".text")).getText()).endsWith("..."));
  }
}
