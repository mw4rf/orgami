package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.Backlinks.Backlink;
import orgami.engine.links.Resolution.Found;

class BacklinksTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final String ONE =
      """
      :PROPERTIES:
      :ID: file-one
      :END:
      Before the first headline: id:two-a.
      * TODO First :tag:
      :PROPERTIES:
      :ID:       one-a
      :END:
      ** Child [[id:two-a::*Second][of the]] first
      - term id:one-a :: text /[[id:file-one]]/
      | cell | id:nowhere |
      """;
  private static final String TWO =
      """
      * DONE Second :tag:other:
      :PROPERTIES:
      :ID: two-a
      :END:
      # id:one-a
      #+begin_src text
      id:one-a
      #+end_src
      #+begin_quote
      [[ID:one-a]]
      #+end_quote
      """;

  @Test
  void linksByIdentifierLeadToEntriesAndFiles() {
    Map<String, String> texts = Map.of("one.org", ONE, "two.org", TWO);

    assertEquals(List.of("one.org:4", "one.org:9"), to(texts, "two.org", "Second"));
    assertEquals(List.of("one.org:10", "two.org:10"), to(texts, "one.org", "First"));
    assertEquals(List.of("one.org:10"), to(texts, "one.org", ""));
    assertEquals(List.of(), to(texts, "one.org", "Child [[id:two-a::*Second][of the]] first"));
  }

  /** As org-id-open: the part before the colons first, then the whole target. */
  @Test
  void anIdentifierMayHaveColons() {
    Map<String, String> texts = new TreeMap<>();
    texts.put("a.org", "* A\n:PROPERTIES:\n:ID: x::y\n:END:\n* B id:x::y\n");
    assertEquals(List.of("a.org:5"), to(texts, "a.org", "A"));

    texts.put("b.org", "* C\n:PROPERTIES:\n:ID: x\n:END:\n** y\n");
    assertEquals(List.of(), to(texts, "a.org", "A"));
    assertEquals(List.of(), to(texts, "b.org", "C"));
    assertEquals(List.of("a.org:5"), to(texts, "b.org", "y"));
  }

  /** The former index took the first of two, and wanted the letter case of the link. */
  @Test
  void theLinksAreThoseThatTheResolverFollows() {
    String same = "* A\n:PROPERTIES:\n:ID: same\n:END:\n";
    Map<String, String> texts = new TreeMap<>(Map.of("a.org", same + "* B\n[[id:SAME]]\n"));
    assertEquals(List.of("a.org:6"), to(texts, "a.org", "A"));
    texts.put("b.org", same + "* B\n[[id:same]]\n");
    assertEquals(List.of("a.org:6"), to(texts, "a.org", "A"), "in the file of the link");
    assertEquals(List.of(), to(texts, "b.org", "A"), "a duplicate leads nowhere");
  }

  /** What is inside an entry counts for it, not for the one above. */
  @Test
  void aPlaceCountsForTheEntryThatHoldsIt() {
    Map<String, String> texts =
        Map.of(
            "sub/b.org",
            "<<top>>\n* A\n** B\n<<t>>\n#+NAME: n\ntext\n* C\n",
            "a.org",
            "[[file:sub/b.org::t]]\n[[file:sub/b.org::n]]\n[[file:sub/b.org::5]]\n"
                + "[[file:sub/b.org::*B]]\n[[file:sub/b.org::top]]\n[[file:sub/b.org::1]]\n"
                + "[[file:sub/b.org]]\n[[file:sub/b.org::none]]\n[[https://a.example]]\n");

    assertEquals(List.of("a.org:1", "a.org:2", "a.org:3", "a.org:4"), to(texts, "sub/b.org", "B"));
    assertEquals(List.of(), to(texts, "sub/b.org", "A"));
    assertEquals(List.of("a.org:5", "a.org:6", "a.org:7"), to(texts, "sub/b.org", ""));
  }

  @Test
  void theContextIsTheTitleOrTheLines() {
    String text =
        """
        * TODO Go to [[*End]] now :x:
        First line,
        second [[*End]] line,
        third.

        - [ ] item with
          [[*End]] inside
        - [[*End]] :: term
        | a | [[*End]] |
        * End
        """;
    for (String ending : List.of("\n", "\r\n")) {
      for (String written :
          List.of(text, text.stripTrailing().replace("* End", "* End\n[[*End]]"))) {
        String file = written.replace("\n", ending);
        WorkspaceIndex index = index(Map.of("a.org", file));
        List<String> contexts =
            links(index, "a.org", "End").stream()
                .map(link -> link.link().context())
                .map(span -> file.substring(span.start(), span.end()).replace("\r\n", "\n"))
                .toList();
        assertEquals(
            List.of(
                "Go to [[*End]] now",
                "First line,\nsecond [[*End]] line,\nthird.",
                "- [ ] item with\n  [[*End]] inside",
                "- [[*End]] :: term",
                "| a | [[*End]] |"),
            contexts.subList(0, 5));
        assertEquals(
            written == text ? List.of() : List.of("[[*End]]"),
            contexts.subList(5, contexts.size()));
      }
    }
  }

  /** The order is that of the paths, then of the text; the entry of each link is known. */
  @Test
  void aLinkSaysWhereItIs() {
    WorkspaceIndex index =
        index(
            Map.of(
                "b.org", "* B\n[[file:a.org::*A]]\n",
                "a.org", "[[*A]]\n* A\n[[*A]] [[*A]]\n",
                "a/c.org", "* C [[../a.org::*A]]\n"));
    assertEquals(
        List.of("a.org -", "a.org A", "a.org A", "a/c.org C [[../a.org::*A]]", "b.org B"),
        links(index, "a.org", "A").stream()
            .map(Backlink::link)
            .map(link ->
                WrittenPath.of(ROOT.relativize(link.file()))
                    + " "
                    + link.entry().map(EntryInfo::title).orElse("-"))
            .toList());
  }

  @Test
  void whatItReturnsCannotBeChangedNorDescribesContent() {
    WorkspaceIndex index = index(Map.of("a.org", "* Secret\n[[*Secret]]\n[[file:a.org]]\n"));
    List<Backlink> found = links(index, "a.org", "Secret");
    assertThrows(UnsupportedOperationException.class, found::clear);
    Backlinks backlinks = Backlinks.of(resolver(LinkIndex.of(index)));
    assertThrows(
        UnsupportedOperationException.class, () -> backlinks.to(ROOT.resolve("a.org")).clear());
    assertFalse((backlinks + " " + found).contains("ecret"));
    assertFalse((backlinks + " " + found).contains("a.org"));
  }

  /** Where a link leads is never kept: it may depend on any file. */
  @Test
  void aChangeOfAnotherFileChangesTheAnswerForALinkAtOnce() {
    String one = "* One\n:PROPERTIES:\n:ID: x\n:END:\n";
    String two = "* Two\n:PROPERTIES:\n:ID: x\n:END:\n";
    FileIndex links = file("a.org", "[[id:x]]\n[[file:b.org::*One]]\n");
    WorkspaceIndex index = WorkspaceIndex.of(List.of(links, file("b.org", one)));
    LinkIndex targets = LinkIndex.of(index);
    Backlinks backlinks = Backlinks.of(resolver(targets));
    assertEquals(List.of("b.org One", "b.org One"), leadTo(links, targets, backlinks));

    List<WorkspaceIndex> states = new ArrayList<>();
    states.add(index.with(file("b.org", two)));
    states.add(states.getLast().with(file("c.org", one)));
    states.add(states.getLast().without(ROOT.resolve("b.org")));
    states.add(states.getLast().with(file("b.org", "* One\n")));
    List<List<String>> expected =
        List.of(
            List.of("b.org Two", "NO_SUCH_HEADING"),
            List.of("DUPLICATE_ID", "NO_SUCH_HEADING"),
            List.of("c.org One", "NOT_A_WORKSPACE_FILE"),
            List.of("c.org One", "b.org One"));
    for (int i = 0; i < states.size(); i++) {
      targets = targets.update(states.get(i));
      backlinks = backlinks.update(resolver(targets));
      assertSame(links, states.get(i).file(ROOT.resolve("a.org")).orElseThrow());
      assertEquals(expected.get(i), leadTo(links, targets, backlinks), "change " + i);
    }
  }

  /** Returns where the links of a file lead, once it is sure that the backlinks say the same. */
  private static List<String> leadTo(FileIndex file, LinkIndex targets, Backlinks backlinks) {
    List<String> places = new ArrayList<>();
    int listed = 0;
    for (FoundLink link : FoundLink.all(file.outline())) {
      switch (resolver(targets).resolve(link)) {
        case Found found -> {
          EntryInfo entry = found.entry().orElseThrow();
          places.add(ROOT.relativize(found.file()) + " " + entry.title());
          assertTrue(backlinks.to(entry).stream().anyMatch(known -> known.link().equals(link)));
          listed++;
        }
        case Resolution.Unresolved unresolved -> places.add(unresolved.reason().name());
        case Resolution.External _ -> throw new AssertionError("no such link here");
      }
    }
    assertEquals(
        listed,
        targets.workspace().files().stream()
            .flatMap(one -> one.outline().entries().stream())
            .mapToInt(entry -> backlinks.to(entry).size())
            .sum());
    return places;
  }

  /** A count, not a time: what is read of a file makes new objects. */
  @Test
  void anUpdateReadsOnlyTheFilesThatChanged() {
    Map<String, String> texts = new TreeMap<>();
    for (int i = 0; i < 40; i++) {
      texts.put("f" + i + ".org", "* A\n[[*A]]\n");
    }
    WorkspaceIndex index = index(texts);
    LinkIndex targets = LinkIndex.of(index);
    Backlinks backlinks = Backlinks.of(resolver(targets));
    Set<Object> read = Collections.newSetFromMap(new IdentityHashMap<>());
    assertEquals(80, read(targets, backlinks, read), "the links and the targets of each");

    List<WorkspaceIndex> states =
        List.of(
            index,
            index.with(file("f7.org", "* A\nx [[*A]]\n")),
            index.with(file("f8.org", texts.get("f8.org"))).with(file("new.org", "* A\n[[*A]]\n")),
            index.without(ROOT.resolve("f9.org")));
    List<Integer> counts = new ArrayList<>();
    for (WorkspaceIndex state : states) {
      LinkIndex now = targets.update(state);
      counts.add(read(now, backlinks.update(resolver(now)), read));
    }
    assertEquals(List.of(0, 2, 4, 0), counts);
  }

  /** Returns how many tables of targets and links are not known yet, and adds them. */
  private static int read(LinkIndex targets, Backlinks backlinks, Set<Object> known) {
    int before = known.size();
    for (FileIndex file : targets.workspace().files()) {
      known.add(targets.targets(file.outline().file().path()).orElseThrow());
      file.outline()
          .entries()
          .forEach(entry -> backlinks.to(entry).forEach(link -> known.add(link.link())));
    }
    return known.size() - before;
  }

  /** The acceptance of M8-T06. */
  @Test
  void anySequenceOfChangesGivesTheIndexMadeAtOnce() {
    int followed = 0;
    for (int seed = 0; seed < 400; seed++) {
      Random random = new Random(seed);
      Map<String, String> texts = new TreeMap<>();
      WorkspaceIndex index = WorkspaceIndex.EMPTY;
      LinkIndex targets = LinkIndex.EMPTY;
      Backlinks backlinks = Backlinks.EMPTY;
      for (int step = 0; step < 15; step++) {
        // Several files may change between two updates.
        for (int changes = random.nextInt(4) == 0 ? 3 : 1; changes > 0; changes--) {
          String name = NAMES.get(random.nextInt(NAMES.size()));
          if (random.nextInt(6) == 0) {
            texts.remove(name);
            index = index.without(ROOT.resolve(name));
          } else {
            texts.put(name, changed(random, texts.get(name)));
            index = index.with(file(name, texts.get(name)));
          }
        }
        targets = targets.update(index);
        backlinks = backlinks.update(resolver(targets));

        WorkspaceIndex rebuilt = index(texts);
        List<String> expected = content(rebuilt, Backlinks.of(resolver(LinkIndex.of(rebuilt))));
        assertEquals(expected, content(index, backlinks), "seed " + seed + ", step " + step);
        assertEquals(found(rebuilt), expected.size(), "each link is somewhere, once");
        followed += expected.size();
      }
    }
    assertTrue(followed > 20_000, "the texts are too tame: " + followed);
  }

  private static final List<String> NAMES =
      List.of("a.org", "b.org", "c.org", "sub/a.org", "sub/d.org");
  private static final List<String> LINES =
      List.of(
          "* Walk",
          "* walk [1/2]",
          "** Swim",
          "** TODO Run :x:",
          "* See [[*Walk]]",
          ":PROPERTIES:\n:ID: one\n:END:",
          ":PROPERTIES:\n:ID: two\n:END:",
          ":PROPERTIES:\n:ID: ONE\n:CUSTOM_ID: c\n:END:",
          "[[id:one]] and [[id:two::*Swim]]",
          "- id:ONE :: term",
          "[[file:a.org::*Swim]] [[file:sub/a.org]]",
          "[[file:../b.org::#c]] [[file:b.org::3]]",
          "[[walk]] [[t]]",
          "| [[#c]] | [[*Run]] |",
          "<<t>>",
          "#+NAME: t\ntext",
          "",
          "text");

  /** Changes, adds or removes a line or two, or starts again. */
  private static String changed(Random random, String text) {
    List<String> lines = new ArrayList<>();
    if (text != null && random.nextInt(8) > 0) {
      lines.addAll(Arrays.asList(text.split("\n", -1)));
    }
    int changes = lines.isEmpty() ? 12 : 1 + random.nextInt(2);
    for (int i = 0; i < changes; i++) {
      int at = random.nextInt(lines.size() + 1);
      if (at < lines.size() && random.nextInt(3) == 0) {
        lines.remove(at);
      } else {
        lines.add(at, LINES.get(random.nextInt(LINES.size())));
      }
    }
    return String.join("\n", lines);
  }

  /** Writes all that the links say, as places. */
  private static List<String> content(WorkspaceIndex index, Backlinks backlinks) {
    List<String> content = new ArrayList<>();
    for (FileIndex file : index.files()) {
      Path path = file.outline().file().path();
      backlinks.to(path).forEach(link -> content.add(path + " " + show(link)));
      for (EntryInfo entry : file.outline().entries()) {
        backlinks
            .to(entry)
            .forEach(link -> {
              assertEquals(entry, link.destination().entry().orElseThrow());
              content.add(path + ":" + entry.line() + " " + show(link));
            });
      }
    }
    return content;
  }

  private static String show(Backlink link) {
    return link.link().file()
        + ":"
        + link.link().entry().map(EntryInfo::line).orElse(-1)
        + " "
        + link.link().link().span()
        + " "
        + link.link().context()
        + " -> "
        + link.destination().offset();
  }

  private static int found(WorkspaceIndex index) {
    LinkResolver resolver = resolver(LinkIndex.of(index));
    return (int)
        index.files().stream()
            .flatMap(file -> FoundLink.all(file.outline()).stream())
            .filter(link -> resolver.resolve(link) instanceof Found)
            .count();
  }

  /** Not a limit, but the numbers of the report of M8-T06. */
  @Test
  void costOfAnUpdate() {
    measure(20, 100, 25);
    measure(200, 100, 70);
  }

  private static void measure(int files, int entries, int links) {
    Random random = new Random(1);
    Map<String, String> texts = new TreeMap<>();
    for (int file = 0; file < files; file++) {
      StringBuilder text = new StringBuilder("#+title: File\n");
      for (int entry = 0; entry < entries; entry++) {
        text.append("* TODO Entry " + entry + "\n:PROPERTIES:\n:ID: id-" + file + "-" + entry);
        text.append("\n:END:\nSome words of text: nothing here.\n");
        if (entry < links) {
          int to = random.nextInt(files);
          int target = random.nextInt(entries);
          text.append(
              entry % 2 == 0
                  ? "See [[id:id-" + to + "-" + target + "][it]].\n"
                  : "See [[file:f" + to + ".org::*Entry " + target + "][it]].\n");
        }
      }
      texts.put("f" + file + ".org", text.toString());
    }
    WorkspaceIndex index = index(texts);
    LinkIndex targets = LinkIndex.of(index);
    Backlinks backlinks = Backlinks.of(resolver(targets));
    List<Double> updates = new ArrayList<>();
    List<Double> rebuilds = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      String name = "f" + random.nextInt(files) + ".org";
      index = index.with(file(name, texts.get(name)));
      long start = System.nanoTime();
      targets = targets.update(index);
      backlinks = backlinks.update(resolver(targets));
      long middle = System.nanoTime();
      Backlinks rebuilt = Backlinks.of(resolver(LinkIndex.of(index)));
      rebuilds.add((System.nanoTime() - middle) / 1e6);
      updates.add((middle - start) / 1e6);
      if (i == 0) {
        List<String> content = content(index, backlinks);
        assertEquals(files * links, content.size());
        assertEquals(content(index, rebuilt), content);
      }
    }
    System.out.printf(
        Locale.ROOT,
        "backlinks, %d files, %d entries, %d links: update %.2f ms (first %.1f), rebuild %.1f ms%n",
        files,
        files * entries,
        files * links,
        median(updates),
        updates.getFirst(),
        median(rebuilds));
  }

  private static double median(List<Double> times) {
    return times.stream().sorted().toList().get(times.size() / 2);
  }

  /**
   * Returns the file and the line, from 1, of each link to an entry, or to the file without one.
   */
  private static List<String> to(Map<String, String> texts, String file, String title) {
    WorkspaceIndex index = index(texts);
    return links(index, file, title).stream()
        .map(Backlink::link)
        .map(link ->
            ROOT.relativize(link.file())
                + ":"
                + (index
                        .file(link.file())
                        .orElseThrow()
                        .outline()
                        .file()
                        .document()
                        .source()
                        .positionAt(link.link().span().start())
                        .line()
                    + 1))
        .toList();
  }

  private static List<Backlink> links(WorkspaceIndex index, String file, String title) {
    Backlinks backlinks = Backlinks.of(resolver(LinkIndex.of(index)));
    Path path = ROOT.resolve(file);
    return title.isEmpty()
        ? backlinks.to(path)
        : backlinks.to(
            index.file(path).orElseThrow().outline().entries().stream()
                .filter(entry -> entry.title().equals(title))
                .findFirst()
                .orElseThrow());
  }

  private static LinkResolver resolver(LinkIndex index) {
    return new LinkResolver(index, List.of(ROOT), Path.of("/home/anna").toAbsolutePath());
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream().map(text -> file(text.getKey(), text.getValue())).toList());
  }

  private static FileIndex file(String name, String text) {
    return FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }
}
