package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.PlanningKeyword;

/** What the operations on dates decide where no oracle case speaks. */
class DatesTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final NoteInput UNASKED = new NoteInput.Unasked();
  private static final String LOG = "log.reschedule = \"time\"\nlog.redeadline = \"time\"";
  private static final String ASK = LOG.replace("time", "note");

  /** Returns the new text, or what the operation answers instead. */
  private static Object result(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    OrgFile file = Harness.file(read, text);
    return switch (Harness.run(operation, file, 0, read, NOW)) {
      case Harness.Result.Written(var after, var _) -> after.text();
      case Harness.Result.Unwritten(Outcome.Refused(Refusal reason, int _)) -> reason;
      case Harness.Result.Unwritten(Outcome.NeedsInput(Question question)) -> question;
      case Harness.Result.Unwritten(Outcome outcome) -> outcome;
      case Harness.Result.Stopped(var failures) -> failures;
    };
  }

  private static Optional<ClockTime> at(int hour, int minute) {
    return Optional.of(new ClockTime(hour, minute));
  }

  private static When march(int day) {
    return When.day(new OrgDate(2024, 3, day));
  }

  private static SetDate schedule(When when, NoteInput note) {
    return new SetDate(PlanningKeyword.SCHEDULED, when, Optional.empty(), Optional.empty(), note);
  }

  private static SetDate schedule(When when) {
    return schedule(when, UNASKED);
  }

  private static RemoveDate unschedule() {
    return new RemoveDate(PlanningKeyword.SCHEDULED, UNASKED);
  }

  private static MoveTimestamp move(String text, String written, DateMove move) {
    return new MoveTimestamp(text.indexOf(written), written, move);
  }

  @Test
  void refusesDatesThatDoNotExist() {
    When february30 = When.day(new OrgDate(2024, 2, 30));
    assertEquals(Refusal.INVALID_DATE, result(schedule(february30), "", "* a\n"));
    String text = "* a\n<2024-03-01 Fri>\n";
    assertEquals(
        Refusal.INVALID_DATE,
        result(move(text, "<2024-03-01 Fri>", new DateMove.To(february30)), "", text));
    assertEquals(
        Refusal.INVALID_DATE,
        result(move(text, "<2024-03-01 Fri>", new DateMove.ByDays(Integer.MAX_VALUE)), "", text));
  }

  /** The type of the argument excludes a time without a date; an end without a start remains. */
  @Test
  void refusesTimesThatMakeNoSense() {
    OrgDate day = new OrgDate(2024, 3, 5);
    for (When when :
        List.of(
            new When(day, Optional.empty(), at(9, 0)),
            new When(day, at(24, 0), Optional.empty()),
            new When(day, at(9, 60), Optional.empty()),
            new When(day, at(9, 0), at(9, 60)),
            new When(day, at(9, 0), at(9, 0)),
            new When(day, at(9, 0), at(8, 0)),
            new When(day, at(9, 0), at(30, 0)))) {
      assertEquals(Refusal.INVALID_TIME, result(schedule(when), "", "* a\n"));
    }
    assertEquals(
        "* a\nSCHEDULED: <2024-03-05 Tue 23:00-29:59>\n",
        result(schedule(new When(day, at(23, 0), at(29, 59))), "", "* a\n"));
  }

  @Test
  void sameDateChangesNothing() {
    Outcome nothing = new Outcome.NoChange();
    String planned = "* a\nSCHEDULED: <2024-03-05 Tue>\n";
    assertEquals(nothing, result(schedule(march(5)), LOG, planned));
    assertEquals(nothing, result(schedule(march(5)), ASK, planned));
    // It repeats: only the record that Emacs would write is new.
    assertEquals(nothing, result(schedule(march(5)), "", planned.replace("Tue", "Tue +1w")));
    assertEquals(nothing, result(unschedule(), LOG, "* a\nDEADLINE: <2024-03-05 Tue>\n"));
    String text = "* a\n<2024-03-01 Fri 9:00>\n";
    assertEquals(
        "* a\n<2024-03-01 Fri 09:00>\n",
        result(move(text, "<2024-03-01 Fri 9:00>", new DateMove.ByDays(0)), "", text));
    assertEquals(
        nothing,
        result(
            new SetWarning(PlanningKeyword.SCHEDULED, 3),
            "",
            "* a\nSCHEDULED: <2024-03-05 -3d>\n"));
  }

  @Test
  void asksForTheNoteThatIsWanted() {
    String text = "* a\nSCHEDULED: <2024-03-01 Fri> DEADLINE: <2024-03-01 Fri>\n";
    assertEquals(Question.SCHEDULE_NOTE, result(schedule(march(5)), ASK, text));
    assertEquals(Question.SCHEDULE_NOTE, result(unschedule(), ASK, text));
    assertEquals(
        Question.DEADLINE_NOTE,
        result(new RemoveDate(PlanningKeyword.DEADLINE, UNASKED), ASK, text));
    NoteInput note = new NoteInput.Text("x");
    assertEquals(Refusal.NOTE_NOT_EXPECTED, result(schedule(march(5), note), LOG, text));
    assertEquals(Refusal.NOTE_NOT_EXPECTED, result(schedule(march(1), note), ASK, text));
  }

  @Test
  void refusesToLoseTextOfThePlanningLine() {
    // Between CLOSED, which goes away, and the next item.
    assertEquals(
        Refusal.PLANNING_TEXT_LOST,
        result(
            schedule(march(5)),
            "",
            "* a\nCLOSED: [2024-01-02 Tue] at last DEADLINE: <2024-03-10 Sun>\n"));
    assertEquals(
        Refusal.PLANNING_TEXT_LOST,
        result(
            unschedule(),
            "",
            "* a\nDEADLINE: <2024-03-10 Sun> SCHEDULED: <2024-03-01 Fri> after\n"));
    // After the item that changes, at the end of the line.
    assertEquals(
        Refusal.PLANNING_TEXT_LOST,
        result(
            schedule(march(5)),
            "",
            "* a\nDEADLINE: <2024-03-10 Sun> SCHEDULED: <2024-03-01 Fri> or later\n"));
    assertEquals(
        Refusal.UNUSUAL_TIMESTAMP,
        result(schedule(march(5)), "", "* a\nSCHEDULED: <2024-03-01 Fri 10:00 or later>\n"));
  }

  @Test
  void refusesItemsThatOrgReadsOtherwise() {
    for (String item :
        List.of(
            "SCHEDULED:",
            "SCHEDULED:<2024-03-01 Fri>",
            "scheduled: [2024-03-01 Fri]",
            "SCHEDULED: <2024-03-01 Fri]",
            "SCHEDULED: <%%(diary-float 3 5 2)>",
            "SCHEDULED: <2024-03-01 Fri>--<2024-03-02 Sat>")) {
      String text = "* a\n" + item + "\n";
      assertEquals(Refusal.UNUSUAL_PLANNING_LINE, result(schedule(march(5)), "", text), item);
      assertEquals(Refusal.UNUSUAL_PLANNING_LINE, result(unschedule(), "", text), item);
    }
  }

  /** What stays of the line would be the start of something else, or hide the drawer below. */
  @Test
  void refusesToLeaveALineThatIsNotText() {
    for (String rest : List.of("* b", ":X:", "#+begin_example", "#+X: y")) {
      assertEquals(
          Refusal.PLANNING_READ_DIFFERENTLY,
          result(unschedule(), "", "* a\nSCHEDULED: <2024-03-01 Fri> " + rest + "\n"),
          rest);
    }
    String drawer = "\n:PROPERTIES:\n:X: y\n:END:\n";
    assertEquals(
        Refusal.PLANNING_READ_DIFFERENTLY,
        result(unschedule(), "", "* a\nSCHEDULED: <2024-03-01 Fri> later" + drawer));
    assertEquals(
        Refusal.TEXT_BECOMES_PLANNING,
        result(unschedule(), "", "* a\nSCHEDULED: <2024-03-01 Fri>\ndeadline: <2024-03-01 Fri>\n"));
  }

  @Test
  void writesCookiesThatAreGiven() {
    Interval week = new Interval(1, Interval.Unit.WEEK);
    Interval day = new Interval(1, Interval.Unit.DAY);
    Repeater repeater = new Repeater(Repeater.Kind.CATCH_UP, week, Optional.empty());
    assertEquals(
        "* a\nDEADLINE: <2024-03-05 Tue 09:00 ++1w -1d>\n",
        result(
            new SetDate(
                PlanningKeyword.DEADLINE,
                new When(new OrgDate(2024, 3, 5), at(9, 0), Optional.empty()),
                Optional.of(repeater),
                Optional.of(new Delay(false, day)),
                UNASKED),
            "",
            "* a\nDEADLINE: <2024-03-01 Fri +2m>\n"));
  }

  @Test
  void refusesAWarningWithoutItsDate() {
    SetWarning warning = new SetWarning(PlanningKeyword.DEADLINE, 3);
    assertEquals(Refusal.DATE_MISSING, result(warning, "", "* a\nSCHEDULED: <2024-03-01 Fri>\n"));
    assertEquals(Refusal.DATE_MISSING, result(warning, "", "* a\n"));
    for (String stamp : List.of("<2024-03-01 Fri --2d>", "<2024-03-01 Fri x y>", "[2024-03-01]")) {
      assertEquals(
          Refusal.UNUSUAL_TIMESTAMP, result(warning, "", "* a\nDEADLINE: " + stamp + "\n"));
    }
  }

  @Test
  void closedIsNotADateThatIsSet() {
    PlanningKeyword closed = PlanningKeyword.CLOSED;
    assertThrows(IllegalArgumentException.class, () -> new RemoveDate(closed, UNASKED));
    assertThrows(IllegalArgumentException.class, () -> new SetWarning(closed, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new SetDate(closed, march(5), Optional.empty(), Optional.empty(), UNASKED));
  }

  /** The language is one that no runtime knows. */
  @Test
  void refusesWithoutDayNames() {
    Preferences known = orgami.engine.Files.preferences(LOG);
    FormatPreferences format =
        new FormatPreferences(
            Locale.of("xx"),
            "%-10s %s",
            FormatPreferences.BlankBeforeEntry.AUTO,
            false,
            0,
            FormatPreferences.DurationDisplay.HOURS);
    Preferences unknown =
        new Preferences(
            known.workspace(),
            known.todo(),
            known.checkboxes(),
            known.tags(),
            known.priorities(),
            known.log(),
            known.clock(),
            format,
            known.durations(),
            known.ids(),
            known.startup(),
            known.dates(),
            known.properties(),
            known.agenda(),
            known.views(),
            known.lists(),
            known.search(),
            known.commandPalette(),
            known.edit(),
            known.projects(),
            known.capture(),
            known.refile(),
            known.archive(),
            known.attach(),
            known.notes(),
            known.links(),
            known.reminders(),
            known.notifications(),
            known.menuBar(),
            known.git(),
            known.history(),
            known.ical(),
            known.report(),
            known.calendar(),
            known.safety(),
            known.emacs(),
            known.ui(),
            known.editor(),
            known.diagnostics(),
            known.shortcuts());
    String text = "* a\nSCHEDULED: <2024-03-01 Fri>\n";
    OrgFile file = Harness.file(known, text);
    for (Operation operation :
        List.of(
            schedule(march(5)),
            unschedule(),
            move(text, "<2024-03-01 Fri>", new DateMove.ByDays(1)))) {
      Outcome outcome = operation.plan(new Situation(file, OptionalInt.of(0), unknown, NOW));
      assertEquals(
          Refusal.DAY_NAMES_MISSING, ((Outcome.Refused) outcome).reason(), operation.toString());
    }
  }

  @Test
  void movesBothDatesOfARange() {
    String text = "* a <2024-02-28 Wed 10:00>--<2024-03-02 Sat 12:00>\n";
    String range = "<2024-02-28 Wed 10:00>--<2024-03-02 Sat 12:00>";
    assertEquals(
        "* a <2024-03-01 Fri 10:00>--<2024-03-04 Mon 12:00>\n",
        result(move(text, range, new DateMove.ByDays(2)), "", text));
    assertEquals(
        "* a <2024-02-28 Wed 08:30>--<2024-03-02 Sat 10:30>\n",
        result(move(text, range, new DateMove.ByMinutes(-90)), "", text));
    assertEquals(
        Refusal.UNUSUAL_TIMESTAMP, result(move(text, range, new DateMove.To(march(1))), "", text));
  }

  /** Org would write a blank before the bracket, or lose the second one; no case shows which. */
  @Test
  void refusesToTypeADateOverCookiesThatAreApart() {
    for (String stamp : List.of("<2024-03-01 Fri  +1w>", "<2024-03-01 Fri +1w  -2d>")) {
      String text = "* a\n" + stamp + "\n";
      assertEquals(
          Refusal.UNUSUAL_TIMESTAMP,
          result(move(text, stamp, new DateMove.To(march(5))), "", text));
    }
  }

  @Test
  void movesATimestampInAnyPartOfAnEntry() {
    for (String text :
        List.of(
            "* TODO [#A] COMMENT a %s b :x:\nc\n",
            "* a\nclosed: [2024-01-02 Tue] deadline:  %s x\n",
            "* a\n- b\n  - %s :: c\n",
            "* a\n| b | %s |\n",
            "* a\n:X:\n%s\n:END:\n",
            "* a\r\nb %s",
            "* a\nCLOSED: [2024-01-02 Tue]\n:PROPERTIES:\n:X: y\n:END:\nDEADLINE: %s\n")) {
      String before = text.formatted("<2024-03-01 Fri +1w>");
      assertEquals(
          text.formatted("<2024-03-02 Sat +1w>") + (text.endsWith("\n") ? "" : "\r\n"),
          result(move(before, "<2024-03-01 Fri +1w>", new DateMove.ByDays(1)), LOG, before));
    }
  }

  @Test
  void refusesTimestampsThatBelongToSomethingElse() {
    String stamp = "<2024-03-01 Fri>";
    for (String text :
        List.of(
            "* a\n:PROPERTIES:\n:X: " + stamp + "\n:END:\n",
            "* a\n#+X: " + stamp + "\n",
            "* a\nCLOCK: " + stamp + "\n",
            "* a\n#+begin_example\n  clock: " + stamp + "\n#+end_example\n",
            "* a\n:LOGBOOK:\nCLOCK: " + stamp + "--<2024-03-01 Fri 10:00> =>  1:00\n:END:\n",
            "* a\nSCHEDULED: <2024-01-02 Tue> or " + stamp + "\n",
            "* a\n  #+end_x " + stamp + " \n",
            "* a\n#+begin_example\n#+begin_example " + stamp + "\n#+end_example\n")) {
      assertEquals(
          Refusal.TIMESTAMP_NOT_MOVABLE,
          result(move(text, stamp, new DateMove.ByDays(1)), "", text),
          text);
    }
  }

  @Test
  void refusesATimestampThatIsNotThere() {
    String stamp = "<2024-03-01 Fri>";
    DateMove move = new DateMove.ByDays(1);
    String text = "* a\n" + stamp + "\n* b\n" + stamp + "\n";
    int second = text.lastIndexOf(stamp);
    for (MoveTimestamp operation :
        List.of(
            new MoveTimestamp(-1, stamp, move),
            new MoveTimestamp(3, stamp, move),
            new MoveTimestamp(4, "<2024-03-02 Sat>", move),
            new MoveTimestamp(4, "", move),
            new MoveTimestamp(second, stamp, move),
            new MoveTimestamp(Integer.MAX_VALUE, stamp, move))) {
      assertEquals(Refusal.TIMESTAMP_NOT_FOUND, result(operation, "", text));
    }
  }

  @Test
  void refusesPartsThatOrgWouldDrop() {
    for (String stamp :
        List.of(
            "<2024-02-30 Fri>",
            "<2024-03-01 Fri 24:00>",
            "<2024-03-01 Fri 10:00-9:30>",
            "<2024-03-01 Fri 10:00 x>",
            "<2024-03-01 Fri +1w x>",
            "<2024-03-01 Fri +1w 10:00>",
            "<2024-03-01 Fri]",
            "<%%(diary-float 3 5 2)>")) {
      String text = "* a\n" + stamp + "\n";
      assertEquals(
          Refusal.UNUSUAL_TIMESTAMP,
          result(move(text, stamp, new DateMove.ByDays(1)), "", text),
          stamp);
    }
  }

  @Test
  void refusesToMoveATimeThatIsNotThere() {
    String text = "* a\n<2024-03-01 Fri>\n<2024-03-02 Sat 10:00>\n";
    DateMove until = new DateMove.Until(new ClockTime(11, 0));
    assertEquals(
        Refusal.TIME_MISSING,
        result(move(text, "<2024-03-01 Fri>", new DateMove.ByMinutes(5)), "", text));
    assertEquals(Refusal.TIME_MISSING, result(move(text, "<2024-03-01 Fri>", until), "", text));
    String range = "* a\n<2024-03-02 Sat 12:00-13:00>\n";
    assertEquals(
        Refusal.INVALID_TIME,
        result(move(range, "<2024-03-02 Sat 12:00-13:00>", until), "", range));
  }

  /** As the completion of a repeating entry does: several changes, one line in the plan. */
  @Test
  void changesOfThePlanningLineFollowEachOther() {
    String text =
        "* a\nCLOSED: [2024-01-02 Tue] SCHEDULED: <2024-03-01 Fri +1w> DEADLINE: <2024-03-02 Sat>\n";
    PlanBuilder plan = new PlanBuilder(Harness.file(Preferences.DEFAULTS, text).document());
    Metadata metadata = new Metadata(plan, 0, false);
    metadata.remove(PlanningKeyword.CLOSED);
    metadata.restamp(0, "<2024-03-08 Fri +1w>");
    metadata.restamp(1, "<2024-03-09 Sat>");
    assertThrows(IllegalStateException.class, metadata::end);
    metadata.write();
    assertEquals(
        "* a\nSCHEDULED: <2024-03-08 Fri +1w> DEADLINE: <2024-03-09 Sat>\n", applied(plan, text));

    PlanBuilder other = new PlanBuilder(Harness.file(Preferences.DEFAULTS, text).document());
    Metadata again = new Metadata(other, 0, false);
    for (PlanningKeyword word : PlanningKeyword.values()) {
      again.remove(word);
    }
    again.add(PlanningKeyword.DEADLINE, OrgTimestamp.parse("<2024-03-05 Tue>").orElseThrow());
    again.write();
    assertEquals("* a\nDEADLINE: <2024-03-05 Tue>\n", applied(other, text));
  }

  private static String applied(PlanBuilder plan, String text) {
    Outcome.Planned planned = (Outcome.Planned) plan.build();
    return planned.plan().apply(SourceText.of(text)).text().text();
  }

  @Test
  void movePrintsNoText() {
    MoveTimestamp move = new MoveTimestamp(4, "<2024-03-01 secret>", new DateMove.ByDays(1));
    assertFalse(move.toString().contains("secret"));
  }
}
