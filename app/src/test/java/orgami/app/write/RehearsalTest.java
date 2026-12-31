package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Outcome.Blocked;
import orgami.app.write.Outcome.Obstacle;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.RestoreEntry;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.SourceText;
import orgami.store.Fingerprint;
import orgami.store.Preview;
import orgami.store.VersionRequests;
import orgami.store.WriteRequest;

/**
 * How long a capture or a change that was rehearsed may be written: as long as what it was made
 * with stands.
 */
@ExtendWith(HeadlessFx.class)
class RehearsalTest {
  private static final String BEFORE = "* A\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Path file;

  @BeforeEach
  void open() {
    files = new TestWorkspace(directory);
    file = files.write("a.org", BEFORE);
    preferences("");
    session = files.open();
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void preferences(String settings) {
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  private Capture.Ready rehearse() {
    Capture capture =
        new Capture(
            file,
            Optional.empty(),
            false,
            new CaptureEntry(
                new CaptureEntry.Target.TopLevel(),
                CaptureEntry.Position.LAST,
                NewEntry.titled("New")));
    Capture.Rehearsal rehearsal = ask(done -> session.writer().rehearse(capture, done));
    return rehearsal.ready().orElseThrow();
  }

  private Outcome write(Capture.Ready ready) {
    return ask(done -> session.writer().write(ready, done));
  }

  private void change(String settings, Predicate<SessionState> followed) {
    preferences(settings);
    session.refresh();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready && followed.test(state));
  }

  @Test
  void aVersionIsOnlyShownUnderADryRun() {
    change("[safety]\ndry_run = true\n", state -> state.preferences().safety().dryRun());
    byte[] version = "* Before\n".getBytes(StandardCharsets.UTF_8);
    Fingerprint compared = Fingerprint.of(BEFORE.getBytes(StandardCharsets.UTF_8));
    SettingsReader reader = new SettingsReader(Preferences.DEFAULTS);
    RestoreEntry entry =
        new RestoreEntry(
            reader.read(file, SourceText.of("* Before\n")).document(),
            0,
            reader.read(file, SourceText.of(BEFORE)).document());
    Path deleted = file.resolveSibling("deleted.org");
    for (WriteRequest request :
        List.of(
            VersionRequests.wholeFile(file, version, compared),
            new OperationRequests(Preferences.DEFAULTS, Clock.systemUTC()).onFile(entry, file),
            VersionRequests.deletedFile(deleted, version))) {
      Outcome outcome = ask(done -> session.writer().restore(request.file(), request, done));
      Outcome.Rehearsed rehearsed = assertInstanceOf(Outcome.Rehearsed.class, outcome);
      assertInstanceOf(Preview.Change.class, rehearsed.preview());
      assertEquals(BEFORE, files.read(file));
      assertFalse(Files.exists(deleted));
    }
  }

  private void assertRefused(Capture.Ready old) {
    Blocked blocked = assertInstanceOf(Blocked.class, write(old));
    assertEquals(Obstacle.CLOSED, blocked.obstacle());
    // Nor when the user insists.
    assertInstanceOf(Blocked.class, write(old.overridingPolicy()));
    assertEquals(BEFORE, files.read(file));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[capture.template]]\nname = \"Other\"\nkey = \"o\"\ntarget = { ask = true }\n",
        "[safety]\ndry_run = true\n",
        "[clock]\nin_state = \"NEXT\"\n",
        "[clock]\nout_state = \"WAIT\"\n"
      })
  void otherPreferencesForTheFilesEndIt(String settings) {
    var before = HeadlessFx.call(() -> session.stateProperty().get().preferences());
    Capture.Ready old = rehearse();
    change(settings, state -> !state.preferences().equals(before));
    assertRefused(old);
  }

  private static final String TEMPLATE =
      "[[capture.template]]\nname = \"Other\"\ntarget = { ask = true }\n";

  /** Each key that says what a new entry is or where it goes, changed alone. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "position = \"last-child\"",
        "asked_position = \"last-child\"",
        "default_template = \"Other\"",
        "default_keyword = \"TODO\"",
        "default_tags = [\"new\"]",
        "suggest = \"first-file\"",
        "recent_count = 0",
      })
  void aKeyThatChangesWhatACaptureWritesEndsIt(String key) {
    change(TEMPLATE, state -> !state.preferences().capture().templates().isEmpty());
    var before = HeadlessFx.call(() -> session.stateProperty().get().preferences().capture());
    Capture.Ready old = rehearse();
    change(
        "[capture]\n" + key + "\n" + TEMPLATE,
        state -> !state.preferences().capture().equals(before));
    assertRefused(old);
  }

  /** The keys that only change what is seen or asked. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "[capture]\nafter = \"nothing\"\n",
        "[capture]\nkeep_draft = false\n",
        "[capture]\nshow_preview = false\n",
        "[lists]\nkeyword_click = \"next\"\ndefault_sort = [\"priority\"]\nsoon_days = 3\n",
        "[edit]\nundo_levels = 20\nconfirm_delete = \"never\"\n",
        "[search]\nkind = \"tasks\"\n",
        "[dates]\nformat = \"iso\"\nprefer_future = false\nstart_on = \"tomorrow\"\n",
        "[links]\nfile_paths = \"absolute\"\n",
        "[calendar]\nplan_query = \"todo:any\"\n",
        "[calendar.gestures]\nnew_entry_with_end = true\ndrop_adds_end = false\n",
        "[editor]\ntab_writes = \"spaces\"\ncontinue_lists = false\nsave_on_focus_loss = false\n",
        "[menu_bar]\nitems = 9\n",
        "[report]\ncsv_separator = \"tab\"\n",
        "[command_palette]\nrows = 5\n",
        "[ui]\nstart_page = \"journal\"\nfocus_width = 900\n",
        "[ui.inspector]\nshow_source = true\n[ui.outline]\nshow_text = true\n",
      })
  void aKeyThatChangesNothingInAFileDoesNotEndIt(String settings) {
    var before = HeadlessFx.call(() -> session.stateProperty().get().preferences());
    Capture.Ready old = rehearse();
    change(settings, state -> !state.preferences().equals(before));
    assertInstanceOf(Outcome.Finished.class, write(old));
    assertEquals(BEFORE + "* New\n", files.read(file));
  }

  /** The folder and the preferences are the same as before, but were left in between. */
  @Test
  void aFolderThatIsOpenedAgainEndsIt() {
    Path other = directory.resolve("other");
    files.write(other.resolve("b.org"), "* B\n".getBytes(StandardCharsets.UTF_8));
    Capture.Ready old = rehearse();
    for (Path folder : List.of(other, files.root())) {
      session.open(List.of(folder));
      TestWorkspace.await(
          session,
          state ->
              state.phase() instanceof Ready
                  && state.content().files().keySet().stream()
                      .allMatch(shown -> shown.startsWith(folder)));
    }
    assertRefused(old);

    assertInstanceOf(Outcome.Finished.class, write(rehearse()));
    assertEquals(BEFORE + "* New\n", files.read(file));
  }

  /**
   * A change whose lines were shown is written as they were, alone or with others, or not at all.
   */
  @ParameterizedTest
  @CsvSource({
    "log.done;time, false, false",
    "log.done;time, true, false",
    "ui.theme;dark, false, true",
    "ui.theme;dark, true, true"
  })
  void aChangeIsWrittenAsItWasShownOrNotAtAll(String key, boolean each, boolean written) {
    var before = HeadlessFx.call(() -> session.stateProperty().get().preferences());
    SelectedEntry entry =
        new SelectedEntry(
            HeadlessFx.call(() ->
                session
                    .stateProperty()
                    .get()
                    .content()
                    .outline(file)
                    .orElseThrow()
                    .entries()
                    .getFirst()));
    Change plain = Change.state(entry, Optional.of("DONE"));
    Change.Rehearsal rehearsal = ask(done -> session.writer().rehearse(plain, done));
    Change shown = plain.on(rehearsal.basis());
    assertTrue(shown.basis().isPresent());
    preferences("");
    files.preferences(key.replace(";", " = \"") + "\"\n" + files.read(files.preferencesFile()));
    session.refresh();
    TestWorkspace.await(
        session, state -> state.phase() instanceof Ready && !state.preferences().equals(before));

    Outcome outcome;
    if (each) {
      EachEntry.Answered step =
          new EachEntry.Answered(
              entry, shown.operation().apply(Change.Answers.NONE), shown.basis());
      EachEntry.Done done =
          ask(answer -> session.writer().submitEach(List.of(step), false, answer));
      outcome = written ? done.writes().getFirst() : done.left().getFirst().why();
    } else {
      outcome = ask(done -> session.writer().submit(shown, done));
    }
    if (written) {
      assertInstanceOf(Outcome.Finished.class, outcome);
    } else {
      assertEquals(Obstacle.CLOSED, assertInstanceOf(Blocked.class, outcome).obstacle());
    }
    assertEquals(written ? "* DONE A\n" : BEFORE, files.read(file));
  }

  /** The files are not opened again for the appearance, and what was rehearsed is still right. */
  @Test
  void otherPreferencesForTheInterfaceDoNotEndIt() {
    Capture.Ready old = rehearse();
    change(
        "[ui]\ntheme = \"dark\"\n",
        state -> state.preferences().ui().theme() == InterfacePreferences.Theme.DARK);
    assertInstanceOf(Outcome.Finished.class, write(old));
    assertEquals(BEFORE + "* New\n", files.read(file));
  }
}
