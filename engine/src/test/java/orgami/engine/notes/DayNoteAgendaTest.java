package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;

/** The tasks of the notes among the lines of the agenda. */
class DayNoteAgendaTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  private static FileOutline file(String name, String text) {
    return FileOutline.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }

  private static AgendaSource agenda(String daily, List<FileOutline> files) {
    return agenda(daily, "", files);
  }

  private static AgendaSource agenda(String daily, String agenda, List<FileOutline> files) {
    Preferences preferences =
        Files.preferences("[notes.daily]\n" + daily + "\n[agenda]\n" + agenda);
    return DayNoteAgenda.of(
        WorkspaceAgenda.of(files, preferences.agenda()),
        DayNotes.of(preferences.notes(), List.of(ROOT)),
        preferences.agenda().untimedLast(),
        files);
  }

  private static List<String> lines(AgendaSource agenda, List<FileOutline> files, int days) {
    return agenda.items(files, DAY, DAY.plusDays(days - 1), DAY.plusDays(1)).stream()
        .map(item ->
            item.day().map(day -> day.getDayOfMonth() + " ").orElse("")
                + item.kind()
                + " "
                + item.entry().title().charAt(0))
        .toList();
  }

  @Test
  void theOpenTasksWithoutDateAreOnTheDayOfTheirNote() {
    List<FileOutline> files =
        List.of(
            file(
                "journal/2024-02-29.org",
                "* TODO a\n** TODO b\n* DONE c\n* d\n* TODO e\nSCHEDULED: <2024-03-01 Fri>\n"
                    + "* TODO f\nDEADLINE: <2024-05-01 Wed>\n* TODO g :ARCHIVE:\n"
                    + "* TODO COMMENT h\n* TODO i\nCLOSED: [2024-01-01 Mon]\n"
                    + "* TODO j <2024-02-29 Thu>\n* TODO k <2024-03-01 Fri>\n"),
            file("journal/2024-03-01.org", "* TODO l\n"),
            file("journal/2024-03-02.org", "* TODO m\n"),
            file("other.org", "* TODO n\n* o\n%%(my-days 1)\n* TODO p <2024-02-29 Thu>\n"));

    assertEquals(
        List.of(
            "29 TIMESTAMP j",
            "29 TIMESTAMP p",
            "29 NOTE a",
            "29 NOTE b",
            "29 NOTE i",
            "29 NOTE k",
            "1 SCHEDULED e",
            "1 TIMESTAMP k",
            "1 NOTE l",
            "DIARY o"),
        lines(agenda("", files), files, 2));
  }

  /** The day of a heading counts where the note of the day is, and only there. */
  @Test
  void inADateTreeTheyAreOnTheDayAboveThem() {
    List<FileOutline> files =
        List.of(
            file(
                "journal.org",
                "* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n**** TODO a\n"
                    + "***** 2024-03-01 b\n****** TODO c\n* TODO 2024-02-29 d\n"));
    assertEquals(
        List.of("29 NOTE a", "29 NOTE c"), lines(agenda("mode = \"datetree\"", files), files, 3));
  }

  /** It is a whole day, and its reason is the headline: there is no date. */
  @Test
  void aTaskHasNoDate() {
    List<FileOutline> files = List.of(file("journal/2024-02-29.org", "* TODO a\nText\n"));
    AgendaItem item = agenda("", files).items(files, DAY, DAY, DAY).getFirst();
    assertEquals(AgendaItem.Kind.NOTE, item.kind());
    assertEquals(item.entry().entry().headline().span(), item.span());
    assertEquals(true, item.time().isEmpty() && item.date().isEmpty() && !item.repeat());
  }

  @Test
  void withoutTasksTheOtherAgendaAnswers() {
    List<FileOutline> files = List.of(file("journal/2024-02-29.org", "* DONE a\n"));
    List<AgendaItem> items = List.of();
    AgendaSource others = (_, _, _, _) -> items;
    DayNotes notes = DayNotes.of(Preferences.DEFAULTS.notes(), List.of(ROOT));
    assertSame(items, DayNoteAgenda.of(others, notes, true, files).items(files, DAY, DAY, DAY));
  }

  /** What changed is examined again, also when nobody has told it. */
  @Test
  void anotherStateOfAFileCounts() {
    FileOutline before = file("journal/2024-02-29.org", "* TODO a\n");
    FileOutline after = file("journal/2024-02-29.org", "* DONE a\n* TODO b\n");
    DayNoteAgenda agenda = (DayNoteAgenda) agenda("", List.of(before));
    assertEquals(List.of("29 NOTE b"), lines(agenda, List.of(after), 1));
    WorkspaceAgenda dates = WorkspaceAgenda.of(List.of(after), Preferences.DEFAULTS.agenda());
    assertEquals(
        List.of("29 NOTE b"), lines(agenda.update(dates, List.of(after)), List.of(after), 1));
  }

  /** The calendar asks for them: a wrapper that forgets to pass this on loses habits. */
  @Test
  void theHabitsAreThoseOfTheOtherAgenda() {
    List<FileOutline> files =
        List.of(
            file("journal/2024-02-29.org", "* TODO a\n"),
            file(
                "habits.org",
                "* TODO h\nSCHEDULED: <2024-02-29 Thu .+1d>\n:PROPERTIES:\n:STYLE: habit\n:END:\n"));
    AgendaSource dates = WorkspaceAgenda.of(files, Preferences.DEFAULTS.agenda());
    List<AgendaItem> expected =
        dates.withHabitsOnEveryDay().items(files, DAY, DAY.plusDays(4), DAY.minusDays(1));
    List<AgendaItem> found =
        agenda("", files)
            .withHabitsOnEveryDay()
            .items(files, DAY, DAY.plusDays(4), DAY.minusDays(1));
    assertEquals(
        expected, found.stream().filter(item -> item.kind() != AgendaItem.Kind.NOTE).toList());
    assertEquals(expected.size() + 1, found.size());
    assertNotEquals(
        expected, dates.items(files, DAY, DAY.plusDays(4), DAY.minusDays(1)), "a test of nothing");
  }

  @Test
  void theLogIsThatOfTheOtherAgenda() {
    List<FileOutline> files =
        List.of(
            file("journal/2024-02-29.org", "* TODO a\n* DONE b\nCLOSED: [2024-02-29 Thu 10:00]\n"));
    assertEquals(
        List.of("29 CLOSED b", "29 NOTE a"),
        lines(agenda("", files).withLog(Set.of(LogRecordKind.CLOSED)), files, 1));
  }

  /** Habits are last, whatever has a time. */
  @Test
  void withoutATimeTheyComeFirstIfThePreferencesSaySo() {
    List<FileOutline> files =
        List.of(
            file("journal/2024-02-29.org", "* TODO a\n"),
            file(
                "other.org",
                "* b\n<2024-02-29 Thu 10:00>\n* c\n<2024-02-29 Thu>\n* TODO h\n"
                    + "SCHEDULED: <2024-02-29 Thu .+1d>\n:PROPERTIES:\n:STYLE: habit\n:END:\n"));
    String every = "habit.only_for_today = false\n";
    assertEquals(
        List.of("29 TIMESTAMP b", "29 TIMESTAMP c", "29 SCHEDULED h", "29 NOTE a"),
        lines(agenda("", every, files), files, 1));
    assertEquals(
        List.of("29 TIMESTAMP c", "29 NOTE a", "29 TIMESTAMP b", "29 SCHEDULED h"),
        lines(agenda("", every + "untimed_last = false\n", files), files, 1));
  }
}
