package orgami.cli.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.store.EmacsPolicy;
import orgami.store.Retention;
import orgami.store.WhenLocked;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;

class ApplyCommandTest {
  private static final String SMALL =
      """
      #+title: Zorglub
      Preamble <2024-03-01 Fri>.
      * TODO [#B] Quorvex :blim:
      SCHEDULED: <2024-02-20 Tue ++1d>
      :PROPERTIES:
      :ID: snarf
      :END:
      Text <2024-03-01 Fri> and <2024-03-02 Sat>.
      - [ ] item
      ** Child
      * Last
      """;

  /** Everything that the output of a dry run can say, without what {@code --diff} adds. */
  private static final Pattern LINE =
      Pattern.compile(
          "dry run: nothing is written"
              + "|(?:both files|neither file) would be written(?:, in this order|: they go together)"
              + "|[a-z]+(?:-[a-z]+)*"
              + "|  file     [\\w./-]+\\.org(?:_archive)?"
              + "|  outcome  (?:no change|would be written|refused [A-Z_]+ at line \\d+, byte \\d+"
              + "|needs input [A-Z_]+: answer with [-a-z, ]+)"
              + "|  (?:before|after)  *sha256 [0-9a-f]{64}, \\d+ bytes"
              + "|  edit     bytes \\d+-\\d+ lines? \\d+(?:-\\d+)? -> bytes \\d+-\\d+"
              + " lines? \\d+(?:-\\d+)?"
              + "|  lines    \\+\\d+ -\\d+");

  /** The words of {@link #LINE}, which a file may have too. */
  private static final Set<String> VOCABULARY =
      Set.of(
          "dry",
          "run",
          "nothing",
          "written",
          "both",
          "files",
          "neither",
          "file",
          "would",
          "this",
          "order",
          "they",
          "together",
          "outcome",
          "change",
          "refused",
          "line",
          "lines",
          "byte",
          "bytes",
          "needs",
          "input",
          "answer",
          "with",
          "leave",
          "the",
          "entry",
          "before",
          "after",
          "sha256",
          "edit",
          "note",
          "demo",
          "org",
          "archive");

  @TempDir private Path directory;

  private ApplyFiles files;

  @BeforeEach
  void open() throws IOException {
    files = new ApplyFiles(directory);
  }

  @Test
  void anEntryIsDesignatedByItsLineOrByItsIdentifier() throws IOException {
    files.write("a.org", SMALL);
    files.assertDryRun(0, "set-title", "a.org:3", "--title", "New");
    String byLine = files.out;
    files.assertDryRun(0, "set-title", "id:snarf", "--title", "New");
    assertEquals(byLine, files.out);
    files.assertDryRun(0, "set-title", files.org.resolve("a.org") + ":3", "--title", "New");
    assertEquals(byLine, files.out);
  }

  @Test
  void aReferenceToNothingOrToSeveralThingsIsAnError() throws IOException {
    files.write("a.org", SMALL);
    files.write("b.org", "* One\n:PROPERTIES:\n:ID: twin\n:END:\n");
    files.write("c.org", "* Two\n:PROPERTIES:\n:ID: twin\n:END:\n");
    for (String reference :
        List.of(
            "a.org:1",
            "a.org:4",
            "a.org:8",
            "a.org:0",
            "a.org:99",
            "a.org:999999999",
            "id:none",
            "id:",
            "id:twin",
            "none.org:1",
            "none.org",
            "a.org",
            "../data:1",
            "Quorvex",
            ":3")) {
      files.assertDryRun(2, "set-title", reference, "--title", "New");
      assertEquals("", files.out, reference);
      assertFalse(files.err.contains("Quorvex"), files.err);
    }
    files.assertDryRun(2, "set-title", "id:twin", "--title", "New");
    assertTrue(files.err.contains("2 entries or files"), files.err);
  }

  @Test
  void wrongArgumentsAreAnErrorAndAreNotQuoted() throws IOException {
    files.write("a.org", SMALL);
    List<List<String>> wrong =
        List.of(
            List.of(),
            List.of("Quorvex", "a.org:3"),
            List.of("set-title", "a.org:3"),
            List.of("set-title"),
            List.of("set-title", "a.org:3", "--title"),
            List.of("set-title", "a.org:3", "--title", "x", "Quorvex"),
            List.of("set-title", "a.org:3", "--title", "x", "--Quorvex", "x"),
            List.of("set-title", "a.org:3", "--title", "x", "--title", "Quorvex"),
            List.of("set-title", "a.org:3", "--title", "x", "--tags", "Quorvex"),
            List.of("set-title", "a.org:3", "--title", "x", "--now", "Quorvex"),
            List.of("set-title", "a.org:3", "--title", "x", "--write"),
            List.of("set-title", "a.org:3", "--title", "x", "--data", files.data.toString()),
            List.of("set-title", "a.org:3", "--title", "x", "--preferences", "Quorvex.toml"),
            List.of("set-state", "a.org:3"),
            List.of("set-state", "a.org:3", "--state", "DONE", "--no-state"),
            List.of("set-state-with-properties", "a.org:3", "--state", "DONE"),
            List.of(
                "set-state-with-properties", "a.org:3", "--state", "DONE", "--property", "Quorvex"),
            List.of("add-note", "a.org:3", "--note", "Quorvex", "--no-note"),
            List.of("set-priority", "a.org:3", "--priority", "Quorvex"),
            List.of("set-priority", "a.org:3", "--up", "--down"),
            List.of("set-warning", "a.org:3", "--kind", "scheduled", "--days", "-1"),
            List.of("set-planning-date", "a.org:3", "--kind", "scheduled", "--date", "Quorvex"),
            List.of("move-timestamp", "a.org:3", "--at", "8", "--days", "1"),
            List.of("move-timestamp", "a.org:3", "--at", "9", "--days", "1"),
            List.of("move-timestamp", "a.org:3", "--at", "2", "--days", "1"),
            List.of("toggle-checkbox", "a.org:3", "--item", "10"),
            List.of("insert-heading", "a.org:3", "--title", "x"),
            List.of("insert-heading", "a.org:3", "--above", "--task", "--title", "x"),
            List.of("refile-entry", "a.org:3", "--to", "new.org"),
            List.of("refile-entry", "a.org:3", "--to", "a.org", "--create"),
            List.of("capture-entry", "--template", "Quorvex", "--title", "x"),
            List.of("create-file", "a.org", "--body", "x"));
    for (List<String> words : wrong) {
      files.assertDryRun(2, words.toArray(String[]::new));
      assertEquals("", files.out);
      assertFalse(files.err.toLowerCase().contains("quorvex"), files.err);
    }
  }

  @Test
  void theColumnTellsTheTimestampsOfALineApart() throws IOException {
    files.write("a.org", SMALL);
    assertEquals(0, files.runAndWrite("move-timestamp", "a.org:3", "--at", "8:27", "--days", "1"));
    assertTrue(files.read("a.org").contains("Text <2024-03-01 Fri> and <2024-03-03 Sun>.\n"));
  }

  @Test
  void aQuestionIsNamedAndItsAnswerIsAnArgument() throws IOException {
    files.write("a.org", SMALL);
    files.assertDryRun(1, "set-state", "a.org:3", "--state", "DONE");
    assertTrue(files.out.contains("needs input MANY_REPETITIONS: answer with"), files.out);
    files.assertDryRun(0, "set-state", "a.org:3", "--state", "DONE", "--continue-far");

    files.assertDryRun(1, "add-note", "a.org:3");
    assertTrue(files.out.contains("needs input NOTE: answer with --note"), files.out);
    assertEquals(1, files.runAndWrite("add-note", "a.org:3"));
    assertEquals(SMALL, files.read("a.org"));
    files.assertDryRun(0, "add-note", "a.org:3", "--note", "-- even with hyphens");
    Path note = files.place.resolve("note.txt");
    Files.writeString(note, "One\nTwo\n");
    files.assertDryRun(0, "add-note", "a.org:3", "--note-file", "note.txt");
  }

  @Test
  void aClockOfAnotherFileStopsFirst() throws IOException {
    files.write("a.org", "* One\nCLOCK: [2024-02-29 Thu 13:00]\n");
    files.write("b.org", "* Two\n");

    files.assertDryRun(1, "clock-in", "b.org:1");
    assertTrue(files.err.contains("needs input RUNNING_CLOCK: answer with --c"), files.err);
    files.assertDryRun(0, "clock-in", "b.org:1", "--close-running");
    assertTrue(files.out.contains("both files would be written, in this order"), files.out);

    assertEquals(0, files.runAndWrite("clock-in", "b.org:1", "--close-running"));
    assertEquals(
        "* One\nCLOCK: [2024-02-29 Thu 13:00]--[2024-02-29 Thu 14:05] =>  1:05\n",
        files.read("a.org"));
    assertEquals("* Two\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n", files.read("b.org"));

    files.write("c.org", "* Three\nCLOCK: [2024-02-29 Thu 12:00]\n");
    files.assertDryRun(1, "clock-in", "a.org:1", "--cancel-running");
    assertTrue(files.err.contains("SEVERAL_RUNNING_CLOCKS"), files.err);

    assertEquals(0, files.runAndWrite("clock-cancel", "c.org:1"));
    assertEquals("* Three\n", files.read("c.org"));
    assertEquals(0, files.runAndWrite("clock-out", "b.org:1", "--note", "Done."));
    assertTrue(files.read("b.org").contains("--[2024-02-29 Thu 14:05] =>  0:00\n"));
    assertTrue(files.read("b.org").contains("- Done.\n"));
  }

  @Test
  void thePreferencesAnswerForTheClockThatRuns() throws IOException {
    Path preferences = files.place.resolve("p.toml");
    files.write("a.org", "* One\nCLOCK: [2024-02-29 Thu 13:00]\n");
    files.write("b.org", "* Two\n* Three\n");
    String[] two = {"clock-in", "b.org:1", "--preferences", preferences.toString()};
    Files.writeString(preferences, "clock.when_another_runs = \"discard\"\n");
    assertEquals(0, files.runAndWrite(two));
    assertEquals("* One\n", files.read("a.org"));
    String running = "* Two\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n* Three\n";
    assertEquals(running, files.read("b.org"));
    files.assertDryRun(0, two);
    assertEquals(running, files.read("b.org"));

    // Without a clock that runs there is nothing to answer.
    assertEquals(0, files.runAndWrite("clock-cancel", "b.org:1"));
    Files.writeString(preferences, "clock.when_another_runs = \"stop\"\n");
    assertEquals(0, files.runAndWrite(two));
    assertEquals(running, files.read("b.org"));
    assertEquals(
        0, files.runAndWrite("clock-in", "b.org:5", "--preferences", preferences.toString()));
    assertTrue(files.read("b.org").contains("--[2024-02-29 Thu 14:05] =>  0:00\n"));
  }

  @Test
  void aDayIsCreatedWithAProperty() throws IOException {
    files.write("a.org", "* One\n");
    String[] day = {
      "create-day-with-property",
      "a.org",
      "--date",
      "2024-03-01",
      "--key",
      "Mood",
      "--value",
      "calm"
    };
    files.assertDryRun(0, day);
    assertEquals(0, files.runAndWrite(day), files.err);
    String text = files.read("a.org");
    assertTrue(text.startsWith("* One\n* 2024\n** 2024-03 March\n*** 2024-03-01 Friday\n"), text);
    assertTrue(text.contains("Friday\n:PROPERTIES:\n:Mood:"), text);
    assertTrue(text.endsWith("calm\n:END:\n"), text);

    files.assertDryRun(
        2,
        "create-day-with-property",
        "a.org:1",
        "--date",
        "2024-03-01",
        "--key",
        "K",
        "--value",
        "v");
    files.assertDryRun(
        2,
        "create-day-with-property",
        "a.org",
        "--date",
        "2024-03-02",
        "--key",
        "ID",
        "--value",
        "v");
  }

  @Test
  void aDayIsCreatedInAFileThatMayBeNew() throws IOException {
    String tree = "* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n";
    files.write("a.org", "* One\n");
    String[] there = {"create-day", "a.org", "--date", "2024-02-29"};
    files.assertDryRun(0, there);
    assertTrue(files.out.contains("outcome  would be written\n"), files.out);
    assertEquals(0, files.runAndWrite(there), files.err);
    assertEquals("* One\n" + tree, files.read("a.org"));
    files.assertDryRun(0, there);
    assertTrue(files.out.contains("outcome  no change\n"), files.out);

    String[] missing = {"create-day", "new.org", "--date", "2024-02-29"};
    files.assertDryRun(2, missing);
    assertTrue(files.err.contains("the file does not exist: --create makes it"), files.err);
    assertEquals(2, files.runAndWrite(missing));
    assertFalse(files.texts().containsKey("new.org"));
    String[] created = ApplyFiles.with(missing, "--create");
    files.assertDryRun(0, created);
    assertEquals(0, files.runAndWrite(created), files.err);
    // As oracle capture-new-file-datetree.
    assertEquals("\n" + tree, files.read("new.org"));

    files.assertDryRun(2, "create-day", "a.org:1", "--date", "2024-02-29");

    String[] week = {"create-period", "a.org", "--period", "weekly", "--date", "2024-12-30"};
    files.assertDryRun(0, week);
    assertEquals(0, files.runAndWrite(week), files.err);
    assertEquals("* One\n" + tree + "* 2025\n** 2025-W01\n", files.read("a.org"));
    files.assertDryRun(2, "create-period", "a.org", "--period", "daily", "--date", "2024-12-30");
  }

  @Test
  void aRefusalHasItsNameAndItsPlace() throws IOException {
    files.write("a.org", SMALL);
    files.assertDryRun(1, "set-state", "a.org:3", "--state", "UNKNOWN");
    assertTrue(files.out.contains("  outcome  refused UNKNOWN_STATE at line 3, byte "), files.out);
    assertEquals(1, files.runAndWrite("set-state", "a.org:3", "--state", "UNKNOWN"));
    assertTrue(files.out.contains("  outcome  refused UNKNOWN_STATE at line 3, byte "), files.out);
    assertEquals(SMALL, files.read("a.org"));
  }

  @Test
  void aTaskThatHasToWaitIsRefused() throws IOException {
    String text = "* TODO Plan\n** TODO One\n- [ ] box\n";
    files.write("a.org", text);
    Path preferences = files.data.resolveSibling("waiting.toml");
    Files.writeString(
        preferences,
        "todo.enforce_dependencies = true\ntodo.enforce_checkbox_dependencies = true\n");
    for (List<String> each :
        List.of(
            List.of("a.org:1", "BLOCKED_BY_CHILD"), List.of("a.org:2", "BLOCKED_BY_CHECKBOX"))) {
      String[] change = {
        "set-state", each.getFirst(), "--state", "DONE", "--preferences", preferences.toString()
      };
      files.assertDryRun(1, change);
      assertTrue(files.out.contains("  outcome  refused " + each.getLast() + " at "), files.out);
      assertEquals(1, files.runAndWrite(change));
      assertEquals(text, files.read("a.org"));
    }
  }

  @Test
  void nothingToChangeIsNoError() throws IOException {
    files.write("a.org", SMALL);
    files.assertDryRun(0, "set-title", "a.org:3", "--title", "Quorvex");
    assertTrue(files.out.contains("  outcome  no change\n"), files.out);
    assertEquals(0, files.runAndWrite("set-title", "a.org:3", "--title", "Quorvex"));
    assertEquals(SMALL, files.read("a.org"));
  }

  @Test
  void anIdentifierIsNeverGivenTwice() throws IOException {
    files.write("a.org", SMALL);
    files.assertDryRun(1, "ensure-id", "a.org:10", "--id", "snarf");
    files.assertDryRun(1, "set-property", "a.org:10", "--key", "id", "--value", "snarf");
    assertEquals(0, files.runAndWrite("ensure-ids", "a.org"));
    String text = files.read("a.org");
    assertEquals(
        3,
        Pattern.compile("(?m)^:ID: +\\S+$")
            .matcher(text)
            .results()
            .map(m -> m.group())
            .distinct()
            .count());
  }

  @Test
  void aVersionIsRestoredWholeOrByEntryOrAsANewFile() throws IOException {
    files.write("a.org", SMALL);
    String version = SMALL.replace("Text <", "Quorvex <").replace("* Last\n", "* Last");
    Files.writeString(files.place.resolve("v.txt"), version);
    String[] whole = {"restore-version", "a.org", "--version-file", "v.txt"};
    String[] entry = {"restore-entry", "a.org", "--version-file", "v.txt", "--entry", "3"};
    String[] gone = {"restore-file", "gone.org", "--version-file", "v.txt"};
    for (String[] words : List.of(whole, entry)) {
      files.assertDryRun(0, words);
      assertFalse(files.out.contains("Quorvex"), files.out);
      assertTrue(files.out.contains("would be written"), files.out);
      files.assertDryRun(0, ApplyFiles.with(words, "--diff"));
      assertTrue(files.out.contains("+Quorvex"), files.out);
    }
    // No new file is without its last newline.
    files.assertDryRun(1, gone);
    files.assertDryRun(1, "restore-file", "A.org", "--version-file", "v.txt");
    files.assertDryRun(2, "restore-version", "gone.org", "--version-file", "v.txt");
    files.assertDryRun(2, "restore-version", "a.org");
    files.assertDryRun(2, "restore-version", "a.org", "--version-file", "none.txt");
    files.assertDryRun(2, "restore-entry", "a.org", "--version-file", "v.txt", "--entry", "4");

    assertEquals(0, files.runAndWrite(entry), () -> files.out + files.err);
    assertEquals(SMALL.replace("Text <", "Quorvex <"), files.read("a.org"));
    assertEquals(0, files.runAndWrite(entry));
    assertTrue(files.out.contains("no change"), files.out);
    assertEquals(0, files.runAndWrite(whole), () -> files.out + files.err);
    assertEquals(version, files.read("a.org"));

    Files.writeString(files.place.resolve("v.txt"), SMALL);
    assertEquals(0, files.runAndWrite(gone), () -> files.out + files.err);
    assertEquals(SMALL, files.read("gone.org"));
    files.assertDryRun(1, gone);
    assertTrue(files.out.contains("FILE_EXISTS"), files.out);
  }

  /** The operation sees one file; the command knows the others. */
  @Test
  void anEntryThatMovedToAnotherFileDoesNotComeBackBesideItself() throws IOException {
    files.write("a.org", "* Rest\n");
    files.write("b.org", SMALL);
    Files.writeString(files.place.resolve("v.txt"), SMALL);
    files.assertDryRun(1, "restore-entry", "a.org", "--version-file", "v.txt", "--entry", "3");
    assertTrue(files.err.contains("ID_ALREADY_USED"), files.err);
  }

  @Test
  void textsAreWrittenAsTheyAreGiven() throws IOException {
    assertEquals(0, files.runAndWrite("create-file", "new.org", "--body", "* One\nText\n"));
    assertEquals("* One\nText\n", files.read("new.org"));
    assertEquals(0, files.runAndWrite("edit-body", "new.org:1", "--body", "Other\n"));
    assertEquals("* One\nOther\n", files.read("new.org"));
  }

  @Test
  void aTemplateOfThePreferencesIsFilled() throws IOException {
    files.write("a.org", "* Inbox\n");
    Path preferences = files.place.resolve("p.toml");
    Files.writeString(
        preferences,
        """
        [[capture.template]]
        key = "t"
        name = "Task"
        target = { file = "a.org", outline = ["Inbox"] }
        keyword = "TODO"
        """);
    int status =
        files.runAndWrite(
            "capture-entry",
            "--template",
            "t",
            "--title",
            "New",
            "--preferences",
            preferences.toString());
    assertEquals(0, status, () -> files.out + files.err);
    assertTrue(files.read("a.org").startsWith("* Inbox\n** TODO New\n"), files.read("a.org"));
  }

  @Test
  void bothHalvesOfAMoveGoTogether() throws IOException {
    files.write("a.org", SMALL);
    files.write("b.org", "* Here\n");
    Files.write(files.org.resolve("bad.org"), new byte[] {'*', ' ', (byte) 0xFF, '\n'});
    files.assertDryRun(1, "refile-entry", "a.org:11", "--to", "bad.org");
    files.assertDryRun(0, "refile-entry", "a.org:11", "--to", "b.org:1");
    assertTrue(files.out.endsWith("both files would be written, in this order\n"), files.out);
    assertTrue(files.out.indexOf("b.org") < files.out.indexOf("a.org"), files.out);
  }

  @Test
  void theDifferenceIsPrintedOnDemandOnly() throws IOException {
    files.write("a.org", SMALL);
    files.assertDryRun(0, "set-title", "a.org:11", "--title", "New", "--diff");
    assertTrue(
        files.out.endsWith(
            """
              lines    +1 -1
            @@ -8,4 +8,4 @@
             Text <2024-03-01 Fri> and <2024-03-02 Sat>.
             - [ ] item
             ** Child
            -* Last
            +* New
            """),
        files.out);
  }

  /** Every entry of the example and of the fixtures, with operations that touch each part. */
  @Test
  void noTextOfTheFilesIsPrinted() throws IOException {
    Path demo = Path.of(System.getProperty("orgami.examples.directory")).resolve("demo.org");
    List<String> texts = new ArrayList<>(List.of(Files.readString(demo)));
    for (String name :
        List.of("diagnostics.org", "reading-log.org", "tables.org", "timestamp-forms.org")) {
      try (var stream = getClass().getResourceAsStream("/synthetic/" + name)) {
        texts.add(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    int written = 0;
    for (String text : texts) {
      files.write("demo.org", text);
      Set<String> words = new TreeSet<>();
      Pattern.compile("[\\p{L}\\p{N}_]{3,}")
          .matcher(text.toLowerCase())
          .results()
          .forEach(word -> words.add(word.group()));
      words.removeAll(VOCABULARY);
      assertTrue(words.size() > 5, "words: " + words.size());
      List<Integer> headlines = new ArrayList<>();
      String[] lines = text.split("\n", -1);
      for (int i = 0; i < lines.length; i++) {
        if (lines[i].matches("\\*+ .*")) {
          headlines.add(i + 1);
        }
      }
      // A few entries at most: each run reads the file again.
      int step = Math.max(1, headlines.size() / 12);
      for (int i = 0; i < headlines.size(); i += step) {
        String entry = "demo.org:" + headlines.get(i);
        for (String[] change :
            List.of(
                new String[] {"set-state", entry, "--state", "DONE"},
                new String[] {"set-state", entry, "--state", "UNKNOWN"},
                new String[] {"set-tags", entry, "--tags", "qz"},
                new String[] {"set-title", entry, "--title", "qz"},
                new String[] {"add-note", entry, "--note", "qz"},
                new String[] {"delete-subtree", entry},
                new String[] {"archive-add", entry},
                new String[] {"demote-entry", entry})) {
          files.run(change);
          written += files.out.contains("would be written") ? 1 : 0;
          assertPrintsNoText(words, change[0]);
        }
      }
    }
    assertTrue(written > 100, "planned: " + written);
  }

  private void assertPrintsNoText(Set<String> words, String operation) {
    assertEquals("", files.err);
    for (String line : files.out.lines().toList()) {
      assertTrue(LINE.matcher(line).matches(), "an unexpected line after " + operation);
    }
    Set<String> printed = new TreeSet<>();
    files
        .out
        .lines()
        // The names of operations and of refusals, and the hashes, are matched above.
        .filter(line -> line.startsWith("  ") && !line.contains("sha256"))
        .map(line -> line.replaceAll("refused [A-Z_]+", "refused"))
        .map(line -> line.replaceAll("needs input .*", ""))
        .flatMap(line -> Stream.of(line.toLowerCase().split("[^\\p{L}\\p{N}_]+")))
        .filter(word -> !word.matches("\\d*"))
        .forEach(printed::add);
    printed.retainAll(words);
    assertEquals(Set.of(), printed);
  }

  @Test
  void aFileThatEmacsHoldsIsWrittenAsThePreferencesSay() throws IOException {
    files.write("a.org", SMALL);
    // The lock of an Emacs on another machine, which nothing can tell to be gone.
    Path lock = files.org.resolve(".#a.org");
    String holder = "someone@elsewhere.example.4242:1700000000";
    try {
      Files.createSymbolicLink(lock, Path.of(holder));
    } catch (InvalidPathException e) {
      // On Windows no link leads to such a name, and Emacs writes a file.
      Files.writeString(lock, holder);
    }
    String[] change = {"set-title", "a.org:3", "--title", "New"};

    files.assertDryRun(0, change);
    assertTrue(files.out.contains("  warning  emacs.locked\n"), files.out);

    Path preferences = files.place.resolve("p.toml");
    Files.writeString(preferences, "emacs.lock_files = \"refuse\"\n");
    String[] refused = ApplyFiles.with(change, "--preferences", preferences.toString());
    files.assertDryRun(1, refused);
    assertTrue(files.out.contains("  outcome  refused BY_POLICY emacs.locked\n"), files.out);
    assertEquals(1, files.runAndWrite(refused));
    assertTrue(files.out.contains("  outcome  refused BY_POLICY emacs.locked\n"), files.out);
    assertEquals(SMALL, files.read("a.org"));

    String[] despite = ApplyFiles.with(refused, "--despite-lock");
    files.assertDryRun(0, despite);
    assertEquals(0, files.runAndWrite(despite));
    assertTrue(files.out.contains("  warning  emacs.locked\n"), files.out);
    assertTrue(files.read("a.org").contains("* TODO [#B] New"));
  }

  @Test
  void nothingIsWrittenWhileAnotherInstanceWrites() throws IOException {
    files.write("a.org", SMALL);
    Workspace workspace =
        Workspace.open(
            new WorkspaceSettings(
                List.of(files.org), List.of("**/*.org"), List.of(), List.of(), 1 << 20),
            (_, _) -> SyntaxSettings.DEFAULTS,
            Runnable::run);
    WriteCoordinator other =
        WriteCoordinator.open(
            workspace,
            files.data,
            new Retention(1, 1),
            EmacsPolicy.of(WhenLocked.IGNORE),
            Runnable::run);
    try {
      assertEquals(1, files.runAndWrite("set-title", "a.org:3", "--title", "New"));
      assertTrue(files.out.contains("  outcome  refused OTHER_INSTANCE"), files.out);
      assertEquals(SMALL, files.read("a.org"));
    } finally {
      other.shutDown().join();
    }
    assertEquals(0, files.runAndWrite("set-title", "a.org:3", "--title", "New"));
  }

  @Test
  void theJournalIsNeverAmongTheFiles() throws IOException {
    files.write("a.org", SMALL);
    Files.createSymbolicLink(files.place.resolve("link"), files.org);
    for (Path data :
        List.of(files.org, files.org.resolve("data"), files.place.resolve("link/data"))) {
      files.assertDryRun(
          2, "set-title", "a.org:3", "--title", "New", "--write", "--data", data.toString());
    }
    Path preferences = files.place.resolve("p.toml");
    Files.writeString(preferences, "safety.dry_run = true\n");
    Map<String, String> before = files.state();
    assertEquals(
        2,
        files.runAndWrite(
            "set-title", "a.org:3", "--title", "New", "--preferences", preferences.toString()));
    assertEquals(before, files.state());
  }

  @Test
  void theHelpNamesEveryOperation() {
    assertEquals(0, files.runAsWritten(List.of("--help")));
    for (String name : OperationTable.BY_NAME.keySet()) {
      assertTrue(files.out.contains(name), name);
    }
    for (VersionChange.Kind kind : VersionChange.Kind.values()) {
      assertTrue(files.out.contains(kind.word()), kind.word());
    }
  }
}
