package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.IconButtons;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;

/**
 * The buttons with an icon alone, wherever the window with three panes has some. Those of the
 * journal layout are in {@link JournalFitTest}, those of the preferences in the test of their
 * window.
 */
@ExtendWith(HeadlessFx.class)
class IconButtonsTest {
  /** At the usual size, the text of a button may be as high as its icon by chance. */
  private static final List<Double> SIZES = List.of(11.0, 13.0, 14.5, 16.9, 20.8);

  private static final String TEXT =
      """
      * TODO Walk :shop:
      SCHEDULED: <2026-12-02 Wed 11:00>
      :PROPERTIES:
      :Place: x
      :END:
      * TODO Swim :shop:
      :PROPERTIES:
      :Place: x
      :END:
      """;

  private static final String SETTINGS =
      """
      [[reminder]]
      query = "sched:any and not done"
      before = ["1h"]
      [[capture.template]]
      name = "Dated"
      key = "d"
      target = { ask = true }
      scheduled = "ask"
      deadline = "ask"
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final SettableClock clock = new SettableClock("2026-12-02T09:30", ZoneOffset.UTC);
  private TestWorkspace files;
  private EntryWindow at;

  @AfterEach
  void close() {
    files.close();
  }

  private void open() {
    files = new TestWorkspace(directory);
    files.clock = clock;
    at = EntryWindow.of(files, messages, TEXT, SETTINGS);
  }

  /** Checks all that are in sight at each size of the text; some must be among them. */
  private void check(String... names) {
    for (double size : SIZES) {
      HeadlessFx.run(() -> at.scene.getRoot().setStyle("-fx-font-size: " + size + "px"));
      Set<String> found = new HashSet<>();
      IconButtons.check(at.scene.getRoot())
          .forEach(button -> found.add(fx(button::getAccessibleText)));
      assertTrue(found.containsAll(List.of(names)), () -> "at " + size + " only " + found);
    }
    HeadlessFx.run(() -> at.scene.getRoot().setStyle(""));
    HeadlessFx.awaitLayout(at.scene);
  }

  @Test
  void eachIsAsHighAsItsIcon() {
    open();
    check(messages.text("month.previous"), messages.text("month.next"));

    HeadlessFx.run(() ->
        at.window
            .banners()
            .show(
                new Banner(
                    Banner.Tone.REMINDER,
                    new Banner.Subject(Banner.Subject.Kind.WRITE, Optional.empty(), "x"),
                    "x",
                    "",
                    List.of())));
    check(messages.text("banner.close"));

    at.select("Walk");
    check(
        messages.text("inspector.tags.remove", "shop"),
        messages.text("inspector.property.delete", "Place"));

    HeadlessFx.run(() -> {
      List<EntryInfo> both =
          at.list().listProperty().get().items().stream()
              .filter(EntryRow.class::isInstance)
              .map(item -> ((EntryRow) item).entry())
              .toList();
      assertTrue(at.list().select(both));
    });
    HeadlessFx.waitUntil(
        "form",
        () ->
            at.workbench.inspector().several().filter(it -> it.entries().size() == 2).isPresent());
    check(
        messages.text("inspector.tags.remove", "shop"),
        messages.text("inspector.property.delete", "Place"));
  }

  @Test
  void thoseOfTheSheetsAreToo() {
    open();
    HeadlessFx.run(at.window.commands().get(CommandId.CAPTURE)::run);
    HeadlessFx.waitUntil("capture", () -> at.workbench.captures().sheet() != null);
    HeadlessFx.awaitLayout(at.scene);
    // The key of the template that asks for the dates.
    HeadlessFx.type(KeyCode.D);
    check(
        messages.text("capture.date.pick", messages.text("capture.scheduled")),
        messages.text("capture.date.pick", messages.text("capture.deadline")));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !at.window.sheets().openProperty().get());

    // One falls due.
    clock.set("2026-12-02T10:00");
    at.session.refresh();
    HeadlessFx.waitUntil(
        "due", () -> EntryWindow.isInSight(at.scene.lookup(".reminder-indicator")));
    HeadlessFx.run(at.window.commands().get(CommandId.SHOW_REMINDERS)::run);
    HeadlessFx.waitUntil("reminders", () -> at.scene.lookup(".reminder-row") instanceof Node);
    check(messages.text("reminders.dismiss", "Walk"));
  }

  @Test
  void thoseOverTheCalendarAreToo() {
    open();
    HeadlessFx.run(at.window.commands().get(CommandId.SHOW_MONTH)::run);
    HeadlessFx.waitUntil("note", () -> EntryWindow.isInSight(at.workbench.calendarNote().add()));
    check(fx(() -> at.workbench.calendarNote().add().getAccessibleText()));
  }
}
