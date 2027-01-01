package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/**
 * Images of a day of the Journal with all that it can have, and of its other levels, to look at.
 */
@ExtendWith(HeadlessFx.class)
class JournalDayImagesTest {
  private static final LocalDate TODAY = JournalDays.TODAY;

  private static final String PROPERTIES =
      """
      [[property]]
      key = "Mood"
      type = "enum"
      values = ["good", "fair", "low"]
      [[property]]
      key = "Sleep"
      type = "duration"
      [[property]]
      key = "Weather"
      """;

  private static final String PERIODS =
      """
      [notes.weekly]
      mode = "file"
      directory = "weeks"
      [notes.monthly]
      mode = "file"
      directory = "months"
      [notes.yearly]
      mode = "file"
      directory = "years"
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private JournalWindow at;
  private String size;
  private String language;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    JournalDays.write(files);
    files.write(
        "errands.org",
        """
        #+title: Errands
        * TODO Prepare the visit of Thursday
        SCHEDULED: <2027-02-03 Wed 09:15>
        The keys are with the neighbour. The ladder has to come along, and the
        lamp of the cellar.
        - [X] Tell the neighbour
        - [ ] Take the ladder
        - [ ] Charge the lamp
        """);
    files.write(
        "days/2027-02-03.org",
        """
        :PROPERTIES:
        :Mood: good
        :Sleep: 7:30
        :END:
        #+title: 2027-02-03
        Frost on the panes this morning, and the birds were at the feeder before
        the sun was up. The measures are in [[file:../notes/pond.org][The pond]].

        * Garden
        The beds are still hard. To do before the thaw:
        - [ ] Ask for the seeds
        - [X] Clean the tools
        * TODO Write to the seed merchant
        * Evening
        Soup, and an early night.
        """);
    day("2027-02-02", "good", "6:50", "A long walk along the shore, and the ice still holds.");
    files.write(
        "days/2027-02-01.org",
        """
        :PROPERTIES:
        :Mood: low
        :Sleep: 5:45
        :END:
        #+title: 2027-02-01
        Rain all day. The gutter of the shed leaks again.
        * TODO Ask who lends a small digger
        * TODO Measure the gutter
        """);
    day("2027-01-29", "fair", "7:10", "The painters came to look at the hall this morning.");
    day("2027-01-12", "good", "8:00", "First snow. The path had to be cleared twice.");
    day("2026-12-24", "good", "7:45", "Candles in every window of the street.");
    day("2026-11-08", "fair", "6:30", "Fog until noon, then a pale sun.");
    day("2026-10-17", "good", "7:20", "The last apples, and a basket for the neighbours.");
    day("2026-02-03", "good", "7:00", "The first snowdrops by the gate.");
    day("2025-02-03", "fair", "6:40", "The old boiler has stopped for good.");
    files.write(
        "notes/pond.org",
        """
        #+title: The pond
        The level was taken on [[file:../days/2027-02-03.org][the morning of the frost]].
        * Depth
        Measured on [2027-02-03 Wed 10:00], under the ice.
        """);
    files.write(
        "weeks/2027-W05.org",
        "#+title: 2027-W05\nThe week of the thaw, if it comes.\n\n* What went well\nThe drawings"
            + " are through.\n");
    files.write("months/2027-02.org", "#+title: 2027-02\nA month for plans.\n");
    files.write("years/2027.org", "#+title: 2027\nThe year of the house.\n");
  }

  private void day(String day, String mood, String sleep, String text) {
    files.write(
        "days/" + day + ".org",
        ":PROPERTIES:\n:Mood: "
            + mood
            + "\n:Sleep: "
            + sleep
            + "\n:END:\n#+title: "
            + day
            + "\n"
            + text
            + "\n");
  }

  @AfterEach
  void close() {
    at.close();
    files.close();
  }

  private void save(String name) {
    at.awaitPage();
    image(name);
  }

  private void image(String name) {
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("m14-" + name + "-" + size + "-" + language, at.scene);
  }

  @ParameterizedTest
  @CsvSource({
    "1280, 800, ENGLISH",
    "1280, 800, FRENCH",
    "1000, 700, ENGLISH",
    "1000, 700, FRENCH",
  })
  void theJournalCanBeLookedAt(double width, double height, Language words) {
    size = (int) width + "x" + (int) height;
    language = words == Language.FRENCH ? "fr" : "en";
    files.preferences(
        JournalDays.preferences(files, PROPERTIES + PERIODS)
                .replace(
                    "[notes.daily]\n",
                    "[notes.daily]\nproperties = [\"Mood\", \"Sleep\", \"Weather\"]\n")
            + EntryWindow.ALL);
    at = new JournalWindow(files, Messages.load(words));
    at.open(1000, height);
    at.resize(width, height);
    theDay();
    theLevels();
    theSearchAndTheAgenda();
    assertFalse(fx(at.workbench::hasFailed));
  }

  private void theDay() {
    HeadlessFx.run(() -> at.page().under().setFolded(Set.of("linked", "on-this-day")));
    save("day-under-folded");
    HeadlessFx.run(() -> at.page().under().setFolded(Set.of()));
    HeadlessFx.run(at.page()::focusLines);
    at.type(KeyCode.HOME);
    // The first line of the day that has boxes.
    for (int i = 0; i < 12 && !at.isThere("task-box"); i++) {
      at.type(KeyCode.DOWN, KeyCode.RIGHT);
      at.awaitPage();
    }
    assertTrue(at.isThere("open-line"));
    save("day");
    at.type(KeyCode.ESCAPE);
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    save("day-hours");
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    var earlier = fx(() -> at.line("Ask who lends a small digger"));
    HeadlessFx.run(() -> at.page().reveal(earlier));
    save("earlier");
    HeadlessFx.run(() -> at.page().days().requestFocus());
    at.type(KeyCode.RIGHT);
    HeadlessFx.waitUntil("pale", () -> fx(() -> at.page().pane().isDraft()));
    save("day-empty");
    at.run(CommandId.GO_TODAY);
  }

  private void theLevels() {
    at.run(CommandId.SHOW_JOURNAL_WEEK);
    save("week");
    at.run(CommandId.SHOW_JOURNAL_MONTH);
    save("month");
    at.run(CommandId.SHOW_JOURNAL_YEAR);
    save("year");
    at.run(CommandId.SHOW_JOURNAL_ALL);
    save("all");
  }

  private void theSearchAndTheAgenda() {
    at.run(CommandId.SEARCH_JOURNAL);
    HeadlessFx.waitUntil("field", () -> fx(() -> at.workbench.foundPage().field().isFocused()));
    at.write("morning");
    HeadlessFx.waitUntil(
        "found",
        () ->
            fx(() ->
                at.workbench.foundPage().isReady()
                    && at.workbench.foundPage().list().getItems().size() > 1));
    image("search-journal");
    at.run(CommandId.SHOW_MONTH);
    HeadlessFx.run(() -> {
      at.workbench.calendar().month().goTo(TODAY);
      at.workbench.calendar().requestFocus();
    });
    at.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("band", () -> fx(() -> at.workbench.openedBand().isPresent()));
    image("agenda-day");
  }
}
