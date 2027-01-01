package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.model.KeptPlaces;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;

class PlacesFileTest {
  @TempDir private Path directory;

  private Path file() {
    return directory.resolve("data/places.toml");
  }

  private PlacesFile open() {
    return new PlacesFile(directory.resolve("data"));
  }

  private void save(KeptPlaces places) {
    try (PlacesFile opened = open()) {
      opened.save(places);
    }
  }

  private Place place(String name, Opening opening) {
    return new Place(directory.resolve(name), opening);
  }

  private static boolean isAName(String name) {
    try {
      return Path.of(name) != null;
    } catch (InvalidPathException e) {
      return false;
    }
  }

  @Test
  void thePlacesSurviveARestart() {
    assertEquals(KeptPlaces.NONE, open().read());
    assertFalse(Files.exists(file()));
    List<Place> pinned = new ArrayList<>();
    pinned.add(place("b c/été '1'.org", Opening.EDITOR));
    if (isAName("\"")) {
      // Not on Windows, where no file has such a name.
      pinned.add(place("b c/été \"1\".org", Opening.EDITOR));
    }
    pinned.add(place("a.org", Opening.OUTLINE));
    KeptPlaces places = new KeptPlaces(pinned, List.of(place("a.org", Opening.EDITOR)));
    save(places);
    assertEquals(places, open().read());

    KeptPlaces renamed = places.moved(directory.resolve("a.org"), directory.resolve("z.org"));
    save(renamed);
    assertEquals(renamed, open().read());
    save(KeptPlaces.NONE);
    assertEquals(KeptPlaces.NONE, open().read());
  }

  @Test
  void whatMakesNoSenseIsLeftOutAndOtherKeysStay() throws IOException {
    Files.createDirectories(file().getParent());
    String good = "outline " + directory.resolve("a.org");
    Files.writeString(
        file(),
        "later = 1\n[sidebar]\npinned = ['"
            + good
            + "', 3, 'outline', 'outline a.org', 'other /a.org']\nrecent = 5\n");
    KeptPlaces read = open().read();
    assertEquals(new KeptPlaces(List.of(place("a.org", Opening.OUTLINE)), List.of()), read);
    save(read.opened(place("b.org", Opening.EDITOR)));
    assertTrue(Files.readString(file()).contains("later = 1"));

    Files.writeString(file(), "[[[");
    assertEquals(KeptPlaces.NONE, open().read());
    save(read);
    assertEquals(read, open().read());
  }

  @Test
  void theKeptPinsStayWhateverTheWindowPinsAndRecentFilesGoOn() {
    Place imported = place("imported.org", Opening.OUTLINE);
    Place own = place("own.org", Opening.EDITOR);
    Place later = place("later.org", Opening.EDITOR);
    Place opened = place("opened.org", Opening.EDITOR);
    KeptPlaces window = new KeptPlaces(List.of(own), List.of(own));
    try (PlacesFile file = open()) {
      file.save(window);
      file.keepPinned(List.of(imported, imported));
      file.save(new KeptPlaces(List.of(own, later), List.of(own)).opened(opened));
    }
    assertEquals(
        new KeptPlaces(List.of(imported), List.of(opened, own)), open().read(), "the next start");
    assertEquals(List.of(imported), open().pinned());

    // The next session is free again.
    save(window);
    assertEquals(window, open().read());
  }

  @Test
  void theKeptPinsAreWrittenAtOnceAndLeaveTheRecentFilesOfTheFile() throws Exception {
    Place own = place("own.org", Opening.EDITOR);
    Place imported = place("imported.org", Opening.OUTLINE);
    save(new KeptPlaces(List.of(own), List.of(own)));
    try (PlacesFile file = open()) {
      file.keepPinned(List.of(imported));
      long limit = System.nanoTime() + Duration.ofSeconds(30).toNanos();
      while (!file.pinned().equals(List.of(imported))) {
        assertTrue(System.nanoTime() < limit, "not written");
        Thread.sleep(20);
      }
      file.keepPinned(List.of());
    }
    assertEquals(new KeptPlaces(List.of(), List.of(own)), open().read(), "no pin is kept too");

    PlacesFile closed = open();
    closed.close();
    closed.keepPinned(List.of(imported));
    assertEquals(List.of(imported), open().pinned(), "after the end");
  }

  @Test
  void textsArePinnedAsTheFileWritesThemAndWrittenWhenAskedFor() {
    Place imported = place("imported.org", Opening.OUTLINE);
    try (PlacesFile file = open()) {
      assertTrue(file.flush());
      file.keepPinnedTexts(
          List.of("outline " + imported.file(), "outline", "outline a.org", "other /a.org"));
      assertTrue(file.flush());
      assertEquals(List.of(imported), open().pinned());
    }
  }
}
