package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.journal.PageRow.Body;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.app.journal.PageRow.Fixed;
import orgami.app.journal.PageRow.Heading;
import orgami.app.journal.PageRow.Rule;
import orgami.app.model.DateMark;
import orgami.app.model.TitleRun.Style;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ItemPlace;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.operations.ToggleCheckbox;
import orgami.engine.preferences.PagePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.orgcore.tree.CheckboxState;

class PageContentTest {
  private static <T extends PageRow> List<T> rows(PageContent page, Class<T> type) {
    return page.rows().stream().filter(type::isInstance).map(type::cast).toList();
  }

  private static Set<String> with(PageContent page, Style style) {
    return page.rows().stream()
        .flatMap(row -> row.runs().stream())
        .filter(run -> run.styles().contains(style))
        .map(PageRun::text)
        .collect(Collectors.toSet());
  }

  @Test
  void anEntryIsItsTitleItsFactsAndWhatIsBelow() {
    PageContent page = SamplePage.garden();
    assertEquals("Visit of the orchard [1/3]", PageRuns.plain(page.title().runs()));
    PageRow.Facts facts = page.title().facts();
    assertEquals("TODO", facts.keyword().orElseThrow().word());
    assertEquals("A", facts.priority().orElseThrow().text());
    assertEquals(
        List.of("outside", "trees"), facts.tags().stream().map(tag -> tag.name()).toList());
    assertEquals(
        List.of(
            "Scheduled Wednesday 13 January 2027 10:30–12:00", "Deadline Friday 15 January 2027"),
        facts.dates().stream().map(DateMark::description).toList());
    assertEquals(
        List.of("1 To check", "1 Tools", "2 Deeper", "1 Empty"),
        rows(page, Heading.class).stream()
            .map(row -> row.depth() + " " + PageRuns.plain(row.runs()))
            .toList());
    assertEquals(
        List.of(false, false, false, true),
        rows(page, Heading.class).stream().map(Heading::empty).toList());
    assertFalse(SamplePage.words(page).contains("Not on the page."));
  }

  @Test
  void aParagraphIsOneTextAndLosesTheMarksOfItsEmphasis() {
    PageContent page = SamplePage.garden();
    assertEquals(
        """
        The light comes through the old branches at dawn. \
        Keep the north side free, prune --dry and never in frost.\
        """,
        SamplePage.words(page).getFirst());
    assertEquals(Set.of("old", "Spade", "Hoe"), with(page, Style.BOLD));
    assertEquals(Set.of("dawn", "See also", "edges"), with(page, Style.ITALIC));
    assertEquals(Set.of("north"), with(page, Style.UNDERLINE));
    assertEquals(Set.of("prune --dry"), with(page, Style.CODE));
    assertEquals(Set.of("never"), with(page, Style.STRIKE_THROUGH));
  }

  @Test
  void aLinkIsItsDescriptionOrItsTarget() {
    assertEquals(
        Set.of("[[Plan of the beds]]", "the guide", "file:gate.org"),
        with(SamplePage.garden(), Style.LINK));
  }

  /** What is read aloud of a link by a name is the name; what is drawn keeps the brackets. */
  @Test
  void theBracketsOfALinkAreNotSaid() {
    PageContent page = SamplePage.whole("See [[Garden]], [[Garden][it]] and [[file:a.org]].\n");
    List<PageRun> runs =
        page.rows().stream()
            .filter(PageRow.Body.class::isInstance)
            .map(row -> ((PageRow.Body) row).runs())
            .findFirst()
            .orElseThrow();
    assertEquals("See Garden, it and file:a.org.", PageRuns.plain(runs));
    assertEquals("See [[Garden]], it and file:a.org.", PageRuns.shown(runs));
  }

  @Test
  void theFirstLinesArePlainWords() {
    PageContent page =
        SamplePage.whole(
            """
            #+title: Note
            *Frost* on [[file:pond.org][the
            pond]] and [[Garden]], =late=.

            | a | [[id:one][b]] |
            |---+---|
            - [X] Way to the /yard/
            * TODO Later
            See file:gate.org
            """);
    assertEquals(
        List.of(
            "Frost on the",
            "pond and Garden, late.",
            "a │ b",
            "Way to the yard",
            "Later",
            "See file:gate.org"),
        page.firstLines(9));
    assertEquals(List.of("Frost on the", "pond and Garden, late."), page.firstLines(2));
  }

  @Test
  void theFirstTextHasTheEndsOfLinesOfThePage() {
    PageContent page =
        SamplePage.whole(
            """
            #+title: Note
            Frost on the
            pond, and\\\\
            in the garden.

            - A long
              item
            | a |
            """);
    assertEquals(
        "Frost on the pond, and\nin the garden.\nA long item\na", page.firstText(9, _ -> true));
    assertEquals("Frost on the pond, and", page.firstText(2, _ -> true));
  }

  @Test
  void whatIsNoTextIsLeftOut() {
    String all = String.join("\n", SamplePage.words(SamplePage.garden()));
    assertFalse(all.contains("hidden"), all);
    assertFalse(all.contains("DEADLINE"), all);
    // And what is not understood is not.
    assertTrue(all.contains("Not an #+end_thing, \\alpha and {{{macro}}} <2027-02-01 Mon>"), all);
    assertEquals(1, rows(SamplePage.garden(), Rule.class).size());
  }

  @Test
  void anItemHasItsMarkItsBoxAndItsDepth() {
    assertEquals(
        List.of(
            "1 • CHECKED Access to the yard",
            "1 • EMPTY Height of the trellis",
            "1 • PARTIAL Width of the gate, see the guide",
            "2 1. CHECKED With the post",
            "2 2. EMPTY Without it, file:gate.org",
            "2   After a while.",
            "1 •  Spade – for the edges"),
        rows(SamplePage.garden(), Body.class).stream()
            .filter(row -> row.indent() > 0)
            .map(row ->
                row.indent()
                    + " "
                    + row.mark().orElse("")
                    + " "
                    + row.box().map(box -> box.state().name()).orElse("")
                    + " "
                    + PageRuns.plain(row.runs()))
            .toList());
  }

  @Test
  void aBoxSaysItsPlaceInTheTextAndInTheEntry() {
    PageContent page = SamplePage.whole(SamplePage.GARDEN);
    List<PageRow.Box> boxes =
        rows(page, Body.class).stream().map(Body::box).flatMap(Optional::stream).toList();
    assertEquals(6, boxes.size());
    for (PageRow.Box box : boxes) {
      ItemPlace item = box.place().item();
      assertTrue(SamplePage.GARDEN.startsWith(item.text() + "\n", box.place().offset()));
      int first = box.place().entry().map(EntryInfo::line).orElse(0);
      assertEquals(
          item.text(), SamplePage.GARDEN.lines().skip(first + item.line()).findFirst().orElse(""));
      assertEquals(box.place().entry().isEmpty(), item.beforeFirstHeadline());
    }
    assertEquals(ItemPlace.inFile(2, "- [ ] Buy seeds"), boxes.getFirst().place().item());
    assertEquals(
        ItemPlace.inEntry(5, "  2. [ ] Without it, [[file:gate.org]]"),
        boxes.getLast().place().item());
  }

  /** The operation that checks a box takes the place as it is. */
  @Test
  void theOperationFindsTheBox() {
    FileOutline file = SamplePage.file(SamplePage.GARDEN);
    PageContent page = SamplePage.whole(SamplePage.GARDEN);
    for (Body row : rows(page, Body.class)) {
      if (row.box().isEmpty()) {
        continue;
      }
      BoxPlace place = row.box().get().place();
      OptionalInt entry =
          IntStream.range(0, file.entries().size())
              .filter(i ->
                  place
                      .entry()
                      .filter(
                          one -> one.entry().span().equals(file.entries().get(i).entry().span()))
                      .isPresent())
              .findFirst();
      Outcome outcome =
          new ToggleCheckbox(place.item())
              .plan(new Situation(file.file(), entry, SamplePage.preferences(), LocalDateTime.MIN));
      assertFalse(outcome instanceof Outcome.Refused, place.item()::toString);
    }
  }

  @Test
  void aTextWithAByteOrderMarkAndCarriageReturnsHasTheSamePlaces() {
    PageContent page = SamplePage.whole("\uFEFF- [ ] One\r\n- [X] Two\r\nand more\r\n\r\nEnd\r\n");
    List<Body> rows = rows(page, Body.class);
    assertEquals(
        ItemPlace.inFile(0, "- [ ] One"), rows.getFirst().box().orElseThrow().place().item());
    assertEquals(1, rows.getFirst().box().orElseThrow().place().offset());
    assertEquals(ItemPlace.inFile(1, "- [X] Two"), rows.get(1).box().orElseThrow().place().item());
    assertEquals(
        List.of("One", "Two", "and more", "End"),
        SamplePage.words(page).stream().flatMap(String::lines).toList());
  }

  @Test
  void aTableIsAlignedAndABlockKeepsItsShape() {
    List<Fixed> fixed = rows(SamplePage.garden(), Fixed.class);
    assertEquals(
        List.of("Tool │ Count\n─────┼──────\nRake │ 2\nHoe  │ 13", "ls beds\n  wc -l", "as it is"),
        fixed.stream().map(row -> PageRuns.plain(row.runs())).toList());
    assertEquals(Fixed.Kind.TABLE, fixed.getFirst().kind());
    assertEquals(Optional.of("sh"), fixed.get(1).caption());
  }

  /** The margin of a quotation is that of its rows; its text is that of any paragraph. */
  @Test
  void aQuotationIsTextWithAMarginAndAVerseKeepsItsLines() {
    PageContent page =
        SamplePage.whole(
            """
            One line \\\\
            of an address

            #+begin_quote
            A garden is
            a *slow* book.

            - Said once
            #+end_quote
            #+begin_verse
            Rain,
            then light
            #+end_verse
            """);
    assertEquals(
        List.of(
            "0 One line \nof an address",
            "1 A garden is a slow book.",
            "2 Said once",
            "1 Rain,\nthen light"),
        rows(page, Body.class).stream()
            .map(row -> row.indent() + " " + PageRuns.plain(row.runs()))
            .toList());
    assertEquals(List.of(), rows(page, Fixed.class));
    assertEquals(Set.of("slow"), with(page, Style.BOLD));
  }

  /** Each piece that is of the file is at its place there. */
  @Test
  void everyPieceKnowsWhereItIs() {
    PageContent page = SamplePage.garden();
    for (PageRow row : page.rows()) {
      for (PageRun run : row.runs()) {
        String text = run.text().stripTrailing();
        if (!text.isBlank() && !text.matches("[ │─┼–]+")) {
          assertTrue(SamplePage.GARDEN.startsWith(text, run.start()), run::toString);
        }
      }
    }
  }

  @Test
  void aFileStartsWithWhatIsBeforeItsHeadings() {
    PageContent page = SamplePage.whole(SamplePage.GARDEN);
    assertEquals("Garden", PageRuns.plain(page.title().runs()));
    assertEquals("Before any heading.", SamplePage.words(page).getFirst());
    assertEquals(
        List.of(1, 2, 3, 3, 4, 3, 2),
        rows(page, Heading.class).stream().map(Heading::depth).toList());
  }

  @Test
  void aTitleAloneIsAPage() {
    PageContent page = SamplePage.of("* Alone", "Alone");
    assertEquals("Alone", PageRuns.plain(page.title().runs()));
    assertEquals(List.of(), page.rows());
    assertTrue(page.title().facts().isEmpty());
    assertEquals("Untitled", PageRuns.plain(SamplePage.of("* ", "").title().runs()));
    assertEquals(List.of(), SamplePage.whole("").rows());
  }

  /** So that a section stays folded when a box of it is checked. */
  @Test
  void countsAndDatesOfATitleDoNotMakeItAnother() {
    String before = "* Page [0/1]\n** Same [0/1]\n** Same [50%]\n";
    PageContent one = SamplePage.of(before, "Page");
    PageContent other = SamplePage.of(before.replace("0/1", "1/1"), "Page");
    assertTrue(one.isOfSamePage(other));
    List<String> keys = rows(one, Heading.class).stream().map(Heading::key).toList();
    assertEquals(keys, rows(other, Heading.class).stream().map(Heading::key).toList());
    assertEquals(2, Set.copyOf(keys).size());
    assertFalse(one.isOfSamePage(SamplePage.of("* Other\n", "Other")));
  }

  @Test
  void whatIsVeryLongOrDeepIsCutIntoRowsAndNothingIsLost() {
    String paragraph = "a line of words\n".repeat(200);
    String line = "word ".repeat(5_000).strip();
    PageContent page =
        SamplePage.whole(
            paragraph + "\n" + line + "\n\n#+begin_example\n" + paragraph + "#+end_example\n");
    assertTrue(rows(page, Body.class).size() >= 10);
    assertEquals(5, rows(page, Fixed.class).size());
    assertEquals(400, count(page, "a line of words"));
    assertEquals(5_000, count(page, "word") - 400);
    StringBuilder deep = new StringBuilder();
    for (int i = 0; i < 60; i++) {
      deep.append(" ".repeat(2 * i)).append("- item").append(i).append('\n');
    }
    PageContent nested = SamplePage.whole(deep.toString());
    assertEquals(60, count(nested, "item"));
    assertInstanceOf(Fixed.class, nested.rows().getLast());
  }

  private static int count(PageContent page, String word) {
    String all = String.join("\n", SamplePage.words(page));
    return all.split(Pattern.quote(word), -1).length - 1;
  }

  /** Every entry of the demonstration file is a page. */
  @Test
  void theDemonstrationFileIsShown() {
    FileOutline demo = SampleAgenda.demo();
    int quoted = 0;
    for (EntryInfo entry : demo.entries()) {
      PageContent page =
          PageContent.of(
              demo, entry, SampleAgenda.preferences(), SamplePage.MESSAGES, SampleAgenda.TODAY);
      quoted +=
          (int)
              rows(page, Body.class).stream()
                  .filter(row -> row.indent() > 0 && row.mark().isEmpty())
                  .count();
      long below =
          demo.entries().stream()
              .filter(one -> one != entry && entry.entry().span().contains(one.entry().span()))
              .count();
      assertEquals(below, rows(page, Heading.class).size());
    }
    assertTrue(quoted > 0);
    PageContent whole =
        PageContent.of(
            demo, "Demo", SampleAgenda.preferences(), SamplePage.MESSAGES, SampleAgenda.TODAY);
    // One is under a line of text, where Org reads no planning: it is shown with it.
    assertEquals(1, count(whole, "CLOSED: ["));
    assertEquals(0, count(whole, ":CATEGORY:"));
  }

  private static PageContent with(String text, String title, String settings) {
    Preferences preferences = new PreferencesReader().read("[ui.page]\n" + settings).preferences();
    FileOutline file = SampleAgenda.outline(preferences, text);
    return PageContent.of(
        file, SamplePage.entry(file, title), preferences, SamplePage.MESSAGES, SamplePage.TODAY);
  }

  /** {@code ui.page.keep_line_breaks} */
  @Test
  void theLinesOfAParagraphStayApartIfThePreferencesSaySo() {
    String text = "* A\none\ntwo\n\nthree\n- item\n  goes on\n";
    assertEquals(
        List.of("one two", "three", "item goes on"),
        SamplePage.words(with(text, "A", "")).stream().map(String::strip).toList());
    assertEquals(
        List.of("one\ntwo", "three", "item\ngoes on"),
        SamplePage.words(with(text, "A", "keep_line_breaks = true")).stream()
            .map(String::strip)
            .toList());
  }

  /** {@code ui.page.facts} */
  @Test
  void onlyTheFactsOfThePreferencesAreSaid() {
    for (PagePreferences.Fact one : PagePreferences.Fact.values()) {
      PageContent page =
          with(SamplePage.GARDEN, "Visit of the orchard", "facts = [\"" + one.word() + "\"]");
      PageRow.Facts all = page.title().facts();
      PageRow.Facts shown = page.shown(all);
      assertEquals(one == PagePreferences.Fact.STATE, shown.keyword().isPresent());
      assertEquals(one == PagePreferences.Fact.PRIORITY, shown.priority().isPresent());
      assertEquals(one == PagePreferences.Fact.TAGS ? all.tags() : List.of(), shown.tags());
      assertEquals(one == PagePreferences.Fact.DATES ? all.dates() : List.of(), shown.dates());
      assertFalse(
          all.tags().isEmpty() || all.dates().isEmpty() || all.keyword().isEmpty(),
          "they are there");
    }
    PageContent page = with(SamplePage.GARDEN, "Visit of the orchard", "");
    assertEquals(page.title().facts(), page.shown(page.title().facts()));
  }

  /** {@code ui.page.sections} */
  @ParameterizedTest
  @CsvSource({
    "overview, 2 3 4",
    "fold, 2 3 4",
    "content, 4",
    "show2levels, 2 3 4",
    "show3levels, 3 4",
    "nofold, ''",
    "showall, ''",
    "showeverything, ''",
  })
  void theSectionsThatTheFileFoldsAreThoseOfItsStartupLine(String word, String levels) {
    String text = "#+STARTUP: " + word + "\n* A\n** Two\nx\n*** Three\ny\n**** Four\nz\n** Empty\n";
    assertEquals(Optional.empty(), with(text, "A", "").foldedAtStart());
    PageContent page = with(text, "A", "sections = \"startup\"");
    assertEquals(
        levels,
        page.rows().stream()
            .filter(PageRow.Heading.class::isInstance)
            .map(PageRow.Heading.class::cast)
            .filter(heading -> page.foldedAtStart().orElseThrow().contains(heading.key()))
            .map(heading -> Integer.toString(heading.entry().orElseThrow().entry().level()))
            .collect(Collectors.joining(" ")));
  }

  @Test
  void aBoxIsReadInEachState() {
    assertEquals(
        Set.of(CheckboxState.values()),
        rows(SamplePage.garden(), Body.class).stream()
            .flatMap(row -> row.box().stream())
            .map(PageRow.Box::state)
            .collect(Collectors.toSet()));
  }
}
