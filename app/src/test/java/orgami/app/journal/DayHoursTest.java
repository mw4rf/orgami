package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.TimeGridModel;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.model.Filter;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/** The hours of a day of the Journal have what its part Schedule lists, and nothing else. */
@ExtendWith(HeadlessFx.class)
class DayHoursTest {
  private static final LocalDate TODAY = JournalDays.TODAY;

  /** Invented. */
  private static final String BLOCKS =
      """
      * TODO Lunch by the river
      <2027-02-03 Wed 11:30-13:15>
      * TODO Ring the bell
      SCHEDULED: <2027-02-03 Wed 16:00>
      * TODO Watch the stars
      SCHEDULED: <2027-02-02 Tue 22:00>--<2027-02-03 Wed 02:00>
      * TODO Feed the hens
      SCHEDULED: <2027-01-20 Wed 07:30 +1w>
      * TODO Twice in the day
      <2027-02-03 Wed 08:00-08:20> <2027-02-03 Wed 18:00-18:20>
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    JournalDays.write(files);
    files.write("blocks.org", BLOCKS);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void compare(String settings, String inJournal, LocalDate date, int least) {
    files.preferences(
        JournalDays.preferences(files, settings)
            .replace("[ui.journal]\n", "[ui.journal]\n" + inJournal));
    SessionState state = files.open().stateProperty().get();
    List<SystemEvent> events =
        List.of(
            SystemEvent.timed(
                "Train",
                date.atTime(14, 0),
                date.atTime(15, 0),
                "Travel",
                Optional.empty(),
                Optional.empty()));
    JournalDay day =
        CompletableFuture.supplyAsync(() ->
                JournalDay.of(
                    new JournalDay.Request(
                        date,
                        Filter.NONE,
                        state,
                        LocalDateTime.parse(JournalDays.NOW),
                        List::of,
                        events),
                    messages))
            .join();
    TimeGridModel hours =
        CompletableFuture.supplyAsync(() -> DayHours.model(day, state, events, messages)).join();

    Group schedule = day.part(NamedPart.SCHEDULE).orElseThrow();
    List<String> listed =
        schedule.entries().stream()
            .map(line -> line.row().plainTitle() + " " + line.line().item().orElseThrow().span())
            .sorted()
            .toList();
    List<String> shown =
        hours.reasons().stream()
            .map(item -> item.entry().title() + " " + item.span())
            .sorted()
            .toList();
    assertTrue(listed.size() >= least, "entries: " + listed.size());
    assertEquals(listed, shown);
    assertEquals(
        schedule.lines().stream()
            .flatMap(line -> line instanceof EventLine event ? Stream.of(event) : Stream.empty())
            .map(line -> line.row().event())
            .toList(),
        hours.events());
    assertFalse(hours.events().isEmpty());
  }

  @Test
  void theHoursHaveTheEntriesOfTheList() {
    compare("", "", TODAY, 9);
  }

  /** The closed entries are in Schedule if no part has them. */
  @Test
  void theHoursHaveWhatWasClosedIfTheListHas() {
    compare("[agenda]\nlog_mode = [\"closed\"]\n", "parts = [\"schedule\", \"to-do\"]\n", TODAY, 9);
  }

  @Test
  void anotherDayHasItsOwn() {
    compare("", "", TODAY.minusDays(1), 1);
  }
}
