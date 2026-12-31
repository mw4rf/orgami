package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.PickResult;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.NoteSheet;
import orgami.app.controls.RequirementsSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.Findings;
import orgami.app.model.InspectorModel.PriorityChoice;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SeveralModel;
import orgami.app.session.SessionState.Ready;
import orgami.app.shell.StructureActionsTest.PlannedText;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.operations.SetPriority;
import orgami.engine.operations.SetTags;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesChange;
import orgami.store.WritePolicy;

/** The commands on several entries, in the window: one step, questions once, and what is left. */
@ExtendWith(HeadlessFx.class)
class SeveralActionsTest {
  /** The second file has states of its own. */
  private static final String OWN_STATES = "#+TODO: OPEN | SHUT\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  /** Asks the window, also from within a condition that is looked at there. */
  private static <T> T fx(Supplier<T> question) {
    return Platform.isFxApplicationThread() ? question.get() : HeadlessFx.call(question::get);
  }

  private void open(String settings, String... texts) {
    for (int i = 1; i < texts.length; i++) {
      files.write((char) ('a' + i) + ".org", texts[i]);
    }
    at = EntryWindow.of(files, messages, texts[0], settings);
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private List<String> texts(String... names) {
    return Arrays.stream(names).map(this::read).toList();
  }

  private void select(String... titles) {
    Set<String> wanted = new HashSet<>(List.of(titles));
    HeadlessFx.run(() -> {
      at.list().requestFocus();
      assertTrue(
          at.list()
              .select(
                  at.list().listProperty().get().items().stream()
                      .filter(EntryRow.class::isInstance)
                      .map(item -> ((EntryRow) item).entry())
                      .filter(entry -> wanted.contains(entry.title()))
                      .toList()));
    });
    awaitForm(titles.length);
  }

  private void awaitForm(int entries) {
    HeadlessFx.waitUntil(
        "form",
        () ->
            at.workbench
                .inspector()
                .several()
                .filter(form -> form.entries().size() == entries)
                .isPresent());
    HeadlessFx.awaitLayout(at.scene);
  }

  private SeveralModel form() {
    return fx(() -> at.workbench.inspector().several().orElseThrow());
  }

  private Set<String> selected() {
    return fx(() ->
        at.list().selectedRows().stream().map(EntryRow::plainTitle).collect(Collectors.toSet()));
  }

  private void await(String name, String text) {
    try {
      HeadlessFx.waitUntil(name, Duration.ofSeconds(20), () -> read(name).equals(text));
    } catch (AssertionError e) {
      assertEquals(text, read(name), () -> "in sight: " + sheetText() + refusals());
    }
    awaitIdle();
  }

  private List<String> sheetText() {
    return fx(() ->
        at.sheet().stream()
            .flatMap(EntryWindow::all)
            .filter(Label.class::isInstance)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  /** Waits until no command is under way and the form has the entries as the files have them. */
  private void awaitIdle() {
    HeadlessFx.waitUntil(
        "idle", () -> !at.window.commands().get(CommandId.SCHEDULE).disabled().get());
    HeadlessFx.waitUntil(
        "form as the files are",
        () ->
            at.workbench.inspector().several().stream()
                .flatMap(form -> form.entries().stream())
                .allMatch(entry ->
                    entry
                        .info()
                        .file()
                        .document()
                        .source()
                        .text()
                        .equals(files.read(entry.path()))));
    HeadlessFx.awaitLayout(at.scene);
  }

  /** Undoes one change after the other: each command has been one step. */
  private void undoTo(List<List<String>> before) {
    for (List<String> texts : before) {
      at.run(CommandId.UNDO);
      HeadlessFx.waitUntil("undone", () -> texts("a.org", "b.org").equals(texts));
      awaitIdle();
    }
    HeadlessFx.waitUntil(
        "the first step", () -> at.window.commands().get(CommandId.UNDO).disabled().get());
  }

  private void awaitSheet(String title) {
    HeadlessFx.waitUntil("sheet " + title, () -> at.sheet().isPresent() && at.says(title));
    HeadlessFx.awaitLayout(at.scene);
  }

  private List<Banner> banners() {
    return fx(() -> at.window.banners().banners());
  }

  private void awaitBanner(String title) {
    HeadlessFx.waitUntil(
        "banner " + title,
        () -> at.window.banners().banners().stream().anyMatch(one -> one.title().equals(title)));
    awaitIdle();
  }

  /** Waits until nothing is left of a banner of several; a remark of the policy may be there. */
  private void noBanner() {
    try {
      HeadlessFx.waitUntil("no banner", Duration.ofSeconds(20), () -> refusals().isEmpty());
    } catch (AssertionError e) {
      assertEquals(
          List.of(), banners().stream().map(one -> one.title() + "|" + bannerText()).toList());
    }
  }

  private List<String> refusals() {
    return banners().stream()
        .filter(one -> one.tone().isKept())
        .map(one -> one.title() + " " + one.text())
        .toList();
  }

  private String bannerText() {
    return fx(() ->
        EntryWindow.all(at.window.banners())
            .filter(node -> node.getStyleClass().contains("banner-text"))
            .map(node -> ((Label) node).getText())
            .findFirst()
            .orElse(""));
  }

  private void lock(String file, AtomicBoolean locked) {
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith(file) && locked.get()
                    ? new WritePolicy.Answer.Refuse(new WritePolicy.Reason("test.locked", ""))
                    : new WritePolicy.Answer.Allow();
  }

  /** Commits the popover of a date with what is typed. */
  private void typeDate(String text) {
    fillDate(text);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void fillDate(String text) {
    HeadlessFx.waitUntil("popover", () -> at.scene.lookup(".date-popover") != null);
    HeadlessFx.awaitLayout(at.scene);
    TextField field =
        fx(() ->
            EntryWindow.all(at.scene.lookup(".date-popover"))
                .filter(TextField.class::isInstance)
                .map(TextField.class::cast)
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> {
      field.requestFocus();
      field.setText(text);
    });
    HeadlessFx.awaitLayout(at.scene);
  }

  // --- One command, one step --------------------------------------------------

  @Test
  void aStateForEntriesOfTwoFilesIsOneStepAndTheyStaySelected() {
    String a = "* TODO A1\n* TODO A2\n* A3\n";
    String b = "* TODO B1\n";
    open("", a, b);
    select("A1", "A3", "B1");
    assertFalse(form().state().common());
    assertEquals(
        messages.text("inspector.several.differ"),
        fx(() -> at.find(ChoiceButton.class, messages.text("inspector.state")).getText()));
    at.choose(messages.text("inspector.state"), "DONE");
    await("b.org", "* DONE B1\n");
    assertEquals("* DONE A1\n* TODO A2\n* DONE A3\n", read("a.org"));
    HeadlessFx.waitUntil("shown", () -> form().state().common());
    assertEquals(Set.of("A1", "A3", "B1"), selected());
    assertEquals(List.of(), banners());

    at.run(CommandId.SHOW_LAST_CHANGE);
    Node sheet = at.sheet().orElseThrow();
    assertEquals(2, fx(() -> ((ChangeSheet) sheet).pages().size()));
    HeadlessFx.type(KeyCode.ESCAPE);
    undoTo(List.of(List.of(a, b)));
    at.run(CommandId.REDO);
    await("b.org", "* DONE B1\n");
    assertEquals("* DONE A1\n* TODO A2\n* DONE A3\n", read("a.org"));
  }

  @Test
  void tagsAreAddedRemovedAndReplaced() {
    String a = "* A1 :x:y:\n* A2 :y:\n";
    String b = "* B1\n";
    open("tags.column = 0\n", a, b);
    select("A1", "A2", "B1");
    String other = messages.text("inspector.tags.other");
    at.type(other, "new y");
    await("b.org", "* B1 :new:y:\n");
    assertEquals("* A1 :x:y:new:\n* A2 :y:new:\n", read("a.org"));

    awaitCounts(Map.of("x", 1, "y", 3, "new", 3));
    at.press(at.find(Button.class, messages.text("inspector.tags.remove", "y")));
    await("b.org", "* B1 :new:\n");
    assertEquals("* A1 :x:new:\n* A2 :new:\n", read("a.org"));

    awaitCounts(Map.of("x", 1, "new", 3));
    at.write(other, "home");
    at.press(at.button(messages.text("inspector.several.tags.replace")));
    await("b.org", "* B1 :home:\n");
    assertEquals("* A1 :home:\n* A2 :home:\n", read("a.org"));

    awaitCounts(Map.of("home", 3));
    at.press(at.button(messages.text("inspector.several.tags.remove-all")));
    await("b.org", b);
    assertEquals("* A1\n* A2\n", read("a.org"));
    undoTo(
        List.of(
            List.of("* A1 :home:\n* A2 :home:\n", "* B1 :home:\n"),
            List.of("* A1 :x:new:\n* A2 :new:\n", "* B1 :new:\n"),
            List.of("* A1 :x:y:new:\n* A2 :y:new:\n", "* B1 :new:y:\n"),
            List.of(a, b)));
  }

  private void awaitCounts(Map<String, Integer> counts) {
    HeadlessFx.waitUntil(
        "tags",
        () ->
            at.workbench.inspector().several().orElseThrow().tags().stream()
                .collect(Collectors.toMap(tag -> tag.value().name(), SeveralModel.Offered::count))
                .equals(counts));
    HeadlessFx.awaitLayout(at.scene);
  }

  /** The text is not committed when the keyboard leaves the field: it could mean two things. */
  @Test
  void aTagThatIsTypedWaitsForItsButton() {
    String a = "* A1\n* A2\n";
    open("tags.column = 0\n", a);
    select("A1", "A2");
    String other = messages.text("inspector.tags.other");
    at.write(other, "one");
    HeadlessFx.run(at.list()::requestFocus);
    HeadlessFx.awaitLayout(at.scene);
    awaitIdle();
    assertEquals(a, read("a.org"));
    at.type(other, "not-a-tag");
    assertTrue(at.says(messages.text("inspector.tags.invalid")));
    assertEquals(a, read("a.org"));
  }

  @Test
  void aPriorityIsGivenAndRemoved() {
    open("", "* [#A] A1\n* A2\n", "* B1\n");
    select("A1", "A2", "B1");
    at.choose(messages.text("inspector.priority"), "B");
    await("b.org", "* [#B] B1\n");
    assertEquals("* [#B] A1\n* [#B] A2\n", read("a.org"));
    HeadlessFx.waitUntil("shown", () -> form().priority().common());
    at.choose(messages.text("inspector.priority"), messages.text("inspector.priority.none"));
    await("b.org", "* B1\n");
    assertEquals("* A1\n* A2\n", read("a.org"));
  }

  @Test
  void aPropertyIsSetAndRemoved() {
    String a =
        "* A1\n:PROPERTIES:\n:Place: here\n:END:\n* A2\n:PROPERTIES:\n:Place: there\n:END:\n";
    open("", a, "* B1\n");
    select("A1", "A2", "B1");
    SeveralModel.SharedProperty place = form().properties().getFirst();
    assertEquals(2, place.count());
    assertFalse(place.common());
    assertEquals("", place.property().value());
    at.type("Place", "all");
    await("b.org", "* B1\n:PROPERTIES:\n:Place:    all\n:END:\n");
    assertEquals(
        "* A1\n:PROPERTIES:\n:Place:    all\n:END:\n* A2\n:PROPERTIES:\n:Place:    all\n:END:\n",
        read("a.org"));
    HeadlessFx.waitUntil("shown", () -> form().properties().getFirst().count() == 3);
    HeadlessFx.awaitLayout(at.scene);
    at.press(at.find(Button.class, messages.text("inspector.property.delete", "Place")));
    await("b.org", "* B1\n");
    assertEquals("* A1\n* A2\n", read("a.org"));
  }

  @Test
  void aNewPropertyIsTypedOnce() {
    open("", "* A1\n* A2\n");
    select("A1", "A2");
    at.run(CommandId.SET_PROPERTY);
    at.choose(messages.text("inspector.property.add"), messages.text("inspector.property.other"));
    at.type(messages.text("inspector.property.name"), "Effort");
    HeadlessFx.awaitLayout(at.scene);
    at.type("Effort", "0:30");
    await(
        "a.org",
        "* A1\n:PROPERTIES:\n:Effort:   0:30\n:END:\n* A2\n:PROPERTIES:\n:Effort:   0:30\n:END:\n");
  }

  @Test
  void aShiftIsSaidWithItsNumber() {
    open("", "* TODO A1\nSCHEDULED: <2024-01-31 Wed>\n* TODO A2\nSCHEDULED: <2024-03-01 Fri>\n");
    select("A1", "A2");
    at.run(CommandId.SCHEDULE);
    for (List<String> shift :
        List.of(
            List.of("++1w", "Each date moves 1 week later"),
            List.of("++2w", "Each date moves 2 weeks later"),
            List.of("--1d", "Each date moves 1 day earlier"))) {
      fillDate(shift.getFirst());
      assertTrue(
          fx(() ->
              EntryWindow.all(at.scene.lookup(".date-popover"))
                  .filter(Label.class::isInstance)
                  .anyMatch(label -> ((Label) label).getText().equals(shift.getLast()))),
          shift.getLast());
    }
  }

  @Test
  void datesAreSetShiftedAndRemoved() {
    String a =
        "* TODO A1\nSCHEDULED: <2024-01-31 Wed 10:00 +1w>\n"
            + "* TODO A2\nSCHEDULED: <2024-03-01 Fri>\n";
    String b = "* TODO B1\n";
    open("", a, b);
    select("A1", "A2", "B1");
    at.run(CommandId.SCHEDULE);
    typeDate("++1m");
    String moved =
        "* TODO A1\nSCHEDULED: <2024-02-29 Thu 10:00 +1w>\n"
            + "* TODO A2\nSCHEDULED: <2024-04-01 Mon>\n";
    await("a.org", moved);
    assertEquals(b, read("b.org"));
    assertEquals(List.of(), banners());

    at.run(CommandId.SCHEDULE);
    typeDate("2024-05-06");
    await("b.org", "* TODO B1\nSCHEDULED: <2024-05-06 Mon>\n");
    assertEquals(
        "* TODO A1\nSCHEDULED: <2024-05-06 Mon 10:00 +1w>\n"
            + "* TODO A2\nSCHEDULED: <2024-05-06 Mon>\n",
        read("a.org"));
    at.run(CommandId.REMOVE_SCHEDULED);
    await("b.org", b);
    assertEquals("* TODO A1\n* TODO A2\n", read("a.org"));
    undoTo(
        List.of(
            List.of(
                "* TODO A1\nSCHEDULED: <2024-05-06 Mon 10:00 +1w>\n"
                    + "* TODO A2\nSCHEDULED: <2024-05-06 Mon>\n",
                "* TODO B1\nSCHEDULED: <2024-05-06 Mon>\n"),
            List.of(moved, b),
            List.of(a, b)));
  }

  @Test
  void theCommandOfAFieldLeadsToItAndTheMenuOfARowIsForAllThatAreSelected() {
    open("", "* TODO A1\n* TODO A2\n* TODO A3\n");
    select("A1", "A2");
    at.run(CommandId.TOGGLE_INSPECTOR);
    at.run(CommandId.TAGS);
    assertEquals(
        messages.text("inspector.tags.other"),
        fx(() -> at.scene.getFocusOwner().getAccessibleText()));
    at.run(CommandId.SET_STATE);
    HeadlessFx.type(KeyCode.ESCAPE);

    HeadlessFx.run(() -> {
      Node row = at.list().leadRow().orElseThrow();
      Point2D place = row.localToScene(200, 8);
      Point2D screen = row.localToScreen(200, 8);
      row.fireEvent(
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              place.getX(),
              place.getY(),
              screen.getX(),
              screen.getY(),
              false,
              new PickResult(row, place.getX(), place.getY())));
    });
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    HeadlessFx.run(() -> {
      List<MenuItem> items = menu().orElseThrow().getItems();
      for (CommandId id : List.of(CommandId.SCHEDULE, CommandId.TAGS, CommandId.SET_PRIORITY)) {
        assertTrue(
            items.stream()
                .anyMatch(item ->
                    messages.text(id.messageKey()).equals(item.getText()) && !item.isDisable()));
      }
      items.stream().filter(item -> "DONE".equals(item.getText())).findFirst().orElseThrow().fire();
      menu().ifPresent(ContextMenu::hide);
    });
    await("a.org", "* DONE A1\n* DONE A2\n* TODO A3\n");
  }

  private static Optional<ContextMenu> menu() {
    return Window.getWindows().stream()
        .filter(ContextMenu.class::isInstance)
        .map(ContextMenu.class::cast)
        .filter(menu -> !menu.getItems().isEmpty() && menu.getItems().getFirst().getText() != null)
        .findFirst();
  }

  /** The second change is asked for while the first one is on its way. */
  @Test
  void twoChangesOfTheInspectorAreBothMade() {
    open("tags.column = 0\n", "* A1\n* A2\n");
    select("A1", "A2");
    HeadlessFx.run(() -> {
      at.find(ChoiceButton.class, messages.text("inspector.state")).getItems().stream()
          .filter(item -> item.getText().equals("TODO"))
          .forEach(item -> item.fire());
      at.find(ChoiceButton.class, messages.text("inspector.priority")).getItems().stream()
          .filter(item -> item.getText().equals("A"))
          .forEach(item -> item.fire());
    });
    await("a.org", "* TODO [#A] A1\n* TODO [#A] A2\n");
    assertEquals(List.of(), banners());
  }

  /** Those that leave the view are not selected any more; the others are. */
  @Test
  void whatLeavesTheViewLeavesTheSelection() {
    at =
        EntryWindow.of(
            files,
            messages,
            "* TODO A1\n* TODO A2 :keep:\n* TODO A3\n",
            "tags.column = 0\n[[view]]\nname = \"Open\"\n[[view.block]]\nquery = \"not done or tag:keep\"\n",
            "Open");
    select("A1", "A2");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    await("a.org", "* DONE A1\n* DONE A2 :keep:\n* TODO A3\n");
    HeadlessFx.waitUntil("list", () -> at.rows().size() == 2);
    assertEquals(Set.of("A2"), selected());
  }

  // --- What cannot be changed -------------------------------------------------

  @Test
  void theUserIsToldBeforeAnythingIsWritten() {
    String a = "* TODO A1\n* TODO A2\n";
    String b = OWN_STATES + "* OPEN B1\n";
    open("", a, b);
    select("A1", "A2", "B1");
    at.choose(
        messages.text("inspector.state"), messages.text("inspector.several.partly", "DONE", 2, 3));
    awaitSheet("1 of 3 entries cannot be changed");
    assertTrue(at.says("B1: " + messages.text("operation.unknown-state")));
    assertEquals(List.of(a, b), texts("a.org", "b.org"));
    at.press(at.button(messages.text("note.cancel")));
    awaitIdle();
    assertEquals(List.of(a, b), texts("a.org", "b.org"));
    assertEquals(List.of(), banners());

    at.choose(
        messages.text("inspector.state"), messages.text("inspector.several.partly", "DONE", 2, 3));
    awaitSheet("1 of 3 entries cannot be changed");
    at.press(at.button("Change the Other 2"));
    await("a.org", "* DONE A1\n* DONE A2\n");
    assertEquals(b, read("b.org"));
    awaitBanner("2 of 3 entries were changed");
    assertEquals(1, banners().size());
    assertEquals(
        "B1: "
            + messages.text("operation.unknown-state")
            + "\n"
            + messages.text("structure.partly.undo"),
        bannerText());

    at.press(at.button(messages.text("several.left.select")));
    HeadlessFx.waitUntil("selection", () -> selected().equals(Set.of("B1")));
    at.run(CommandId.UNDO);
    await("a.org", a);
  }

  @Test
  void thoseThatHaveToWaitAreToldAndTheOthersAreDone() {
    String a = "* TODO A1\n** TODO A2\n* TODO A3\n";
    open("todo.enforce_dependencies = true", a);
    select("A1", "A3");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet("1 of 2 entries cannot be changed");
    assertTrue(at.says("A1: " + messages.text("operation.blocked-by-child")));
    assertEquals(a, read("a.org"));
    at.press(at.button("Change the Other One"));
    await("a.org", "* TODO A1\n** TODO A2\n* DONE A3\n");
  }

  /** The refusal comes after the user was asked, when a note was typed for all of them. */
  @Test
  void aRefusalAtTheWriteIsToldForItsEntriesAndCanBeTriedAgain() {
    AtomicBoolean locked = new AtomicBoolean();
    lock("b.org", locked);
    String states = "#+TODO: TODO WAIT(w@) DONE\n";
    open("", states + "* TODO A1\n", states + "* TODO B1\n* TODO B2\n");
    select("A1", "B1", "B2");
    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("note.state.title"));
    assertTrue(at.says("A1\nB1\nB2"));
    locked.set(true);
    note("Because");
    awaitBanner("1 of 3 entries were changed");
    String log =
        "- State \"WAIT\"       from \"TODO\"       [2024-02-29 Thu 14:05] \\\\\n  Because\n";
    assertEquals(states + "* WAIT A1\n" + log, read("a.org"));
    assertEquals(states + "* TODO B1\n* TODO B2\n", read("b.org"));

    // Each is in the list of notices, with its own way to try again.
    at.press(at.button(messages.text("several.left.show")));
    HeadlessFx.waitUntil("notices", () -> notMade().size() == 2);
    assertEquals(1, banners().size());
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("several-notices", at.scene);
    Button first =
        fx(() ->
            EntryWindow.all(at.workbench.diagnostics().panel())
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .filter(button ->
                    messages.text("write.anyway").equals(button.getText())
                        && EntryWindow.isInSight(button)
                        && button.getAccessibleHelp().contains("B1"))
                .findFirst()
                .orElseThrow());
    at.press(first);
    HeadlessFx.waitUntil(
        "b.org", () -> read("b.org").equals(states + "* WAIT B1\n" + log + "* TODO B2\n"));
    awaitIdleAnywhere();
    HeadlessFx.waitUntil("one less", () -> notMade().size() == 1);
    assertEquals(1, refusals().size());
    assertTrue(refusals().getFirst().startsWith("1 of 3 entries were changed"));

    // The banner does the same for those that are left, without another question.
    at.press(at.button(messages.text("write.anyway")));
    HeadlessFx.waitUntil(
        "b.org", () -> read("b.org").equals(states + "* WAIT B1\n" + log + "* WAIT B2\n" + log));
    noBanner();
    assertTrue(at.sheet().isEmpty());
  }

  private void awaitIdleAnywhere() {
    HeadlessFx.waitUntil(
        "idle", () -> !at.window.commands().get(CommandId.CAPTURE).disabled().get());
    HeadlessFx.awaitLayout(at.scene);
  }

  private List<Findings.Finding> notMade() {
    return fx(() ->
        at.workbench.diagnostics().panel().findings().groups().stream()
            .filter(group -> group.kind() == Findings.Kind.NOT_MADE)
            .flatMap(group -> group.findings().stream())
            .toList());
  }

  private void note(String text) {
    HeadlessFx.run(() ->
        EntryWindow.all(at.sheet().orElseThrow())
            .filter(TextArea.class::isInstance)
            .map(TextArea.class::cast)
            .findFirst()
            .orElseThrow()
            .setText(text));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.awaitLayout(at.scene);
  }

  /** A calendar has no rows to select: the entries that were left are in the notices. */
  @Test
  void fromACalendarTheEntriesThatWereLeftAreShownInTheNotices() {
    AtomicBoolean locked = new AtomicBoolean(true);
    lock("b.org", locked);
    open("", "* TODO A1\n", "* TODO B1\n* TODO B2\n");
    select("A1", "B1", "B2");
    at.run(CommandId.MARK_DONE);
    awaitSheet("2 of 3 entries cannot be changed");
    at.press(at.button("Change the Other One"));
    awaitBanner("1 of 3 entries were changed");
    at.run(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil(
        "calendar", () -> EntryWindow.isInSight(at.workbench.calendar().selectedNode()));
    at.press(at.button(messages.text("several.left.select")));
    HeadlessFx.waitUntil(
        "notices", () -> EntryWindow.isInSight(at.workbench.diagnostics().panel()));
    assertEquals(2, notMade().size());
  }

  /** What links to an entry, and a link from it, are for one entry. */
  @Test
  void linksAreForOneEntryAlone() {
    open(
        "",
        "* TODO A1\n:PROPERTIES:\n:ID: one\n:END:\n* TODO A2\n",
        "* TODO B1\nSee [[id:one]].\n");
    at.select("A1");
    Node links = at.workbench.backlinks().ofEntry();
    HeadlessFx.waitUntil("links", () -> EntryWindow.isInSight(links));
    assertFalse(fx(() -> at.window.commands().get(CommandId.LINK_TO_NOTE).disabled().get()));
    select("A1", "A2");
    assertFalse(fx(() -> links.isVisible() || EntryWindow.isInSight(links)));
    assertFalse(fx(() -> at.workbench.backlinks().ofFile().isVisible()));
    assertTrue(fx(() -> at.window.commands().get(CommandId.LINK_TO_NOTE).disabled().get()));
  }

  @Test
  void whereNothingCanBeChangedThatIsSaidAtOnce() {
    String a = OWN_STATES + "* OPEN A1\n* OPEN A2\n";
    open("", a, "* TODO B1\n");
    select("A1", "A2", "B1");
    // One of them has the state already: it is no success to speak of.
    at.choose(
        messages.text("inspector.state"), messages.text("inspector.several.partly", "TODO", 1, 3));
    awaitBanner(messages.text("write.none.title"));
    assertEquals(messages.text("operation.unknown-state"), bannerText());
    assertTrue(at.sheet().isEmpty());
    assertEquals(List.of(a, "* TODO B1\n"), texts("a.org", "b.org"));
  }

  /** What the user does later with one of the entries settles what is said of it. */
  @Test
  void aChangeOfAnEntryThatWasLeftTakesItOutOfTheBanner() {
    AtomicBoolean locked = new AtomicBoolean(true);
    lock("b.org", locked);
    open("", "* TODO A1\n", "* TODO B1\n* TODO B2\n");
    select("A1", "B1", "B2");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet("2 of 3 entries cannot be changed");
    at.press(at.button("Change the Other One"));
    awaitBanner("1 of 3 entries were changed");
    locked.set(false);
    at.select("B1");
    at.choose(messages.text("inspector.priority"), "A");
    await("b.org", "* TODO [#A] B1\n* TODO B2\n");
    HeadlessFx.waitUntil("text", () -> bannerText().startsWith("B2: "));
    at.select("B2");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    await("b.org", "* TODO [#A] B1\n* DONE B2\n");
    noBanner();
  }

  @Test
  void aValueThatOneFileDoesNotAcceptIsLeftOutThere() {
    String b = "#+PROPERTY: Place_ALL one two\n* B1\n:PROPERTIES:\n:Place: one\n:END:\n";
    open("", "* A1\n:PROPERTIES:\n:Place: here\n:END:\n", b);
    select("A1", "B1");
    at.type("Place", "three");
    awaitSheet("1 of 2 entries cannot be changed");
    assertTrue(at.says("B1: " + messages.text("operation.invalid-property-value")));
    at.press(at.button("Change the Other One"));
    await("a.org", "* A1\n:PROPERTIES:\n:Place:    three\n:END:\n");
    assertEquals(b, read("b.org"));
  }

  // --- Questions ----------------------------------------------------------------

  private static final String REQUIRES = "[todo.keyword.WAIT]\nrequires = [\"Who\"]\n";

  @Test
  void theValuesThatAStateWantsAreAskedForOnce() {
    String states = "#+TODO: TODO WAIT | DONE\n";
    open(REQUIRES, states + "* TODO A1\n* TODO A2\n:PROPERTIES:\n:Who: me\n:END:\n* TODO A3\n");
    select("A1", "A2", "A3");
    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("requires.title", "WAIT"));
    assertTrue(at.says("A1\nA3"));
    assertTrue(at.says(messages.text("requires.preview.example", "A1")));
    at.type("Who", "you");
    at.press(at.button(messages.text("requires.do")));
    await(
        "a.org",
        states
            + "* WAIT A1\n:PROPERTIES:\n:Who:      you\n:END:\n"
            + "* WAIT A2\n:PROPERTIES:\n:Who: me\n:END:\n"
            + "* WAIT A3\n:PROPERTIES:\n:Who:      you\n:END:\n");
    at.run(CommandId.UNDO);
    await("a.org", states + "* TODO A1\n* TODO A2\n:PROPERTIES:\n:Who: me\n:END:\n* TODO A3\n");
  }

  /** Changes the preferences as their window does, and waits for the state that has them. */
  private void prefer(String table, String key, Object value) {
    var before = fx(() -> at.session.stateProperty().get().preferences());
    HeadlessFx.run(() ->
        at.session.edit(
            at.session.documentProperty().get().orElseThrow(),
            List.of(new PreferencesChange.Set(PreferencePath.of(table).key(key), value)),
            _ -> {}));
    TestWorkspace.await(
        at.session, state -> state.phase() instanceof Ready && !state.preferences().equals(before));
    HeadlessFx.awaitLayout(at.scene);
  }

  private static final String DONE_REQUIRES = "[todo.keyword.DONE]\nrequires = [\"Who\"]\n";

  /** The questions are those of the preferences that the lines were last shown for. */
  @Test
  void aNoteThatThePreferencesWantWhileTheValuesAreAskedForIsAskedForToo() {
    open(DONE_REQUIRES, "* TODO A1\n* TODO A2\n:PROPERTIES:\n:Who: me\n:END:\n");
    select("A1", "A2");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet(messages.text("requires.title", "DONE"));
    at.write("Who", "you");
    prefer("log", "done", "note");
    HeadlessFx.waitUntil("later", () -> at.says(messages.text("requires.later")));
    at.press(at.button(messages.text("requires.do")));
    awaitSheet(messages.text("note.closing.title"));
    HeadlessFx.run(() -> ((NoteSheet) at.sheet().orElseThrow()).text().setText("Fine."));
    at.press(at.button(messages.text("note.save")));
    HeadlessFx.waitUntil("written", () -> read("a.org").split("Fine\\.", -1).length == 3);
    awaitIdle();
    assertEquals(List.of(), banners());
  }

  /** What the first of two sheets has shown is not written with other preferences. */
  @Test
  void valuesThatWereGivenForOtherLinesAreNotWritten() {
    String a = "* TODO A1\n* TODO A2\n";
    open(DONE_REQUIRES, a);
    select("A1", "A2");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet(messages.text("requires.title", "DONE"));
    at.press(at.button(messages.text("requires.each")));
    awaitSheet("A1");
    HeadlessFx.waitUntil("lines", () -> hasLines());
    at.type("Who", "one");
    at.press(at.button(messages.text("requires.do")));
    awaitSheet("A2");
    at.type("Who", "two");
    prefer("log", "done", "time");
    HeadlessFx.waitUntil(
        "lines",
        () ->
            ((RequirementsSheet) at.sheet().orElseThrow())
                .lines().lines().stream().anyMatch(line -> line.text().startsWith("CLOSED: [")));
    at.press(at.button(messages.text("requires.do")));
    HeadlessFx.waitUntil("refused", () -> !refusals().isEmpty());
    awaitIdle();
    assertEquals(a, read("a.org"));
    assertTrue(refusals().getFirst().contains(messages.text("write.blocked.closed")));
  }

  private boolean hasLines() {
    return !((RequirementsSheet) at.sheet().orElseThrow()).lines().lines().isEmpty();
  }

  @Test
  void theyAreAskedForEachIfTheUserWantsAndOneCanBeLeftOut() {
    String states = "#+TODO: TODO WAIT | DONE\n";
    String a = states + "* TODO A1\n* TODO A2\n* TODO A3\n";
    open(REQUIRES, a);
    select("A1", "A2", "A3");
    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("requires.title", "WAIT"));
    at.press(at.button(messages.text("requires.each")));
    awaitSheet("A1");
    at.type("Who", "one");
    at.press(at.button(messages.text("requires.do")));
    awaitSheet("A2");
    at.press(at.button(messages.text("requires.leave")));
    awaitSheet("A3");
    at.type("Who", "three");
    at.press(at.button(messages.text("requires.do")));
    await(
        "a.org",
        states
            + "* WAIT A1\n:PROPERTIES:\n:Who:      one\n:END:\n* TODO A2\n"
            + "* WAIT A3\n:PROPERTIES:\n:Who:      three\n:END:\n");
    // The user knows it.
    assertEquals(List.of(), banners());
  }

  @Test
  void toGiveUpAQuestionWritesNothing() {
    String states = "#+TODO: TODO WAIT(w@) | DONE\n";
    String a = states + "* TODO A1\n* TODO A2\n";
    open(REQUIRES, a);
    select("A1", "A2");
    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("requires.title", "WAIT"));
    at.press(at.button(messages.text("requires.each")));
    awaitSheet("A1");
    at.type("Who", "one");
    at.press(at.button(messages.text("requires.do")));
    awaitSheet("A2");
    at.press(at.button(messages.text("note.cancel")));
    awaitIdle();
    assertEquals(a, read("a.org"));

    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("requires.title", "WAIT"));
    at.type("Who", "all");
    at.press(at.button(messages.text("requires.do")));
    awaitSheet(messages.text("note.state.title"));
    at.press(at.button(messages.text("note.cancel")));
    awaitIdle();
    assertEquals(a, read("a.org"));
    assertEquals(List.of(), banners());
    assertTrue(at.window.commands().get(CommandId.UNDO).disabled().get());
  }

  /** The values of all are kept until they are written, for each entry. */
  @Test
  void whatWasGivenForAnEntryThatIsRefusedIsNotAskedForAgain() {
    AtomicBoolean locked = new AtomicBoolean();
    lock("b.org", locked);
    String states = "#+TODO: TODO WAIT | DONE\n";
    open(REQUIRES, states + "* TODO A1\n", states + "* TODO B1\n");
    select("A1", "B1");
    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("requires.title", "WAIT"));
    at.write("Who", "you");
    locked.set(true);
    at.press(at.button(messages.text("requires.do")));
    awaitBanner("1 of 2 entries were changed");
    at.press(at.button(messages.text("write.anyway")));
    HeadlessFx.waitUntil(
        "b.org",
        () -> read("b.org").equals(states + "* WAIT B1\n:PROPERTIES:\n:Who:      you\n:END:\n"));
    noBanner();
  }

  private static final String LATE = "SCHEDULED: <2020-01-01 Wed ++1d>\n";

  @ParameterizedTest
  @CsvSource({"yes, true, true", "leave, false, true", "cancel, false, false"})
  void manyRepetitionsAreAskedAboutOnce(String answer, boolean late, boolean others) {
    String a = "* TODO A1\n" + LATE + "* TODO A2\n" + LATE + "* TODO A3\n";
    open("log.repeat = \"none\"\n", a);
    select("A1", "A2", "A3");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet(messages.text("repetition.many.title"));
    assertTrue(at.says("A1\nA2"));
    assertTrue(at.says(messages.text("several.repetitions.text", 2)));
    at.press(
        at.button(
            switch (answer) {
              case "yes" -> messages.text("repetition.many.yes");
              case "leave" -> "Leave These 2 Out";
              default -> messages.text("note.cancel");
            }));
    awaitIdle();
    HeadlessFx.waitUntil("a.org", () -> read("a.org").contains("DONE A3") == others);
    awaitIdle();
    assertEquals(late, !read("a.org").contains(LATE));
    assertEquals(List.of(), banners());
  }

  @Test
  void theAnswerAboutRepetitionsIsKeptForASecondTry() {
    AtomicBoolean locked = new AtomicBoolean();
    lock("b.org", locked);
    open("log.repeat = \"none\"\n", "* TODO A1\n", "* TODO B1\n" + LATE);
    select("A1", "B1");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet(messages.text("repetition.many.title"));
    locked.set(true);
    at.press(at.button(messages.text("repetition.many.yes")));
    awaitBanner("1 of 2 entries were changed");
    at.press(at.button(messages.text("write.anyway")));
    await("b.org", "* TODO B1\nSCHEDULED: <2024-03-01 Fri ++1d>\n");
    noBanner();
  }

  /** The engine refuses a note that an entry does not ask for. */
  @Test
  void aNoteIsForThoseThatAskForOne() {
    String asks = "#+TODO: TODO WAIT(w@) | DONE\n";
    String silent = "#+TODO: TODO WAIT | DONE\n";
    open("", asks + "* TODO A1\n* TODO A2\n", silent + "* TODO B1\n");
    select("A1", "A2", "B1");
    at.choose(messages.text("inspector.state"), "WAIT");
    awaitSheet(messages.text("note.state.title"));
    assertTrue(at.says("A1\nA2"));
    note("Why");
    await("b.org", silent + "* WAIT B1\n");
    String log = "- State \"WAIT\"       from \"TODO\"       [2024-02-29 Thu 14:05] \\\\\n  Why\n";
    assertEquals(asks + "* WAIT A1\n" + log + "* WAIT A2\n" + log, read("a.org"));
    assertEquals(List.of(), banners());
  }

  /** Two entries never have one identifier. */
  @Test
  void anIdentifierIsAskedForEachEntry() {
    String states = "#+TODO: TODO WAIT | DONE\n";
    open("[todo.keyword.WAIT]\nrequires = [\"CUSTOM_ID\"]\n", states + "* TODO A1\n* TODO A2\n");
    select("A1", "A2");
    at.choose(messages.text("inspector.state"), "WAIT");
    for (String title : List.of("A1", "A2")) {
      awaitSheet(title);
      at.type("CUSTOM_ID", title.toLowerCase(Locale.ROOT));
      at.press(at.button(messages.text("requires.do")));
    }
    await(
        "a.org",
        states
            + "* WAIT A1\n:PROPERTIES:\n:CUSTOM_ID: a1\n:END:\n"
            + "* WAIT A2\n:PROPERTIES:\n:CUSTOM_ID: a2\n:END:\n");
  }

  // --- Dry run --------------------------------------------------------------------

  @Test
  void aDryRunIsOneSheetWithAPageForEachWrite() {
    open("[safety]\ndry_run = true\n", "* TODO A1\n* TODO A2\n", "* TODO B1\n");
    select("A1", "A2", "B1");
    HeadlessFx.run(at.window.commands().get(CommandId.MARK_DONE)::run);
    awaitSheet(messages.text("write.dry-run.title"));
    HeadlessFx.waitUntil(
        "pages", () -> ((ChangeSheet) at.sheet().orElseThrow()).pages().size() == 2);
    assertEquals(List.of("* TODO A1\n* TODO A2\n", "* TODO B1\n"), texts("a.org", "b.org"));
  }

  // --- The preferences of the samples ---------------------------------------------

  /** The bytes are those of the operations made one after the other, whatever the preferences. */
  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org",
    "/second-sample/preferences.toml, ~/toolshed",
  })
  void theBytesFollowThePreferences(String resource, String folder) throws IOException {
    String sample =
        Files.readString(Path.of("..", "fixtures" + resource))
            .replace("\"" + folder + "\"", TestWorkspace.quoted(files.root()))
            // IdentifiersTest has the writes after these.
            .replace("ensure = \"file\"", "ensure = \"never\"");
    String a = "* A1\n** A2 :one:\nText.\n* A3\n";
    String b = "* B1 :two:\n";
    files.write("a.org", a);
    files.write("b.org", b);
    files.preferences(sample + EntryWindow.ALL);
    at = EntryWindow.opened(files, messages);
    PlannedText planned = new PlannedText(at.session.stateProperty().get().preferences());
    Path fileA = files.root().resolve("a.org");
    Path fileB = files.root().resolve("b.org");

    select("A2", "A3", "B1");
    at.type(messages.text("inspector.tags.other"), "new");
    await("b.org", planned.after(new SetTags(List.of("two", "new")), fileB, b, 0));
    assertEquals(
        planned.after(
            new SetTags(List.of("new")),
            fileA,
            planned.after(new SetTags(List.of("one", "new")), fileA, a, 1),
            2),
        read("a.org"));
    undoTo(List.of(List.of(a, b)));

    PriorityChoice highest = form().priorities().getFirst().value();
    at.choose(messages.text("inspector.priority"), highest.text());
    SetPriority priority = new SetPriority(new SetPriority.Choice.Value(highest.value()));
    await("b.org", planned.after(priority, fileB, b, 0));
    assertEquals(
        planned.after(priority, fileA, planned.after(priority, fileA, a, 1), 2), read("a.org"));
    undoTo(List.of(List.of(a, b)));
    assertEquals(Set.of("A2", "A3", "B1"), selected());
  }

  // --- What it looks like ---------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String suffix = "-" + language.name().toLowerCase(Locale.ROOT);
    open(
        REQUIRES
            + "[[property]]\nkey = \"Who\"\nlabel = \"Contact\"\n"
            + "[[property]]\nkey = \"Effort\"\nlabel = \"Effort\"\ntype = \"duration\"\n",
        "#+TODO: TODO WAIT | DONE\n"
            + "* TODO [#A] Water the plants :home:garden:\nSCHEDULED: <2024-03-01 Fri +1w>\n"
            + ":PROPERTIES:\n:Effort: 0:30\n:Place: Balcony\n:END:\n"
            + "* TODO Repair the lamp :home:\n:PROPERTIES:\n:Effort: 1:00\n:END:\n"
            + "* TODO Call the plumber\n",
        "* TODO Sort the photographs\n");
    select("Water the plants", "Repair the lamp", "Call the plumber", "Sort the photographs");
    Snapshots.save("several-form" + suffix, at.scene);
    at.choose(
        messages.text("inspector.state"), messages.text("inspector.several.partly", "WAIT", 3, 4));
    awaitSheet(messages.text("several.blocked.title", 1, 4));
    Snapshots.save("several-before" + suffix, at.scene);
    at.press(at.button(messages.count("several.blocked.go-on", 3)));
    awaitSheet(messages.text("requires.title", "WAIT"));
    at.write("Contact", "Alex");
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("several-values" + suffix, at.scene);
    at.press(at.button(messages.text("requires.do")));
    awaitBanner(messages.text("write.stopped.title", 3, 4));
    HeadlessFx.waitUntil("shown", () -> !form().state().common());
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("several-banner" + suffix, at.scene);
  }
}
