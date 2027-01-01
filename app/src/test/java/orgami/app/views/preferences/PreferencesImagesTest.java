package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;

/** The window at its first and at its least size, and no text of it that is cut. */
@ExtendWith(HeadlessFx.class)
class PreferencesImagesTest {
  private static final List<String> SAVED =
      List.of(
          "appearance/theme",
          "agenda/views",
          "calendar/others",
          "notes/daily",
          "notes/journal",
          "org-text/logging",
          "files/settings-file",
          "sync/git",
          "sync/history");

  @TempDir private Path directory;
  private TestWorkspace files;
  private PreferencesWindow window;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void show(Language language, double width, double height) {
    Session session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    Messages messages = Messages.load(language);
    window =
        HeadlessFx.call(() ->
            new PreferencesWindow(
                session,
                messages,
                new Commands(messages, Map.of()),
                (_, _, _, _) -> {},
                CalendarSources.none(),
                new ReadOnlyStringWrapper(""),
                () -> Place.MENU_BAR,
                OperatingSystem.MACOS));
    HeadlessFx.run(window::show);
    HeadlessFx.show(window.stage(), width, height);
    scene = HeadlessFx.call(window.stage()::getScene);
    HeadlessFx.awaitLayout(scene);
  }

  /** Every page has room for its words, also with a larger text and with a face with serifs. */
  @ParameterizedTest
  @CsvSource({
    "wide, ENGLISH, 980, 680, 1.0, panes, SYSTEM",
    "wide, FRENCH, 980, 680, 1.0, panes, SYSTEM",
    "tall, ENGLISH, 980, 1000, 1.0, panes, SYSTEM",
    "tall, FRENCH, 980, 1000, 1.0, panes, SYSTEM",
    "narrow, ENGLISH, 720, 460, 1.0, panes, SYSTEM",
    "narrow, FRENCH, 720, 460, 1.0, panes, SYSTEM",
    "large, ENGLISH, 720, 460, 1.3, panes, SYSTEM",
    "large, FRENCH, 720, 460, 1.3, panes, SYSTEM",
    "large-wide, FRENCH, 980, 680, 1.3, panes, SYSTEM",
    "journal, FRENCH, 980, 680, 1.0, journal, SYSTEM",
    "journal-large, FRENCH, 720, 460, 1.3, journal, SYSTEM",
    "face, FRENCH, 720, 460, 1.0, panes, WIDE"
  })
  void noTextIsCut(
      String name,
      Language language,
      double width,
      double height,
      String scale,
      String layout,
      Typeface face) {
    files.withDemo();
    String asked = files.read(files.preferencesFile());
    files.layout = Optional.empty();
    files.preferences(
        face.in(
            asked
                .replace("font_scale = 1.0", "font_scale = " + scale)
                .replaceFirst("(?m)^layout = .*\n", "")
                .replace("[ui]\n", "[ui]\nlayout = \"" + layout + "\"\n")));
    show(language, width, height);
    String prefix = "preferences-" + name + "-" + (language == Language.FRENCH ? "fr-" : "en-");
    List<String> cut = new ArrayList<>();
    for (Page page : Catalog.pages()) {
      HeadlessFx.run(() -> window.select(page));
      HeadlessFx.awaitLayout(scene);
      HeadlessFx.awaitLayout(scene);
      cut.addAll(cut(page.id()));
      if (SAVED.contains(page.id())) {
        Snapshots.save(prefix + page.id().replace('/', '-'), scene);
      }
    }
    HeadlessFx.run(
        () -> window.navigation().field().setText(language == Language.FRENCH ? "jour" : "day"));
    HeadlessFx.awaitLayout(scene);
    cut.addAll(cut("search"));
    Snapshots.save(prefix + "search", scene);
    assertEquals(List.of(), cut);
  }

  /** What people type, and the line that says by which word a setting was found. */
  @ParameterizedTest
  @CsvSource({"semaine, week", "son, sound", "mode sombre, dark"})
  void theResultsOfAWord(String typed, String name) {
    files.withDemo();
    show(Language.FRENCH, 980, 680);
    HeadlessFx.run(() -> window.navigation().field().setText(typed));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-found-by-" + name, scene);
    assertEquals(List.of(), cut("search"));
  }

  private List<String> cut(String page) {
    return HeadlessFx.call(() ->
        all(scene.getRoot())
            .filter(Labeled.class::isInstance)
            .map(Labeled.class::cast)
            // The items of the user in a list may be of any length.
            .filter(label ->
                !(label instanceof ListCell<?>) || label.getParent() instanceof ComboBox<?>)
            .filter(PreferencesImagesTest::isCut)
            .map(label -> page + ": " + label.getText())
            .toList());
  }

  private static boolean isCut(Labeled label) {
    return label.getText() != null
        && !label.getText().isEmpty()
        && label.getChildrenUnmodifiable().stream()
            .filter(Text.class::isInstance)
            .map(Text.class::cast)
            .anyMatch(text ->
                !text.getText()
                        .replaceAll("\\s+", " ")
                        .strip()
                        .equals(label.getText().replaceAll("\\s+", " ").strip())
                    || text.getLayoutBounds().getHeight() > label.getHeight() + 1);
  }

  private static Stream<Node> all(Node node) {
    if (!node.isVisible()) {
      return Stream.of();
    }
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(PreferencesImagesTest::all))
        : Stream.of(node);
  }
}
