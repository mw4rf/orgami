package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;

class KeptPlacesTest {
  private static final Path ROOT = Path.of("/x").toAbsolutePath();

  private static Path file(String name) {
    return ROOT.resolve(name);
  }

  private static Place place(String name) {
    return new Place(file(name), Opening.OUTLINE);
  }

  private static List<String> names(List<Place> places) {
    return places.stream().map(one -> ROOT.relativize(one.file()).toString()).toList();
  }

  private static KeptPlaces pinned(String... names) {
    KeptPlaces places = KeptPlaces.NONE;
    for (String name : names) {
      places = places.pin(place(name));
    }
    return places;
  }

  @Test
  void aPinnedFileStaysWhereItIsWhenItIsPinnedAgain() {
    KeptPlaces places = pinned("a", "b", "a");
    assertEquals(List.of("a", "b"), names(places.pinned()));
    assertEquals(List.of("b"), names(places.unpin(file("a")).pinned()));
  }

  @Test
  void aPinnedFileIsMovedBeforeAnother() {
    KeptPlaces places = pinned("a", "b", "c");
    assertEquals(
        List.of("c", "a", "b"),
        names(places.movePinned(file("c"), Optional.of(file("a"))).pinned()));
    assertEquals(
        List.of("b", "a", "c"),
        names(places.movePinned(file("a"), Optional.of(file("c"))).pinned()));
    assertEquals(
        List.of("b", "c", "a"), names(places.movePinned(file("a"), Optional.empty()).pinned()));
    assertEquals(places, places.movePinned(file("a"), Optional.of(file("a"))));
    assertEquals(places, places.movePinned(file("a"), Optional.of(file("no"))));
    assertEquals(places, places.movePinned(file("no"), Optional.empty()));
  }

  @Test
  void theLastTenFilesOpenedAreKeptTheLatestFirst() {
    KeptPlaces places = KeptPlaces.NONE;
    for (int i : IntStream.range(0, 12).toArray()) {
      places = places.opened(place("f" + i));
    }
    places = places.opened(new Place(file("f5"), Opening.EDITOR));
    assertEquals(
        List.of("f5", "f11", "f10", "f9", "f8", "f7", "f6", "f4", "f3", "f2"),
        names(places.recent()));
    assertEquals(Opening.EDITOR, places.recent().getFirst().opening());
  }

  @Test
  void aFileThatIsRenamedKeepsItsPlaces() {
    KeptPlaces places = pinned("d/a", "b", "da").opened(place("b")).opened(place("d/e/c"));
    KeptPlaces after = places.moved(file("d"), file("new")).moved(file("b"), file("z"));
    assertEquals(
        List.of("a", "z", "da"),
        after.pinned().stream().map(one -> one.file().getFileName().toString()).toList());
    assertEquals(file("new/a"), after.pinned().getFirst().file());
    assertEquals(
        List.of(file("new/e/c"), file("z")), after.recent().stream().map(Place::file).toList());
  }

  @Test
  void nothingIsNamedInADescription() {
    KeptPlaces places = pinned("secret").opened(place("secret"));
    assertFalse((places + " " + places.pinned()).contains("secret"));
  }

  /** To have fewer in sight forgets none; to have more remembers more. */
  @Test
  void asManyAreKeptAsAreShownOrWere() {
    KeptPlaces places = KeptPlaces.NONE;
    for (int i = 0; i < 60; i++) {
      places = places.opened(place("f" + i), 50);
    }
    assertEquals(50, places.recent().size());
    places = places.opened(place("other"), 0);
    assertEquals(50, places.recent().size());
    assertEquals("other", names(places.recent()).getFirst());
    KeptPlaces few = KeptPlaces.NONE;
    for (int i = 0; i < 20; i++) {
      few = few.opened(place("f" + i), 3);
    }
    assertEquals(KeptPlaces.REMEMBERED, few.recent().size());
  }
}
