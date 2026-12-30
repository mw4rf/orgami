package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel.Row;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CaptureSheet;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CaptureEntry.Target;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.When;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * The demonstration of plan/M5.md from its first step to its last, on a copy of the sample. After
 * each step the file is what the operations of the engine make of it, which the oracle ties to
 * Emacs.
 */
@ExtendWith(HeadlessFx.class)
class WindowScenarioTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
  private static final LocalDate PLANNED = TODAY.plusDays(6);
  private static final LocalDateTime NOW = TODAY.atTime(9, 30);

  @TempDir private Path directory;
  private TestWorkspace files;
  private EntryWindow at;

  @AfterEach
  void close() {
    files.close();
  }

  private String after(Operation operation, String text, int entry) {
    return Sample.after(operation, preferences(), files.demo(), text, entry, NOW);
  }

  private Preferences preferences() {
    return fx(() -> at.session.stateProperty().get()).preferences();
  }

  private String title() {
    return fx(() -> ((Labeled) at.scene.lookup(".view-title")).getText());
  }

  /** Waits for the bytes of the file, and until the window has them. */
  private void awaitFile(String expected) {
    HeadlessFx.waitUntil("file", () -> files.read(files.demo()).equals(expected));
    HeadlessFx.waitUntil(
        "state",
        () ->
            at.session.stateProperty().get().content().outline(files.demo()).stream()
                .anyMatch(file -> file.file().document().text().equals(expected)));
    HeadlessFx.awaitLayout(at.scene);
  }

  private EntryInfo entry(int index) {
    return Sample.entries(at.session)
        .filter(one -> Sample.path(one).equals(files.demo()) && Sample.index(one) == index)
        .findFirst()
        .orElseThrow();
  }

  /** Opens a view, whose list must have the entries that are true of its query. */
  private void assertShows(String view, List<EntryInfo> entries) {
    Sample.openView(at, view);
    assertTrue(!entries.isEmpty(), "entries of the view");
    assertEquals(
        entries.stream().map(EntryInfo::line).sorted().toList(),
        at.rows().stream().map(row -> row.entry().line()).sorted().toList());
  }

  private List<EntryRow> found() {
    return fx(() ->
        at.workbench.search().list().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList());
  }

  private List<Banner.Tone> banners() {
    return fx(() -> at.window.banners().banners().stream().map(Banner::tone).toList());
  }

  @Test
  void theDemonstrationOfTheWindow() throws IOException {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse(TODAY + "T09:30:00Z"), ZoneOffset.UTC);
    Sample.FIRST.copyTo(files);
    at = EntryWindow.opened(files, Messages.load(Messages.Language.ENGLISH));
    final String start = files.read(files.demo());
    final Preferences own = preferences();
    EntryInfo entry =
        Sample.only(at.session, one -> Sample.has(one, "SCHEDULED", TODAY) && Sample.isOpen(one));
    final int index = Sample.index(entry);

    // Today, then a view of the preferences: that of the one state that a view is about.
    Sample.openView(at, "Today");
    assertTrue(at.rows().stream().anyMatch(row -> Sample.isOf(row, entry)));
    var waiting =
        own.views().stream()
            .filter(view -> view.blocks().getFirst().query().matches("todo:[^ ]+"))
            .findFirst()
            .orElseThrow();
    String state = waiting.blocks().getFirst().query().substring("todo:".length());
    assertShows(
        waiting.name(),
        Sample.entries(at.session)
            .filter(one -> one.keyword().equals(Optional.of(state)))
            .toList());

    // The outline of the file, where an entry is the selected one of the window.
    HeadlessFx.click(
        fx(() ->
            at.scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && row.label().equals(files.demo().getFileName().toString()))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.waitUntil(
        "outline",
        () ->
            EntryWindow.isInSight(at.workbench.outline().node())
                && at.workbench.outline().outline().list().listProperty().get().size() > 0);
    HeadlessFx.awaitLayout(at.scene);
    at.run(CommandId.UNFOLD_ALL);
    HeadlessFx.waitUntil(
        "row", () -> at.workbench.outline().outline().select(row -> Sample.isOf(row, entry)));
    assertEquals(
        List.of(entry.line()),
        fx(() -> at.workbench.selectedEntriesProperty().get()).stream()
            .map(EntryInfo::line)
            .toList());

    // Done, by the command.
    at.run(CommandId.MARK_DONE);
    String word = own.todo().sequences().getFirst().done().getFirst();
    String done = after(new SetState(Optional.of(word), new NoteInput.Unasked()), start, index);
    awaitFile(done);

    // A tag that the preferences offer, then a number for a property that has a type.
    Sample.openView(at, "All");
    Sample.select(at, entry(index));
    List<String> tags = new ArrayList<>(entry.ownTags());
    String tag =
        own.tags().persistent().stream()
            .filter(one -> !tags.contains(one))
            .findFirst()
            .orElseThrow();
    at.choose("Choose tags", tag);
    tags.add(tag);
    String tagged = after(new SetTags(tags), done, index);
    awaitFile(tagged);
    TypedProperty property =
        own.properties().stream()
            .filter(one -> one.type() == TypedProperty.Type.DECIMAL && !one.readOnly())
            .findFirst()
            .orElseThrow();
    Sample.select(at, entry(index));
    at.choose("Add a property", property.label());
    at.type(property.label(), "0.75");
    String valued =
        after(new SetProperty(PropertyHolder.ENTRY, property.key(), "0.75"), tagged, index);
    awaitFile(valued);

    // A new entry, with a template that asks for a date.
    CapturePreferences.Template template =
        own.capture().templates().stream()
            .filter(one -> one.scheduled() == CapturePreferences.DateChoice.ASK)
            .findFirst()
            .orElseThrow();
    Sample.select(at, entry(index));
    at.run(CommandId.CAPTURE);
    CaptureSheet sheet = fx(() -> at.workbench.captures().sheet());
    HeadlessFx.run(() -> {
      sheet.templates().getSelectionModel().select(template);
      sheet.title().setText("Beans");
      sheet.date(PlanningKeyword.SCHEDULED).setText(PLANNED.toString());
    });
    HeadlessFx.awaitLayout(at.scene);
    HeadlessFx.waitUntil(
        "lines",
        () -> sheet.lines().lines().stream().anyMatch(line -> line.text().contains("" + PLANNED)));
    // The sample wants an identifier for every new entry; the sheet shows the one it will have.
    String identifier =
        fx(() -> sheet.lines().lines()).stream()
            .filter(line -> line.kind() == LineDiff.Kind.ADDED)
            .map(LineDiff.Line::text)
            .filter(line -> line.startsWith(":ID:"))
            .map(line -> line.substring(4).strip())
            .findFirst()
            .orElseThrow();
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !at.window.sheets().openProperty().get());
    NewEntry entered =
        new NewEntry(
            template.keyword(),
            Optional.empty(),
            "Beans",
            template.tags(),
            Optional.of(
                PlannedDate.of(new When(OrgDate.of(PLANNED), Optional.empty(), Optional.empty()))),
            Optional.empty(),
            List.of(new Property("ID", identifier)),
            "");
    String captured =
        after(
            new CaptureEntry(
                new Target.UnderSelected(), CaptureEntry.Position.BY_DATE_DESC, entered),
            valued,
            index);
    awaitFile(captured);

    // A query finds it, and the entry that was changed with it.
    HeadlessFx.run(() -> {
      at.window.commands().get(CommandId.SEARCH).run();
      at.window.searchField().setText("prop:" + property.key() + "=0.75 or Beans");
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "found",
        () ->
            at.workbench.search().list().statusProperty().get() == AgendaListView.Status.READY
                && found().stream().anyMatch(row -> row.plainTitle().equals("Beans")));
    assertEquals(
        Sample.entries(at.session)
            .filter(one ->
                one.title().equals("Beans")
                    || one.ownProperty(property.key())
                        .filter(value -> value.text().equals("0.75"))
                        .isPresent())
            .map(EntryInfo::line)
            .sorted()
            .toList(),
        found().stream().map(row -> row.entry().line()).sorted().toList());

    // Two steps back: the new entry, then the number.
    at.run(CommandId.UNDO);
    awaitFile(valued);
    at.run(CommandId.UNDO);
    awaitFile(tagged);
    assertTrue(
        !banners().contains(Banner.Tone.REFUSAL) && !banners().contains(Banner.Tone.WARNING));

    // Emacs writes the same file: the window follows.
    String active = own.todo().sequences().getFirst().active().getFirst();
    String theirs =
        tagged.stripTrailing()
            + "\n* "
            + active
            + " Peas\n:PROPERTIES:\n:ID:       11111111-2222-4333-8444-555555555555\n:END:\n";
    files.write(files.demo(), theirs.getBytes(StandardCharsets.UTF_8));
    files.refresh(at.session, files.demo());
    Sample.openView(at, "All");
    HeadlessFx.waitUntil(
        "added", () -> at.rows().stream().anyMatch(row -> row.plainTitle().equals("Peas")));
    assertEquals("All", title());

    // It has the file open with changes that are not saved: a change goes through with a warning.
    Systems.lock(files.demo(), "someone@elsewhere.invalid.7:1");
    EntryInfo added = Sample.only(at.session, one -> one.title().equals("Peas"));
    int last = Sample.index(added);
    Sample.select(at, added);
    at.run(CommandId.MARK_DONE);
    awaitFile(after(new SetState(Optional.of(word), new NoteInput.Unasked()), theirs, last));
    HeadlessFx.waitUntil("warning", () -> banners().contains(Banner.Tone.WARNING));
    assertTrue(
        fx(() ->
            at.window.banners().banners().stream()
                .anyMatch(banner ->
                    banner.tone() == Banner.Tone.WARNING
                        && banner.text().startsWith("Emacs of someone on elsewhere.invalid"))));
  }
}
