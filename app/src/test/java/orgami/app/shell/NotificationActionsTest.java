package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javafx.scene.Scene;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemNotifications.State;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeNotifications;
import orgami.app.testing.FakePresence;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.RecordingReminders;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.NotificationPreferences;
import orgami.engine.preferences.ReminderPreferences;
import orgami.store.Log;

/** The reminders as notifications, with a fake in place of those of the system. */
@ExtendWith(HeadlessFx.class)
class NotificationActionsTest {
  private static final String TEXT =
      """
      * TODO Water *the* plants
      SCHEDULED: <2026-12-02 Wed 11:00>
      * TODO Meeting of the choir
      SCHEDULED: <2026-12-02 Wed 12:00>
      """;
  private static final String RULE =
      """
      [[reminder]]
      query = "sched:any and not done"
      """;
  private static final String OFF = RULE + "[ui]\nnotifications = false\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private final SettableClock clock = new SettableClock("2026-12-02T09:30", ZoneOffset.UTC);
  private final RecordingReminders kept = new RecordingReminders();
  private final Messages messages = Messages.load(Language.ENGLISH);
  private FakeNotifications system = new FakeNotifications();
  private FakePresence presence = new FakePresence();
  private NativeTrials trials;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = clock;
    files.lastSeen = kept;
    file = files.write("a.org", TEXT);
  }

  @AfterEach
  void close() {
    HeadlessFx.run(() -> window.stage().close());
    trials.close();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String text) {
    files.preferences(
        text + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void open(String text) {
    preferences(text);
    session = files.session(Optional.empty());
    trials = new NativeTrials(files.data(), "1.0.0");
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      workbench.setPresence(presence, trials);
      workbench.setNotifications(system, trials);
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    settle();
  }

  private void openAgain(String text) {
    HeadlessFx.run(() -> window.stage().close());
    trials.close();
    files.close();
    system = new FakeNotifications();
    presence = new FakePresence();
    open(text);
  }

  private void change(String text) {
    var before = session.stateProperty().get().preferences();
    preferences(text);
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().equals(before));
    settle();
  }

  /** Waits until everything that was asked for is done: by the session, the trials, the system. */
  private void settle() {
    for (int i = 0; i < 2; i++) {
      AtomicBoolean answered = new AtomicBoolean();
      session.exportCalendar(_ -> answered.set(true));
      HeadlessFx.waitUntil("answer", answered::get);
      HeadlessFx.awaitLayout(scene);
      CompletableFuture<Object> tried = new CompletableFuture<>();
      trials.begin(NativePart.SYSTEM_CALENDAR, true, tried::complete);
      tried.join();
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void at(String local) {
    clock.set(local);
    session.refresh();
    settle();
  }

  private void awaitNotes(int count) {
    HeadlessFx.waitUntil("notifications", () -> system.notes.size() == count);
  }

  private void awaitState(State state) {
    String words =
        switch (state) {
          case ALLOWED -> "notifications.allowed";
          case NOT_ASKED -> "notifications.not-asked";
          case REFUSED -> "notifications.refused";
          case NOT_PACKAGED -> "notifications.not-packaged";
          case NO_ICON -> "notifications.no-icon";
          case FAILED -> "notifications.failed";
          case ENDED_THE_APPLICATION -> "notifications.ended";
          case OFF -> "";
        };
    String expected =
        switch (state) {
          case OFF -> "";
          case ALLOWED -> messages.text(words);
          default -> messages.text(words + ".title") + " " + messages.text(words + ".text");
        };
    HeadlessFx.waitUntil(
        "state " + state, () -> workbench.notificationWords().getValue().equals(expected));
  }

  private List<Banner> notices() {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.subject().kind() == Banner.Subject.Kind.NOTIFICATIONS)
            .toList());
  }

  private boolean hasReminderBanner() {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .anyMatch(banner -> banner.tone() == Banner.Tone.REMINDER));
  }

  private void press() {
    Banner.Action action = notices().getFirst().actions().getFirst();
    HeadlessFx.run(action.run()::run);
  }

  private Path record() {
    return files.data().resolve("trial-notifications.toml");
  }

  private boolean isOnTrial() {
    return Files.exists(record()) && files.read(record()).contains("version = \"1.0.0\"");
  }

  // --- Reminders ---------------------------------------------------------------

  @Test
  void aReminderIsShownOnceBesideTheWindow() {
    open(RULE);
    awaitState(State.ALLOWED);
    assertEquals(List.of(), notices());
    at("2026-12-02T11:00");
    awaitNotes(1);
    // Without the syntax of Org.
    assertEquals("Water the plants", system.notes.getFirst().title());
    assertEquals("Scheduled Today 11:00", system.notes.getFirst().body());
    assertTrue(hasReminderBanner());

    // Neither another look, nor another text, nor the entry that comes back.
    at("2026-12-02T11:01");
    files.edit(file, "* TODO Water", "* DONE Water");
    files.refresh(session, file);
    settle();
    HeadlessFx.waitUntil("gone", system.there::isEmpty);
    files.edit(file, "* DONE Water", "* TODO Water");
    files.refresh(session, file);
    settle();
    assertEquals(1, system.notes.size());

    at("2026-12-02T12:00");
    awaitNotes(2);
    assertEquals("Meeting of the choir", system.notes.getLast().title());
    assertFalse(system.calls.contains("ask"));
  }

  /** The tray has its icon a little after the start, when what was missed is told already. */
  @Test
  void whatFallsDueBeforeTheIconIsThereWaitsForIt() {
    kept.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    clock.set("2026-12-02T12:00");
    system.state = State.NO_ICON;
    open(RULE);
    awaitState(State.NO_ICON);
    HeadlessFx.run(() -> {
      var due = session.remindersProperty().get().due();
      assertEquals(2, due.size());
      session.dismissReminders(List.of(due.getFirst().reminder().id()));
    });
    settle();
    assertEquals(List.of(), system.notes);

    system.state = State.ALLOWED;
    system.change();
    awaitNotes(1);
    // Not the one that was dismissed meanwhile, and none a second time.
    assertEquals(List.of("Water the plants"), system.titles());
    system.change();
    settle();
    assertEquals(1, system.notes.size());
  }

  @Test
  void whatCameInTheQuietHoursIsToldOnceTheyEnd() {
    open(RULE + "[notifications]\nquiet_hours = \"10:00-12:30\"\nmost_at_once = 1\n");
    awaitState(State.ALLOWED);
    at("2026-12-02T11:00");
    at("2026-12-02T12:00");
    assertEquals(2, session.remindersProperty().get().due().size());
    assertEquals(List.of(), system.notes);
    at("2026-12-02T12:30");
    awaitNotes(1);
    assertEquals(List.of("2 reminders"), system.titles());
    at("2026-12-02T12:31");
    assertEquals(1, system.notes.size());
  }

  @Test
  void whatIsNotDueAnyMoreAtTheEndOfTheQuietHoursIsNotTold() {
    open(RULE + "[notifications]\nquiet_hours = \"10:00-12:30\"\n");
    awaitState(State.ALLOWED);
    at("2026-12-02T12:00");
    files.edit(file, "* TODO Water", "* DONE Water");
    files.refresh(session, file);
    settle();
    at("2026-12-02T12:30");
    awaitNotes(1);
    assertEquals(List.of("Meeting of the choir"), system.titles());
  }

  @Test
  void whatIsPutOffIsToldAgain() {
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    session.putOffReminders(
        List.of(session.remindersProperty().get().due().getFirst().reminder().id()),
        new ReminderPreferences.LeadTime(10, ReminderPreferences.Unit.MINUTE));
    settle();
    HeadlessFx.waitUntil("gone", system.there::isEmpty);
    at("2026-12-02T11:10");
    awaitNotes(2);
    assertEquals(List.of("Water the plants", "Water the plants"), system.titles());
  }

  @Test
  void whatWasToldIsNotToldAgainAfterARestart() {
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    openAgain(RULE);
    awaitState(State.ALLOWED);
    at("2026-12-02T11:05");
    assertEquals(List.of(), system.notes);
  }

  @Test
  void aMissedReminderSaysSo() {
    kept.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    clock.set("2026-12-02T11:30");
    open(RULE);
    awaitNotes(1);
    assertEquals("Scheduled Today 11:00\nMissed: Today 11:00", system.notes.getFirst().body());
  }

  @Test
  void manyAtOnceAreOneNotificationThatOpensTheList() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i <= NotificationPreferences.DEFAULTS.mostAtOnce(); i++) {
      text.append("* TODO Entry ").append(i).append("\nSCHEDULED: <2026-12-02 Wed 11:00>\n");
    }
    files.write("a.org", text.toString());
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    assertEquals(List.of("4 reminders"), system.titles());

    system.click(system.notes.getFirst());
    HeadlessFx.waitUntil("list", () -> window.sheets().openProperty().get());
    assertEquals(1, presence.count(FakePresence.Call.BRING_TO_FRONT));
  }

  /** The window is of the user alone; a notification may be seen by others. */
  @Test
  void aNotificationNamesNothingIfThePreferencesSaySo() {
    open(RULE + "[notifications]\nshow_title = false\n");
    at("2026-12-02T11:00");
    awaitNotes(1);

    var note = system.notes.getFirst();
    assertEquals(messages.text("notifications.without-title"), note.body());
    assertFalse((note.title() + note.body()).contains("plants"));
    assertFalse((note.title() + note.body()).contains("a.org"));
    assertTrue(note.sound());
    assertTrue(hasReminderBanner());
    // A click still finds the entry.
    system.click(note);
    HeadlessFx.waitUntil("selection", () -> !workbench.selectedEntriesProperty().get().isEmpty());
  }

  @Test
  void theSoundFollowsThePreferenceAtOnce() {
    open(RULE + "[notifications]\nsound = false\n");
    at("2026-12-02T11:00");
    awaitNotes(1);
    assertFalse(system.notes.getFirst().sound());

    change(RULE);
    at("2026-12-02T12:00");
    awaitNotes(2);
    assertTrue(system.notes.getLast().sound());
  }

  @ParameterizedTest
  @CsvSource({"1, 1", "2, 2", "3, 2"})
  void howManyAreSeparateIsThatOfThePreferences(int most, int expected) {
    files.write("a.org", TEXT.replace("12:00", "11:00"));
    open(RULE + "[notifications]\nmost_at_once = " + most + "\n");
    at("2026-12-02T11:00");
    awaitNotes(expected);
    assertEquals(expected == 1, system.titles().equals(List.of("2 reminders")));
  }

  @Test
  void aDismissedReminderTakesItsNotificationAway() {
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    HeadlessFx.run(() ->
        session.dismissReminders(
            session.remindersProperty().get().due().stream()
                .map(due -> due.reminder().id())
                .toList()));
    HeadlessFx.waitUntil("gone", system.there::isEmpty);
  }

  @Test
  void aClickGoesToTheEntryWhereItIsNow() {
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    files.edit(file, "* TODO Water", "* Something before\n* TODO Water");
    files.refresh(session, file);
    settle();

    system.click(system.notes.getFirst());
    HeadlessFx.waitUntil(
        "entry",
        () ->
            workbench.selectedEntriesProperty().get().stream()
                .anyMatch(entry -> entry.title().equals("Water *the* plants")));
    assertEquals(1, presence.count(FakePresence.Call.BRING_TO_FRONT));
    // It is not dismissed by that.
    assertEquals(1, HeadlessFx.call(() -> session.remindersProperty().get().due().size()));
  }

  // --- The preference ----------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"", OFF, RULE + "[safety]\ndry_run = true\n"})
  void nothingIsCalledNorSaidWhenThereIsNothingToShow(String text) {
    system.state = State.NOT_ASKED;
    open(text);
    at("2026-12-02T11:00");
    assertEquals(List.of(), system.calls);
    assertFalse(Files.exists(record()));
    assertEquals(List.of(), notices());
    awaitState(State.OFF);
  }

  @Test
  void aDryRunTakesThemAway() {
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    change(RULE + "[safety]\ndry_run = true\n");
    HeadlessFx.waitUntil("closed", () -> system.calls.contains("close"));
    awaitState(State.OFF);
    at("2026-12-02T12:00");
    assertEquals(1, system.notes.size());
    assertEquals(List.of(), notices());
  }

  @Test
  void whatWasDueBeforeTheyWereTurnedOnIsInTheWindowOnly() {
    open(OFF);
    at("2026-12-02T11:00");
    change(RULE);
    awaitState(State.ALLOWED);
    at("2026-12-02T12:00");
    awaitNotes(1);
    assertEquals(List.of("Meeting of the choir"), system.titles());
  }

  // --- Permission --------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(names = {"ALLOWED", "REFUSED"})
  void aStartDoesNotAskAndANoticeOffersTo(State answer) {
    system.state = State.NOT_ASKED;
    system.afterAsking = answer;
    open(RULE);
    awaitState(State.NOT_ASKED);
    at("2026-12-02T11:00");
    assertFalse(system.calls.contains("ask"));
    assertEquals(
        List.of("Reminders are not shown as notifications yet"),
        notices().stream().map(Banner::title).toList());

    press();
    awaitState(answer);
    assertTrue(system.calls.contains("ask"));
    // The user knows.
    assertEquals(List.of(), notices());
    at("2026-12-02T12:00");
    assertTrue(hasReminderBanner());
    if (answer == State.ALLOWED) {
      awaitNotes(1);
      assertEquals(List.of("Meeting of the choir"), system.titles());
    } else {
      assertEquals(List.of(), system.notes);
    }
  }

  @Test
  void turningThePreferenceOnAsks() {
    system.state = State.NOT_ASKED;
    open(OFF);
    change(RULE);
    awaitState(State.ALLOWED);
    assertTrue(system.calls.contains("ask"));
  }

  @ParameterizedTest
  @EnumSource(names = {"REFUSED", "NOT_PACKAGED", "NO_ICON"})
  void whatCannotBeIsSaidInThePreferencesOnlyAndMayChange(State state) {
    system.state = state;
    open(RULE);
    awaitState(state);
    at("2026-12-02T11:00");
    assertEquals(List.of(), notices());
    assertTrue(hasReminderBanner());
    HeadlessFx.waitUntil("trial", () -> !isOnTrial());

    system.state = State.ALLOWED;
    if (state == State.NO_ICON) {
      system.change();
      awaitState(State.ALLOWED);
    }
    at("2026-12-02T12:00");
    awaitNotes(state == State.NO_ICON ? 2 : 1);
    awaitState(State.ALLOWED);
  }

  // --- What goes wrong ---------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"open", "post"})
  void whatEndedTheApplicationIsLeftAloneUntilTheUserAsks(String call) {
    AtomicReference<String> left = new AtomicReference<>();
    system.before =
        now -> {
          if (now.equals(call)) {
            left.compareAndSet(null, files.read(record()));
          }
        };
    open(RULE);
    at("2026-12-02T11:00");
    HeadlessFx.waitUntil("call", () -> left.get() != null);
    assertTrue(left.get().contains("version = \"1.0.0\""));
    HeadlessFx.run(() -> window.stage().close());
    trials.close();
    files.write(record(), left.get().getBytes(StandardCharsets.UTF_8));

    openAgain(RULE);
    awaitState(State.ENDED_THE_APPLICATION);
    at("2026-12-02T12:00");
    assertEquals(List.of(), system.calls);
    assertEquals(
        List.of("The notifications of the system ended orgami last time, and stay off"),
        notices().stream().map(Banner::title).toList());

    press();
    awaitState(State.ALLOWED);
    assertEquals(List.of(), notices());
    HeadlessFx.waitUntil("trial", () -> !isOnTrial());
  }

  @Test
  void theRecordStaysUntilANotificationHasSettled() {
    List<Boolean> recorded = new CopyOnWriteArrayList<>();
    AtomicLong shown = new AtomicLong();
    system.before =
        call -> {
          recorded.add(isOnTrial());
          if (call.equals("post")) {
            shown.set(System.nanoTime());
          }
        };
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    HeadlessFx.waitUntil("trial", () -> !isOnTrial());
    assertTrue(System.nanoTime() - shown.get() > 900_000_000, "at once");
    assertFalse(recorded.contains(false));
  }

  @Test
  void aFailureIsSaidOnceAndNeverWithTheTitle() {
    List<String> logged = new CopyOnWriteArrayList<>();
    Log.sendTo(Optional.of((_, _, message) -> logged.add(message)));
    try {
      system.broken = true;
      open(RULE);
      at("2026-12-02T11:00");
      awaitState(State.FAILED);
      assertEquals(
          List.of("The notifications of the system failed"),
          notices().stream().map(Banner::title).toList());
      long calls = system.calls.size();
      at("2026-12-02T12:00");
      assertEquals(calls, system.calls.size());
      assertTrue(hasReminderBanner());
      assertTrue(logged.stream().anyMatch(line -> line.contains("notifications")));
      assertFalse(
          logged.stream().anyMatch(line -> line.contains("Water") || line.contains("choir")));
    } finally {
      Log.sendTo(Optional.empty());
    }
  }

  @Test
  void theEndOfTheWindowTakesThemAwayAndAClickIsForNobody() {
    open(RULE);
    at("2026-12-02T11:00");
    awaitNotes(1);
    HeadlessFx.run(() -> window.stage().close());
    // Not later: the process may end at once.
    assertEquals(List.of(), system.there);
    system.click(system.notes.getFirst());
    HeadlessFx.run(() -> {});
    assertEquals(0, presence.count(FakePresence.Call.BRING_TO_FRONT));
  }

  @Test
  void aSystemThatHangsDoesNotKeepTheWindow() {
    system.gate = new CountDownLatch(1);
    open(RULE);
    HeadlessFx.waitUntil("asked", () -> system.calls.contains("open"));
    HeadlessFx.run(() -> window.stage().close());
    assertFalse(system.calls.contains("close"));
    system.gate.countDown();
  }
}
