package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.controls.PaneLayout;
import orgami.app.model.KeptPlaces;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SettingsLook;
import orgami.app.session.SettingsOutcome;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettingsRequests;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.SettingsPart;

/** An import of settings while a window has its pinned files and its arrangement in memory. */
@ExtendWith(HeadlessFx.class)
class WindowKeeperTest {
  /** What waits is never written by itself. */
  private static final Duration NEVER = Duration.ofHours(1);

  private static final PreferencePath WIDTH = PreferencePath.of("sidebar", "width");
  private static final PreferencePath SHOWN = PreferencePath.of("sidebar", "shown");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path file;

  @BeforeEach
  void prepare() throws IOException {
    files = new TestWorkspace(directory);
    // As the log has made it: the two files, each on its thread, would both make it.
    Files.createDirectories(files.data());
    file = directory.resolve("orgami-settings.toml");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private Place place(String name) {
    return new Place(files.home().resolve(name), Opening.EDITOR);
  }

  private static WindowState withSidebar(double width) {
    WindowState none = WindowState.DEFAULT;
    return new WindowState(
        none.width(),
        none.height(),
        none.position(),
        none.fullScreen(),
        new PaneLayout(true, width, true, 300),
        none.sidebarGroups(),
        none.shown(),
        none.captured(),
        none.closedEntries(),
        none.systemEvents(),
        none.sidebarOrders(),
        none.entriesColumn(),
        none.tags());
  }

  private Session started() {
    Session session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof NoWorkspace);
    return session;
  }

  @Test
  void theWindowWritesNothingOverAnImportAndARestoreBringsItsStateBack() throws IOException {
    Files.writeString(
        file,
        """
        [orgami_settings]
        format = 1
        [places]
        pinned = ["editor ~/imported.org"]
        [arrangement.sidebar]
        width = 222.0
        """);
    KeptPlaces own = new KeptPlaces(List.of(place("own.org")), List.of());
    KeptPlaces later = new KeptPlaces(List.of(place("later.org")), List.of(place("later.org")));
    Instant told = Instant.parse("2026-12-02T09:30:00Z");
    Session session = started();
    StateFile state = new StateFile(files.data(), NEVER);
    PlacesFile places = new PlacesFile(files.data());
    try (state;
        places) {
      SettingsRequests requests =
          new SettingsRequests(session, Optional.of(new WindowKeeper(state, places)));
      state.save(withSidebar(333));
      places.save(own);
      assertInstanceOf(
          SettingsOutcome.Imported.class,
          requests.carryOut(requests.plan(file, SettingsPart.ALL, Map.of())));
      assertEquals(Map.of(WIDTH, 222.0), state.arrangement());
      state.save(withSidebar(444));
      state.lastSeen().save(Optional.of(told));
      places.save(later);
    }
    assertEquals(Map.of(WIDTH, 222.0), new StateFile(files.data(), NEVER).arrangement());
    assertEquals(Optional.of(told), new StateFile(files.data(), NEVER).lastSeen().read());
    assertEquals(
        new KeptPlaces(List.of(place("imported.org")), later.recent()),
        new PlacesFile(files.data()).read());

    // The copy has what waited to be written at the import.
    StateFile next = new StateFile(files.data(), NEVER);
    PlacesFile nextPlaces = new PlacesFile(files.data());
    try (next;
        nextPlaces) {
      SettingsRequests requests =
          new SettingsRequests(session, Optional.of(new WindowKeeper(next, nextPlaces)));
      assertInstanceOf(SettingsOutcome.Imported.class, requests.restore());
      next.save(withSidebar(555));
    }
    assertEquals(333.0, new StateFile(files.data(), NEVER).arrangement().get(WIDTH));
    assertEquals(own.pinned(), new PlacesFile(files.data()).pinned());
  }

  @Test
  void anExportHasWhatTheWindowHasNotWrittenYet() {
    Session session = started();
    try (StateFile state = new StateFile(files.data(), NEVER);
        PlacesFile places = new PlacesFile(files.data())) {
      SettingsRequests requests =
          new SettingsRequests(session, Optional.of(new WindowKeeper(state, places)));
      state.save(withSidebar(333));
      places.save(new KeptPlaces(List.of(place("own.org")), List.of()));
      assertInstanceOf(SettingsOutcome.Exported.class, requests.export(file, false));
      SettingsLook.Readable look =
          assertInstanceOf(SettingsLook.Readable.class, requests.look(file));
      assertEquals(333.0, look.read().file().arrangement().get(WIDTH));
      assertEquals(true, look.read().file().arrangement().get(SHOWN));
      assertEquals(Optional.of(List.of("editor ~/own.org")), look.read().file().pinned());
    }
  }

  @Test
  void whatIsNotWrittenIsSaid() throws IOException {
    Files.createDirectories(files.data().resolve("state.toml"));
    Files.createDirectories(files.data().resolve("places.toml"));
    try (StateFile state = new StateFile(files.data(), NEVER);
        PlacesFile places = new PlacesFile(files.data())) {
      WindowKeeper keeper = new WindowKeeper(state, places);
      IOException one =
          assertThrows(IOException.class, () -> keeper.arrangement(Map.of(WIDTH, 222.0)));
      IOException other =
          assertThrows(IOException.class, () -> keeper.pinned(List.of("editor /zqx.org")));
      assertFalse((one.getMessage() + other.getMessage()).contains(directory.toString()));
      Files.delete(files.data().resolve("state.toml"));
      Files.delete(files.data().resolve("places.toml"));
      keeper.writeWhatWaits();
      assertTrue(Files.isRegularFile(files.data().resolve("state.toml")));
      assertTrue(Files.isRegularFile(files.data().resolve("places.toml")));
    }
  }
}
