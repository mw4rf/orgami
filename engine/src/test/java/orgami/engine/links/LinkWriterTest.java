package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.LinkWriter.Written;
import orgami.engine.links.LinkWriter.Written.AfterIdentifier;
import orgami.engine.links.LinkWriter.Written.Impossible;
import orgami.engine.links.LinkWriter.Written.Ready;
import orgami.engine.links.Resolution.Found;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.LinkPreferences.FilePaths;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

class LinkWriterTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final String ID = "11111111-1111-4111-8111-000000000001";
  private static final Preferences BY_PLACE = Files.preferences("ids.link_with_id = false");
  private static final Preferences BY_WHOLE_PATH =
      Files.preferences("ids.link_with_id = false\nlinks.file_paths = \"absolute\"");
  private static final Preferences BY_ID = Files.preferences("ids.link_with_id = true");

  /** Oracle link-insert-*, but for the last ones. */
  @Test
  void theTextOfALink() {
    assertEquals("[[file:sub/b.org::*Walk][the walk]]", text("file:sub/b.org::*Walk", "the walk"));
    assertEquals("[[id:x]]", text("id:x", ""));
    assertEquals(
        "[[file:b.org::*Read \\[draft\\] 1][see [a] and [[b]\u200B]\u200B]]",
        text("file:b.org::*Read [draft] 1", "  see [a] and [[b]] "));
    assertEquals("[[*a\\b \\\\\\[c\\\\\\] d\\\\][x]]", text("*a\\b \\[c\\] d\\", "x"));

    assertEquals("[[x][]\u200B]\u200B]\u200B]]", text("x", "]]]"), "Emacs breaks this one");
    assertEquals("[[x][a b]]", text("x", "a \r\n\t b\n"));
    assertEquals("[[x]]", text("x", " \n"));
    assertThrows(IllegalArgumentException.class, () -> text(" ", "x"));
    assertThrows(IllegalArgumentException.class, () -> text("a\nb", "x"));
  }

  private static String text(String target, String description) {
    return LinkWriter.text(target, description);
  }

  /** With the mark of a search. Windows has no such name. */
  private static final String WITH_COLONS = "d::e.org";

  private static final Map<String, String> TEXTS =
      Map.of(
          "a.org",
          "* TODO Walk [1/2]  the   dog :x:\n* walk the dog\n* walk the dog\n:PROPERTIES:\n"
              + ":ID: second\n:END:\n* Has custom\n:PROPERTIES:\n:CUSTOM_ID: c\n:END:\n*  \n"
              + "* See [[id:second][it]] and [[file:x]]\n",
          "sub/b.org",
          ":PROPERTIES:\n:ID: file-b\n:END:\n* Swim\n:PROPERTIES:\n:ID: swim\n:END:\n",
          "~c.org",
          "* Run\n",
          WITH_COLONS,
          "* Fly\n");

  @Test
  void linksByPlace() {
    assertEquals(new Ready("[[*Walk the dog][x]]"), entry(BY_PLACE, "a.org", "a.org", 0, "x"));
    assertEquals(new Impossible(), entry(BY_PLACE, "a.org", "a.org", 1, "x"));
    assertEquals(new Ready("[[id:second]]"), entry(BY_PLACE, "a.org", "a.org", 2, ""));
    assertEquals(new Ready("[[#c]]"), entry(BY_PLACE, "a.org", "a.org", 3, ""));
    assertEquals(new Impossible(), entry(BY_PLACE, "a.org", "a.org", 4, "x"));
    assertEquals(
        new Ready("[[file:../a.org::*Walk the dog]]"),
        entry(BY_PLACE, "sub/b.org", "a.org", 0, ""));
    assertEquals(
        new Ready("[[file:sub/b.org::*Swim]]"), entry(BY_PLACE, "a.org", "sub/b.org", 0, ""));
    assertEquals(new Ready("[[file:./~c.org::*Run]]"), entry(BY_PLACE, "a.org", "~c.org", 0, ""));

    assertEquals(new Ready("[[file:sub/b.org][b]]"), file(BY_PLACE, "a.org", "sub/b.org", "b"));
    assertEquals(new Ready("[[file:a.org]]"), file(BY_PLACE, "a.org", "a.org", ""));
    assertEquals(new Impossible(), file(BY_PLACE, "a.org", "missing.org", ""));
    if (Files.canBeNamed(WITH_COLONS)) {
      assertEquals(new Impossible(), entry(BY_PLACE, "a.org", WITH_COLONS, 0, ""));
      assertEquals(new Impossible(), file(BY_PLACE, "a.org", WITH_COLONS, ""));
    }
  }

  @Test
  void linksByIdentifier() {
    assertEquals(new Ready("[[id:swim]]"), entry(BY_ID, "a.org", "sub/b.org", 0, ""));
    assertEquals(new Ready("[[id:file-b][b]]"), file(BY_ID, "a.org", "sub/b.org", "b"));

    AfterIdentifier first =
        assertInstanceOf(AfterIdentifier.class, entry(BY_ID, "sub/b.org", "a.org", 0, "w"));
    assertEquals("[[id:" + ID + "][w]]", first.text());
    assertEquals(ROOT.resolve("a.org"), first.file());
    assertEquals(PropertyHolder.ENTRY, first.operation().holder());
    assertEquals(0, first.entry().orElseThrow().line());
    assertEquals(Optional.of("[[file:../a.org::*Walk the dog][w]]"), first.otherwise());

    AfterIdentifier second =
        assertInstanceOf(AfterIdentifier.class, entry(BY_ID, "a.org", "a.org", 1, ""));
    assertEquals(Optional.empty(), second.otherwise());
    assertEquals(new Impossible(), file(BY_ID, "a.org", "missing.org", ""));
  }

  /** A user may ask for an identifier that the preferences do not want. */
  @Test
  void anIdentifierOnRequest() {
    WorkspaceIndex index = index(TEXTS);
    Written written =
        writer(index, BY_PLACE)
            .withIdentifier(ROOT.resolve("a.org"), entries(index, "a.org").get(1), "");
    assertEquals("[[id:" + ID + "]]", assertInstanceOf(AfterIdentifier.class, written).text());
  }

  @Test
  void aDuplicateIdentifierIsNotUsed() {
    String same = "* A\n:PROPERTIES:\n:ID: same\n:END:\n";
    WorkspaceIndex index = index(Map.of("a.org", same, "b.org", same));
    Written written =
        writer(index, BY_ID).toEntry(ROOT.resolve("a.org"), entries(index, "b.org").getFirst(), "");
    assertEquals(new Ready("[[file:b.org::*A]]"), written);
  }

  @Test
  void theDescriptionOfAnEntry() {
    List<EntryInfo> entries = entries(index(TEXTS), "a.org");
    assertEquals("Walk [1/2] the dog", LinkWriter.description(entries.get(0)));
    assertEquals("", LinkWriter.description(entries.get(4)));
    assertEquals("See it and file:x", LinkWriter.description(entries.get(5)));
  }

  @Test
  void describesNothingOfTheContent() {
    for (Written written :
        List.of(
            entry(BY_ID, "a.org", "a.org", 0, "secret"),
            entry(BY_PLACE, "a.org", "a.org", 0, "secret"))) {
      assertFalse(written.toString().contains("secret"), written.toString());
      assertFalse(written.toString().contains("alk"), written.toString());
    }
  }

  private static final List<String> PARTS =
      List.of(
          "a",
          "b",
          "A",
          " ",
          "  ",
          "\t",
          "[",
          "]",
          "]]",
          "[[",
          "/",
          "::",
          "*",
          "#",
          "(",
          ")",
          "\\",
          "[1/2]",
          "[%]",
          "<<t>>",
          "id:x",
          "~",
          ":t:",
          "TODO",
          "[#A]",
          "\u00E9",
          "\u00A0",
          "\u200B",
          "=",
          "|",
          "[[id:x][y]]",
          "https://a.example",
          "COMMENT",
          "$",
          "\"",
          "{",
          "-",
          "12");

  /** Those that the system has. */
  private static final List<String> NAMES =
      Stream.of(
              "a.org",
              "b.org",
              "B.org",
              "a b.org",
              "[x].org",
              "~y.org",
              "#z.org",
              "sub/a.org",
              "sub/deep/*c*.org",
              "sub/x::y.org",
              "\u00E9\\.org",
              "other/a.org")
          .filter(Files::canBeNamed)
          .toList();

  /** Whatever the titles and the names, a link that is given leads where it was made for. */
  @Test
  void eachLinkLeadsToItsPlace() {
    int ready = 0;
    int identified = 0;
    int impossible = 0;
    for (int seed = 0; seed < 1500; seed++) {
      Random random = new Random(seed);
      Map<String, String> texts = new TreeMap<>();
      for (int i = 0; i < 3; i++) {
        String name = NAMES.get(random.nextInt(NAMES.size()));
        // Windows cannot have two files whose names differ by letter case.
        texts.keySet().removeIf(other -> Path.of(other).equals(Path.of(name)));
        texts.put(name, any(random, i));
      }
      WorkspaceIndex index = index(texts);
      List<FileIndex> files = List.copyOf(index.files());
      Path from = path(files.get(random.nextInt(files.size())));
      Preferences preferences =
          random.nextBoolean() ? BY_ID : random.nextBoolean() ? BY_PLACE : BY_WHOLE_PATH;
      LinkWriter writer = writer(index, preferences);
      String description = title(random);
      for (FileIndex file : files) {
        List<Optional<EntryInfo>> places = new ArrayList<>();
        places.add(Optional.empty());
        file.outline().entries().forEach(entry -> places.add(Optional.of(entry)));
        for (int at = 0; at < places.size(); at++) {
          int place = at;
          Optional<EntryInfo> entry = places.get(at);
          Written written =
              entry.isPresent()
                  ? writer.toEntry(from, entry.get(), description)
                  : writer.toFile(from, path(file), description);
          String label = "seed " + seed + ", " + at;
          switch (written) {
            case Ready(String text) -> {
              leads(label, index, from, text, path(file), at);
              ready++;
            }
            case AfterIdentifier after -> {
              assertEquals(BY_ID, preferences, label);
              assertEquals(entry, after.entry(), label);
              after
                  .otherwise()
                  .ifPresent(text -> leads(label, index, from, text, path(file), place));
              WorkspaceIndex changed = index.with(changed(after, file, at - 1));
              leads(label, changed, from, after.text(), path(file), at);
              identified++;
            }
            case Impossible _ -> {
              // A name with the mark of a search, no title, or another entry with this one.
              boolean name = path(file).toString().contains("::");
              assertTrue(name || entry.isPresent() && isHidden(file, entry.get()), label);
              impossible++;
            }
          }
        }
      }
    }
    assertTrue(ready > 5000, "ready: " + ready);
    assertTrue(identified > 2000, "identified: " + identified);
    assertTrue(impossible > 100 && impossible < ready, "impossible: " + impossible);
  }

  /** Oracle link-insert-absolute-*: the whole path, with ~ for the home, but in the same file. */
  @Test
  void thePathOfAFileIsWrittenWholeIfThePreferencesSaySo() {
    WorkspaceIndex index = index(Map.of("a.org", "* Walk\n", "sub/b.org", "* Swim\n"));
    Path a = ROOT.resolve("a.org");
    Path b = ROOT.resolve("sub/b.org");
    EntryInfo swim = index.file(b).orElseThrow().outline().entries().getFirst();
    assertEquals(
        new Ready("[[file:../a.org][x]]"), writer(index, BY_PLACE).toFile(b, a, "x"), "default");
    assertEquals(
        new Ready("[[file:~/org/a.org][x]]"), writer(index, BY_WHOLE_PATH).toFile(b, a, "x"));
    assertEquals(
        new Ready("[[file:~/org/sub/b.org::*Swim][x]]"),
        writer(index, BY_WHOLE_PATH).toEntry(a, swim, "x"));
    assertEquals(new Ready("[[*Swim][x]]"), writer(index, BY_WHOLE_PATH).toEntry(b, swim, "x"));
  }

  @Test
  void aWholePathOutsideTheHomeHasNoTilde() {
    Path home = ROOT.getParent();
    Path other = home.resolveSibling("annabel/b.org");
    assertEquals(
        "file:" + WrittenPath.of(other) + "::*x",
        LinkWriter.target(FilePaths.ABSOLUTE, home, ROOT.resolve("a.org"), other, "*x"));
  }

  /** A path without root stands for one on another drive, which only Windows has. */
  @Test
  void aFileUnderAnotherRootIsWrittenWhole() {
    Path file = ROOT.resolve("b.org");
    assertEquals(WrittenPath.of(file), LinkWriter.relative(Path.of("a.org"), file));
    assertEquals("../b.org", LinkWriter.relative(ROOT.resolve("sub/a.org"), file));
  }

  private static boolean isHidden(FileIndex file, EntryInfo entry) {
    String key = key(entry);
    return key.isEmpty()
        || file.outline().entries().stream()
            .takeWhile(other -> other != entry)
            .anyMatch(other -> key(other).equals(key));
  }

  /** Not the code of the resolver: the words without cookies, in one letter case. */
  private static String key(EntryInfo entry) {
    return entry
        .title()
        .replaceAll("\\[[0-9]*(%|/[0-9]*)\\]", " ")
        .replaceAll("[ \\t]+", " ")
        .replaceAll("^ | $", "")
        .toLowerCase(java.util.Locale.ROOT);
  }

  /** Follows a link in a text, among other words, and checks that nothing else is one. */
  private static void leads(
      String label, WorkspaceIndex index, Path from, String text, Path file, int place) {
    assertFalse(text.contains("/home"), label);
    SourceText source = SourceText.of("See " + text + ".\n");
    List<InlineObject> objects = InlineParser.parse(source, new Span(0, source.length() - 1));
    Link link =
        assertInstanceOf(
            Link.class,
            objects.stream()
                .filter(object -> object.span().start() == 4)
                .findFirst()
                .orElseThrow(() -> new AssertionError(label)),
            label);
    assertEquals(new Span(4, source.length() - 2), link.span(), label);
    Found found =
        assertInstanceOf(Found.class, resolver(index).resolve(from, source, link), () -> label);
    assertEquals(file, found.file(), label);
    List<EntryInfo> entries = index.file(file).orElseThrow().outline().entries();
    assertEquals(
        place == 0 ? Optional.empty() : Optional.of(entries.get(place - 1)), found.entry(), label);
  }

  private static FileIndex changed(AfterIdentifier after, FileIndex file, int entry) {
    var old = file.outline().file();
    Situation situation =
        new Situation(
            old,
            entry < 0 ? OptionalInt.empty() : OptionalInt.of(entry),
            BY_ID,
            LocalDateTime.of(2024, 2, 29, 14, 5));
    var planned = assertInstanceOf(Outcome.Planned.class, after.operation().plan(situation));
    String text = planned.plan().apply(old.document().source()).text().text();
    return FileIndex.of(Files.file(old.path().toString(), "", text));
  }

  private static String any(Random random, int number) {
    StringBuilder text = new StringBuilder(random.nextBoolean() ? "text\n" : "");
    List<String> titles = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      String title = title(random);
      if (!titles.isEmpty() && random.nextInt(4) == 0) {
        title = titles.getFirst().toUpperCase(java.util.Locale.ROOT);
      }
      titles.add(title);
      text.append("*".repeat(1 + random.nextInt(2))).append(' ').append(title).append('\n');
      switch (random.nextInt(8)) {
        case 0 -> text.append(":PROPERTIES:\n:ID: i[" + number + "]::" + i + "\n:END:\n");
        case 1 -> text.append(":PROPERTIES:\n:CUSTOM_ID: " + title.strip() + "\n:END:\n");
        case 2 -> text.append(":PROPERTIES:\n:ID: twice\n:END:\n");
        default -> {}
      }
    }
    return text.toString();
  }

  private static String title(Random random) {
    StringBuilder title = new StringBuilder();
    for (int i = random.nextInt(6); i > 0; i--) {
      title.append(PARTS.get(random.nextInt(PARTS.size())));
    }
    return title.toString();
  }

  private static Written entry(
      Preferences preferences, String from, String to, int place, String description) {
    WorkspaceIndex index = index(TEXTS);
    return writer(index, preferences)
        .toEntry(ROOT.resolve(from), entries(index, to).get(place), description);
  }

  private static Written file(Preferences preferences, String from, String to, String description) {
    return writer(index(TEXTS), preferences)
        .toFile(ROOT.resolve(from), ROOT.resolve(to), description);
  }

  private static List<EntryInfo> entries(WorkspaceIndex index, String name) {
    return index.file(ROOT.resolve(name)).orElseThrow().outline().entries();
  }

  private static Path path(FileIndex file) {
    return file.outline().file().path();
  }

  private static LinkWriter writer(WorkspaceIndex index, Preferences preferences) {
    return new LinkWriter(resolver(index), preferences, () -> ID);
  }

  private static LinkResolver resolver(WorkspaceIndex index) {
    return new LinkResolver(
        LinkIndex.of(index), List.of(ROOT), Path.of("/home/anna").toAbsolutePath());
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream()
            .filter(text -> Files.canBeNamed(text.getKey()))
            .map(text ->
                FileIndex.of(
                    Files.file(ROOT.resolve(text.getKey()).toString(), "", text.getValue())))
            .toList());
  }
}
