package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo.State;

class FileOutlineTest {
  /** The figures of plan/examples/DEMO-NOTES.md §2. */
  @Test
  void demoFileIsClassifiedAsItsNotesSay() {
    List<EntryInfo> entries = FileOutline.of(Files.demo()).entries();

    assertEquals(269, entries.size());
    assertEquals(
        Map.of(
            "",
            70L,
            "DONE",
            164L,
            "FACTURER",
            17L,
            "CANCELLED",
            6L,
            "EVENT",
            6L,
            "IMPERATIF",
            3L,
            "TODO",
            1L,
            "ONGOING",
            1L,
            "AWAITING",
            1L),
        entries.stream()
            .collect(
                Collectors.groupingBy(
                    entry -> entry.keyword().orElse(""), TreeMap::new, Collectors.counting())));
    assertEquals(
        164 + 17 + 6,
        entries.stream().filter(entry -> entry.state().equals(Optional.of(State.DONE))).count());
    assertEquals(
        6 + 3 + 1 + 1 + 1,
        entries.stream().filter(entry -> entry.state().equals(Optional.of(State.ACTIVE))).count());
    // Five cookies [#A] after the keyword, and the one after a word of the title.
    assertEquals(
        Map.of(65, 6L, 66, 1L),
        entries.stream()
            .flatMap(entry -> entry.priority().stream())
            .collect(Collectors.groupingBy(value -> value, Collectors.counting())));
    assertEquals(
        List.of(516),
        entries.stream()
            .filter(entry -> entry.priority().isPresent())
            .filter(entry -> !entry.entry().headline().priorityIsFirst())
            .map(entry -> entry.line() + 1)
            .toList());
  }

  @Test
  void outlinePathHasTheTitlesAsWritten() {
    List<EntryInfo> entries =
        FileOutline.of(
                Files.file(
                    "x.org",
                    "",
                    "* TODO One [1/2] :tag:\n*** Deep\n** [#A] Two\n*** \n**** Last\n* Other\n"))
            .entries();

    assertEquals(List.of(), entries.get(0).outlinePath());
    assertEquals(List.of("One [1/2]"), entries.get(1).outlinePath());
    assertEquals(List.of("One [1/2]"), entries.get(2).outlinePath());
    assertEquals(List.of("One [1/2]", "Two", ""), entries.get(4).outlinePath());
    assertEquals(List.of(), entries.get(5).outlinePath());
    assertEquals(Optional.empty(), entries.get(5).parent());
  }
}
