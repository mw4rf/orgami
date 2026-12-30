package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.Resolution.External;
import orgami.engine.links.Resolution.Found;
import orgami.engine.links.Resolution.ToEntry;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.links.Resolution.ToPlace;
import orgami.engine.links.Resolution.Unresolved;
import orgami.engine.oracle.LinksDump;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** One rule per test; the cases named are in {@code oracle/cases/links}. */
class LinkResolverTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final Path A = ROOT.resolve("a.org");
  private static final Path B = ROOT.resolve("sub/b.org");

  /** Case {@code fuzzy/order.org} (V-04). */
  @Test
  void aTargetIsBeforeANameAndANameBeforeATitleWhereverTheyAre() {
    String title = "* Walk\n";
    String name = "#+NAME: walk\n| a |\n\n";
    String target = "Text <<walk>>\n";

    assertEquals("a.org:5 TARGET", in(title + name + target, "[[walk]]"));
    assertEquals("a.org:4 TARGET", in(name + target, "[[walk]]"));
    assertEquals("a.org:2 TARGET", in(title + target, "[[walk]]"));
    assertEquals("a.org:2 NAME", in(title + name, "[[walk]]"));
    assertEquals("a.org:1 ENTRY", in(title, "[[walk]]"));
    assertEquals("a.org:1 ENTRY", in(title + name + target, "[[*walk]]"));
  }

  /** Case {@code fuzzy/order.org}, "Only text". */
  @Test
  void textOfTheBodyIsNotFound() {
    assertEquals("NO_SUCH_TARGET", in("* Walk\nplain words\n", "[[plain words]]"));
  }

  /** Case {@code fuzzy/targets.org}. */
  @Test
  void theFirstTargetWinsWhateverItsLetterCaseAndBlanks() {
    assertEquals("a.org:1 TARGET", in("<<Two words>>\n<<two words>>\n", "[[two   WORDS]]"));
    assertEquals("NO_SUCH_TARGET", in("<<two words>>\n", "[[two]]"));
    assertEquals("NO_SUCH_TARGET", in("<<<radio>>>\n# <<radio>>\n=<<radio>>=\n", "[[radio]]"));
  }

  /** Case {@code fuzzy/names.org}. */
  @Test
  void aNameBelongsToTheElementDirectlyBelow() {
    assertEquals("a.org:1 NAME", in("#+name: x\n#+CAPTION: c\ntext\n", "[[X]]"));
    assertEquals("a.org:2 NAME", in("#+NAME: y\n#+NAME: x\ntext\n", "[[x]]"));
    assertEquals("NO_SUCH_TARGET", in("#+NAME: x\n#+NAME: y\ntext\n", "[[x]]"));
    for (String below :
        List.of("", "\ntext\n", "* A\n", "# a\n", "CLOCK: [2024-02-29 Thu 10:00]\n")) {
      assertEquals("NO_SUCH_TARGET", in("#+NAME: x\n" + below, "[[x]]"));
    }
    assertEquals("NO_SUCH_TARGET", in("#+NAME:\tx\ntext\n", "[[x]]"));
    assertEquals("NO_SUCH_TARGET", in("#+NAME:x\ntext\n", "[[x]]"));
  }

  /** Case {@code headings/headings.org}. */
  @Test
  void aTitleIsComparedWithoutWhatOrgAddsToIt() {
    String text = "* TODO [#A] Paint the [2/3] WALL [50%] :home:\n* COMMENT Swim\n";

    assertEquals("a.org:1 ENTRY", in(text, "[[*paint  the wall]]"));
    assertEquals("a.org:2 ENTRY", in(text, "[[*Swim]]"));
    assertEquals("NO_SUCH_HEADING", in(text, "[[*TODO Paint the wall]]"));
    assertEquals("NO_SUCH_HEADING", in(text, "[[*Paint the \\[2/3\\] wall]]"));
    assertEquals("NO_SUCH_HEADING", in(text, "[[*Paint]]"));
  }

  /** Case {@code headings/headings.org}, "Priority that is not first" and "Twice". */
  @Test
  void aLatePriorityIsPartOfTheTitleAndTheFirstTitleWins() {
    assertEquals("a.org:1 ENTRY", in("* Sand the [#B] floor\n", "[[*Sand the \\[#B\\] floor]]"));
    assertEquals("NO_SUCH_HEADING", in("* Sand the [#B] floor\n", "[[*Sand the floor]]"));
    assertEquals("a.org:2 ENTRY", in("* A\n** Run\n* Run\n", "[[*Run]]"));
  }

  /** Case {@code custom-ids/custom-ids.org}. */
  @Test
  void theFirstCustomIdentifierWinsWhateverItsLetterCase() {
    String text =
        ":PROPERTIES:\n:CUSTOM_ID: file\n:END:\n* A\n:PROPERTIES:\n:custom_id: x\n:END:\n"
            + "* X\n:PROPERTIES:\n:CUSTOM_ID: X\n:CUSTOM_ID+: more\n:CUSTOM_ID: y\n:END:\n";

    assertEquals("a.org:4 ENTRY", in(text, "[[#X]]"));
    assertEquals("a.org:8 ENTRY", in(text, "[[#y]]"));
    assertEquals("a.org:1 FILE", in(text, "[[#file]]"));
    assertEquals("NO_SUCH_CUSTOM_ID", in(text, "[[#more]]"));
    assertEquals("NO_SUCH_CUSTOM_ID", in(text, "[[#]]"));
  }

  /** Case {@code ids/a.org}; duplicates are a deviation. */
  @Test
  void anIdentifierIsLookedForInEveryFile() {
    Map<Path, String> texts =
        Map.of(
            A,
            "* A\n:PROPERTIES:\n:ID: a\n:END:\n* D\n:PROPERTIES:\n:ID: twice\n:END:\n",
            B,
            ":PROPERTIES:\n:ID: file\n:END:\n* B\n:PROPERTIES:\n:ID: bb\n:END:\n** C\n<<t>>\n"
                + "* D\n:PROPERTIES:\n:ID: twice\n:END:\n");

    assertEquals("a.org:1 ENTRY", resolve(texts, "[[id:a]]"));
    assertEquals("sub/b.org:4 ENTRY", resolve(texts, "[[id:bb][text]]"));
    assertEquals("sub/b.org:4 ENTRY", resolve(texts, "<id:bb>"));
    assertEquals("sub/b.org:4 ENTRY", resolve(texts, "id:bb"));
    assertEquals("sub/b.org:1 FILE", resolve(texts, "[[id:file]]"));
    assertEquals("a.org:1 ENTRY", resolve(texts, "[[id:A]]"), "in the file of the link");
    assertEquals("NO_SUCH_ID", resolve(texts, "[[id:BB]]"), "in another one");
    assertEquals("NO_SUCH_ID", resolve(texts, "[[id:]]"));
    assertEquals("DUPLICATE_ID", resolve(texts, "[[id:twice]]"));
    assertEquals("DUPLICATE_ID", resolve(texts, "[[id:twice::*C]]"));
  }

  /** Case {@code ids/a.org}, "Search below an entry" and "Search in a file". */
  @Test
  void theSearchAfterAnIdentifierStaysInTheEntry() {
    Map<Path, String> texts =
        Map.of(
            B,
            ":PROPERTIES:\n:ID: file\n:END:\n* B\n:PROPERTIES:\n:ID: bb\n:END:\n** C\n<<t>>\n"
                + "* D\n<<u>>\n");

    assertEquals("sub/b.org:8 ENTRY", resolve(texts, "[[id:bb::*C]]"));
    assertEquals("sub/b.org:4 ENTRY", resolve(texts, "[[id:bb::*B]]"));
    assertEquals("sub/b.org:9 TARGET", resolve(texts, "[[id:bb::t]]"));
    assertEquals("NO_SUCH_HEADING", resolve(texts, "[[id:bb::*D]]"));
    assertEquals("NO_SUCH_TARGET", resolve(texts, "[[id:bb::u]]"));
    assertEquals("sub/b.org:11 TARGET", resolve(texts, "[[id:file::u]]"));
    assertEquals("NO_SUCH_TARGET", resolve(texts, "[[id:file::3]]"), "no line number here");
  }

  /** Case {@code files/links.org}. */
  @Test
  void aPathIsRelativeToTheFileOfTheLink() {
    Map<Path, String> texts = Map.of(A, "* A\n", B, "text\n* B\n");

    for (String path :
        List.of(
            "[[file:sub/b.org]]",
            "[[./sub/b.org]]",
            "[[file:x/../sub/b.org]]",
            "[[~/org/sub/b.org]]",
            "[[file:/home/anna/org/sub/b.org]]",
            "[[file+emacs:sub/b.org]]",
            "[[file+sys:sub/b.org]]",
            "<file:sub/b.org>",
            "file:sub/b.org")) {
      assertEquals("sub/b.org:1 FILE", resolve(texts, path), path);
    }
    assertEquals("sub/b.org:2 ENTRY", resolve(texts, "[[file:sub/b.org::*B]]"));
    assertEquals("a.org:1 ENTRY", resolve(texts, "[[file:::*A]]"));
    assertEquals("a.org:1 FILE", resolve(texts, "[[file:]]"));
    assertEquals("NO_SUCH_TARGET", resolve(texts, "[[sub/b.org]]"));
  }

  /** Case {@code files/links.org}, "A line". */
  @Test
  void aNumberIsALineOfTheFile() {
    Map<Path, String> texts = Map.of(A, "a\n* A\nb\n", B, "last");

    assertEquals("a.org:1 LINE", resolve(texts, "[[file:a.org::0]]"));
    assertEquals("a.org:1 LINE", resolve(texts, "[[file:a.org::1]]"));
    assertEquals("a.org:3 LINE in 2", resolve(texts, "[[file:a.org::003]]"));
    assertEquals("a.org:4 LINE in 2", resolve(texts, "[[file:a.org::9]]"));
    assertEquals("a.org:4 LINE in 2", resolve(texts, "[[file:a.org::99999999999999999999]]"));
    assertEquals("sub/b.org:1 LINE", resolve(texts, "[[file:sub/b.org::7]]"));
  }

  /** The deviations of {@code files/links.org}: Emacs visits an empty buffer. */
  @Test
  void aPathThatIsNoFileOfTheWorkspaceIsGivenBack() {
    Map<Path, String> texts = Map.of(A, "");

    assertEquals("NOT_A_WORKSPACE_FILE a.pdf", resolve(texts, "[[file:a.pdf]]"));
    assertEquals("NOT_A_WORKSPACE_FILE c.org", resolve(texts, "[[file:c.org::*A]]"));
    assertEquals("OUTSIDE_WORKSPACE ../c.org", resolve(texts, "[[../c.org]]"));
    assertEquals("OUTSIDE_WORKSPACE ../../../etc/hosts", resolve(texts, "[[/etc/hosts]]"));
    assertEquals("OUTSIDE_WORKSPACE ..", resolve(texts, "[[~]]"));
    assertEquals("NOT_A_WORKSPACE_FILE", resolve(texts, "[[file:~bob/a.org]]"));
    assertEquals("NOT_A_WORKSPACE_FILE", resolve(texts, "[[file:a\0b]]"));
  }

  /** Cases {@code files/links.org} and {@code ids/a.org}, the deviations of the search. */
  @Test
  void someSearchesAreNotSupported() {
    for (String link :
        List.of("[[file:a.org::/A/]]", "[[file:a.org::(a)]]", "[[(a)]]", "[[file:a.org::]]")) {
      assertEquals("UNSUPPORTED_SEARCH", in("* A\n", link), link);
    }
  }

  @Test
  void otherTypesAreExternal() {
    assertEquals("https //a.example/b", in("", "[[HTTPS://a.example/b][text]]"));
    assertEquals("mailto a@b.example", in("", "<mailto:a@b.example>"));
  }

  /** The text of an editor may be ahead of the index. */
  @Test
  void theLinkMayBeInATextThatIsNotIndexed() {
    LinkResolver resolver = resolver(Map.of(A, "* A\n"));
    SourceText edited = SourceText.of("new text [[*A]] [[*New]] [[file:a.org]]\n* New\n* A\n");
    List<Link> links = links(edited);

    assertEquals("a.org:1 ENTRY", show(resolver, resolver.resolve(A, edited, links.get(0))));
    assertEquals("NO_SUCH_HEADING", show(resolver, resolver.resolve(A, edited, links.get(1))));
    Path created = ROOT.resolve("new.org");
    assertEquals(
        "NO_SUCH_HEADING", show(resolver, resolver.resolve(created, edited, links.get(0))));
    assertEquals("a.org:1 FILE", show(resolver, resolver.resolve(created, edited, links.get(2))));
  }

  /** What a text that is not saved leads to is what it leads to once it is. */
  @Test
  void theTextOfAnEditorCanStandForTheFile() {
    LinkResolver before = resolver(Map.of(A, "* A\n", B, "[[file:../a.org::*New]]\n"));
    String text =
        "#+LINK: b file:sub/b.org\n[[*A]] [[*New]] [[b:]] [[id:n]]\n* New\n:PROPERTIES:\n:ID: n\n:END:\n* A\n";
    OrgFile file = Files.file(A.toString(), "", text);
    SourceText edited = file.document().source();
    LinkResolver now = before.with(file);

    List<String> answers =
        links(edited).stream().map(link -> show(now, now.resolve(A, edited, link))).toList();

    assertEquals(
        // The line of the definition has a link of its own.
        List.of(
            "sub/b.org:1 FILE",
            "a.org:7 ENTRY",
            "a.org:3 ENTRY",
            "sub/b.org:1 FILE",
            "a.org:3 ENTRY"),
        answers);
    LinkResolver saved = resolver(Map.of(A, text, B, "[[file:../a.org::*New]]\n"));
    assertEquals(
        links(edited).stream().map(link -> show(saved, saved.resolve(A, edited, link))).toList(),
        answers);
    // The one before is what it was.
    assertEquals("NO_SUCH_HEADING", show(before, "[[*New]]"));
  }

  /** The abbreviations are those of the file that has the link (oracle links/abbreviations). */
  @Test
  void anAbbreviationLeadsWhereItsFileSays() {
    Map<Path, String> texts =
        Map.of(
            A, "#+LINK: b file:sub/b.org::*\n#+LINK: web https://a.example/%h/%h\n", B, "* Oak\n");

    assertEquals("sub/b.org:1 ENTRY", resolve(texts, "[[b:Oak][text]]"));
    assertEquals("https //a.example/a%20%C3%A9/%h", resolve(texts, "[[web:a é]]"));
    assertEquals("news x", resolve(texts, "[[news:x]]"));
    LinkResolver resolver = resolver(texts);
    SourceText source = SourceText.of("[[b:Oak]]");
    assertEquals(
        "NO_SUCH_TARGET", show(resolver, resolver.resolve(B, source, links(source).getFirst())));
    assertEquals("UNSUPPORTED_SEARCH", resolve(Map.of(A, "#+LINK: none %s\n"), "[[none:]]"));
    assertEquals(
        "COMPUTED_ABBREVIATION", resolve(Map.of(A, "#+LINK: f %(getenv)\n"), "[[f:HOME]]"));
  }

  @Test
  void anAbbreviationMakesABacklink() {
    LinkResolver resolver =
        resolver(Map.of(A, "#+LINK: b file:sub/b.org::*\n* One\n[[b:Oak]]\n", B, "* Oak\n"));
    EntryInfo oak = index(resolver).file(B).orElseThrow().outline().entries().getFirst();

    assertEquals(1, Backlinks.of(resolver).to(oak).size());
  }

  @Test
  void aNameThatDiffersByCapitalsOrByTheFormOfItsAccentsIsTaken() {
    Path composed = ROOT.resolve("Caf\u00e9.org");
    Path decomposed = ROOT.resolve("Cafe\u0301.org");
    for (String link :
        List.of("[[file:Caf\u00e9.org]]", "[[file:cafe\u0301.org]]", "[[file:CAF\u00c9.ORG]]")) {
      for (Path file : List.of(composed, decomposed)) {
        LinkResolver resolver = resolver(Map.of(A, "", file, "* Oak\n"));
        SourceText source = SourceText.of(link);
        Link parsed = links(source).getFirst();

        assertEquals(new Resolution.ToFile(file), resolver.resolve(A, source, parsed));
        boolean same = link.equals("[[file:" + file.getFileName() + "]]");
        assertEquals(
            same ? Optional.empty() : Optional.of(file), resolver.otherName(A, source, parsed));
      }
    }
    // Without its accent it is another name.
    assertEquals(
        "NOT_A_WORKSPACE_FILE cafe.org", resolve(Map.of(A, "", composed, ""), "[[file:cafe.org]]"));
  }

  @Test
  void ofSeveralNamesThatAreAlikeNoneIsTaken() {
    // On Windows the two paths are equal, but the index still tells the names apart.
    LinkResolver resolver =
        resolver(
            LinkIndex.of(
                WorkspaceIndex.of(
                    Stream.of("a.org", "Oak.org", "OAK.org")
                        .map(name ->
                            FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", "* 1\n")))
                        .toList())));

    assertEquals("SEVERAL_FILES_ALIKE oak.org", show(resolver, "[[file:oak.org::*1]]"));
    assertEquals("Oak.org:1 FILE", show(resolver, "[[file:Oak.org]]"));
    assertEquals("OAK.org:1 FILE", show(resolver, "[[file:OAK.org]]"));
    SourceText source = SourceText.of("[[file:oak.org]]");
    assertEquals(Optional.empty(), resolver.otherName(A, source, links(source).getFirst()));
  }

  @Test
  void aLinkOfAnUnknownFileIsRefused() {
    FoundLink link =
        FoundLink.all(index(Map.of(A, "[[a]]")).files().iterator().next().outline()).getFirst();

    assertThrows(IllegalArgumentException.class, () -> resolver(Map.of(B, "")).resolve(link));
  }

  /** Lines that end in CR LF have no other targets. */
  @Test
  void lineEndingsDoNotMatter() {
    String text =
        "* Walk [1/2]\n:PROPERTIES:\n:CUSTOM_ID: x\n:END:\n#+NAME: n\n<<two\nwords>> <<t>>\n";
    String windows = text.replace("\n", "\r\n");

    for (String link : List.of("[[*Walk]]", "[[#x]]", "[[n]]", "[[t]]")) {
      assertEquals(in(text, link), in(windows, link), link);
      assertFalse(in(text, link).startsWith("NO_SUCH"), link);
    }
  }

  /** Only what changed is read again, and the answers are those of an index made at once. */
  @Test
  void anUpdateSharesTheFilesThatDidNotChange() {
    WorkspaceIndex before = index(Map.of(A, "* A\n", B, "* B\n"));
    LinkIndex links = LinkIndex.of(before);
    LinkIndex after =
        links.update(before.with(FileIndex.of(Files.file(A.toString(), "", "* C\n"))));

    assertSame(links.targets(B).orElseThrow(), after.targets(B).orElseThrow());
    assertEquals("a.org:1 ENTRY", show(resolver(after), "[[*C]]"));
    assertEquals("NO_SUCH_HEADING", show(resolver(after), "[[*A]]"));
    assertEquals("a.org:1 ENTRY", show(resolver(links), "[[*A]]"));
    LinkIndex without = after.update(after.workspace().without(B));
    assertEquals("NOT_A_WORKSPACE_FILE sub/b.org", show(resolver(without), "[[file:sub/b.org]]"));
  }

  /** What a list of the links to an entry needs (M8-T06). */
  @Test
  void everyLinkOfTheWorkspaceSaysWhichEntryItLeadsTo() {
    LinkResolver resolver =
        resolver(
            Map.of(
                A, "[[id:bb]]\n* A\n[[file:sub/b.org::*B]] and [[file:sub/b.org::t]] [[*A]]\n",
                B, "* B\n:PROPERTIES:\n:ID: bb\n:END:\n<<t>>\n- term id:bb :: x\n| [[t]] |\n"));

    Map<String, Integer> counts = new TreeMap<>();
    for (FileIndex file : index(resolver).files()) {
      for (FoundLink link : FoundLink.all(file.outline())) {
        if (resolver.resolve(link) instanceof Found found) {
          String title = found.entry().map(EntryInfo::title).orElse("");
          counts.merge(link.entry().map(EntryInfo::title).orElse("-") + title, 1, Integer::sum);
        }
      }
    }
    assertEquals(Map.of("-B", 1, "AB", 2, "AA", 1, "BB", 2), counts);
  }

  /** The demo file; case {@code demo.links} shows that Emacs finds none of them either. */
  @Test
  void theLinksOfTheDemo() {
    LinksDump demo = LinksDump.demo();
    LinkIndex index = LinkIndex.of(demo.index());
    LinkResolver resolver = new LinkResolver(index, List.of(demo.root()), LinksDump.HOME);
    Map<String, Integer> counts = new TreeMap<>();
    for (FileIndex file : index.workspace().files()) {
      for (FoundLink link : FoundLink.all(file.outline())) {
        String outcome =
            switch (resolver.resolve(link)) {
              case Unresolved unresolved -> unresolved.reason().toString();
              case External _ -> "EXTERNAL";
              case Found _ -> "FOUND";
            };
        counts.merge(outcome, 1, Integer::sum);
      }
    }

    assertEquals(
        Map.of("EXTERNAL", 2, "NO_SUCH_ID", 1, "NO_SUCH_TARGET", 1, "OUTSIDE_WORKSPACE", 3),
        counts);
  }

  /** File content never reaches a log (plan/TESTING.md §7). */
  @Test
  void descriptionsHoldNoText() {
    LinkResolver resolver = resolver(Map.of(A, "* Secret\n<<secret>>\n"));
    for (String link :
        List.of("[[*Secret]]", "[[secret]]", "[[https://secret.example]]", "[[*x]]")) {
      SourceText text = SourceText.of(link);
      Resolution resolution = resolver.resolve(A, text, links(text).getFirst());
      assertFalse(resolution.toString().toLowerCase(Locale.ROOT).contains("secret"));
    }
  }

  private static WorkspaceIndex index(LinkResolver resolver) {
    return resolver.index().workspace();
  }

  private static String in(String text, String link) {
    return resolve(Map.of(A, text), link);
  }

  /** Resolves a link that stands in the file {@link #A}. */
  private static String resolve(Map<Path, String> texts, String link) {
    return show(resolver(texts), link);
  }

  private static String show(LinkResolver resolver, String link) {
    SourceText source = SourceText.of(link);
    return show(resolver, resolver.resolve(A, source, links(source).getFirst()));
  }

  private static List<Link> links(SourceText source) {
    return InlineParser.all(source, new Span(0, source.length())).stream()
        .filter(Link.class::isInstance)
        .map(Link.class::cast)
        .toList();
  }

  private static LinkResolver resolver(Map<Path, String> texts) {
    return resolver(LinkIndex.of(index(texts)));
  }

  private static LinkResolver resolver(LinkIndex index) {
    return new LinkResolver(index, List.of(ROOT), Path.of("/home/anna").toAbsolutePath());
  }

  private static WorkspaceIndex index(Map<Path, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream()
            .map(file -> FileIndex.of(Files.file(file.getKey().toString(), "", file.getValue())))
            .toList());
  }

  /** Writes a resolution in short, with the line from 1. */
  private static String show(LinkResolver resolver, Resolution resolution) {
    return switch (resolution) {
      case External external -> external.type() + " " + external.path();
      case ToFile file -> name(file.file()) + ":1 FILE";
      case ToEntry entry -> name(entry.file()) + ":" + (entry.target().line() + 1) + " ENTRY";
      case ToPlace place ->
          name(place.file())
              + ":"
              + line(resolver, place)
              + " "
              + place.kind()
              + (place.kind() == ToPlace.Kind.LINE
                  ? place.entry().map(entry -> " in " + (entry.line() + 1)).orElse("")
                  : "");
      case Unresolved unresolved ->
          unresolved.reason() + unresolved.path().map(path -> " " + name(path)).orElse("");
    };
  }

  private static String name(Path file) {
    return WrittenPath.of(ROOT.relativize(file));
  }

  private static int line(LinkResolver resolver, ToPlace place) {
    FileIndex file = index(resolver).file(place.file()).orElseThrow();
    return file.outline().file().document().source().positionAt(place.offset()).line() + 1;
  }
}
