package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.LinkWriter.Written;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

class MentionsTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final Preferences BY_PLACE = Files.preferences("ids.link_with_id = false");
  private static final int ALL = Integer.MAX_VALUE;

  private static WorkspaceIndex index(Map<String, String> texts) {
    WorkspaceIndex index = WorkspaceIndex.EMPTY;
    for (var text : texts.entrySet()) {
      index =
          index.with(
              FileIndex.of(
                  Files.file(ROOT.resolve(text.getKey()).toString(), "", text.getValue())));
    }
    return index;
  }

  private static FileOutline file(WorkspaceIndex index, String name) {
    return index.file(ROOT.resolve(name)).orElseThrow().outline();
  }

  private static EntryInfo entry(WorkspaceIndex index, String name, String title) {
    return file(index, name).entries().stream()
        .filter(entry -> entry.title().equals(title))
        .findFirst()
        .orElseThrow();
  }

  /** Returns the words that are found in a text for the title of an entry of another file. */
  private static List<String> found(String title, String text) {
    WorkspaceIndex index = index(Map.of("a.org", "* " + title + "\n", "b.org", text));
    EntryInfo entry = file(index, "a.org").entries().getFirst();
    return Mentions.of(index, entry, ALL, () -> false).first().stream()
        .map(MentionsTest::words)
        .toList();
  }

  private static String words(Mention mention) {
    return mention.file().file().document().source().text(mention.words());
  }

  @Test
  void aTitleIsFoundAsWholeWords() {
    assertEquals(
        List.of("Garden plan", "GARDEN PLAN", "garden  plan", "garden\nplan"),
        found(
            "TODO [#A] Garden   plan [1/2] :home:",
            "Garden plan, (GARDEN PLAN) garden  plan\nand the garden\nplan. gardens plan\n"
                + "garden plans, mygarden plan, garden plan2\ngarden\n\nplan garden-plan\n"));
    assertEquals(
        List.of("C++"), found("C++ now", "C++ now").stream().map(t -> t.substring(0, 3)).toList());
    assertEquals(List.of("garden plan"), found("[[id:x][Garden]] plan", "the garden plan"));
  }

  @Test
  void accentsCountInAnyForm() {
    assertEquals(
        List.of("Été indien", "e\u0301te\u0301 indien", "ÉTÉ INDIEN"),
        found("Été indien", "Été indien e\u0301te\u0301 indien ÉTÉ INDIEN ete indien\n"));
    assertEquals(List.of(), found("Cafe", "café cafe\u0301\n"));
    assertEquals(List.of("CAFE\u0301"), found("café", "CAFE\u0301 cafe\n"));
  }

  @Test
  void aShortTitleIsNotLookedFor() {
    assertEquals(List.of(), found("Ab", "Ab ab\n"));
    assertEquals(List.of(), found("a - b", "a - b\n"));
    assertEquals(List.of(), found("", "text\n"));
    assertEquals(List.of("abc"), found("Abc", "abc\n"));
  }

  /** Everything that the plan leaves out. */
  @Test
  void aPlaceThatIsNoTextIsNoMention() {
    assertEquals(
        List.of("Walk", "walk", "walk", "walk", "walk", "walk"),
        found(
            "Walk",
            """
            :PROPERTIES:
            :WHAT: walk
            :END:
            #+title: Walk
            [[id:x][walk]] [[walk]] <<walk>> ~walk~ =a walk b=
            # walk
            #+begin_src text
            walk
            #+end_src
            #+begin_example
            walk
            #+end_example
            : walk
            * TODO Walk :walk:
            SCHEDULED: <2024-01-01 walk>
            :PROPERTIES:
            :WHAT: walk
            :END:
            a *bold walk* [fn:walk] [fn:: a walk]
            #+begin_quote
            walk
            #+end_quote
            - walk :: text
            | walk | [[id:x][a walk]] |
            """));
  }

  @Test
  void theEntryItselfAndTheFileItselfDoNotCount() {
    WorkspaceIndex index =
        index(
            Map.of(
                "a.org",
                "Walk\n* Walk\nwalk\n** Walk\n* Other walk\n",
                "walk.org",
                "walk\n* Walk\n",
                "b.org",
                "#+title: Garden\ngarden\n* Garden\n",
                "c.org",
                "garden b\n"));
    assertEquals(
        List.of("a.org:0", "a.org:5", "walk.org:0", "walk.org:2"),
        places(Mentions.of(index, file(index, "a.org").entries().getFirst(), ALL, () -> false)));
    assertEquals(
        List.of("a.org:0", "a.org:2", "a.org:2", "a.org:4", "a.org:5"),
        places(Mentions.of(index, file(index, "walk.org"), ALL, () -> false)));
    assertEquals(
        List.of("c.org:0"), places(Mentions.of(index, file(index, "b.org"), ALL, () -> false)));
  }

  /** The file and the number of the line of the headline, 0 before the first one. */
  private static List<String> places(Mentions mentions) {
    return mentions.first().stream()
        .map(one ->
            one.file().file().path().getFileName()
                + ":"
                + one.entry().map(entry -> entry.line() + 1).orElse(0))
        .toList();
  }

  @Test
  void onlyTheFirstOnesAreKeptAndCountingEnds() {
    Map<String, String> texts = new TreeMap<>(Map.of("a.org", "* Walk\n"));
    for (int i = 0; i < 9; i++) {
      texts.put("f" + i + ".org", "walk\n".repeat(150));
    }
    WorkspaceIndex index = index(texts);
    EntryInfo walk = entry(index, "a.org", "Walk");
    Mentions mentions = Mentions.of(index, walk, 20, () -> false);
    assertEquals(20, mentions.first().size());
    assertEquals(Mentions.COUNTED, mentions.total());
    assertTrue(mentions.isCut());

    AtomicInteger asked = new AtomicInteger();
    Mentions.of(index, walk, 20, () -> asked.incrementAndGet() == 3);
    assertEquals(3, asked.get(), "it stops when nobody waits for it");
  }

  /** Pieces of a text that have no effect on each other, and how many mentions each has. */
  private static final Map<String, Integer> PIECES =
      Map.ofEntries(
          Map.entry("Go to the harbour walk today.\n", 1),
          Map.entry("Harbour Walk, harbour walk\nand harbour\nwalk again.\n", 3),
          Map.entry("harbour walks and harbourwalk\n", 0),
          Map.entry("[[https://a.example][harbour walk]] =harbour walk=\n", 0),
          Map.entry("*the harbour walk* /harbour walk/\n", 2),
          Map.entry("#+begin_src text\nharbour walk\n#+end_src\n", 0),
          Map.entry("#+caption: harbour walk\n\n", 0),
          Map.entry("- harbour walk :: harbour walk\n\n", 2),
          Map.entry("| harbour walk | x |\n\n", 1),
          Map.entry("* DONE Harbour walk [1/3] :t:\n", 1),
          Map.entry("** The harbour walk\n:PROPERTIES:\n:A: harbour walk\n:END:\n", 1),
          Map.entry("* Other\nCLOSED: [2024-01-01]\nharbour walk\n", 1),
          Map.entry("# harbour walk\n", 0),
          Map.entry("\n", 0));

  /** The acceptance of M10-T14. */
  @Test
  void theCountIsThatOfAPlainSearch() {
    List<String> pieces = PIECES.keySet().stream().sorted().toList();
    int all = 0;
    for (int seed = 0; seed < 400; seed++) {
      Random random = new Random(seed);
      Map<String, String> texts = new TreeMap<>(Map.of("m.org", "* Harbour walk\nharbour walk\n"));
      int expected = 0;
      for (int file = random.nextInt(5); file >= 0; file--) {
        StringBuilder text = new StringBuilder();
        for (int i = random.nextInt(12); i >= 0; i--) {
          String piece = pieces.get(random.nextInt(pieces.size()));
          text.append(piece);
          expected += PIECES.get(piece);
        }
        String ending = random.nextInt(4) == 0 ? "\r\n" : "\n";
        texts.put("abxyz".charAt(file) + ".org", text.toString().replace("\n", ending));
      }
      WorkspaceIndex index = index(texts);
      EntryInfo target = entry(index, "m.org", "Harbour walk");
      Mentions mentions = Mentions.of(index, target, ALL, () -> false);
      assertEquals(expected, mentions.total(), "seed " + seed);
      assertEquals(expected, mentions.first().size(), "seed " + seed);
      all += expected;
      if (expected > 0) {
        aLinkTakesThePlace(texts, index, target, mentions, random, "seed " + seed);
      }
    }
    assertTrue(all > 3_000, "too tame: " + all);
  }

  private static void aLinkTakesThePlace(
      Map<String, String> texts,
      WorkspaceIndex index,
      EntryInfo target,
      Mentions mentions,
      Random random,
      String label) {
    Mention mention = mentions.first().get(random.nextInt(mentions.first().size()));
    Path path = mention.file().file().path();
    LinkResolver resolver = resolver(index);
    String link =
        assertInstanceOf(
                Written.Ready.class,
                new LinkWriter(resolver, BY_PLACE, () -> "none")
                    .toEntry(path, target, MentionLink.description(mention)))
            .text();
    int links = Backlinks.of(resolver).to(target).size();
    String after = applied(mention, link);
    if (!mention.inTitle()) {
      String before = mention.file().file().document().source().text();
      assertEquals(
          before.substring(0, mention.words().start())
              + link
              + before.substring(mention.words().end()),
          after,
          label);
    }
    Map<String, String> changed = new TreeMap<>(texts);
    changed.put(path.getFileName().toString(), after);
    WorkspaceIndex now = index(changed);
    EntryInfo same = entry(now, "m.org", "Harbour walk");
    assertEquals(mentions.total() - 1, Mentions.of(now, same, 0, () -> false).total(), label);
    assertEquals(links + 1, Backlinks.of(resolver(now)).to(same).size(), label);
  }

  private static LinkResolver resolver(WorkspaceIndex index) {
    return new LinkResolver(
        LinkIndex.of(index), List.of(ROOT), Path.of("/home/anna").toAbsolutePath());
  }

  private static String applied(Mention mention, String link) {
    Operation operation = MentionLink.writing(mention, link).orElseThrow();
    FileOutline outline = mention.file();
    Situation situation =
        new Situation(
            outline.file(),
            mention
                .entry()
                .map(entry -> OptionalInt.of(outline.entries().indexOf(entry)))
                .orElse(OptionalInt.empty()),
            BY_PLACE,
            LocalDateTime.of(2024, 2, 29, 14, 5));
    SourceText source = outline.file().document().source();
    return assertInstanceOf(Outcome.Planned.class, operation.plan(situation))
        .plan()
        .apply(source)
        .text()
        .text();
  }

  private static String linked(String text) {
    WorkspaceIndex index = index(Map.of("a.org", "* Walk\n", "b.org", text));
    Mention mention =
        Mentions.of(index, entry(index, "a.org", "Walk"), 1, () -> false).first().getFirst();
    return applied(mention, "[[id:x][" + MentionLink.description(mention) + "]]");
  }

  @Test
  void theWordsBecomeTheLinkWhereverTheyAre() {
    assertEquals("a [[id:x][walk]]\n* B\n", linked("a walk\n* B\n"));
    assertEquals("* B\n- a /[[id:x][walk]]/\r\n", linked("* B\n- a /walk/\r\n"));
    assertEquals(
        "* TODO [#A] A [[id:x][walk]]" + " ".repeat(56) + ":t:\n",
        linked("* TODO [#A] A walk :t:\n"));
  }

  @Test
  void aLinkThatOrgWouldNotReadIsNotWritten() {
    WorkspaceIndex index =
        index(
            Map.of(
                "a.org",
                "* Walk\n",
                "b.org",
                "* B\n| walk |\n* C\n:LOGBOOK:\n- Note \\\\\n  a walk\n:END:\n"
                    + "* COMMENT D walk\n"));
    List<Mention> mentions =
        Mentions.of(index, entry(index, "a.org", "Walk"), ALL, () -> false).first();
    assertEquals(
        List.of(
            Optional.empty(),
            Optional.of(MentionLink.Obstacle.LOG),
            Optional.of(MentionLink.Obstacle.COMMENTED)),
        mentions.stream().map(MentionLink::obstacle).toList());
    assertTrue(MentionLink.writing(mentions.getFirst(), "[[id:x][walk]]").isPresent());
    assertTrue(MentionLink.writing(mentions.getFirst(), "[[*a|b][walk]]").isEmpty());
    assertTrue(MentionLink.writing(mentions.get(1), "[[id:x][walk]]").isEmpty());
    assertTrue(MentionLink.writing(mentions.get(2), "[[id:x][walk]]").isEmpty());
  }

  /** Org reads no link there: the oracle has every form of them ({@link MentionsDumpTest}). */
  @Test
  void aFormulaOrCodeInALineIsNoMention() {
    assertEquals(
        List.of("Walk"),
        found(
            "Walk",
            """
            a $x walk y$ b \\(x walk y\\) b
            \\[ walk \\]
            a src_sh{echo walk} b call_f(walk) b @@html:walk@@ b [cite:@key a walk] b

            \\begin{equation}

            walk
            \\end{equation}
            %%(diary-anniversary 1 1 2000) walk
            Walk
            * A $x walk$
            """));
  }

  @Test
  void theBracketsOfALinkMakeNoFormula() {
    assertEquals(List.of(), found("(walk)", "a \\(walk) b\n"));
    assertEquals(List.of(), found("walk", "a $x$walk b\n"));
    WorkspaceIndex index = index(Map.of("a.org", "* Walk\n", "b.org", "a $5 walk b\n"));
    Mention mention =
        Mentions.of(index, entry(index, "a.org", "Walk"), 1, () -> false).first().getFirst();
    assertTrue(MentionLink.writing(mention, "[[id:x][walk]]").isPresent());
    assertTrue(MentionLink.writing(mention, "[[*a 5$][walk]]").isEmpty(), "the title ends it");
  }

  /** What a link would break, with no place for one inside. */
  private static final List<String> UNREAD =
      List.of(
          "$x harbour walk y$",
          "$$ harbour walk $$",
          "\\(a harbour walk\\)",
          "\\[ harbour\nwalk \\]",
          "\\emph{harbour walk}",
          "\n\\begin{align*}\nharbour walk\n\n- harbour walk\n\\end{align*}\n",
          "src_sh[:x (harbour walk)]{echo {harbour walk}}",
          "call_f[:x y](harbour walk, a=(1))[:z harbour walk]",
          "@@html:<b>harbour walk</b>@@",
          "[cite/t:see harbour walk @key harbour walk; @other]",
          "\n%%(diary-float t 4 2) harbour walk\n");

  /** Text around them, some of which looks like the start or the end of one. */
  private static final List<String> AROUND =
      List.of(
          " ",
          "\n",
          "\n\n",
          " harbour walk ",
          " the harbour walk, ",
          " *harbour walk* ",
          " 5$ ",
          " $ ",
          " [x] ",
          " (a) ",
          " {b} ",
          "\n* Entry\n",
          "\n* Harbour walk ",
          "\n- ",
          "\n| a | ",
          " =c= ",
          " [[id:x][d]] ",
          " @@ ",
          " \\alpha ");

  @Test
  void noLinkIsEverWrittenInWhatOrgDoesNotReadAsText() {
    int written = 0;
    for (int seed = 0; seed < 1_500; seed++) {
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder("harbour walk ");
      List<Span> unread = new ArrayList<>();
      for (int i = random.nextInt(10); i >= 0; i--) {
        text.append(AROUND.get(random.nextInt(AROUND.size())));
        if (random.nextBoolean()) {
          String piece = UNREAD.get(random.nextInt(UNREAD.size()));
          unread.add(new Span(text.length(), text.length() + piece.length()));
          text.append(piece);
        }
      }
      text.append("\n");
      WorkspaceIndex index = index(Map.of("m.org", "* Harbour walk\n", "b.org", text.toString()));
      EntryInfo target = entry(index, "m.org", "Harbour walk");
      for (Mention mention : Mentions.of(index, target, ALL, () -> false).first()) {
        Span words = mention.words();
        String label = "seed " + seed + " at " + words.start();
        assertTrue(
            unread.stream()
                .allMatch(span -> words.end() <= span.start() || span.end() <= words.start()),
            label);
        Optional<Operation> operation = MentionLink.writing(mention, "[[id:x][walk]]");
        assertTrue(operation.isPresent(), label + ": " + text);
        if (!mention.inTitle()) {
          String after = applied(mention, "[[id:x][walk]]");
          assertEquals(text.substring(0, words.start()), after.substring(0, words.start()), label);
          assertTrue(after.endsWith(text.substring(words.end())), label);
        }
        written++;
      }
    }
    assertTrue(written > 1_500, "too tame: " + written);
  }

  /** Marks that open something and nothing that ends it: a search for each must not start again. */
  @Test
  void aTextOfMarksIsReadInTheTimeOfItsLength() {
    for (String mark :
        List.of(
            "$x ", "\\(", "\\[", "src_a{", "call_a[", "@@a:", "[cite:", "\\begin{a}", "\\a{b}")) {
      String text = mark.repeat(200_000) + "\nwalk\n";
      assertTimeoutPreemptively(
          Duration.ofSeconds(20), () -> assertTrue(found("Walk", text).size() <= 1), mark);
    }
  }

  /** Not a limit, but the numbers of the report of M10-T14. */
  @Test
  void costOfASearch() {
    Map<String, String> texts = new TreeMap<>();
    for (int file = 0; file < 200; file++) {
      StringBuilder text = new StringBuilder();
      for (int entry = 0; entry < 100; entry++) {
        text.append("* TODO Entry " + entry + "\nSome words of text: nothing here.\n".repeat(5));
      }
      texts.put("f" + file + ".org", text + "* Last\nthe harbour walk\n");
    }
    texts.put("m.org", "* Harbour walk\n");
    WorkspaceIndex index = index(texts);
    EntryInfo target = entry(index, "m.org", "Harbour walk");
    List<Long> times = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      long start = System.nanoTime();
      assertEquals(200, Mentions.of(index, target, 20, () -> false).total());
      times.add((System.nanoTime() - start) / 1_000);
    }
    long size = texts.values().stream().mapToLong(String::length).sum();
    System.out.println(
        "mentions in 201 files, "
            + size / 1_000
            + " KB: first "
            + times.getFirst()
            + " us, then "
            + times.stream().sorted().toList().get(10)
            + " us");
  }

  @Test
  void nothingOfTheTextIsInTheDescriptions() {
    WorkspaceIndex index = index(Map.of("a.org", "* Walk\n", "b.org", "walk\n"));
    Mentions mentions = Mentions.of(index, entry(index, "a.org", "Walk"), ALL, () -> false);
    assertFalse((mentions + " " + mentions.first()).toLowerCase(Locale.ROOT).contains("walk"));
    assertFalse(TitleWords.of("Walk").orElseThrow().toString().contains("alk"));
  }
}
