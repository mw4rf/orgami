package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.Resolution.External;
import orgami.engine.links.Resolution.ToEntry;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.links.Resolution.ToPlace;
import orgami.engine.links.Resolution.Unresolved;
import orgami.engine.oracle.LinksDump;
import orgami.engine.oracle.LinksDump.Followed;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;

/** Each link leads where it leads in Emacs: every link of every dump of links. */
class LinksDumpTest {
  /** What orgami answers where it does not do what Emacs does, by workspace and link. */
  private static final Map<String, String> DEVIATIONS = deviations();

  private static Map<String, String> deviations() {
    Map<String, String> all = new TreeMap<>();
    // Several entries have the identifier: Emacs takes the first one of the file it read first.
    all.put("ids a.org 9:53 id twice-in-b", "unresolved: DUPLICATE_ID");
    all.put("ids a.org 9:71 id twice-in-a-b", "unresolved: DUPLICATE_ID");
    all.put("ids a.org 9:91 id twice-in-b-c", "unresolved: DUPLICATE_ID");
    all.put("ids a.org 10:33 id cased", "unresolved: DUPLICATE_ID");
    all.put("ids a.org 10:46 id CASED", "unresolved: DUPLICATE_ID");
    all.put("ids sub/c.org 11:15 id cased", "unresolved: DUPLICATE_ID");
    all.put("ids sub/c.org 11:28 id CASED", "unresolved: DUPLICATE_ID");
    // Emacs does nothing at all for this type in capitals.
    all.put("ids a.org 21:11 ID there", "opens: b.org 4:1 headline There");
    // Emacs shows a sparse tree, or finds the line of code.
    all.put("ids a.org 13:52 id file-b::/Sib/", "unresolved: UNSUPPORTED_SEARCH");
    all.put("files links.org 12:23 file other.org::/Al.ha/", "unresolved: UNSUPPORTED_SEARCH");
    all.put("files links.org 13:22 file other.org::(here)", "unresolved: UNSUPPORTED_SEARCH");
    // Emacs gives the file to the system and forgets the search.
    all.put("files links.org 16:44 file+sys other.org", "opens: other.org 1:1");
    all.put(
        "files links.org 16:67 file+sys other.org::*Alpha", "opens: other.org 2:1 headline Alpha");
    // Emacs visits a file that does not exist, a directory, or a file outside the workspace.
    String notAFile = "unresolved: NOT_A_WORKSPACE_FILE ";
    all.put("files links.org 18:10 file missing.org", notAFile + "missing.org");
    all.put("files links.org 18:31 file missing.org::*Alpha", notAFile + "missing.org");
    all.put("files links.org 18:60 file nowhere/missing.org", notAFile + "nowhere/missing.org");
    all.put("files links.org 18:89 file missing.pdf", notAFile + "missing.pdf");
    all.put("files links.org 19:10 file outside/beyond.org", notAFile + "outside/beyond.org");
    all.put(
        "files links.org 19:38 file outside/beyond.org::*Beyond", notAFile + "outside/beyond.org");
    all.put("files links.org 20:14 file sub", notAFile + "sub");
    all.put("files links.org 20:27 file sub/", notAFile + "sub");
    String outside = "unresolved: OUTSIDE_WORKSPACE ";
    all.put("files sub/deep.org 3:22 file ../../../missing.org", outside + "../../missing.org");
    all.put("demo demo.org 650:1 file", outside + "another");
    all.put("demo demo.org 936:1 file", outside + "another");
    all.put("demo demo.org 979:1 file", outside + "another");
    // Emacs refuses these functions with a warning, and looks for the text of the link then.
    String computed = "unresolved: COMPUTED_ABBREVIATION";
    all.put("abbreviations a.org 38:11 fuzzy computed:ALPHA", computed);
    all.put("abbreviations a.org 38:30 fuzzy unsafe:HOME", computed);
    // A file that does not exist, again. On Windows none can, so that there is no path to give.
    all.put(
        "abbreviations a.org 40:59 file ./b.org:*Alpha",
        Files.canBeNamed("b.org:*Alpha") ? notAFile + "b.org:*Alpha" : notAFile.strip());
    return all;
  }

  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.LinksDump#all")
  void linksLeadWhereTheyDoInEmacs(LinksDump dump) {
    LinkIndex index = LinkIndex.of(dump.index());
    LinkResolver resolver = new LinkResolver(index, List.of(dump.root()), LinksDump.HOME);
    Map<String, FoundLink> links = links(dump, index.workspace());

    List<String> expected = new ArrayList<>();
    List<String> actual = new ArrayList<>();
    for (Followed followed : followed(dump)) {
      Resolution resolution = resolver.resolve(links.get(followed.file() + " " + followed.place()));
      String answer = line(dump, index.workspace(), resolution);
      String deviation = DEVIATIONS.get(dump.name() + " " + followed.key());
      boolean same = agrees(followed, resolution, answer);
      if (deviation == null) {
        expected.add(followed.key() + " -> " + followed.outcome());
        actual.add(followed.key() + " -> " + (same ? followed.outcome() : answer));
      } else {
        assertEquals(deviation, answer, followed.key());
        assertTrue(!same, followed.key() + " does not differ any more");
      }
    }
    assertEquals(String.join("\n", expected), String.join("\n", actual));
  }

  /** The links are those that Emacs finds, but for the occurrences of a radio target. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.LinksDump#all")
  void theLinksOfAFileAreThoseOfEmacs(LinksDump dump) {
    List<String> places =
        followed(dump).stream().map(link -> link.file() + " " + link.place()).toList();

    List<String> found = new ArrayList<>(links(dump, dump.index()).keySet());
    if (dump.name().equals("mentions")) {
      // orgami also sees those that are in formulas, in code and in the other places that its
      // reader
      // does not know. That of the mentions leaves them out: MentionsDumpTest.
      assertTrue(found.retainAll(places));
    }
    assertEquals(places, found);
  }

  /** So that a change of the reader cannot make the comparison empty. */
  @Test
  void theDumpsHaveLinksOfEveryOutcome() {
    Set<String> outcomes = new HashSet<>();
    Set<String> keys = new HashSet<>();
    for (LinksDump dump : LinksDump.all()) {
      for (Followed link : dump.links()) {
        keys.add(dump.name() + " " + link.key());
        outcomes.add(link.outcome().substring(0, link.outcome().indexOf(':')));
      }
    }

    assertEquals(Set.of("opens", "fails", "system", "external"), outcomes);
    assertTrue(keys.size() > 200, "links: " + keys.size());
    assertTrue(keys.containsAll(DEVIATIONS.keySet()), "a deviation names no link");
  }

  /** Emacs proposes to create a heading exactly where a title or a target is missing. */
  @Test
  void onlyAMissingHeadingOrTargetIsProposed() {
    for (LinksDump dump : LinksDump.all()) {
      for (Followed link : dump.links()) {
        assertEquals(
            link.outcome().startsWith("fails: No match for fuzzy expression"),
            link.asks(),
            link.key());
      }
    }
  }

  private static List<Followed> followed(LinksDump dump) {
    return dump.links().stream().filter(link -> !link.type().equals("radio")).toList();
  }

  private static Map<String, FoundLink> links(LinksDump dump, WorkspaceIndex index) {
    Map<String, FoundLink> links = new LinkedHashMap<>();
    for (String file : dump.files()) {
      Path path = dump.root().resolve(file);
      for (FoundLink link : FoundLink.all(index.file(path).orElseThrow().outline())) {
        links.put(file + " " + place(index, path, link.link().span().start()), link);
      }
    }
    return links;
  }

  /** Whether an answer says the same as Emacs. What is at a line or in a file adds nothing. */
  private static boolean agrees(Followed followed, Resolution resolution, String answer) {
    String outcome = followed.outcome();
    return switch (resolution) {
      case External(String type, String path) ->
          outcome.equals("external: yes")
              && type.equals(followed.type())
              // The dump of the demo has no text.
              && (followed.path().isEmpty() || path.equals(followed.path()));
      case ToEntry _ -> outcome.equals(answer);
      case ToPlace place when place.kind() != ToPlace.Kind.LINE -> outcome.equals(answer);
      case ToPlace _ -> outcome.startsWith(answer + " ");
      case ToFile _ ->
          outcome.startsWith(answer + " ")
              || outcome.equals("opens: " + followed.file() + " unmoved")
                  && answer.equals("opens: " + followed.file() + " 1:1");
      case Unresolved unresolved ->
          switch (unresolved.reason()) {
            case NO_SUCH_ID -> outcome.startsWith("fails: Cannot find entry with ID");
            case NO_SUCH_CUSTOM_ID -> outcome.startsWith("fails: No match for custom ID: ");
            case NO_SUCH_HEADING -> outcome.startsWith("fails: No match for fuzzy expression: *");
            case NO_SUCH_TARGET ->
                outcome.startsWith("fails: No match for fuzzy expression")
                    && !outcome.contains("expression: *");
            case UNSUPPORTED_SEARCH ->
                outcome.equals("fails: Invalid search string \"\"")
                    || outcome.startsWith("fails: No match for coderef: ");
            case DUPLICATE_ID,
                OUTSIDE_WORKSPACE,
                NOT_A_WORKSPACE_FILE,
                SEVERAL_FILES_ALIKE,
                COMPUTED_ABBREVIATION ->
                false;
          };
    };
  }

  /** Writes an answer as the dump does. */
  private static String line(LinksDump dump, WorkspaceIndex index, Resolution resolution) {
    return switch (resolution) {
      case External(String type, String path) -> "external: " + type + " " + path;
      case ToFile file -> "opens: " + name(dump, file.file()) + " 1:1";
      case ToEntry entry ->
          ("opens: " + opened(dump, index, entry) + " headline " + entry.target().title());
      case ToPlace place ->
          "opens: "
              + opened(dump, index, place)
              + switch (place.kind()) {
                case LINE -> "";
                case TARGET -> " target " + text(index, place).replaceAll("^<<|>>$", "");
                case NAME ->
                    " name " + text(index, place).replaceAll("(?i)^\\s*#\\+name: +|\\s+$", "");
              };
      case Unresolved unresolved ->
          "unresolved: "
              + unresolved.reason()
              + unresolved.path().map(path -> " " + name(dump, path)).orElse("");
    };
  }

  private static String opened(LinksDump dump, WorkspaceIndex index, Resolution.Found found) {
    return name(dump, found.file()) + " " + place(index, found.file(), found.offset());
  }

  private static String text(WorkspaceIndex index, ToPlace place) {
    return source(index, place.file()).text(place.span());
  }

  private static String name(LinksDump dump, Path file) {
    boolean another = dump.name().equals("demo") && !file.startsWith(dump.root());
    return another ? "another" : WrittenPath.of(dump.root().relativize(file));
  }

  /** Returns a line and a column as Emacs counts them: from 1, in code points. */
  private static String place(WorkspaceIndex index, Path file, int offset) {
    SourceText source = source(index, file);
    TextPosition position = source.positionAt(offset);
    String before = source.text(new Span(offset - position.column(), offset));
    return (position.line() + 1) + ":" + (before.codePointCount(0, before.length()) + 1);
  }

  private static SourceText source(WorkspaceIndex index, Path file) {
    return index.file(file).orElseThrow().outline().file().document().source();
  }
}
