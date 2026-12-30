package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

  @Test
  void thePlacesSurviveARestart() {
    assertEquals(KeptPlaces.NONE, open().read());
    assertFalse(Files.exists(file()));
    KeptPlaces places =
        new KeptPlaces(
            List.of(place("b c/été \"1\".org", Opening.EDITOR), place("a.org", Opening.OUTLINE)),
            List.of(place("a.org", Opening.EDITOR)));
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
}
