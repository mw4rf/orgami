package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.controls.ChangeSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TimestampNode;

/** The unfinished entries of past days, moved to today. The day is Thursday 29 February 2024. */
@ExtendWith(HeadlessFx.class)
class OverdueActionsTest {
  private static final CommandId ID = CommandId.MOVE_OVERDUE_TO_TODAY;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    today("2024-02-29");
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  private void today(String day) {
    files.today = LocalDate.parse(day);
    files.clock = Clock.fixed(Instant.parse(day + "T14:05:00Z"), ZoneOffset.UTC);
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private Command command() {
    return at.window.commands().get(ID);
  }

  private boolean disabled() {
    return HeadlessFx.call(() -> command().disabled().get());
  }

  /** Runs the command and returns all that the sheet says. */
  private List<String> ask() {
    HeadlessFx.waitUntil("command", () -> !command().disabled().get());
    at.run(ID);
    HeadlessFx.waitUntil("sheet", () -> at.sheet().isPresent());
    HeadlessFx.awaitLayout(at.scene);
    return HeadlessFx.call(() ->
        EntryWindow.all(at.sheet().orElseThrow())
            .filter(Label.class::isInstance)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private void agree() {
    at.press(at.button(messages.text("overdue.yes")));
  }

  private void await(String name, String text) {
    HeadlessFx.waitUntil(name, () -> read(name).equals(text));
    HeadlessFx.waitUntil(
        "idle", () -> !at.window.commands().get(CommandId.CAPTURE).disabled().get());
    HeadlessFx.awaitLayout(at.scene);
  }

  @Test
  void onlyTheScheduledDatesOfOpenEntriesMoveAndAllIsOneStep() {
    String a =
        """
        #+TODO: TODO WAIT | DONE GONE
        * TODO A1
        SCHEDULED: <2024-02-26 Mon 10:00-11:30 +1w> DEADLINE: <2024-02-20 Tue 09:00>
        * WAIT A2
        SCHEDULED: <2024-01-10 Wed 08:15 -2d>
        * GONE A3
        SCHEDULED: <2024-02-26 Mon>
        * A4
        SCHEDULED: <2024-02-26 Mon>
        * TODO A5
        SCHEDULED: <2024-02-29 Thu 09:00>
        * TODO A6
        DEADLINE: <2024-02-20 Tue>
        * TODO A7
        SCHEDULED: <2024-03-01 Fri>
        * TODO A8 :ARCHIVE:
        SCHEDULED: <2024-02-26 Mon>
        """;
    String b = "* TODO B1\nSCHEDULED: <2024-02-28 Wed>\n";
    files.write("b.org", b);
    at = EntryWindow.of(files, messages, a, "[log]\nreschedule = \"none\"\n");

    List<String> said = ask();
    assertEquals(
        List.of(
            "Move 3 unfinished entries to today?",
            "A1\nA2\nB1",
            messages.count("overdue.files", 2) + "\n" + messages.count("overdue.repeating", 1)),
        said);
    at.press(at.button(messages.text("note.cancel")));
    assertEquals(List.of(a, b), List.of(read("a.org"), read("b.org")));

    ask();
    Snapshots.save("overdue", at.scene);
    agree();
    await("b.org", "* TODO B1\nSCHEDULED: <2024-02-29 Thu>\n");
    String moved =
        a.replace("<2024-02-26 Mon 10:00-11:30 +1w>", "<2024-02-29 Thu 10:00-11:30 +1w>")
            .replace("<2024-01-10 Wed 08:15 -2d>", "<2024-02-29 Thu 08:15 -2d>");
    assertEquals(moved, read("a.org"));
    assertTrue(at.sheet().isEmpty());
    HeadlessFx.waitUntil(
        "selection",
        () ->
            at.list().selectedRows().stream()
                .map(EntryRow::plainTitle)
                .collect(Collectors.toSet())
                .equals(Set.of("A1", "A2", "B1")));
    HeadlessFx.waitUntil("nothing is left to move", () -> command().disabled().get());

    at.run(CommandId.UNDO);
    await("a.org", a);
    assertEquals(b, read("b.org"));
    assertTrue(
        HeadlessFx.call(() -> at.window.commands().get(CommandId.UNDO).disabled().get()),
        "one step");
  }

  @Test
  void withNothingToMoveTheCommandSaysWhy() {
    files.write("old.org_archive", "* TODO Old\nSCHEDULED: <2024-02-01 Thu>\n");
    at = EntryWindow.of(files, messages, "* DONE A1\nSCHEDULED: <2024-02-01 Thu>\n", "");
    assertTrue(disabled());
    assertEquals(
        messages.text("palette.reason.no-overdue"),
        HeadlessFx.call(() -> command().disabledReason().orElseThrow()));
  }

  /** What cannot be written is counted; what would lose something is told of as ever. */
  @Test
  void whatCannotMoveStaysAndIsTold() {
    files.write("old.org_archive", "* TODO Old\nSCHEDULED: <2024-02-01 Thu>\n");
    String locked = "* TODO B1\nSCHEDULED: <2024-02-01 Thu>\n* TODO B2\n";
    assertTrue(files.write("b.org", locked).toFile().setWritable(false));
    String range = "* TODO A2\nSCHEDULED: <2024-02-01 Thu>--<2024-02-03 Sat>\n";
    String going = "* TODO A3\nSCHEDULED: <2024-02-01 Thu>--<2024-03-03 Sun>\n";
    at =
        EntryWindow.of(
            files, messages, "* TODO A1\nSCHEDULED: <2024-02-01 Thu>\n" + range + going, "");
    assertEquals(
        messages.count("overdue.files", 1) + "\n" + messages.count("overdue.staying", 2),
        ask().getLast());
    agree();
    HeadlessFx.waitUntil("left out", () -> at.says("1 of 2 entries cannot be changed"));
    assertTrue(at.says("A2: " + messages.text("overdue.range")));
    HeadlessFx.awaitLayout(at.scene);
    at.press(at.button(messages.count("several.blocked.go-on", 1)));
    await("a.org", "* TODO A1\nSCHEDULED: <2024-02-29 Thu>\n" + range + going);
    assertEquals(locked, read("b.org"));
    HeadlessFx.waitUntil("banner", () -> at.window.banners().banners().size() == 1);
  }

  @Test
  void aDryRunShowsAPageForEachFile() {
    String a = "* TODO A1\nSCHEDULED: <2024-02-01 Thu>\n";
    String b = "* TODO B1\nSCHEDULED: <2024-02-01 Thu>\n";
    files.write("b.org", b);
    at = EntryWindow.of(files, messages, a, "[safety]\ndry_run = true\n");
    ask();
    agree();
    HeadlessFx.waitUntil(
        "pages",
        () ->
            at.sheet().filter(ChangeSheet.class::isInstance).stream()
                .anyMatch(sheet -> ((ChangeSheet) sheet).pages().size() == 2));
    assertEquals(List.of(a, b), List.of(read("a.org"), read("b.org")));
  }

  /** What is typed in the editor may be the text of one of the entries. */
  @Test
  void notWhileTheEditorIsOpen() {
    at = EntryWindow.of(files, messages, "* TODO A1\nSCHEDULED: <2024-02-01 Thu>\n", "");
    at.select("A1");
    assertFalse(disabled());
    at.run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> command().disabled().get());
  }

  // --- The samples -----------------------------------------------------------

  /** An entry of a sample: what the command may not change, and its scheduled date. */
  private record Known(
      Optional<String> state, String title, Optional<String> deadline, Optional<OrgTimestamp> day) {
    static Known of(EntryInfo entry) {
      return new Known(
          entry.keyword(),
          entry.title(),
          pair(entry, PlanningKeyword.DEADLINE).map(TimestampNode::value).map(Object::toString),
          pair(entry, PlanningKeyword.SCHEDULED).map(TimestampNode::value));
    }

    private static Optional<TimestampNode> pair(EntryInfo entry, PlanningKeyword which) {
      return entry
          .entry()
          .planning()
          .flatMap(line -> line.pair(which))
          .flatMap(PlanningPair::timestamp);
    }

    /** The titles are no business of a report. */
    @Override
    public String toString() {
      return "Known[]";
    }
  }

  private List<Known> known() {
    return Sample.entries(at.session).map(Known::of).toList();
  }

  private Map<Path, String> texts() {
    Collection<Path> all =
        HeadlessFx.call(() -> at.session.stateProperty().get().content().files().keySet());
    Map<Path, String> texts = new TreeMap<>();
    all.forEach(file -> texts.put(file, files.read(file)));
    return texts;
  }

  /** Whether an entry is done is for the states of the sample to say. */
  @ParameterizedTest
  @EnumSource
  void inASampleTheOpenEntriesOfPastDaysMove(Sample sample) {
    today("2030-05-15");
    sample.copyTo(files);
    at = EntryWindow.opened(files, messages);
    // One entry in each state that the preferences have.
    StringBuilder states = new StringBuilder();
    at.session
        .stateProperty()
        .get()
        .preferences()
        .todo()
        .sequences()
        .forEach(sequence ->
            Stream.concat(sequence.active().stream(), sequence.done().stream())
                .forEach(state ->
                    states
                        .append("* ")
                        .append(state.replaceFirst("\\(.*", ""))
                        .append(" Task\nSCHEDULED: <2024-02-01 Thu 09:00>\n")));
    files.refresh(at.session, files.write("states.org", states.toString()));
    Map<Path, String> texts = texts();
    List<EntryInfo> entries = Sample.entries(at.session).toList();
    List<Known> before = known();
    List<Integer> expected = new ArrayList<>();
    int done = 0;
    for (int i = 0; i < before.size(); i++) {
      EntryInfo entry = entries.get(i);
      if (before.get(i).day().filter(DateStamp.class::isInstance).isPresent()
          && entry.keyword().isPresent()
          && !entry.hidden()) {
        if (entry.file().settings().keywords().isDone(entry.keyword().get())) {
          done++;
        } else {
          expected.add(i);
        }
      }
      assertFalse(before.get(i).day().filter(DateRange.class::isInstance).isPresent());
    }
    assertTrue(expected.size() > 1, "too few to move");
    assertTrue(done > 0, "none is done");

    assertEquals(messages.count("overdue.title", expected.size()), ask().getFirst());
    agree();
    HeadlessFx.waitUntil("moved", () -> command().disabled().get() && at.sheet().isEmpty());
    HeadlessFx.waitUntil(
        "idle", () -> !at.window.commands().get(CommandId.CAPTURE).disabled().get());
    List<Known> after = known();
    for (int i = 0; i < before.size(); i++) {
      Known old = before.get(i);
      if (expected.contains(i)) {
        DateStamp was = (DateStamp) old.day().orElseThrow();
        DateStamp is = (DateStamp) after.get(i).day().orElseThrow();
        assertEquals(files.today, is.date().toLocalDate().orElseThrow());
        assertEquals(was.start(), is.start());
        assertEquals(was.end(), is.end());
        assertEquals(was.repeater(), is.repeater());
        assertEquals(was.delay(), is.delay());
        assertEquals(
            new Known(old.state(), old.title(), old.deadline(), Optional.empty()),
            new Known(
                after.get(i).state(),
                after.get(i).title(),
                after.get(i).deadline(),
                Optional.empty()));
      } else {
        assertTrue(old.equals(after.get(i)), "entry " + i + " has changed");
      }
    }
    at.run(CommandId.UNDO);
    HeadlessFx.waitUntil(
        "one step",
        () ->
            texts.entrySet().stream()
                .allMatch(file -> files.read(file.getKey()).equals(file.getValue())));
  }
}
