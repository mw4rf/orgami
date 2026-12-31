package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.session.Session;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Change.Answers;
import orgami.app.write.EachEntry.Answered;
import orgami.app.write.EachEntry.Done;
import orgami.app.write.EachEntry.Left;
import orgami.app.write.EachEntry.Possible;
import orgami.app.write.EachEntry.Sifted;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.Outcome.Question;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** One command on several entries: what cannot be changed is left out, and the rest is written. */
@ExtendWith(HeadlessFx.class)
class EachEntryTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Writer writer;
  private final List<Outcome> told = new ArrayList<>();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String settings, String... texts) {
    for (int i = 0; i < texts.length; i++) {
      files.write((char) ('a' + i) + ".org", texts[i]);
    }
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
    session = files.open();
    writer = session.writer();
    HeadlessFx.run(() -> writer.setOnOutcome((outcome, _) -> told.add(outcome)));
  }

  private SelectedEntry entry(String title) {
    return new SelectedEntry(
        HeadlessFx.call(() ->
            session.stateProperty().get().content().files().keySet().stream()
                .flatMap(path -> session.stateProperty().get().content().outline(path).stream())
                .flatMap(outline -> outline.entries().stream())
                .filter(info -> info.title().equals(title))
                .findFirst()
                .orElseThrow()));
  }

  private List<Change> toState(String state, String... titles) {
    return Arrays.stream(titles)
        .map(title -> Change.state(entry(title), Optional.of(state)))
        .toList();
  }

  private static List<Answered> steps(List<Change> changes) {
    return changes.stream()
        .map(change -> new Answered(change.entry(), change.operation().apply(Answers.NONE)))
        .toList();
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  private Sifted sift(List<Change> changes) {
    return ask(done -> writer.sift(changes, false, done));
  }

  private Done submit(List<Answered> steps, boolean overriding) {
    return ask(done -> writer.submitEach(steps, overriding, done));
  }

  private void back(boolean again) {
    HeadlessFx.run(again ? writer::redo : writer::undo);
    ask(done ->
        writer.alone(release -> {
          release.run();
          done.accept(true);
        }));
  }

  private void lock(String file, BooleanSupplier condition) {
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith(file) && condition.getAsBoolean()
                    ? new WritePolicy.Answer.Refuse(new WritePolicy.Reason("test.locked", ""))
                    : new WritePolicy.Answer.Allow();
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private static List<String> titles(List<Left> left) {
    return left.stream().map(one -> one.entry().info().title()).toList();
  }

  // --- Before the write --------------------------------------------------------

  @Test
  void whatCannotBeDoneIsKnownWithoutWriting() {
    String a = "#+TODO: TODO WAIT(w@) DONE\n* TODO A1\n* A2\n";
    String b = "* TODO B1\n* TODO B2\n";
    String c =
        "#+TODO: TODO WAIT | DONE\n* TODO C1\n" + "* TODO C2\nSCHEDULED: <2020-01-01 Wed ++1d>\n";
    open("", a, b, c);
    Sifted sifted = sift(toState("WAIT", "C1", "B2", "A2", "A1", "B1"));
    assertEquals(List.of("B1", "B2"), titles(sifted.left()));
    assertEquals(
        List.of("C1", "A1", "A2"),
        sifted.ready().stream().map(one -> one.change().entry().info().title()).toList());
    assertEquals(
        List.of(Set.of(), Set.of(Question.STATE_NOTE), Set.of(Question.STATE_NOTE)),
        sifted.ready().stream().map(Possible::questions).toList());
    assertEquals(
        List.of(Set.of(Question.MANY_REPETITIONS)),
        sift(toState("DONE", "C2")).ready().stream().map(Possible::questions).toList());
    assertEquals(List.of(a, b, c), List.of(read("a.org"), read("b.org"), read("c.org")));
    assertEquals(List.of(), told);
    assertFalse(HeadlessFx.call(() -> writer.undoableProperty().get().isPresent()));
  }

  @Test
  void aFileThatNothingMayBeWrittenToHasOneReason() {
    lock("b.org", () -> true);
    open("", "* A\n", "* B1\n* B2\n");
    Sifted sifted = sift(toState("TODO", "A", "B1", "B2"));
    assertEquals(List.of("B1", "B2"), titles(sifted.left()));
    assertTrue(sifted.left().stream().allMatch(Left::isOverridable));
    // One try for the file, and not one for each entry.
    assertEquals(1, sifted.left().stream().map(Left::why).distinct().count());
  }

  // --- The write -----------------------------------------------------------------

  @Test
  void severalFilesAreOneStep() {
    String a = "* A1\nText\n** A2\n* A3\n";
    String b = "* B1\n* B2\n";
    open("", a, b);
    Done done = submit(steps(toState("TODO", "A1", "A2", "B2")), false);
    assertEquals(List.of(), done.left());
    assertEquals(2, done.writes().size());
    assertTrue(done.undoable());
    assertEquals("* TODO A1\nText\n** TODO A2\n* A3\n", read("a.org"));
    assertEquals("* B1\n* TODO B2\n", read("b.org"));
    assertEquals(2, told.size());
    // The state of the session has them already.
    assertEquals(Optional.of("TODO"), entry("B2").info().keyword());
    back(false);
    assertEquals(List.of(a, b), List.of(read("a.org"), read("b.org")));
    assertFalse(HeadlessFx.call(() -> writer.undoableProperty().get().isPresent()));
    back(true);
    assertEquals("* TODO A1\nText\n** TODO A2\n* A3\n", read("a.org"));
    assertEquals("* B1\n* TODO B2\n", read("b.org"));
  }

  @Test
  void anEntryThatChangedMeanwhileIsLeftOutAndTheRestOfItsFileIsWritten() {
    open("", "* A1\n* A2\n", "* B1\n* B2\n* B3\n");
    List<Answered> steps = steps(toState("TODO", "A1", "B1", "B2", "B3"));
    files.write("b.org", "* B1\n* B2\nNew text\n* B3\n");
    Done done = submit(steps, false);
    assertEquals(List.of("B2"), titles(done.left()));
    assertEquals("* TODO A1\n* A2\n", read("a.org"));
    assertEquals("* TODO B1\n* B2\nNew text\n* TODO B3\n", read("b.org"));
    assertEquals(2, done.writes().size());
    back(false);
    assertEquals("* A1\n* A2\n", read("a.org"));
    assertEquals("* B1\n* B2\nNew text\n* B3\n", read("b.org"));
    back(true);
    assertEquals("* TODO B1\n* B2\nNew text\n* TODO B3\n", read("b.org"));
  }

  @Test
  void aFileThatIsRefusedDoesNotKeepTheNextOneFromItsWrite() {
    AtomicBoolean locked = new AtomicBoolean();
    lock("b.org", locked::get);
    open("", "* A\n", "* B1\n* B2\n", "* C\n");
    List<Change> changes = toState("TODO", "A", "B1", "B2", "C");
    assertEquals(4, sift(changes).ready().size());
    locked.set(true);
    Done done = submit(steps(changes), false);
    assertEquals(List.of("B1", "B2"), titles(done.left()));
    assertTrue(done.left().stream().allMatch(Left::isOverridable));
    assertEquals(
        List.of("* TODO A\n", "* B1\n* B2\n", "* TODO C\n"),
        List.of(read("a.org"), read("b.org"), read("c.org")));

    Done anyway = submit(steps(toState("TODO", "B1", "B2")), true);
    assertEquals(List.of(), anyway.left());
    assertEquals("* TODO B1\n* TODO B2\n", read("b.org"));
  }

  @Test
  void whereNothingCanBeWrittenThereIsNothingToUndo() {
    open("", "* A\n", "* B\n");
    List<Answered> steps = steps(toState("TODO", "A", "B"));
    files.write("a.org", "* A\nx\n");
    files.write("b.org", "* B\nx\n");
    Done done = submit(steps, false);
    assertEquals(List.of("A", "B"), titles(done.left()));
    assertEquals(List.of(), done.writes());
    assertFalse(done.undoable());
    assertInstanceOf(
        WriteResult.Refused.class, ((Outcome.Finished) done.left().getFirst().why()).result());
    assertFalse(HeadlessFx.call(() -> writer.undoableProperty().get().isPresent()));
  }

  @Test
  void aDryRunHasOnePreviewForEachFileAndWritesNothing() {
    open("[safety]\ndry_run = true\n", "* A1\n* A2\n", "* B\n");
    Map<String, String> before = new LinkedHashMap<>();
    before.put("a.org", read("a.org"));
    before.put("b.org", read("b.org"));
    Done done = submit(steps(toState("TODO", "A1", "A2", "B")), false);
    assertEquals(List.of(), done.writes());
    assertEquals(List.of(), done.left());
    assertEquals(2, done.previews().size());
    before.forEach((name, text) -> assertEquals(text, read(name)));
    assertFalse(HeadlessFx.call(() -> writer.undoableProperty().get().isPresent()));
    assertFalse(Files.exists(files.data().resolve("commands")), "nothing is on record");
  }

  /** Each of many entries is found in the file once, and the file is written once. */
  @Test
  void manyEntriesAreOneWrite() {
    int many = 500;
    StringBuilder text = new StringBuilder();
    StringBuilder wanted = new StringBuilder();
    for (int i = 0; i < many; i++) {
      text.append("* Entry ").append(i).append("\nText\n");
      wanted.append("* TODO Entry ").append(i).append("\nText\n");
    }
    open("", text.toString());
    List<EntryInfo> all =
        HeadlessFx.call(() ->
            session
                .stateProperty()
                .get()
                .content()
                .outline(files.root().resolve("a.org"))
                .orElseThrow()
                .entries());
    List<Change> changes =
        all.stream()
            .map(info -> Change.state(new SelectedEntry(info), Optional.of("TODO")))
            .toList();
    long start = System.nanoTime();
    assertEquals(many, sift(changes).ready().size());
    Done done = submit(steps(changes), false);
    long millis = (System.nanoTime() - start) / 1_000_000;
    assertEquals(1, done.writes().size());
    assertEquals(wanted.toString(), read("a.org"));
    assertTrue(millis < 20_000, millis + " ms");
  }

  // --- How far the undo goes --------------------------------------------------------

  private int undoable() {
    int steps = 0;
    while (HeadlessFx.call(() -> writer.undoableProperty().get().isPresent())) {
      back(false);
      steps++;
    }
    return steps;
  }

  private void writeStates(int count) {
    for (int i = 0; i < count; i++) {
      submit(steps(toState(i % 2 == 0 ? "TODO" : "DONE", "A")), false);
    }
  }

  @Test
  void theUndoGoesAsFarAsThePreferencesSay() {
    open("[edit]\nundo_levels = 20\n", "* A\n");
    writeStates(23);
    assertEquals(20, undoable());
    assertTrue(read("a.org").startsWith("* TODO A\n"), read("a.org"));
  }

  @Test
  void aLowerNumberForgetsTheOldestAtOnce() {
    open("", "* A\n");
    writeStates(23);
    files.preferences("edit.undo_levels = 20\n" + files.read(files.preferencesFile()));
    session.refresh();
    TestWorkspace.await(session, state -> state.preferences().edit().undoLevels() == 20);
    HeadlessFx.run(() -> {});
    assertEquals(20, undoable());
  }
}
