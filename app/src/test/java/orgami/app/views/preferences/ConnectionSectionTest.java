package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.ConnectionState;
import orgami.app.testing.HeadlessFx;
import orgami.engine.git.ConnectionCheck.Failure;
import orgami.engine.git.ConnectionCheck.Item;
import orgami.engine.git.ConnectionCheck.Line;
import orgami.engine.git.ConnectionCheck.Report;
import orgami.engine.git.ConnectionCheck.State;
import orgami.engine.git.GitEnvironment.Outcome;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.preferences.PreferencesReader;

/** The lines of the check, from reports made for the test. */
@ExtendWith(HeadlessFx.class)
class ConnectionSectionTest {
  private static final GitPreferences GIT = git("");

  private final ReadOnlyObjectWrapper<ConnectionState> state =
      new ReadOnlyObjectWrapper<>(ConnectionState.NONE);
  private final ReadOnlyObjectWrapper<GitPreferences> git = new ReadOnlyObjectWrapper<>(GIT);
  private final List<String> asked = new ArrayList<>();

  private static GitPreferences git(String more) {
    return new PreferencesReader().read("[git]\nenabled = true\n" + more).preferences().git();
  }

  private ConnectionSection section(Language language) {
    return new ConnectionSection(
        new ConnectionSection.Source(
            state, git, () -> asked.add("check"), () -> asked.add("create")),
        Messages.load(language));
  }

  /** One item fails, and those after it are not reached. */
  private static Report report(Item failed, Failure failure, String details) {
    List<Line> lines =
        Stream.of(Item.values())
            .map(item ->
                item == failed
                    ? new Line(item, new State.Fails(failure), details)
                    : new Line(
                        item,
                        failed != null && item.compareTo(failed) > 0
                            ? new State.NotReached()
                            : new State.Holds(),
                        ""))
            .toList();
    return new Report(
        lines,
        Path.of("notes"),
        Optional.empty(),
        Optional.empty(),
        Outcome.READ,
        Optional.empty(),
        Optional.of("origin/main"));
  }

  private void show(Report report, boolean mayCreate) {
    state.set(new ConnectionState(false, Optional.of(report), GIT, mayCreate));
  }

  @ParameterizedTest
  @EnumSource
  void eachFailureHasItsWordsAndWhatToDo(Language language) {
    Messages messages = Messages.load(language);
    HeadlessFx.run(() -> {
      ConnectionSection section = section(language);
      for (Failure failure : Failure.values()) {
        show(report(Item.REPOSITORY, failure, ""), false);
        String name = failure.name().toLowerCase(Locale.ROOT).replace('_', '-');

        List<String> texts = section.texts();

        assertEquals(5, texts.size());
        assertTrue(texts.get(0).startsWith(messages.text("connection.state.holds") + " | "));
        assertEquals(
            String.join(
                " | ",
                messages.text("connection.state.fails"),
                messages.text("connection.item.repository"),
                messages.text("connection.failure." + name),
                messages.text("connection.help." + name)),
            texts.get(2));
        assertTrue(texts.get(4).startsWith(messages.text("connection.state.not-reached")));
      }
    });
  }

  @Test
  void theDetailsAreFoldedAndCanBeSelected() {
    HeadlessFx.run(() -> {
      ConnectionSection section = section(Language.ENGLISH);
      show(report(Item.REMOTE, Failure.OTHER, "words of git"), false);
      ToggleButton toggle = (ToggleButton) section.node().lookup(".connection-details-button");
      TextArea area = (TextArea) section.node().lookup(".connection-details");

      assertFalse(area.isVisible());
      assertFalse(area.isManaged());
      assertTrue(section.texts().stream().noneMatch(text -> text.contains("words of git")));
      toggle.fire();
      assertTrue(area.isVisible());
      assertEquals("words of git", area.getText());
      assertFalse(area.isEditable());
    });
  }

  @Test
  void aRepositoryIsOfferedOnlyWhereOneCanBeMade() {
    HeadlessFx.run(() -> {
      ConnectionSection section = section(Language.ENGLISH);
      show(report(Item.REPOSITORY, Failure.NO_REPOSITORY, ""), false);
      assertEquals(1, buttons(section).size());
      show(report(Item.REPOSITORY, Failure.NO_REPOSITORY, "again"), true);
      assertEquals(2, buttons(section).size());
      buttons(section).getLast().fire();
      show(report(Item.UPSTREAM, Failure.NO_REMOTE, ""), true);
      assertEquals(1, buttons(section).size());
      buttons(section).getFirst().fire();
      assertEquals(List.of("create", "check"), asked);
    });
  }

  private static List<Button> buttons(ConnectionSection section) {
    return ((Region) section.node())
        .lookupAll(".button").stream()
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .toList();
  }

  @Test
  void aReportAboutOtherPreferencesIsNotShown() {
    HeadlessFx.run(() -> {
      ConnectionSection section = section(Language.ENGLISH);
      show(report(null, null, ""), false);
      assertEquals(5, section.texts().size());
      git.set(git("fetch_minutes = 30\n"));
      assertEquals(5, section.texts().size());
      git.set(git("repository = \"~/other\"\n"));
      assertEquals(0, section.texts().size());
      assertFalse(section.button().isDisabled());
      git.set(GitPreferences.DEFAULTS);
      assertTrue(section.button().isDisabled());
    });
  }
}
