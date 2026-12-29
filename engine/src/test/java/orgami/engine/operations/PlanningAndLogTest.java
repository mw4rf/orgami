package orgami.engine.operations;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.PlanningKeyword;

/** The planning line and the logbook, on the cases of operations that are written later. */
class PlanningAndLogTest {
  private static final Map<String, OperationCase> CASES = OperationCase.all();

  /** A date on the planning line, as {@code org-schedule} and {@code org-deadline} write it. */
  private record Dated(PlanningKeyword what, Optional<Integer> day) implements Operation {
    @Override
    public String name() {
      return "set-date";
    }

    @Override
    public Outcome plan(Situation situation) {
      PlanBuilder plan = new PlanBuilder(situation.file().document());
      FormatPreferences format = situation.preferences().format();
      Metadata metadata = new Metadata(plan, situation.target(), format.adaptIndentation());
      if (day.isPresent()) {
        DateStamp date =
            new Stamps(format)
                .stamp(
                    true,
                    LocalDate.of(2024, 3, day.get()),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());
        metadata.add(what, date, PlanningKeyword.CLOSED);
      } else {
        metadata.removeDates(what);
      }
      metadata.write();
      return plan.build();
    }
  }

  /** A note, as {@code org-add-note} writes it. */
  private record Noted(NoteInput note) implements Operation {
    @Override
    public String name() {
      return "add-note";
    }

    @Override
    public Outcome plan(Situation situation) {
      if (!(note instanceof NoteInput.Text(String text))) {
        return new Outcome.NoChange();
      }
      PlanBuilder plan = new PlanBuilder(situation.file().document());
      FormatPreferences format = situation.preferences().format();
      EntryInfo entry = FileOutline.of(situation.file()).entries().get(situation.target());
      String heading = "Note taken on " + new Stamps(format).inactive(situation.now()).format();
      Metadata metadata = new Metadata(plan, situation.target(), format.adaptIndentation());
      new Logbook(plan, situation.target(), metadata)
          .add(LogText.lines(heading, text), LogRules.of(entry));
      return plan.build();
    }
  }

  private static final Map<String, Dated> DATES =
      Map.ofEntries(
          entry("schedule-adapt-indentation", scheduled(5)),
          entry("schedule-add", scheduled(5)),
          entry("schedule-add-indented-line", scheduled(5)),
          entry("schedule-add-next-to-others", scheduled(5)),
          entry("schedule-add-to-closed", scheduled(5)),
          entry("schedule-add-to-closed-only", scheduled(5)),
          entry("schedule-hostile-body-planning", scheduled(5)),
          entry("schedule-hostile-planning-under-drawer", scheduled(5)),
          entry("schedule-hostile-property-drawer-first", scheduled(5)),
          entry("schedule-log-none", scheduled(5)),
          entry("schedule-remove-log-none", new Dated(PlanningKeyword.SCHEDULED, Optional.empty())),
          entry("schedule-remove-spaces", new Dated(PlanningKeyword.SCHEDULED, Optional.empty())),
          entry("schedule-remove-absent", new Dated(PlanningKeyword.SCHEDULED, Optional.empty())),
          entry("deadline-add", new Dated(PlanningKeyword.DEADLINE, Optional.of(5))),
          entry("deadline-add-to-closed", new Dated(PlanningKeyword.DEADLINE, Optional.of(5))));

  private static Dated scheduled(int day) {
    return new Dated(PlanningKeyword.SCHEDULED, Optional.of(day));
  }

  @TestFactory
  Stream<DynamicTest> writesDatesAsEmacs() {
    return DATES.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .flatMap(one -> tests(CASES.get(one.getKey()), one.getValue()));
  }

  private static final List<String> NOTES =
      List.of(
          "note-adapt-indentation",
          "note-before-other-drawer",
          "note-body-records-oldest-first",
          "note-cancelled",
          "note-comment-line",
          "note-crlf",
          "note-empty",
          "note-existing",
          "note-existing-clock",
          "note-existing-clock-oldest-first",
          "note-existing-indented",
          "note-existing-lower-case",
          "note-existing-oldest-first",
          "note-headline-like-line",
          "note-lines",
          "note-new",
          "note-no-final-newline",
          "note-two-logbooks");

  @TestFactory
  Stream<DynamicTest> writesNotesAsEmacs() {
    return NOTES.stream()
        .map(CASES::get)
        .flatMap(one -> tests(one, new Noted(one.steps().getFirst().note())));
  }

  private static Stream<DynamicTest> tests(OperationCase one, Operation operation) {
    return one.profiles().stream()
        .map(profile ->
            DynamicTest.dynamicTest(
                one + ", " + profile,
                () -> {
                  Preferences preferences = Profiles.preferences(profile, one.settings());
                  OrgFile file = Harness.file(preferences, one.input());
                  OperationCase.Step step = one.steps().getFirst();
                  int entry = Replay.locate(file, step.target().orElseThrow(), 0);
                  assertEquals(
                      one.expected(profile),
                      Replay.after(operation, file, entry, preferences, step.time()).text());
                }));
  }

  private static Outcome outcome(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    OrgFile file = Harness.file(read, text);
    return Harness.run(operation, file, 0, read, CASES.get("note-new").steps().getFirst().time())
            instanceof Harness.Result.Unwritten(Outcome outcome)
        ? outcome
        : null;
  }

  private static Refusal refusal(Operation operation, String preferences, String text) {
    return outcome(operation, preferences, text) instanceof Outcome.Refused(Refusal reason, int _)
        ? reason
        : null;
  }

  @Test
  void refusesPlanningLinesThatOrgReadsOtherwise() {
    assertEquals(
        Refusal.UNUSUAL_PLANNING_LINE,
        refusal(scheduled(5), "", "* a\nscheduled: <2024-01-02 Tue>\n"));
    assertEquals(
        Refusal.UNUSUAL_PLANNING_LINE,
        refusal(scheduled(5), "", "* a\nSCHEDULED: [2024-01-02 Tue]\n"));
    assertEquals(
        Refusal.TEXT_BECOMES_PLANNING,
        refusal(
            new Dated(PlanningKeyword.SCHEDULED, Optional.empty()),
            "",
            "* a\nSCHEDULED: <2024-01-02 Tue>\nDEADLINE: <2024-01-02 Tue>\n"));
  }

  /** What Emacs does with the first of these is the case note-drawer-like-line. */
  @Test
  void refusesNotesThatWouldBeReadAsStructure() {
    for (String note : List.of("a\n:END:\nb", ":X:", "a\n#+begin_src x", "#+TODO: A | B", "a\rb")) {
      assertEquals(
          Refusal.NOTE_READ_AS_STRUCTURE,
          refusal(new Noted(new NoteInput.Text(note)), "log.into_drawer = \"LOGBOOK\"", "* a\n"),
          note);
    }
  }

  @Test
  void drawerNamesAreChecked() {
    assertEquals(
        Refusal.INVALID_DRAWER_NAME,
        refusal(
            new Noted(new NoteInput.Text("x")),
            "",
            "* a\n:PROPERTIES:\n:LOG_INTO_DRAWER: a b\n:END:\n"));
  }

  private static LogRules rules(String preferences, String text) {
    OrgFile file = Harness.file(orgami.engine.Files.preferences(preferences), text);
    return LogRules.of(FileOutline.of(file).entries().getLast());
  }

  /** The property replaces every setting of states, also when its value is nil or inherited. */
  @Test
  void loggingProperty() {
    String keywords = "#+TODO: TODO(t!) WAIT(w@/!) | DONE\n";
    LogRules own =
        rules(
            "log.done = \"note\"",
            keywords
                + "* a\n:PROPERTIES:\n:LOGGING: WAIT(/@) TODO(@) logdone NO(!)\n:END:\n** b\n");
    assertEquals(LogMode.TIME, own.done());
    assertEquals(LogMode.NONE, own.repeat());
    assertEquals(Map.of("TODO", LogMode.NOTE), own.enter());
    assertEquals(Map.of("WAIT", LogMode.NOTE), own.leave());
    assertEquals(LogMode.NOTE, own.ofChange(Optional.of("WAIT"), Optional.of("DONE")));

    LogRules none =
        rules("log.done = \"time\"", keywords + "* a\n:PROPERTIES:\n:LOGGING: nil\n:END:\n** b\n");
    assertFalse(none.followsStates());

    LogRules file = rules("log.done = \"time\"", keywords + "* a\n");
    assertEquals(Map.of("TODO", LogMode.TIME, "WAIT", LogMode.NOTE), file.enter());
    assertTrue(file.followsStates());
  }

  @Test
  void drawerProperty() {
    String drawer = "log.into_drawer = \"HISTORY\"";
    String entry = "* a\n:PROPERTIES:\n:LOG_INTO_DRAWER: %s\n:END:\n** b\n";
    assertEquals(Optional.of("HISTORY"), rules(drawer, "* a\n").drawer());
    assertEquals(Optional.empty(), rules(drawer, entry.formatted("nil")).drawer());
    assertEquals(Optional.of("LOGBOOK"), rules(drawer, entry.formatted("t")).drawer());
    assertEquals(Optional.of("OTHER"), rules(drawer, entry.formatted("OTHER")).drawer());
  }

  @Test
  void dayNamesFollowThePreferences() {
    Stamps english = new Stamps(FormatPreferences.DEFAULTS);
    assertTrue(english.canWriteDayNames());
    assertEquals(
        "<2024-02-29 Thu 09:05-10:00>",
        english
            .stamp(
                true,
                LocalDate.of(2024, 2, 29),
                Optional.of(new ClockTime(9, 5)),
                Optional.of(new ClockTime(10, 0)),
                Optional.empty(),
                Optional.empty())
            .format());
    Stamps french =
        new Stamps(orgami.engine.Files.preferences("format.day_names = \"fr\"").format());
    assertTrue(french.canWriteDayNames());
    // The runtime has no data for such a language, and answers in English.
    FormatPreferences unknown =
        new FormatPreferences(
            Locale.of("xx"), "%-10s %s", FormatPreferences.BlankBeforeEntry.AUTO, false, 0);
    assertFalse(new Stamps(unknown).canWriteDayNames());
  }
}
