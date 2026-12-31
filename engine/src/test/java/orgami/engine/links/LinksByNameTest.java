package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.LinkMap.Edge;
import orgami.engine.links.LinkResolver.NoteName;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.links.Resolution.Unresolved;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** Links of two brackets with only a name, which lead to the note of that name. */
class LinksByNameTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final String BEDS = "#+title: Plan of the beds\n\n* Peas\n";

  @Test
  void aNameLeadsToTheNoteWithThisTitleOrThisFileName() {
    Map<String, String> texts =
        Map.of("a.org", "text\n", "notes/beds.org", BEDS, "notes/Tool shed.org", "* Rake\n");
    assertEquals("notes/beds.org", lead(texts, "[[Plan of the beds]]"));
    assertEquals("notes/beds.org", lead(texts, "[[plan  OF the\n  beds]]"));
    assertEquals("notes/beds.org", lead(texts, "[[Plan of the beds][the plan]]"));
    assertEquals("notes/beds.org", lead(texts, "[[Beds]]"));
    assertEquals("notes/Tool shed.org", lead(texts, "[[tool shed]]"));
  }

  @Test
  void accentsMatterButNotHowTheyAreComposed() {
    Map<String, String> texts =
        Map.of("a.org", "text\n", "notes/x.org", "#+title: E\u0301te\u0301\n");
    assertEquals("notes/x.org", lead(texts, "[[\u00e9t\u00e9]]"));
    assertEquals("NO_SUCH_TARGET", lead(texts, "[[ete]]"));
  }

  /** The rule of Org: what the file itself has wins, as long as it has it. */
  @Test
  void whatTheFileOfTheLinkHasWins() {
    for (String own :
        List.of(
            "* Plan of the beds\n", "<<plan of the beds>>\n", "#+name: Plan of the beds\nx\n")) {
      Map<String, String> texts = Map.of("a.org", own, "notes/beds.org", BEDS);
      assertEquals("a.org", lead(texts, "[[Plan of the beds]]"));
      assertEquals(Optional.empty(), name(texts, "a.org", "[[Plan of the beds]]"));
    }
  }

  @Test
  void aNameThatNothingHasLeadsNowhereAndIsTold() {
    Map<String, String> texts = Map.of("a.org", "text\n", "notes/beds.org", BEDS);
    assertEquals("NO_SUCH_TARGET", lead(texts, "[[Seed list]]"));
    NoteName found = name(texts, "a.org", "[[Seed\n  list]]").orElseThrow();
    assertEquals("Seed list", found.name());
    assertEquals(List.of(), found.notes());
    assertFalse(found.toString().contains("eed"));
  }

  @Test
  void onlyNotesHaveANameForOtherFiles() {
    assertEquals(
        "NO_SUCH_TARGET",
        lead(Map.of("a.org", "text\n", "tasks/beds.org", BEDS), "[[Plan of the beds]]"));
  }

  @Test
  void otherLinksAreWhatTheyWere() {
    Map<String, String> texts = Map.of("a.org", "text\n", "notes/beds.org", BEDS);
    assertEquals("NO_SUCH_HEADING", lead(texts, "[[*Plan of the beds]]"));
    assertEquals("NO_SUCH_CUSTOM_ID", lead(texts, "[[#beds]]"));
    assertEquals("NO_SUCH_ID", lead(texts, "[[id:beds]]"));
    assertEquals("NOT_A_WORKSPACE_FILE", lead(texts, "[[file:beds.org]]"));
    assertEquals("NO_SUCH_TARGET", lead(texts, "[[file:notes/beds.org::Beds]]"));
    assertEquals("UNSUPPORTED_SEARCH", lead(texts, "[[(beds)]]"));
    for (String link :
        List.of("[[*Seeds]]", "[[id:x]]", "[[file:x.org]]", "[[https://a.example]]")) {
      assertEquals(Optional.empty(), name(texts, "a.org", link), link);
    }
  }

  @Test
  void ofSeveralNotesTheOneInTheFolderOfTheLinkIsMeantThenTheFirstByPath() {
    Map<String, String> texts =
        Map.of(
            "a.org", "text\n",
            "notes/a/beds.org", BEDS,
            "notes/b/other.org", BEDS,
            "notes/b/text.org", "text\n",
            "notes/c/one.org", BEDS,
            "notes/c/two.org", BEDS);
    NoteName far = name(texts, "a.org", "[[Plan of the beds]]").orElseThrow();
    assertEquals("notes/a/beds.org", path(far.notes().getFirst()));
    assertEquals(4, far.notes().size());
    assertFalse(far.isCertain());

    NoteName near = name(texts, "notes/b/text.org", "[[Plan of the beds]]").orElseThrow();
    assertEquals("notes/b/other.org", path(near.notes().getFirst()));
    assertEquals(4, near.notes().size());
    assertTrue(near.isCertain());

    NoteName two = name(texts, "notes/c/two.org", "[[Plan of the beds]]").orElseThrow();
    assertEquals("notes/c/one.org", path(two.notes().getFirst()));
    assertFalse(two.isCertain());
  }

  @Test
  void suchALinkCountsForItsNoteAndOnTheMap() {
    WorkspaceIndex index =
        index(Map.of("a.org", "* Work\nSee [[Plan of the beds]].\n", "notes/beds.org", BEDS));
    Backlinks backlinks = Backlinks.of(resolver(index));
    var links = backlinks.to(ROOT.resolve("notes/beds.org"));
    assertEquals(1, links.size());
    assertEquals("Work", links.getFirst().link().entry().orElseThrow().title());
    assertEquals(List.of(new Edge(0, 1, 1)), LinkMap.of(index, backlinks).edges());
  }

  /** Where the link leads follows the notes: the file of the link is not read again. */
  @Test
  void aNoteThatIsMadeOrRenamedIsFoundAtOnce() {
    WorkspaceIndex before = index(Map.of("a.org", "[[Plan of the beds]]\n"));
    LinkIndex links = LinkIndex.of(before);
    Backlinks none = Backlinks.of(resolver(links));
    Path note = ROOT.resolve("notes/beds.org");
    assertEquals(List.of(), none.to(note));
    LinkIndex made = links.update(before.with(file("notes/beds.org", BEDS)));
    Backlinks one = none.update(resolver(made));
    assertEquals(1, one.to(note).size());
    LinkIndex renamed =
        made.update(made.workspace().with(file("notes/beds.org", "#+title: Peas\n")));
    assertEquals(List.of(), one.update(resolver(renamed)).to(note));
  }

  @Test
  void aNameThatIsALinkIsNoMention() {
    WorkspaceIndex index =
        index(
            Map.of(
                "a.org", "[[Plan of the beds]]\nThe plan of the beds.\n", "notes/beds.org", BEDS));
    FileOutline note = index.file(ROOT.resolve("notes/beds.org")).orElseThrow().outline();
    Mentions mentions = Mentions.of(index, note, 10, () -> false);
    assertEquals(1, mentions.total());
    assertEquals(25, mentions.first().getFirst().words().start());
  }

  // --- Helpers ---------------------------------------------------------------

  private static String lead(Map<String, String> texts, String link) {
    SourceText source = SourceText.of(link);
    return switch (resolver(index(texts)).resolve(ROOT.resolve("a.org"), source, link(source))) {
      case Unresolved unresolved -> unresolved.reason().name();
      case ToFile(Path file) -> path(file);
      case Resolution.Found found -> path(found.file());
      case Resolution.External external -> external.type();
    };
  }

  private static Optional<NoteName> name(Map<String, String> texts, String from, String link) {
    SourceText source = SourceText.of(link);
    return resolver(index(texts)).noteName(ROOT.resolve(from), source, link(source));
  }

  private static Link link(SourceText source) {
    return assertInstanceOf(
        Link.class, InlineParser.parse(source, new Span(0, source.length())).getFirst());
  }

  private static String path(Path file) {
    return WrittenPath.of(ROOT.relativize(file));
  }

  private static FileIndex file(String name, String text) {
    return FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream().map(one -> file(one.getKey(), one.getValue())).toList());
  }

  private static LinkResolver resolver(WorkspaceIndex index) {
    return resolver(LinkIndex.of(index));
  }

  private static LinkResolver resolver(LinkIndex index) {
    return new LinkResolver(
        index, List.of(ROOT), ROOT.getParent(), file -> file.startsWith(ROOT.resolve("notes")));
  }
}
