package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;

/** What a query finds of a file by itself, and of a link. */
class FileMatcherTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  private static final FileOutline OAK =
      FileOutline.of(
          Files.file(
              "org/notes/trees.org",
              "",
              """
              :PROPERTIES:
              :Place: orchard
              :END:
              #+title: Old oaks
              #+filetags: :wood:
              #+startup: overview
              They stand in the *north* corner.
              * TODO Prune :winter:
              SCHEDULED: <2026-12-02 Wed>
              With a ladder.
              """));

  private static Query query(String text) {
    return assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(text, List.of()), text)
        .query();
  }

  @ParameterizedTest
  @CsvSource({
    "OAKS, true",
    "trees, true",
    "north, true",
    // The lines of the settings, the properties and the entries are not the text of the file.
    "startup, false",
    "orchard, false",
    "ladder, false",
    "tag:wood, true",
    "tag:winter, false",
    "cat:trees, true",
    "file:notes/, true",
    "file:org/trees, false",
    "prop:Place=orchard, true",
    "prop:Place=garden, false",
    "prop:Owner, false",
    "oaks tag:wood, true",
    "oaks tag:winter, false",
    "not elms, true",
    "not oaks, false",
    // What is said of entries only is neither true nor false of a file.
    "todo:any, false",
    "not todo:any, false",
    "date:today, false",
    "not done, false",
    "oaks todo:any, false",
    "elms or todo:any, false",
    "oaks or todo:any, true",
    "oaks not (elms done), true",
    "oaks not (oaks done), false",
    "level:1, false",
    "project, false",
  })
  void aFileIsFoundByWhatIsSaidOfIt(String text, boolean found) {
    assertEquals(
        found, new FileMatcher(query(text), Preferences.DEFAULTS, TagGroups.NONE, TODAY).test(OAK));
  }

  @ParameterizedTest
  @CsvSource({
    "plan, true, true",
    "beds.org, true, true",
    "ladder, false, false",
    "oaks, false, false",
    "plan todo:TODO, true, false",
    "plan tag:wood, true, true",
    "plan tag:elm, false, false",
    "not ladder, true, true",
    "ladder or beds, true, true",
  })
  void theTextsAreSoughtInTheLinkAndTheRestInItsPlace(String text, boolean entry, boolean file) {
    List<String> words = List.of("file:beds.org", "The Plan");
    EntryInfo prune = OAK.entries().getFirst();
    assertEquals(
        entry,
        new LinkMatcher(query(text), Preferences.DEFAULTS, TagGroups.NONE, TODAY)
            .test(prune, words));
    assertEquals(
        file,
        new FileMatcher(query(text), Preferences.DEFAULTS, TagGroups.NONE, TODAY).test(OAK, words));
  }

  @Test
  void capitalsCountInTheTextsIfThePreferencesWantIt() {
    Preferences exact = Files.preferences("search.case = \"exact\"");
    List<String> words = List.of("The Plan");
    for (String text : List.of("Plan", "plan")) {
      boolean found = text.equals("Plan");
      assertEquals(
          found, new FileMatcher(query(text), exact, TagGroups.NONE, TODAY).test(OAK, words));
      assertEquals(
          found,
          new LinkMatcher(query(text), exact, TagGroups.NONE, TODAY)
              .test(OAK.entries().getFirst(), words));
    }
  }

  @Test
  void aTagThatStandsForOthersFindsTheFilesThatHaveThem() {
    FileOutline groups =
        FileOutline.of(Files.file("org/a.org", "", "#+TAGS: [ plants : wood herbs ]\n"));
    TagGroups known = TagGroups.of(List.of(groups, OAK), Preferences.DEFAULTS);
    assertEquals(
        true, new FileMatcher(query("tag:plants"), Preferences.DEFAULTS, known, TODAY).test(OAK));
  }
}
