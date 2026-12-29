package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** What the cases of F15 do not show of a note. */
class AddNoteTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final String BODY = "log.into_drawer = \"\"";
  private static final String DRAWER = "log.into_drawer = \"LOGBOOK\"";
  private static final String RECORD = "- Note taken on [2024-02-29 Thu 14:05] \\\\\n  x\n";

  private static Harness.Result run(NoteInput note, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return Harness.run(new AddNote(note), Harness.file(read, text), 0, read, NOW);
  }

  private static Harness.Result refused(Refusal reason, int offset) {
    return new Harness.Result.Unwritten(new Outcome.Refused(reason, offset));
  }

  private static String written(String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    OrgFile file = Harness.file(read, text);
    return Replay.after(new AddNote(new NoteInput.Text("x")), file, 0, read, NOW).text();
  }

  @Test
  void asksForTheNote() {
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NeedsInput(Outcome.Question.NOTE)),
        run(new NoteInput.Unasked(), "", "* a\n"));
  }

  @Test
  void describesTheSizeOfTheNoteOnly() {
    assertEquals(
        "AddNote[note=Text[length=6]]", new AddNote(new NoteInput.Text("secret")).toString());
  }

  /** Emacs writes there: cases todo-hostile-logbook-in-block and todo-hostile-logbook-unclosed. */
  @Test
  void onlyADrawerOfTheTreeIsALogbook() {
    for (String below :
        List.of(
            "#+begin_src org\n:LOGBOOK:\n- old\n:END:\n#+end_src\n",
            ":LOGBOOK:\n- old\n",
            "#+begin_example\n:LOGBOOK:\n#+end_example\n:END:\n")) {
      assertEquals(
          "* a\n:LOGBOOK:\n" + RECORD + ":END:\n" + below, written(DRAWER, "* a\n" + below));
    }
  }

  /** The first one that is closed, wherever the look-alikes are. */
  @Test
  void theLogbookIsFoundAmongLookAlikes() {
    String before = "* a\n#+begin_example\n:LOGBOOK:\n:END:\n#+end_example\n:LOGBOOK:\n";
    assertEquals(before + RECORD + "- old\n:END:\n", written(DRAWER, before + "- old\n:END:\n"));
  }

  @Test
  void refusesHalfOfACharacter() {
    assertEquals(
        refused(Refusal.NOTE_NOT_ENCODABLE, 0), run(new NoteInput.Text("a\uD83D"), "", "* a\n"));
  }

  /** It is a character of its line there; in a file of that kind it ends an empty line. */
  @Test
  void refusesALineWithACarriageReturnAlone() {
    String text = "* a\n\r\nText\n";
    assertEquals(refused(Refusal.CARRIAGE_RETURN, 4), run(new NoteInput.Text("x"), BODY, text));
    String drawer = "* a\n:LOGBOOK:\n \r\n- old\n:END:\n";
    assertEquals(
        refused(Refusal.CARRIAGE_RETURN, 14), run(new NoteInput.Text("x"), DRAWER, drawer));
    // A new logbook goes above it, and leaves it as it is.
    assertEquals("* a\n:LOGBOOK:\n" + RECORD + ":END:\n\r\nText\n", written(DRAWER, text));
    assertEquals(
        ("* a\n:LOGBOOK:\n" + RECORD + "- old\n:END:\n").replace("\n", "\r\n"),
        written(DRAWER, "* a\n:LOGBOOK:\n\n- old\n:END:\n".replace("\n", "\r\n")));
  }

  @Test
  void refusesDayNamesThatCannotBeWritten() {
    assertEquals(
        refused(Refusal.DAY_NAMES_MISSING, 0),
        run(new NoteInput.Text("x"), "format.day_names = \"tlh\"", "* a\n"));
  }

  /** Their first line would close the drawer, or make a property drawer. */
  @Test
  void refusesDrawerNamesWithAMeaning() {
    for (String name : List.of("END", "end", "PROPERTIES", "Properties")) {
      assertEquals(
          refused(Refusal.INVALID_DRAWER_NAME, 0),
          run(
              new NoteInput.Text("x"),
              "",
              "* a\n:PROPERTIES:\n:LOG_INTO_DRAWER: " + name + "\n:END:\n"),
          name);
    }
  }

  /**
   * A record takes the indented lines below it. The {@code :END:} is there the start of a drawer
   * that the next one closes; inside the record it is a line alone.
   */
  @Test
  void refusesToChangeWhatTheTextBelowIs() {
    String text = "* a\n  :END:\nText\n:NOTES:\nMore\n:END:\n";
    assertEquals(
        refused(Refusal.LOG_READ_DIFFERENTLY, 4), run(new NoteInput.Text("x"), BODY, text));
    // In a file with mixed line endings too, where a line alone is one with its carriage return.
    assertEquals(
        refused(Refusal.LOG_READ_DIFFERENTLY, 4),
        run(new NoteInput.Text("x"), BODY, text + "* b\r\n"));
    assertEquals(
        text.replace("* a\n", "* a\n:LOGBOOK:\n" + RECORD + ":END:\n"), written(DRAWER, text));
  }

  /** Emacs writes it: case note-clock-like-line. A clock that has stopped is only text. */
  @Test
  void aNoteDoesNotStartAClock() {
    for (String line :
        List.of("CLOCK: [2024-01-02 Tue 08:00]", "\t CLOCK: [2024-01-02 Tue 8:00] ")) {
      for (String place : List.of(BODY, DRAWER)) {
        assertEquals(
            refused(Refusal.NOTE_READ_AS_STRUCTURE, 0),
            run(new NoteInput.Text("One\n" + line + "\nTwo"), place, "* a\n"),
            line);
      }
    }
    for (String line :
        List.of(
            "clock: [2024-01-02 Tue 08:00]",
            "CLOCK: [2024-01-02 Tue]",
            "The CLOCK: [2024-01-02 Tue 08:00]",
            "CLOCK: [2024-01-02 Tue 08:00]--[2024-01-02 Tue 09:00] =>  1:00")) {
      Preferences read = orgami.engine.Files.preferences(BODY);
      OrgFile file = Harness.file(read, "* a\n");
      NoteInput note = new NoteInput.Text("One\n" + line);
      assertEquals(
          "* a\n- Note taken on [2024-02-29 Thu 14:05] \\\\\n  One\n  " + line + "\n",
          Replay.after(new AddNote(note), file, 0, read, NOW).text());
    }
  }

  /** Text with the shape of a planning or clock line is not one where a note is written. */
  @Test
  void aNoteDoesNotDateTheEntry() {
    String text = "* a\n";
    Preferences read = orgami.engine.Files.preferences(BODY);
    String after =
        Replay.after(
                new AddNote(new NoteInput.Text("SCHEDULED: <2024-03-05 Tue>")),
                Harness.file(read, text),
                0,
                read,
                NOW)
            .text();
    assertEquals(
        true, Harness.file(read, after).document().allEntries().getFirst().planning().isEmpty());
  }
}
