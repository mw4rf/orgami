package orgami.app.views.preferences;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Scene;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

/** The window of the preferences, as {@code AccessibilityTest} does for the main one. */
@ExtendWith(HeadlessFx.class)
class PreferencesAccessibilityTest {
  @TempDir private Path directory;

  @Test
  void nothingIsWorseThanRecorded() {
    look(false, Language.ENGLISH);
  }

  /** The size of the text is a preference: at 130 % everything must still have its room. */
  @ParameterizedTest
  @EnumSource
  void aLargerTextHasItsRoom(Language language) {
    look(true, language);
  }

  private void look(boolean large, Language language) {
    AccessibilityAudit audit = new AccessibilityAudit();
    Messages messages = Messages.load(language);
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.withDemo();
      if (large) {
        files.preferences(
            files.read(files.preferencesFile()).replace("font_scale = 1.0", "font_scale = 1.3"));
      }
      Session session = files.session(Optional.empty());
      session.start();
      TestWorkspace.await(session, state -> state.phase() instanceof Ready);
      PreferencesWindow window =
          HeadlessFx.call(() ->
              new PreferencesWindow(
                  session,
                  messages,
                  new Commands(messages, Map.of()),
                  (_, _, _, _) -> {},
                  new ReadOnlyStringWrapper("The state"),
                  new ReadOnlyStringWrapper("Another state"),
                  () -> Place.TRAY,
                  OperatingSystem.WINDOWS));
      HeadlessFx.run(window::show);
      HeadlessFx.show(window.stage(), 860, 900);
      Scene scene = HeadlessFx.call(window.stage()::getScene);
      if (large) {
        HeadlessFx.waitUntil(
            "larger text", () -> scene.getRoot().getStyle().contains("-fx-font-size: 16.90px"));
      }
      for (Panes pane : Panes.values()) {
        String name = "preferences " + pane.name().toLowerCase(Locale.ROOT);
        HeadlessFx.run(() -> window.select(pane));
        HeadlessFx.awaitLayout(scene);
        if (large) {
          HeadlessFx.run(() -> audit.readSizes(name, scene.getRoot()));
          continue;
        }
        HeadlessFx.run(() -> audit.readNames(name, scene.getRoot()));
        audit.measure(name, scene, scene::getRoot);
        audit.walk(name, scene, scene::getRoot);
        HeadlessFx.waitUntil("written", window::isIdle);
      }
    }
    AccessibilityBaseline.check(large ? "large-preferences" : "preferences", audit);
  }
}
