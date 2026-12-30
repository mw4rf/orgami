package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

@ExtendWith(HeadlessFx.class)
class CapturePlacesTest {
  @TempDir private Path directory;
  private TestWorkspace files;

  @AfterEach
  void close() {
    files.close();
  }

  private CapturePlaces places(String... texts) {
    files = new TestWorkspace(directory);
    for (int i = 0; i < texts.length; i++) {
      files.write((char) ('a' + i) + ".org", texts[i]);
    }
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    var session = files.open();
    return CapturePlaces.of(HeadlessFx.call(() -> session.stateProperty().get().content()));
  }

  private static List<String> names(CapturePlaces places, String typed) {
    return places.matching(typed, List.of(), 50).stream().map(places::name).toList();
  }

  /** Org finds a heading by its titles: only those that it would find are offered. */
  @Test
  void whatHasATwinSkipsALevelOrIsArchivedIsLeftOut() {
    CapturePlaces places =
        places(
            "* Été\n** One\n*** Skipped by none\n* Twin\n** Under a twin\n* TWIN\n"
                + "* Jump\n*** Too deep\n* Old :ARCHIVE:\n** Older\n*\n");
    assertEquals(
        List.of(
            "a.org",
            "a.org › Été",
            "a.org › Été › One",
            "a.org › Été › One › Skipped by none",
            "a.org › Jump"),
        names(places, "a.org"));
    assertEquals(List.of("a.org › Été › One"), names(places, "ete one").subList(0, 1));
  }

  /** The counter of the tasks changes; the heading is still found without it. */
  @Test
  void countersAreNoPartOfAPlace() {
    CapturePlaces places =
        places("* TODO Plan [1/3] :work:\n** [50%] Half\n* Same [0/1]\n* Same\n");
    assertEquals(List.of("a.org", "a.org › Plan", "a.org › Plan › Half"), names(places, "a.org"));
  }

  @Test
  void withoutATextThereAreTheFiles() {
    assertEquals(List.of("a.org", "b.org"), names(places("* A\n", "* B\n"), " "));
  }

  /** On Windows as on the other systems a path is typed with slashes, or as the window shows it. */
  @Test
  void aFileIsFoundByItsPathInEitherForm() {
    new TestWorkspace(directory).write("sub/c.org", "* C\n");
    String shown = Path.of("sub/c.org").toString();
    CapturePlaces places = places("* A\n");
    assertEquals(List.of(shown, shown + " › C"), names(places, "sub/c"));
    assertEquals(List.of(shown, shown + " › C"), names(places, shown));
  }

  @Test
  void aNewFileIsInTheFirstFolder() {
    CapturePlaces places = places("* A\n");
    assertEquals(
        Optional.of(files.root().resolve("sub/new.org")),
        places.newFile(" sub/new.org ").map(CapturePlace::file));
    for (String none :
        List.of("a.org", "new", ".org", "sub/.org", "../new.org", "/tmp/new.org", "a\0.org")) {
      assertTrue(places.newFile(none).isEmpty());
    }
  }
}
