package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.LinkWriter.Written;
import orgami.engine.links.LinkWriter.Written.Ready;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** Links that lead to a day, whether it has a note or not. */
class LinksToDaysTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate DAY = LocalDate.of(2027, 2, 3);
  private static final String NEW = "00000000-0000-4000-8000-000000000001";
  private static final String NAMES =
      """
      ids.link_with_id = false
      [notes.daily]
      file_name = "{yyyy}/Day {dd}.{MM}.{yyyy}.org"
      also_named = ["{yyyy}{MM}{dd}.org"]
      """;
  private static final String FILES = NAMES + "mode = \"file-per-day\"\n";
  private static final String TREE = NAMES + "mode = \"datetree\"\n";
  private static final String OFF = NAMES + "mode = \"off\"\n";

  private static final String NOTE =
      ":PROPERTIES:\n:ID: note-1\n:CUSTOM_ID: c\n:END:\n#+title: Snow\n* Walk\n";
  private static final Map<String, String> NO_NOTE =
      Map.of("a.org", "text\n", "notes/beds.org", "* Peas\n", "journal.org", "* 2026\n");
  private static final Map<String, String> WITH_FILE =
      with(NO_NOTE, "journal/2027/Day 03.02.2027.org", NOTE);
  private static final Map<String, String> WITH_HEADING =
      with(
          NO_NOTE,
          "journal.org",
          "* 2027\n** 2027-02 February\n*** 2027-02-03 Wednesday\n:PROPERTIES:\n:ID: note-1\n"
              + ":CUSTOM_ID: c\n:END:\n**** Walk\n:PROPERTIES:\n:ID: walk\n:END:\n");

  /** What is found by the day is what {@link LinkResolver#day} says of each link. */
  @Test
  void theLinksToADayAreFoundWithTheOthers() {
    String text = "* A\n[[2027-02-03]] [[2027-02-04]] https://example.org\n* B\n[[20270203][x]]\n";
    for (Map<String, String> texts : List.of(NO_NOTE, WITH_FILE)) {
      Backlinks found = Backlinks.of(resolver(FILES, with(texts, "a.org", text)));
      assertEquals(
          List.of("A", "B"),
          found.toDay(DAY).stream().map(link -> link.entry().orElseThrow().title()).toList());
      assertEquals(1, found.toDay(DAY.plusDays(1)).size());
      assertEquals(List.of(), found.toDay(DAY.plusDays(2)));
    }
  }

  /** 10,000 entries of 20 files with a link each, of which 5,000 name one of 100 days. */
  @Test
  void theDaysOfManyLinksAreFoundFast() {
    Map<String, String> texts = new TreeMap<>(WITH_FILE);
    for (int file = 0; file < 20; file++) {
      StringBuilder text = new StringBuilder();
      for (int entry = 0; entry < 500; entry++) {
        LocalDate day = DAY.plusDays(entry / 5);
        text.append("* Entry ").append(entry).append("\nSome words of a text, ");
        text.append(
            switch (entry % 4) {
              case 0 -> "[[" + day + "]]";
              case 1 -> "[[file:journal/" + day.toString().replace("-", "") + ".org][then]]";
              case 2 -> "[[*Entry " + (entry - 1) + "]]";
              default -> "[[https://example.org/" + entry + "][there]]";
            });
        text.append(".\n");
      }
      texts.put("large" + file + ".org", text.toString());
    }
    LinkResolver with = resolver(FILES, texts);
    LinkResolver without =
        new LinkResolver(with.index(), List.of(ROOT), ROOT.getParent(), _ -> false);
    Backlinks known = Backlinks.of(with);
    double all = 0;
    double noDays = 0;
    for (int round = 0; round < 15; round++) {
      long start = System.nanoTime();
      known = known.update(without);
      noDays = (System.nanoTime() - start) / 1e6;
      start = System.nanoTime();
      known = known.update(with);
      all = (System.nanoTime() - start) / 1e6;
    }
    assertEquals(60, known.toDay(DAY.plusDays(1)).size());
    System.out.printf(
        Locale.ROOT,
        "MEASURE the links of 10,000 entries again: %.1f ms with those to days, %.1f ms where"
            + " none is known%n",
        all,
        noDays);
    assertTrue(all < 500, "" + all);
  }

  // --- Where links lead -------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[2027-02-03]]",
        "[[2027-02-03][that day]]",
        "[[2027-02-03.org]]",
        "[[Day 03.02.2027]]",
        "[[day  03.02.2027]]",
        "[[Day 03.02.2027.org]]",
        "[[2027/Day 03.02.2027]]",
        "[[2027/Day 03.02.2027.org]]",
        "[[20270203]]",
        "[[20270203.org]]"
      })
  void aNameLeadsToItsDayInBothModesWithAndWithoutANote(String link) {
    assertEquals(Optional.of(DAY), day(FILES, NO_NOTE, link));
    assertEquals(Optional.of(DAY), day(FILES, WITH_FILE, link));
    assertEquals(
        Optional.of(DAY), day(FILES, with(NO_NOTE, "journal/20270203.org", NOTE), link), "other");
    assertEquals(Optional.of(DAY), day(TREE, NO_NOTE, link));
    assertEquals(Optional.of(DAY), day(TREE, WITH_HEADING, link));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[file:journal/2027/Day 03.02.2027.org]]",
        "[[file:journal/2027/Day 03.02.2027.org][that day]]",
        "[[./journal/20270203.org]]",
        "[[file:~/org/journal/20270203.org]]",
        "file:journal/20270203.org"
      })
  void aFileOfADayLeadsToItWithAFileForEachDayOnly(String link) {
    assertEquals(Optional.of(DAY), day(FILES, NO_NOTE, link));
    assertEquals(Optional.of(DAY), day(FILES, WITH_FILE, link));
    assertEquals(
        Optional.of(DAY), day(FILES, with(NO_NOTE, "journal/20270203.org", NOTE), link), "other");
    assertEquals(Optional.empty(), day(TREE, WITH_HEADING, link));
    assertEquals(Optional.empty(), day(OFF, WITH_FILE, link));
  }

  @ParameterizedTest
  @CsvSource({
    "[[file:journal.org::*2027-02-03 Wednesday]], true",
    "[[file:journal.org::#c]], false",
    "[[id:note-1]], false"
  })
  void theHeadingOfADayLeadsToItInADateTree(String link, boolean alsoWithoutIt) {
    assertEquals(Optional.of(DAY), day(TREE, WITH_HEADING, link));
    assertEquals(
        alsoWithoutIt ? Optional.of(DAY) : Optional.empty(), day(TREE, NO_NOTE, link), "missing");
    assertEquals(Optional.empty(), day(OFF, WITH_HEADING, link));
  }

  @Test
  void aDateTreeThatIsNotThereYetHasItsDays() {
    Map<String, String> empty = Map.of("a.org", "text\n");
    assertEquals(Optional.of(DAY), day(TREE, empty, "[[file:journal.org::*2027-02-03 Wednesday]]"));
    assertEquals(Optional.empty(), day(TREE, empty, "[[file:journal.org::#2027-02-03]]"));
    assertEquals(Optional.empty(), day(TREE, empty, "[[file:other.org::*2027-02-03 Wednesday]]"));
  }

  @Test
  void theDateTreeItselfLeadsToItsDaysByHeadingAndByName() {
    for (Map<String, String> texts : List.of(NO_NOTE, WITH_HEADING)) {
      for (String link : List.of("[[*2027-02-03 Wednesday]]", "[[2027-02-03]]")) {
        assertEquals(Optional.of(DAY), day(TREE, texts, "journal.org", link), link);
      }
    }
    assertEquals(
        Optional.of(DAY),
        day(TREE, WITH_HEADING, "journal.org", "[[2027-02-03 Wednesday]]"),
        "a title of its file");
  }

  @Test
  void theIdentifierOfTheFileOfADayLeadsToIt() {
    assertEquals(Optional.of(DAY), day(FILES, WITH_FILE, "[[id:note-1]]"));
    assertEquals(Optional.of(DAY), day(FILES, WITH_FILE, "[[id:note-1::#c]]"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[2027-02-30]]",
        "[[2027-13-01]]",
        "[[2027-2-3]]",
        "[[0000-01-01]]",
        "[[Day 30.02.2027]]",
        "[[2027-02]]",
        "[[2027-02-03 Wednesday]]",
        "[[*2027-02-03]]",
        "[[#2027-02-03]]",
        "[[id:2027-02-03]]",
        "[[file:2027-02-03.org]]",
        "[[file:journal/2027/Day 30.02.2027.org]]",
        "[[https://a.example/2027-02-03]]",
        "[[Peas]]"
      })
  void theOthersLeadToNoDay(String link) {
    for (String settings : List.of(FILES, TREE)) {
      assertEquals(Optional.empty(), day(settings, NO_NOTE, link));
    }
  }

  /** A place in a note is more than its day. */
  @ParameterizedTest
  @ValueSource(strings = {"::*Walk", "::6", "::*Swim"})
  void aPlaceInANoteIsNoDay(String place) {
    String link = "[[file:journal/2027/Day 03.02.2027.org" + place + "]]";
    assertEquals(Optional.empty(), day(FILES, WITH_FILE, link));
    assertEquals(Optional.of(DAY), day(FILES, NO_NOTE, link), "without the note");
    assertEquals(Optional.empty(), day(TREE, WITH_HEADING, "[[id:walk]]"));
  }

  @Test
  void withoutNotesForDaysADateIsStillADay() {
    assertEquals(Optional.of(DAY), day(OFF, NO_NOTE, "[[2027-02-03]]"));
    assertEquals(Optional.empty(), day(OFF, NO_NOTE, "[[20270203]]"));
  }

  // --- What comes first --------------------------------------------------------

  @Test
  void aNoteThatIsNotThatOfADayKeepsItsName() {
    for (String settings : List.of(FILES, TREE)) {
      for (Map<String, String> days : List.of(NO_NOTE, WITH_FILE, WITH_HEADING)) {
        Map<String, String> byTitle = with(days, "notes/x.org", "#+title: 2027-02-03\n");
        assertLeads("notes/x.org", settings, byTitle, "[[2027-02-03]]");
        Map<String, String> byFile = with(days, "notes/2027-02-03.org", "* A\n");
        assertLeads("notes/2027-02-03.org", settings, byFile, "[[2027-02-03]]");
        assertLeads("notes/2027-02-03.org", settings, byFile, "[[2027-02-03.org]]");
      }
    }
  }

  /** Also from the folder of the notes of days, which are nearer. */
  @Test
  void aNoteOfTheWikiComesBeforeTheNoteOfTheDay() {
    String settings = "notes.roots = [\"notes\", \"journal\"]\n";
    Map<String, String> texts =
        with(
            with(NO_NOTE, "journal/2027-02-03.org", "#+title: 2027-02-03\n"),
            "journal/2027-02-04.org",
            "text\n");
    assertEquals(Optional.of(DAY), day(settings, texts, "[[2027-02-03]]"));
    Map<String, String> both = with(texts, "notes/x.org", "#+title: 2027-02-03\n");
    SourceText source = SourceText.of("[[2027-02-03]]");
    LinkResolver resolver = resolver(settings, both);
    Path from = ROOT.resolve("journal/2027-02-04.org");
    assertEquals(
        new ToFile(ROOT.resolve("notes/x.org")), resolver.resolve(from, source, link(source)));
    assertEquals(Optional.empty(), resolver.day(from, source, link(source)));
  }

  private static void assertLeads(
      String file, String settings, Map<String, String> texts, String link) {
    SourceText source = SourceText.of(link);
    LinkResolver resolver = resolver(settings, texts);
    Path from = ROOT.resolve("a.org");
    ToFile found =
        assertInstanceOf(ToFile.class, resolver.resolve(from, source, link(source)), link);
    assertEquals(file, WrittenPath.of(ROOT.relativize(found.file())));
    assertEquals(Optional.empty(), resolver.day(from, source, link(source)), link);
  }

  /** The rule of Org. */
  @Test
  void whatTheFileOfTheLinkHasWins() {
    for (String own : List.of("* 2027-02-03\n", "<<2027-02-03>>\n", "#+name: 2027-02-03\nx\n")) {
      assertEquals(
          Optional.empty(), day(FILES, with(NO_NOTE, "a.org", own), "[[2027-02-03]]"), own);
    }
  }

  @Test
  void aResolverThatKnowsNoDaysFindsNone() {
    SourceText source = SourceText.of("[[2027-02-03]]");
    LinkResolver resolver =
        new LinkResolver(LinkIndex.of(index(NO_NOTE)), List.of(ROOT), ROOT.getParent());
    assertEquals(Optional.empty(), resolver.day(ROOT.resolve("a.org"), source, link(source)));
  }

  @Test
  void anAbbreviationCountsAndADayIsSaidOfALinkOfAFile() {
    Map<String, String> texts =
        with(NO_NOTE, "a.org", "#+LINK: day file:journal/%s.org\n[[day:20270203]]\n");
    LinkResolver resolver = resolver(FILES, texts);
    FileIndex file = resolver.index().workspace().file(ROOT.resolve("a.org")).orElseThrow();
    FoundLink link = FoundLink.all(file.outline()).getFirst();
    assertEquals(Optional.of(DAY), resolver.day(link));
  }

  // --- What is written -----------------------------------------------------------

  @Test
  void theNoteOfTheDayHasTheLinkOfAnyNote() {
    LinkWriter writer = writer(FILES, WITH_FILE);
    Path from = ROOT.resolve("a.org");
    Path note = ROOT.resolve("journal/2027/Day 03.02.2027.org");
    assertEquals(
        new Ready("[[file:journal/2027/Day 03.02.2027.org][Snow]]"),
        writer.toDay(from, DAY, "", "in words"));
    assertEquals(writer.toFile(from, note, "x"), writer.toDay(from, DAY, "x", "in words"));
    LinkWriter byId = writer(FILES.replace("= false", "= true"), WITH_FILE);
    assertEquals(new Ready("[[id:note-1][Snow]]"), byId.toDay(from, DAY, "", "in words"));

    LinkWriter tree = writer(TREE, WITH_HEADING);
    assertEquals(
        new Ready("[[file:journal.org::#c][2027-02-03 Wednesday]]"),
        tree.toDay(from, DAY, "", "in words"));
  }

  /** A note without identifier gets one first, as for Link to Note. */
  @Test
  void theIdentifierThatANoteNeedsIsAskedFor() {
    String settings = "ids.link_with_id = true\n";
    Map<String, String> texts = with(NO_NOTE, "journal/2027-02-03.org", "Rain\n");
    Written any = writer(settings, texts).toDay(ROOT.resolve("a.org"), DAY, "", "in words");
    var written = assertInstanceOf(Written.AfterIdentifier.class, any, () -> ((Ready) any).text());
    assertEquals("[[id:" + NEW + "][2027-02-03]]", written.text());
  }

  @Test
  void theFileThatADayWillHaveIsWrittenAsNewLinksAre() {
    Path from = ROOT.resolve("notes/beds.org");
    assertEquals(
        new Ready("[[file:../journal/2027/Day 03.02.2027.org][Wednesday 3 February 2027]]"),
        writer(FILES, NO_NOTE).toDay(from, DAY, "", "Wednesday 3 February 2027"));
    assertEquals(
        new Ready("[[file:~/org/journal/2027/Day 03.02.2027.org][then]]"),
        writer("links.file_paths = \"absolute\"\n" + FILES, NO_NOTE)
            .toDay(from, DAY, "then", "Wednesday 3 February 2027"));
  }

  @Test
  void aDayWithoutAFileOfItsOwnIsATimestamp() {
    Map<String, String> empty = Map.of("a.org", "text\n");
    for (Written written :
        List.of(
            writer(TREE, NO_NOTE).toDay(ROOT.resolve("a.org"), DAY, "", "x"),
            writer(TREE, empty).toDay(ROOT.resolve("a.org"), DAY, "", "x"),
            writer(OFF, WITH_FILE).toDay(ROOT.resolve("a.org"), DAY, "", "x"))) {
      assertEquals(new Ready("[2027-02-03 Wed]"), written);
    }
  }

  /** Whatever is written leads to the day again. */
  @Test
  void whatIsWrittenLeadsToTheDay() {
    for (String settings : List.of(FILES, TREE, OFF)) {
      for (Map<String, String> texts : List.of(NO_NOTE, WITH_FILE, WITH_HEADING)) {
        Ready written =
            assertInstanceOf(
                Ready.class,
                writer(settings, texts).toDay(ROOT.resolve("a.org"), DAY, "", "in words"));
        SourceText source = SourceText.of(written.text());
        InlineObject only = InlineParser.parse(source, new Span(0, source.length())).getFirst();
        Optional<LocalDate> day =
            only instanceof InlineTimestamp stamp
                ? stamp.value().firstDay()
                : resolver(settings, texts).day(ROOT.resolve("a.org"), source, (Link) only);
        assertEquals(Optional.of(DAY), day, written.text());
      }
    }
  }

  @Test
  void nothingOfTheNamesIsInTheLog() {
    LinkedDays days = LinkedDays.of(Files.preferences(FILES).notes(), List.of(ROOT));
    assertEquals("LinkedDays[names=3]", days.toString());
  }

  // --- Helpers -----------------------------------------------------------------

  private static Optional<LocalDate> day(String settings, Map<String, String> texts, String link) {
    return day(settings, texts, "a.org", link);
  }

  private static Optional<LocalDate> day(
      String settings, Map<String, String> texts, String from, String link) {
    SourceText source = SourceText.of(link);
    return resolver(settings, texts).day(ROOT.resolve(from), source, link(source));
  }

  private static Link link(SourceText source) {
    return assertInstanceOf(
        Link.class, InlineParser.parse(source, new Span(0, source.length())).getFirst());
  }

  private static Map<String, String> with(Map<String, String> texts, String name, String text) {
    Map<String, String> all = new TreeMap<>(texts);
    all.put(name, text);
    return all;
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream()
            .map(one ->
                FileIndex.of(Files.file(ROOT.resolve(one.getKey()).toString(), "", one.getValue())))
            .toList());
  }

  private static LinkResolver resolver(String settings, Map<String, String> texts) {
    Preferences preferences = Files.preferences(settings);
    List<Path> folders = preferences.notes().roots().stream().map(ROOT::resolve).toList();
    return new LinkResolver(
        LinkIndex.of(index(texts)),
        List.of(ROOT),
        ROOT.getParent(),
        file -> folders.stream().anyMatch(file::startsWith),
        LinkedDays.of(preferences.notes(), List.of(ROOT)));
  }

  private static LinkWriter writer(String settings, Map<String, String> texts) {
    return new LinkWriter(resolver(settings, texts), Files.preferences(settings), () -> NEW);
  }
}
