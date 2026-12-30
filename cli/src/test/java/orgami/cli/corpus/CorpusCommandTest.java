package orgami.cli.corpus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.cli.CommandFiles;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.ZerothSection;

class CorpusCommandTest {
  private static final String DEMO_KEYWORDS =
      "TODO,IMPERATIF,EVENT,ONGOING,AWAITING,NEXT,PAUSED|DONE,CANCELLED,SOMEDAY,FACTURER";

  /** Named one by one, so that a new fixture does not change the expected report. */
  private static final List<String> FIXTURES =
      List.of(
          "demo/demo.org",
          "synthetic/blocks.org",
          "synthetic/byte-order-mark.org",
          "synthetic/comments-fixed-width-rules.org",
          "synthetic/crlf-line-endings.org",
          "synthetic/footnote-definitions.org",
          "synthetic/headline-inside-block-and-drawer.org",
          "synthetic/keyword-lines.org",
          "synthetic/lists.org",
          "synthetic/mixed-line-endings.org",
          "synthetic/no-final-newline.org",
          "synthetic/planning-line-in-body.org",
          "synthetic/tables.org",
          "synthetic/timestamp-forms.org");

  /** The other ones that there were with the section on the engine. */
  private static final List<String> MORE_FIXTURES =
      List.of("synthetic/diagnostics.org", "synthetic/reading-log.org");

  @TempDir private Path directory;
  @TempDir private Path elsewhere;

  private String out;
  private String err;

  @Test
  void theReportOnTheFixtures() throws IOException {
    copyFixtures(FIXTURES);

    assertEquals(0, run());

    assertEquals(report("fixtures-report.txt"), withoutTime(out));
    assertEquals("", err);
  }

  @Test
  void theReportOnTheFixturesUnderTheSamplePreferences() throws IOException {
    copyFixtures(FIXTURES);
    copyFixtures(MORE_FIXTURES);

    assertEquals(0, run("--preferences", samplePreferences(), "--today", "2026-12-01"));

    assertEquals(report("fixtures-sample-report.txt"), withoutTime(out));
    assertEquals("", err);
  }

  /**
   * The first week is in the dump of Emacs {@code demo.org.upcoming.agenda}. The rest of the month
   * has the appointments of lines 308 and 1407 of the file.
   */
  @Test
  void theAgendaStartsOnTheDayGiven() throws IOException {
    copyFixtures(List.of("demo/demo.org"));

    run("--preferences", samplePreferences(), "--today", "2027-02-10");
    assertEquals(4, counts().get("Agenda/occurrences in  7 days"));
    assertEquals(6, counts().get("Agenda/occurrences in 30 days"));

    run("--preferences", samplePreferences());
    assertFalse(out.contains("occurrences"), out);
  }

  @Test
  void theSettingsOfTheFilesApply() throws IOException {
    write(
        "a.org",
        """
        #+SEQ_TODO: OPEN | CLOSED
        #+typ_todo: ME | YOU
        #+STARTUP: overview LOGDONE nonsense
        #+STARTUP: overview
        #+PRIORITIES: 1 20 5
        * OPEN [#12] a :x:ARCHIVE:
        SCHEDULED: <2026-12-01 Tue .+2d/4d>
        * TODO [#a] b <2026-12-01 Tue ++1w> <2026-12-01 Tue +1m>--<2026-12-02 Wed>
        %%(diary-float t 4 2) c
        %%(diary-float t 4) secret
        * c <%%(secret-function 4)>
        """);
    write("b.org", "* TODO [#A] a\n* DONE b\n");
    write("c.org", "* a\r* b\r");

    assertEquals(0, run());

    Map<String, Integer> expected = new LinkedHashMap<>();
    expected.put("Engine/files that it could not read", 0);
    expected.put("Files that would be read-only/lines ended by a carriage return alone", 1);
    expected.put("Files with settings of their own/#+TODO, #+SEQ_TODO, #+TYP_TODO", 1);
    expected.put("Files with settings of their own/#+STARTUP", 1);
    expected.put("Files with settings of their own/#+TAGS", 0);
    expected.put("Files by option of #+STARTUP/overview", 1);
    expected.put("Files by option of #+STARTUP/logdone", 1);
    expected.put("Files by option of #+STARTUP/unknown options", 1);
    expected.put("Entries by keyword, with the settings of the files/TODO", 1);
    expected.put("Entries by keyword, with the settings of the files/DONE", 1);
    expected.put("Entries by keyword, with the settings of the files/file-declared keywords", 1);
    expected.put("Entries by tag of their own/ARCHIVE", 1);
    expected.put("Entries by tag of their own/other tags", 1);
    expected.put("Entries by category/distinct", 3);
    expected.put("Entries by priority/[#12]", 1);
    expected.put("Entries by priority/[#A]", 1);
    expected.put("Entries by priority/[#a]", 1);
    expected.put("Repeaters where the agenda reads dates/+", 1);
    expected.put("Repeaters where the agenda reads dates/++", 1);
    expected.put("Repeaters where the agenda reads dates/.+", 1);
    expected.put("Repeaters where the agenda reads dates/with a limit, as in +2d/4d", 1);
    expected.put("Diagnostics/priority-letter-case", 1);
    expected.put("Diagnostics/diary-expression", 2);
    expected.put("Agenda/expressions of the diary, read", 1);
    expected.put("Agenda/expressions of the diary, not read", 2);
    Map<String, Integer> counts = counts();
    expected.forEach((label, count) -> assertEquals(count, counts.get(label), label));
    assertFalse(out.contains("secret"), out);
  }

  /** The figures of plan/examples/DEMO-NOTES.md §2. */
  @Test
  void theFiguresOfTheDemoFile() throws IOException {
    copyFixtures(List.of("demo/demo.org"));

    assertEquals(0, run("--keywords", DEMO_KEYWORDS));

    Map<String, Integer> counts = counts();
    Map<String, Integer> expected = new LinkedHashMap<>();
    expected.put("Files/lines", 1_535);
    expected.put("Files/entries", 269);
    expected.put("Integrity/round-trip and tiling failures", 0);
    expected.put("Entries by level/level 1", 8);
    expected.put("Entries by level/level 2", 27);
    expected.put("Entries by level/level 3", 57);
    expected.put("Entries by level/level 4", 163);
    expected.put("Entries by level/level 5", 14);
    expected.put("Entries by keyword/without keyword", 70);
    expected.put("Entries by keyword/DONE", 164);
    expected.put("Entries by keyword/FACTURER", 17);
    expected.put("Entries by keyword/CANCELLED", 6);
    expected.put("Entries by keyword/EVENT", 6);
    expected.put("Entries by keyword/IMPERATIF", 3);
    expected.put("Entries by keyword/TODO", 1);
    expected.put("Entries by keyword/ONGOING", 1);
    expected.put("Entries by keyword/AWAITING", 1);
    expected.put("Entries by keyword/NEXT", 0);
    expected.put("Entries by keyword/with a priority", 7);
    expected.put("Planning/CLOSED", 182);
    expected.put("Planning/SCHEDULED", 106);
    expected.put("Planning/DEADLINE", 33);
    expected.put("Properties/ID", 269);
    expected.put("Properties/CATEGORY", 27);
    expected.put("Drawers/LOGBOOK", 3);
    expected.put("Drawers/PROPERTIES", 1);
    expected.put("Links/bracket", 6);
    expected.put("Links/plain", 1);
    expected.put("Nodes/PlanningLine", 196);
    expected.put("Nodes/PropertyDrawer", 269);
    expected.put("Nodes/Clock", 1);
    expected.put("Nodes/Block", 1);
    expected.put("Nodes/ListItem", 5);
    expected.forEach((label, count) -> assertEquals(count, counts.get(label), label));
    assertEquals(
        31,
        counts.get("Timestamps in planning, clock lines and text/active, time range")
            + counts.get("Timestamps in planning, clock lines and text/inactive, time range"));
    assertEquals(
        4, counts.get("Timestamps in planning, clock lines and text/active, date and time"));
  }

  @Test
  void aFileThatIsNotUtf8IsReportedAndSkipped() throws IOException {
    write("good.org", "* a\n");
    Files.write(directory.resolve("bad.org"), new byte[] {'*', ' ', 'a', (byte) 0xE9, '\n'});

    assertEquals(0, run());

    assertEquals(2, counts().get("Files/found"));
    assertEquals(1, counts().get("Files/read"));
    assertEquals(1, counts().get("Files/skipped, not UTF-8"));
    assertEquals(1, counts().get("Files/entries"));
    assertTrue(out.contains("\n  bad.org: not UTF-8 at byte 3\n"), out);
  }

  /**
   * Every word, name and value of the file has a mark of its own, and none of them is printed. The
   * file has the constructs where content could pass for syntax, and names that it declares itself
   * and uses.
   */
  @Test
  void noContentIsPrinted() throws IOException {
    List<String> marks = writeMarkedFiles();

    assertEquals(0, run());
    assertNoMark(marks);
    // The declared names are in use, so not to see them says something.
    assertEquals(
        6,
        counts().get("Entries by keyword, with the settings of the files/file-declared keywords"));
    assertTrue(counts().get("Entries by tag of their own/other tags") >= 6);

    // Neither with preferences that declare nothing.
    assertEquals(0, run("--preferences", preferences(""), "--today", "2026-12-02"));
    assertNoMark(marks);

    // Neither when the parser fails with a message that quotes the file.
    int status =
        run((source, _) -> {
          throw new IllegalStateException(source.text());
        });
    assertEquals(1, status);
    assertTrue(out.contains("a.org: exception java.lang.IllegalStateException"), out);
    assertNoMark(marks);
  }

  @Test
  void onlyTheNamesThatThePreferencesDeclareArePrinted() throws IOException {
    writeMarkedFiles();
    String declared =
        """
        [[todo.sequence]]
        type = "sequence"
        active = ["%s"]
        done = ["DONE"]
        [tags]
        persistent = ["%s"]
        """
            .formatted(OPEN, TAG);

    assertEquals(0, run("--preferences", preferences(declared), "--today", "2026-12-02"));

    Set<String> printed = new TreeSet<>();
    Matcher mark = Pattern.compile("(?i)qz\\w*").matcher(out + err);
    while (mark.find()) {
      printed.add(mark.group());
    }
    assertEquals(Set.of(OPEN, TAG), printed);
    assertEquals(2, counts().get("Entries by keyword, with the settings of the files/" + OPEN));
    assertEquals(
        4,
        counts().get("Entries by keyword, with the settings of the files/file-declared keywords"));
    assertEquals(
        2,
        counts()
            .get(
                "Entries by keyword, with the settings of the files/file-declared keywords,"
                    + " distinct"));
    assertEquals(4, counts().get("Entries by tag of their own/" + TAG));
  }

  /** What is wrong in the preferences is a value of theirs. */
  @Test
  void anErrorInThePreferencesIsNotQuoted() throws IOException {
    write("a.org", "* a\n");

    assertEquals(2, run("--preferences", preferences("[log]\ndone = \"qzsecret\"\n")));

    assertEquals("", out);
    assertTrue(err.contains("the preferences are invalid at line 2, column 8"), err);
    assertFalse(err.contains("qz"), err);
  }

  private static final String OPEN = "QZOPENX";
  private static final String TAG = "qztagx";

  /** Names that a file declares and uses, which the engine knows from its settings. */
  private static final String DECLARED =
      """
      #+TODO: QZOPENX QZWAITX | QZOVERX
      #+TAGS: qztagx { qzgroupx : qzmemberx }
      #+FILETAGS: :qzfiletagx:
      #+CATEGORY: qzcategoryx
      #+STARTUP: qzoptionx
      #+ARCHIVE: qzarchivex::
      #+SETUPFILE: qzsetupx.org
      * QZOPENX [#A] qztitlex :qztagx:qzgroupx:
      SCHEDULED: <2026-12-02 Wed +1w> DEADLINE: <2026-12-03 Qzdayx>
      * QZWAITX qztitlex :qzmemberx:qztagx:
      deadline: <2026-12-02 Wed>
      :PROPERTIES:
      :CATEGORY: qzothercategoryx
      :END:
      * QZOVERX qztitlex <2026-12-02 Wed>
      <%%(qzdiaryx)>
      """;

  /** Writes files where every name has a mark, and returns the marks. */
  private List<String> writeMarkedFiles() throws IOException {
    String[] constructs = {
      "@ before the first headline",
      "#+title: @",
      "#+@: @",
      "#+TODO: @ | @",
      "#+STARTUP: @",
      "#+PROPERTY: @ @",
      "#+begin_@ @",
      "@",
      "#+end_@",
      "#+begin_src @ :@ @",
      "@",
      "#+end_src",
      "* @",
      "* @ @ :@:@:",
      "* TODO [#A] @ [#B] @ :@:",
      "* COMMENT @",
      "* TODO @",
      "CLOSED: [2026-12-02 @ 10:00] SCHEDULED: <2026-12-02 Wed 10:00 @ +1w> @",
      ":PROPERTIES:",
      ":@: @",
      ":ID: @",
      ":CATEGORY: @",
      ":END:",
      ":LOGBOOK:",
      "CLOCK: [2026-12-02 @ 10:00]--[2026-12-02 @ 11:00] =>  1:00",
      "- State \"@\" from \"@\" [2026-12-02 Wed 10:00] \\\\",
      "  @",
      ":END:",
      ":@:",
      "@",
      ":END:",
      "@ *@* =@= [[https://@.org/@][@]] <https://@.org> https://@.org/@ [[id:@][@]] [[file:@]]",
      "<<@>> <<<@>>> [fn:@] [fn:@:@] \\@ {{{@(@)}}} <%%(@ @)> <2026-12-02 @>--<2026-12-03 @>",
      "- [ ] @",
      "- @ :: @",
      "1. [@5] @",
      "| @ | @ |",
      "#+TBLFM: @",
      "# @",
      ": @",
      "[fn:@] @",
      "\\begin{@}",
    };
    List<String> marks = new ArrayList<>();
    StringBuilder text = new StringBuilder();
    for (boolean capitals : new boolean[] {false, true}) {
      for (String construct : constructs) {
        for (char c : (construct + "\n").toCharArray()) {
          if (c == '@') {
            // Letters only, so that a mark is a word everywhere.
            String mark = "qz" + letters(marks.size()) + "x";
            mark = capitals ? mark.toUpperCase(Locale.ROOT) : mark;
            marks.add(mark);
            text.append(mark);
          } else {
            text.append(c);
          }
        }
      }
    }
    write("a.org", text.toString());
    write("b.org", "\uFEFF" + text.toString().replace("\n", "\r\n"));
    Files.write(
        directory.resolve("c.org"), (text + "\u00E9").getBytes(StandardCharsets.ISO_8859_1));

    write("d.org", DECLARED);
    write("e.org", DECLARED);
    return marks;
  }

  private void assertNoMark(List<String> marks) {
    assertTrue(marks.size() > 140, "marks: " + marks.size());
    String printed = (out + err).toLowerCase(Locale.ROOT);
    for (String mark : marks) {
      assertFalse(printed.contains(mark.toLowerCase(Locale.ROOT)), mark);
    }
    assertFalse(printed.contains("qz"));
  }

  private static String letters(int number) {
    return "" + (char) ('a' + number / 26) + (char) ('a' + number % 26);
  }

  /**
   * The directory is also made read-only, which would make any attempt to write fail. Windows has
   * no such directory.
   */
  @Test
  void nothingInTheDirectoryChanges() throws IOException {
    copyFixtures(FIXTURES);
    write("bad.org", "* a\n");
    Files.write(directory.resolve("bad.org"), new byte[] {(byte) 0xFF});
    Map<String, String> before = state();
    List<Path> directories;
    try (Stream<Path> tree = Files.walk(directory)) {
      directories = tree.filter(path -> hasPermissions(path) && Files.isDirectory(path)).toList();
    }
    for (Path path : directories) {
      Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("r-xr-xr-x"));
    }

    int status;
    try {
      status = run();
    } finally {
      for (Path path : directories) {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwxr-xr-x"));
      }
    }

    assertEquals(0, status);
    assertEquals(FIXTURES.size() + 1, before.size());
    assertEquals(before, state());
  }

  /** Returns the hash and the time of modification of every file. */
  private Map<String, String> state() throws IOException {
    Map<String, String> state = new TreeMap<>();
    try (Stream<Path> tree = Files.walk(directory)) {
      for (Path file : tree.filter(Files::isRegularFile).toList()) {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        state.put(
            directory.relativize(file).toString(),
            HexFormat.of().formatHex(hash) + " " + Files.getLastModifiedTime(file));
      }
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    return state;
  }

  @Test
  void twoRunsGiveTheSameReport() throws IOException {
    copyFixtures(FIXTURES);

    run();
    String first = withoutTime(out);
    run();

    assertEquals(first, withoutTime(out));
  }

  /** Returns an expected report, with its paths as the system writes them. */
  private String report(String name) throws IOException {
    String separator = directory.getFileSystem().getSeparator();
    return new String(resource(name), StandardCharsets.UTF_8)
        .lines()
        .map(line -> line.contains(" lines: ") ? line.replace("/", separator) : line)
        .collect(Collectors.joining("\n", "", "\n"));
  }

  /** The time taken is on the last line. */
  private static String withoutTime(String report) {
    int lastLine = report.lastIndexOf('\n', report.length() - 2) + 1;
    assertTrue(report.substring(lastLine).matches("Decoded and parsed in \\d+ ms\n"), report);
    return report.substring(0, lastLine);
  }

  @Test
  void aTreeThatDoesNotTileIsReportedWithItsPlace() throws IOException {
    write("dir/a.org", "ab\ncd\n");

    int status =
        run((source, _) -> {
          Paragraph shortened = new Paragraph(new Span(0, source.length() - 2));
          return new Document(
              source,
              Optional.empty(),
              Optional.of(new ZerothSection(new Span(0, source.length()), List.of(shortened))),
              List.of());
        });

    assertEquals(1, status);
    assertEquals(1, counts().get("Integrity/round-trip and tiling failures"));
    // A path is printed as the system writes it.
    String path = Path.of("dir", "a.org").toString();
    assertTrue(out.contains("\n  " + path + ": tiling GAP at offset 4 (line 2, column 2)\n"), out);
  }

  @Test
  void aTextThatDoesNotComeBackIsReported() throws IOException {
    write("a.org", "ab\n");

    int status = run((_, settings) -> OrgParser.parse(SourceText.of("aX\n"), settings));

    assertEquals(1, status);
    assertTrue(out.contains("\n  a.org: text differs at offset 1 (line 1, column 2)\n"), out);
  }

  @Test
  void wordsInCapitalsAreCountedAndNotNamed() throws IOException {
    write(
        "a.org", "* WAITING a\n* WAITING b\n* PHONE\n* Phone\n* A b\n* TODO WAITING\n* [#A] XY\n");

    run();
    assertEquals(3, counts().get("Entries by keyword/" + UNDECLARED));
    assertEquals(2, counts().get("Entries by keyword/" + UNDECLARED + ", distinct"));
    assertFalse(out.contains("WAITING") || out.contains("PHONE"));

    run("--keywords", "WAITING|PHONE");
    assertEquals(2, counts().get("Entries by keyword/WAITING"));
    assertEquals(1, counts().get("Entries by keyword/PHONE"));
    assertEquals(1, counts().get("Entries by keyword/" + UNDECLARED), "TODO is not declared now");
  }

  private static final String UNDECLARED = "undeclared words in capitals, first in a title";

  @Test
  void onlyRegularOrgFilesOutsideHiddenDirectoriesAreRead() throws IOException {
    write("a.org", "* a\n");
    write("sub/b.ORG_archive", "* a\n");
    write("notes.txt", "* a\n");
    write("a.org~", "* a\n");
    write(".git/c.org", "* a\n");
    Files.createSymbolicLink(directory.resolve("link.org"), directory.resolve("a.org"));
    Files.createSymbolicLink(directory.resolve(".#a.org"), Path.of("user@host.1"));

    assertEquals(0, run());

    assertEquals(2, counts().get("Files/read"));
    assertEquals(2, counts().get("Files/skipped, symbolic links"));
    assertEquals(1, counts().get("Files/hidden directories not entered"));
  }

  private static boolean hasPermissions(Path file) {
    return file.getFileSystem().supportedFileAttributeViews().contains("posix");
  }

  private static void denyReading(Path file) throws IOException {
    if (hasPermissions(file)) {
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
      return;
    }
    AclFileAttributeView access = Files.getFileAttributeView(file, AclFileAttributeView.class);
    List<AclEntry> entries = new ArrayList<>(access.getAcl());
    // The first entry that applies decides.
    entries.addFirst(
        AclEntry.newBuilder()
            .setType(AclEntryType.DENY)
            .setPrincipal(access.getOwner())
            .setPermissions(AclEntryPermission.READ_DATA)
            .build());
    access.setAcl(entries);
  }

  @Test
  void aFileThatCannotBeOpenedIsReported() throws IOException {
    write("a.org", "* a\n");
    write("b.org", "* a\n");
    denyReading(directory.resolve("b.org"));

    assertEquals(0, run());

    assertEquals(1, counts().get("Files/read"));
    assertEquals(1, counts().get("Files/skipped, unreadable"));
    assertTrue(out.contains("\n  b.org: AccessDeniedException\n"), out);
  }

  @Test
  void aPathTakesOneLine() {
    Path place = directory.resolve("x");
    String separator = directory.getFileSystem().getSeparator();
    assertEquals(place.toString(), CommandFiles.printable(place));
    // Windows has no name with a line feed.
    assertEquals(
        "a\\u007fb" + separator + "\u00E9.org",
        CommandFiles.printable(Path.of("a\u007Fb", "\u00E9.org")));
  }

  @Test
  void anEmptyDirectoryHasAReport() {
    assertEquals(0, run());
    assertEquals(0, counts().get("Files/found"));
  }

  @Test
  void wrongArgumentsAreRefused() {
    for (List<String> arguments :
        List.of(
            List.<String>of(),
            List.of(directory.resolve("missing").toString()),
            List.of(directory.toString(), "--keywords"),
            List.of(directory.toString(), "--other", "A"),
            List.of(directory.toString(), "--keywords", "A,,B"),
            List.of(directory.toString(), "--keywords", "A B"),
            List.of(directory.toString(), "--keywords", "A", "--keywords", "B"),
            List.of(directory.toString(), "--today", "tomorrow"),
            List.of(directory.toString(), "--preferences", "missing.toml"))) {
      assertEquals(2, run(arguments, OrgParser::parse), arguments.toString());
      assertEquals("", out);
      assertTrue(err.contains("usage: "), err);
    }
  }

  private String samplePreferences() throws IOException {
    return preferences(new String(resource("/demo/preferences.toml"), StandardCharsets.UTF_8));
  }

  /** Writes preferences outside the directory examined and returns their path. */
  private String preferences(String text) throws IOException {
    return Files.writeString(elsewhere.resolve("preferences.toml"), text).toString();
  }

  private int run(String... options) {
    List<String> arguments = new ArrayList<>(List.of(directory.toString()));
    arguments.addAll(List.of(options));
    return run(arguments, OrgParser::parse);
  }

  private int run(BiFunction<SourceText, SyntaxSettings, Document> parser) {
    return run(List.of(directory.toString()), parser);
  }

  private int run(List<String> arguments, BiFunction<SourceText, SyntaxSettings, Document> parser) {
    ByteArrayOutputStream standard = new ByteArrayOutputStream();
    ByteArrayOutputStream errors = new ByteArrayOutputStream();
    int status =
        CorpusCommand.run(
            arguments,
            new PrintStream(standard, true, StandardCharsets.UTF_8),
            new PrintStream(errors, true, StandardCharsets.UTF_8),
            parser);
    out = standard.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    err = errors.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    return status;
  }

  /** Returns the counts of the report, by section and label. */
  private Map<String, Integer> counts() {
    Pattern line = Pattern.compile("  (.*?) +(\\d+)");
    Map<String, Integer> counts = new LinkedHashMap<>();
    String section = "";
    for (String text : out.split("\n")) {
      Matcher matcher = line.matcher(text);
      if (!text.startsWith(" ")) {
        section = text.replaceFirst(" \\(.*", "");
      } else if (matcher.matches()) {
        counts.put(section + "/" + matcher.group(1), Integer.valueOf(matcher.group(2)));
      }
    }
    return counts;
  }

  private void copyFixtures(List<String> names) throws IOException {
    for (String name : names) {
      Path target = directory.resolve(name);
      Files.createDirectories(target.getParent());
      Files.write(target, resource("/" + name));
    }
  }

  private void write(String name, String text) throws IOException {
    Path file = directory.resolve(name);
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
  }

  private static byte[] resource(String name) throws IOException {
    try (InputStream in =
        Objects.requireNonNull(CorpusCommandTest.class.getResourceAsStream(name), name)) {
      return in.readAllBytes();
    }
  }
}
