package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static orgami.engine.history.VersionsStory.at;
import static orgami.engine.history.VersionsStory.write;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.history.PastSearch.Found;
import orgami.engine.history.PastSearch.Limits;
import orgami.engine.history.PastSearch.Passage;
import orgami.engine.history.PastSearch.Turn;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.SearchPreferences.LetterCase;
import orgami.orgcore.text.Span;

class PastSearchTest {
  private static final Limits MANY = new Limits(100, Duration.ofSeconds(60));

  @TempDir private Path directory;
  private VersionsStory story;
  private Path here;

  @BeforeEach
  void tellTheStory() throws Exception {
    story = new VersionsStory(directory);
    here = story.here;
  }

  @AfterEach
  void close() {
    story.close();
  }

  private PastSearch search(String words, LetterCase letterCase, Limits limits) throws Exception {
    return search(words, letterCase, false, limits);
  }

  private PastSearch search(
      String words, LetterCase letterCase, boolean ignoreAccents, Limits limits) throws Exception {
    SearchPreferences defaults = SearchPreferences.DEFAULTS;
    return PastSearch.of(
        story.open(here),
        words,
        new SearchPreferences(
            defaults.groupBy(), defaults.kind(), defaults.preview(), letterCase, ignoreAccents),
        VersionsStory.workspace(here),
        limits);
  }

  private List<Found> all(String words, LetterCase letterCase) throws Exception {
    try (PastSearch search = search(words, letterCase, MANY)) {
      List<Found> found = search.rest();
      assertEquals(Optional.empty(), search.stopped());
      return found;
    }
  }

  private List<Found> all(String words) throws Exception {
    return all(words, LetterCase.IGNORE);
  }

  private static List<String> lines(Found found) {
    return found.passages().stream().map(Passage::line).toList();
  }

  /** The merge, which only brings one of them, is not a third one. */
  @Test
  void aWordThatNoNoteHasAnyMoreIsFoundWithItsPassage() throws Exception {
    List<Found> found = all(VersionsStory.WORD);
    assertEquals(List.of(Turn.REMOVED, Turn.ADDED), found.stream().map(Found::turn).toList());
    Passage passage =
        new Passage(
            VersionsStory.GARDEN_WITH_PASSAGE.indexOf(VersionsStory.PASSAGE),
            VersionsStory.PASSAGE,
            List.of(new Span(4, 15)));

    Found removed = found.getFirst();
    assertEquals(story.id(9), removed.commit().id());
    assertEquals(at(3, 10), removed.commit().instant());
    assertEquals(here.resolve("notes/garden.org"), removed.file());
    assertEquals(new NotePlace.InCommit(story.id(8), "notes/garden.org"), removed.version());
    assertEquals(1, removed.occurrences());
    assertEquals(List.of(passage), removed.passages());

    Found added = found.getLast();
    assertEquals(new NotePlace.InCommit(story.id(3), "notes/garden.org"), added.version());
    assertEquals(List.of(passage), added.passages());
  }

  /** Both machines change the note, so the one that merges has a text that neither had. */
  @Test
  void aMergeThatOnlyPutsTogetherIsNotOneMore() throws Exception {
    Path there = story.there;
    story.git(there, "pull", "--quiet", "--ff-only");
    write(there, "notes/garden.org", VersionsStory.GARDEN + "a\nb\nc\nA zeppelin.\n");
    story.commit(there, at(5, 8), "a base");
    story.git(there, "push", "--quiet");
    story.git(here, "pull", "--quiet", "--ff-only");
    write(here, "notes/garden.org", "# First\n" + VersionsStory.GARDEN + "a\nb\nc\nA zeppelin.\n");
    story.commit(here, at(6, 8), "above");
    write(there, "notes/garden.org", VersionsStory.GARDEN + "a\nb\nc\n");
    String gone = story.commit(there, at(6, 9), "below");
    story.git(there, "push", "--quiet");
    story.git(here, "fetch", "--quiet");
    story.dated(here, at(6, 10), "merge", "--quiet", "--no-edit", "origin/main");

    List<Found> found = all("zeppelin");
    assertEquals(List.of(Turn.REMOVED, Turn.ADDED), found.stream().map(Found::turn).toList());
    assertEquals(gone, found.getFirst().commit().id());
  }

  @Test
  void aDeletedNoteGivesItsWords() throws Exception {
    List<Found> found = all("will not stay");
    assertEquals(
        List.of(story.id(8), story.id(5)), found.stream().map(one -> one.commit().id()).toList());
    assertEquals(new NotePlace.InCommit(story.id(6), "notes/lost.org"), found.get(0).version());
    assertEquals(List.of(), all("nobody wrote this"));
  }

  @Test
  void onlyFilesOfTheWorkspaceAreSearched() throws Exception {
    write(here, "readme.txt", "zeppelin\n");
    write(here, "old.org_archive", "* DONE A zeppelin\n");
    story.commit(here, at(5, 8), "both");
    assertEquals(
        List.of(here.resolve("old.org_archive")),
        all("zeppelin").stream().map(Found::file).toList());
  }

  @Test
  void capitalsCountAsOnTheSearchPage() throws Exception {
    assertEquals(2, all("WheelBarrow").size());
    assertEquals(0, all("WheelBarrow", LetterCase.SMART).size());
    assertEquals(2, all("wheelbarrow", LetterCase.SMART).size());
    assertEquals(0, all("Wheelbarrow", LetterCase.EXACT).size());
    // Nothing in it is a pattern.
    assertEquals(0, all("wheel.arrow").size());
  }

  /** The words marked in each line; empty if the version is not found. */
  private List<String> marked(String words, LetterCase letterCase, boolean ignoreAccents)
      throws Exception {
    try (PastSearch search = search(words, letterCase, ignoreAccents, MANY)) {
      List<String> marked = new ArrayList<>();
      for (Found found : search.rest()) {
        for (Passage passage : found.passages()) {
          assertFalse(passage.words().isEmpty());
          for (Span span : passage.words()) {
            marked.add(passage.line().substring(span.start(), span.end()));
          }
        }
      }
      return marked;
    }
  }

  @Test
  void capitalsAndAccentsAreFoldedAndMarkedInTheFourWays() throws Exception {
    String small = "\u00e9tat";
    String capital = "\u00c9TAT";
    String apart = "e\u0301tat";
    String capitalApart = "E\u0301TAT";
    String bare = "etat";
    int day = 5;
    for (String form : List.of(small, capital, apart, capitalApart, bare)) {
      write(here, "notes/form.org", "Un " + form + ".\n");
      story.commit(here, at(day, 8), "a form");
      Files.delete(here.resolve("notes/form.org"));
      story.commit(here, at(day, 9), "none");
      day++;
    }

    assertEquals(twice(small), marked(small, LetterCase.EXACT, false));
    assertEquals(twice(apart), marked(apart, LetterCase.EXACT, false));
    assertEquals(twice(capital, small), marked(small, LetterCase.IGNORE, false));
    assertEquals(twice(capitalApart, apart), marked(apart, LetterCase.IGNORE, false));
    assertEquals(twice(bare), marked(bare, LetterCase.IGNORE, false));
    for (String typed : List.of(small, apart, bare)) {
      assertEquals(twice(bare, apart, small), marked(typed, LetterCase.EXACT, true));
      assertEquals(
          twice(bare, capitalApart, apart, capital, small), marked(typed, LetterCase.IGNORE, true));
    }
    assertEquals(twice(capitalApart, capital), marked("\u00c9TAT", LetterCase.SMART, true));
  }

  /** Each came and went, the last one first. */
  private static List<String> twice(String... forms) {
    return Stream.of(forms).flatMap(form -> Stream.of(form, form)).toList();
  }

  @Test
  void otherAccentsAloneAreNoTurn() throws Exception {
    write(here, "notes/form.org", "Un etat.\n");
    String made = story.commit(here, at(5, 8), "made");
    write(here, "notes/form.org", "Un \u00e9tat.\n");
    story.commit(here, at(5, 9), "with its accent");
    try (PastSearch search = search("etat", LetterCase.IGNORE, true, MANY)) {
      assertEquals(
          List.of(made), search.rest().stream().map(found -> found.commit().id()).toList());
    }
    assertEquals(List.of("etat", "etat"), marked("etat", LetterCase.IGNORE, false));
  }

  @Test
  void aPassageThatWasOnlyRewordedIsNotShown() throws Exception {
    write(
        here,
        "notes/tools.org",
        "* The spade is new\nA spade, a spade.\nOne spade more.\nThe last spade.\n");
    story.commit(here, at(5, 8), "tools");
    write(here, "notes/tools.org", "* The spade is old\nA spade, a spade.\nThe last spade.\n");
    story.commit(here, at(5, 9), "less");

    List<Found> found = all("spade");
    assertEquals(List.of("One spade more."), lines(found.getFirst()));
    assertEquals(1, found.getFirst().occurrences());
    assertEquals(5, found.getLast().occurrences());
    assertEquals(4, found.getLast().passages().size());
    assertEquals(
        List.of(new Span(2, 7), new Span(11, 16)), found.getLast().passages().get(1).words());

    // Two in a line become one: the line itself is the passage.
    write(here, "notes/tools.org", "* The spade is old\nA spade, a rake.\nThe last spade.\n");
    story.commit(here, at(5, 10), "a rake");
    assertEquals(List.of("A spade, a spade."), lines(all("spade").getFirst()));
  }

  @Test
  void aNoteRenamedAndChangedIsFoundUnderItsFormerName() throws Exception {
    Files.delete(here.resolve("notes/project.org"));
    write(here, "notes/works.org", "#+TITLE: Plan\n\nThen the gate.\nThen the path.\n");
    story.commit(here, at(5, 8), "renamed");
    Found found = all("the fence").getFirst();
    assertEquals(Turn.REMOVED, found.turn());
    assertEquals(here.resolve("notes/project.org"), found.file());
    assertEquals(new NotePlace.InCommit(story.id(12), "notes/project.org"), found.version());
  }

  @Test
  void itStopsAtItsLimitsAndSaysSo() throws Exception {
    try (PastSearch search =
        search(VersionsStory.WORD, LetterCase.IGNORE, new Limits(1, Duration.ofSeconds(60)))) {
      assertEquals(Turn.REMOVED, search.next().orElseThrow().turn());
      assertEquals(Optional.empty(), search.stopped());
      assertEquals(Optional.empty(), search.next());
      assertEquals(Optional.of(Listing.Stop.COUNT), search.stopped());
    }
    try (PastSearch search =
        search(VersionsStory.WORD, LetterCase.IGNORE, new Limits(9, Duration.ZERO))) {
      assertEquals(List.of(), search.rest());
      assertEquals(Optional.of(Listing.Stop.TIME), search.stopped());
    }
    assertEquals(new Limits(200, Duration.ofSeconds(10)), Limits.of(HistoryPreferences.DEFAULTS));
  }

  @Test
  void aSearchThatIsClosedEnds() throws Exception {
    PastSearch search = search(VersionsStory.WORD, LetterCase.IGNORE, MANY);
    search.close();
    assertEquals(
        GitException.Kind.INTERRUPTED, assertThrows(GitException.class, search::next).kind());
  }

  @Test
  void refusesWhatIsNoLineOfWords() {
    for (String words : List.of("", "  ", "a\nb", "a\0b")) {
      assertThrows(IllegalArgumentException.class, () -> all(words));
    }
  }

  @Test
  void noDescriptionHasText() throws Exception {
    Found found = all(VersionsStory.WORD).getFirst();
    assertFalse((found + "" + found.passages() + found.version()).contains("garden"));
    assertFalse(found.passages().toString().contains(VersionsStory.WORD));
  }
}
