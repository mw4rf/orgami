package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.BlockReport;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.TotalRow;
import orgami.app.model.SidebarModel.Row;
import orgami.app.platform.FileSaver;
import orgami.app.session.ReportOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.ReportPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.report.DurationStyle;
import orgami.engine.report.Report;
import orgami.engine.report.ReportCsv;
import orgami.engine.report.ReportLabels;
import orgami.engine.report.ReportText;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/** The totals of a view: shown, copied, exported, and for other days. */
@ExtendWith(HeadlessFx.class)
class ReportActionsTest {
  /** 2026-12-02 is a Wednesday, so this week begins in November. */
  private static final String ORG =
      """
      * DONE Alpha
      CLOSED: [2026-12-01 Tue]
      :PROPERTIES:
      :CATEGORY: garden
      :Cost: 1.50
      :END:
      CLOCK: [2026-11-30 Mon 23:00]--[2026-12-01 Tue 01:30] =>  2:30
      * DONE Beta
      CLOSED: [2026-11-10 Tue]
      :PROPERTIES:
      :CATEGORY: house
      :Cost: 20.25
      :END:
      CLOCK: [2026-11-10 Tue 10:00]--[2026-11-10 Tue 10:45] =>  0:45
      * DONE Gamma
      CLOSED: [2026-10-05 Mon]
      :PROPERTIES:
      :CATEGORY: garden
      :Cost: 300
      :END:
      """;

  private static final String VIEWS =
      """
      [[property]]
      key = "Cost"
      type = "decimal"
      [[view]]
      name = "Costs"
        [[view.block]]
        title = "Closed"
        query = "done"
        period = "closed:this-month"
        sum = "Cost"
        group_by = "category"
      [[view]]
      name = "Times"
        [[view.block]]
        query = "todo:any or todo:none"
        period = "clocked:this-month"
        sum = "CLOCKSUM"
        group_by = "category"
      [[view]]
      name = "Both"
        [[view.block]]
        title = "Costs of all"
        query = "done"
        sum = "Cost"
        [[view.block]]
        title = "Times of all"
        query = "done"
        sum = "CLOCKSUM"
      [[view]]
      name = "Plain"
        [[view.block]]
        query = "done"
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path org;

  /** What the stand-in for the dialog was asked, and what it answers. */
  private final List<String> asked = new ArrayList<>();

  private Optional<FileSaver.Chosen> choice = Optional.empty();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    HeadlessFx.run(() -> Clipboard.getSystemClipboard().setContent(new ClipboardContent()));
    files.close();
  }

  private void withViews(String more) {
    org = files.write("a.org", ORG);
    files.preferences(preferences(more));
  }

  private String preferences(String more) {
    return VIEWS + more + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n";
  }

  private void open() {
    session = files.session(Optional.empty());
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
      workbench.setFileSaver((_, title, name, chosen) -> {
        asked.add(title + "|" + name);
        choice.ifPresent(chosen);
      });
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    awaitList();
  }

  private void awaitList() {
    HeadlessFx.waitUntil(
        "list",
        () -> workbench.list().list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void choose(String label) {
    ListView<?> sidebar = (ListView<?>) scene.lookup(".sidebar-list");
    HeadlessFx.run(() -> {
      List<Row> rows = workbench.sidebar().rows();
      sidebar.scrollTo(rows.stream().map(Row::label).toList().indexOf(label));
    });
    HeadlessFx.awaitLayout(scene);
    SidebarLines.click(scene, label);
    awaitList();
  }

  private List<ListItem> items() {
    return HeadlessFx.call(() -> workbench.list().list().listProperty().get().items());
  }

  private List<BlockReport> reports() {
    return HeadlessFx.call(() -> workbench.list().reportsProperty().get());
  }

  /** Does something after which the list is another one. */
  private void change(Runnable action) {
    List<ListItem> before = items();
    action.run();
    HeadlessFx.waitUntil(
        "another list", () -> workbench.list().list().listProperty().get().items() != before);
    awaitList();
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private boolean enabled(CommandId id) {
    return HeadlessFx.call(() -> !command(id).disabled().get());
  }

  private String status() {
    Label label = (Label) scene.lookup(".report-status");
    return HeadlessFx.call(() -> label.isVisible() ? label.getText() : "");
  }

  private List<Banner> refusals() {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == Banner.Tone.REFUSAL)
            .toList());
  }

  private String copy() {
    HeadlessFx.run(command(CommandId.COPY_REPORT)::run);
    return HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString());
  }

  private String export(Path file, boolean replaces) {
    choice = Optional.of(new FileSaver.Chosen(file, replaces));
    Label label = (Label) scene.lookup(".report-status");
    HeadlessFx.run(() -> label.setText(""));
    HeadlessFx.run(command(CommandId.EXPORT_REPORT)::run);
    HeadlessFx.waitUntil("end", () -> !label.getText().isEmpty());
    return status();
  }

  private static byte[] bytes(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- Totals ----------------------------------------------------------------------

  /** What a block shows, evaluated here from the same files. */
  private ViewResult.Block evaluated(String view, int block) {
    SessionState state = HeadlessFx.call(() -> session.stateProperty().get());
    ViewPreferences definition =
        state.preferences().views().stream()
            .filter(some -> some.name().equals(view))
            .findFirst()
            .orElseThrow();
    AgendaSource none = (_, _, _, _) -> List.of();
    return new ViewEvaluator(state.preferences(), none)
        .evaluate(definition, state.content().listedFiles(), state.today())
        .blocks()
        .get(block);
  }

  private void assertShown(String view, int block) {
    choose(view);
    ViewResult.Block expected = evaluated(view, block);
    Report report = expected.report().orElseThrow();
    assertEquals(
        report.lines().stream().map(line -> line.total().format()).toList(),
        items().stream()
            .filter(item -> item instanceof GroupTitle title && title.block() == block)
            .map(item -> ((GroupTitle) item).total().orElseThrow())
            .toList());
    assertEquals(
        1,
        items().stream()
            .filter(
                item -> item instanceof TotalRow row && row.value().equals(report.total().format()))
            .count());
    BlockReport shown =
        reports().stream().filter(some -> some.block() == block).findFirst().orElseThrow();
    assertEquals(report, shown.report());
    assertTrue(report.lines().size() > 1);
  }

  @Test
  void theTotalsOfTheFirstSampleAreThoseOfTheEngine() {
    files.withDemo();
    open();
    List<ViewPreferences> views = session.stateProperty().get().preferences().views();
    int found = 0;
    for (ViewPreferences view : views) {
      for (int i = 0; i < view.blocks().size(); i++) {
        if (view.blocks().get(i).sum().isPresent()) {
          assertShown(view.name(), i);
          found++;
        }
      }
    }
    assertEquals(1, found);
  }

  @Test
  void theTotalsOfTheSecondSampleAreThoseOfTheEngine() {
    try (EventfulSession sample = new EventfulSession(files)) {
      sample.withSecondSample();
      open();
      assertShown("Out on loan", 1);
      assertShown("Bench hours", 0);
      assertShown("Wear of the tools", 0);
    }
  }

  @Test
  void theTotalsFollowAChangeOfAnEntry() {
    withViews("");
    open();
    choose("Costs");
    assertEquals("1.5", reports().getFirst().report().total().format());
    change(() -> {
      files.edit(org, ":Cost: 1.50", ":Cost: 7.75");
      files.refresh(session, org);
    });
    assertEquals("7.75", reports().getFirst().report().total().format());
    assertTrue(copy().contains("7.75"));
  }

  // --- The period --------------------------------------------------------------------

  private String total() {
    return reports().getFirst().report().total().format();
  }

  private String period() {
    return HeadlessFx.call(() -> periodLabel().getText());
  }

  private Label periodLabel() {
    return scene.getRoot().lookupAll(".period-label").stream()
        .filter(label -> label.isVisible() && label.getParent().isVisible())
        .map(Label.class::cast)
        .findFirst()
        .orElseThrow();
  }

  private List<MenuItem> menu() {
    HeadlessFx.click(HeadlessFx.call(this::periodLabel));
    return menuShown();
  }

  private static List<MenuItem> menuShown() {
    return HeadlessFx.call(() ->
        Window.getWindows().stream()
            .filter(shown -> shown instanceof ContextMenu && shown.isShowing())
            .map(shown -> List.copyOf(((ContextMenu) shown).getItems()))
            .findFirst()
            .orElseThrow());
  }

  private void pick(String name) {
    MenuItem item =
        menu().stream().filter(some -> name.equals(some.getText())).findFirst().orElseThrow();
    HeadlessFx.run(() -> {
      item.fire();
      item.getParentPopup().hide();
    });
  }

  private List<String> ticked() {
    List<MenuItem> items = menu();
    return HeadlessFx.call(() -> {
      items.getFirst().getParentPopup().hide();
      return items.stream()
          .filter(item -> item instanceof CheckMenuItem check && check.isSelected())
          .map(MenuItem::getText)
          .toList();
    });
  }

  /** The hours are counted by hand: midnight parts the clock line of the first entry. */
  @ParameterizedTest
  @CsvSource({
    "Costs, 1.5, 1.5, 20.25, Closed",
    "Times, 1:30, 2:30, 1:45, Clocked",
  })
  void anotherPeriodHasOtherTotals(
      String view, String month, String week, String last, String field) {
    withViews("");
    open();
    choose(view);
    assertEquals(month, total());
    assertEquals(field + ": This month \u25be", period());
    assertEquals(List.of("This month"), ticked());

    change(() -> pick("Last month"));
    assertEquals(last, total());
    assertEquals(field + ": Last month \u25be", period());
    assertEquals(List.of("Last month"), ticked());

    change(() -> pick("This week"));
    assertEquals(week, total());

    change(() -> pick("As in the view"));
    assertEquals(month, total());
  }

  @Test
  void thePeriodStaysWithItsViewAndAnEmptyOneCanBeLeft() {
    withViews("");
    open();
    choose("Costs");
    change(() -> pick("Last week"));
    // Nothing was closed, and the title is still there to choose other days.
    assertEquals("0", total());
    assertEquals("Closed: Last week \u25be", period());

    choose("Times");
    assertEquals("Clocked: This month \u25be", period());
    choose("Costs");
    assertEquals("Closed: Last week \u25be", period());
    change(() -> {
      files.edit(org, "[2026-12-01 Tue]\n:PROP", "[2026-11-25 Wed]\n:PROP");
      files.refresh(session, org);
    });
    assertEquals("1.5", total());
  }

  @Test
  void anOrderAndAFilterOfTheSidebarKeepThePeriod() {
    withViews("");
    open();
    choose("Costs");
    change(() -> pick("Last month"));
    change(() -> pickWithTheKeyboard("Title"));
    assertEquals("20.25", total());
    change(() -> choose("house"));
    assertEquals("20.25", total());
    change(() -> pick("This month"));
    assertEquals("0", total());
  }

  private void pickWithTheKeyboard(String name) {
    AgendaListView list = workbench.list().list();
    HeadlessFx.run(() -> {
      list.requestFocus();
      list.fireEvent(
          new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null));
    });
    List<MenuItem> items = menuShown();
    HeadlessFx.run(() -> {
      items.stream().filter(item -> name.equals(item.getText())).findFirst().orElseThrow().fire();
      items.getFirst().getParentPopup().hide();
    });
  }

  @Test
  void theMenuOfTheKeyboardHasThePeriods() {
    withViews("");
    open();
    choose("Costs");
    change(() -> pickWithTheKeyboard("Last month"));
    assertEquals("20.25", total());
  }

  @Test
  void theDaysCanBeTyped() {
    withViews("");
    open();
    choose("Costs");
    pick("Choose Days\u2026");
    HeadlessFx.awaitLayout(scene);
    List<TextField> fields =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".days-sheet .text-field").stream()
                .map(TextField.class::cast)
                .toList());
    assertEquals(
        List.of("2026-12-01", "2026-12-31"),
        HeadlessFx.call(() -> fields.stream().map(TextField::getText).toList()));

    Node show = HeadlessFx.call(() -> scene.lookup(".days-sheet .primary-button"));
    for (String wrong : List.of("2026-09-30", "", "someday", "2026-12-31 10:00")) {
      HeadlessFx.run(() -> fields.getLast().setText(wrong));
      assertTrue(HeadlessFx.call(show::isDisabled), wrong);
      HeadlessFx.type(KeyCode.ENTER);
      assertTrue(HeadlessFx.call(() -> scene.lookup(".days-sheet") != null), wrong);
    }
    HeadlessFx.run(() -> {
      fields.getFirst().setText("2026-10-01");
      fields.getLast().setText("2026-11-30");
    });
    change(() -> HeadlessFx.type(KeyCode.ENTER));
    assertEquals("320.25", total());
    assertEquals(null, HeadlessFx.call(() -> scene.lookup(".days-sheet")));

    // Escape leaves everything as it is.
    pick("Choose Days\u2026");
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertEquals(null, HeadlessFx.call(() -> scene.lookup(".days-sheet")));
    assertEquals("320.25", total());
  }

  @Test
  void aPeriodThatIsNoneIsExplained() {
    withViews(
        """
        [[view]]
        name = "Wrong"
          [[view.block]]
          query = "done"
          period = "someday"
          sum = "Cost"
        """);
    open();
    choose("Wrong");
    assertTrue(
        items().stream()
            .anyMatch(item ->
                item instanceof ListItem.Notice notice
                    && notice.text().equals("The period of this list is not valid: someday")),
        () -> items().toString());
    assertEquals(List.of(), reports());
    assertFalse(enabled(CommandId.EXPORT_REPORT));
  }

  // --- The commands ----------------------------------------------------------------------

  private List<String> offered() {
    return HeadlessFx.call(() -> {
      List<String> names =
          new ArrayList<>(window.paletteItems().stream().map(PaletteItem::title).toList());
      ((MenuBar) scene.lookup(".menu-bar"))
          .getMenus().getFirst().getItems().stream().map(MenuItem::getText).forEach(names::add);
      return names.stream().filter(name -> name != null && name.contains("Report")).toList();
    });
  }

  @Test
  void theCommandsAreEnabledOnlyOnAViewWithAReport() {
    withViews("");
    open();
    assertEquals(4, offered().size());
    choose("Plain");
    assertFalse(enabled(CommandId.COPY_REPORT));
    choose("Costs");
    assertTrue(enabled(CommandId.COPY_REPORT) && enabled(CommandId.EXPORT_REPORT));
    choose("a.org");
    assertFalse(enabled(CommandId.COPY_REPORT) || enabled(CommandId.EXPORT_REPORT));
  }

  @Test
  void theDefaultPreferencesHaveNoReportAnywhere() {
    files.write("a.org", ORG);
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    open();
    assertEquals(List.of(), offered());
    assertEquals(List.of(), reports());
    assertFalse(enabled(CommandId.COPY_REPORT));
    assertTrue(
        HeadlessFx.call(
            () -> scene.getRoot().lookupAll(".period-label").stream().noneMatch(Node::isVisible)));
  }

  private ReportLabels labels(String value) {
    return new ReportLabels(
        "Group", value, "Minutes", "Entries", "Unreadable values", "Total", "None");
  }

  @Test
  void theCopyIsTheTextOfTheReport() {
    withViews("");
    open();
    choose("Costs");
    String expected =
        ReportText.of(
            evaluated("Costs", 0).report().orElseThrow(), labels("Cost"), DurationStyle.HOURS);
    assertEquals(expected, copy());
    assertEquals("Report copied to the clipboard", status());

    choose("Times");
    assertEquals(
        ReportText.of(
            evaluated("Times", 0).report().orElseThrow(),
            labels("Clocked time"),
            DurationStyle.HOURS),
        copy());
  }

  /** Of several reports, that of the selected entry; else the first. */
  @Test
  void theReportIsThatOfTheSelectedBlock() {
    withViews("");
    open();
    choose("Both");
    copy();
    assertEquals("Report \u201cCosts of all\u201d copied to the clipboard", status());
    int last =
        items().lastIndexOf(items().stream().filter(EntryRow.class::isInstance).toList().getLast());
    HeadlessFx.run(() -> workbench.list().list().requestFocus());
    HeadlessFx.type(KeyCode.END);
    assertEquals(
        last, HeadlessFx.call(() -> workbench.list().list().selectionProperty().get().lead()));
    assertTrue(copy().contains("Clocked time"));
    assertEquals("Report \u201cTimes of all\u201d copied to the clipboard", status());

    export(directory.resolve("both.csv"), false);
    assertEquals(List.of("Export the report \u201cTimes of all\u201d|report.csv"), asked);
  }

  // --- The export ------------------------------------------------------------------------

  @Test
  void theExportIsTheCsvOfTheReportAsItWasWhenAsked() {
    withViews("");
    open();
    choose("Costs");
    byte[] expected =
        ReportCsv.bytes(
            evaluated("Costs", 0).report().orElseThrow(),
            labels("Cost"),
            ReportPreferences.DEFAULTS,
            DurationStyle.HOURS);
    Path file = directory.resolve("out.csv");
    AtomicReference<Consumer<FileSaver.Chosen>> dialog = new AtomicReference<>();
    HeadlessFx.run(() -> {
      workbench.setFileSaver((_, _, _, chosen) -> dialog.set(chosen));
      command(CommandId.EXPORT_REPORT).run();
    });
    // The list changes while the dialog is open.
    change(() -> pick("Last month"));
    HeadlessFx.run(() -> dialog.get().accept(new FileSaver.Chosen(file, false)));
    HeadlessFx.waitUntil("end", () -> !command(CommandId.EXPORT_REPORT).disabled().get());

    assertEquals("Report exported: out.csv", status());
    assertArrayEquals(expected, bytes(file));
    assertEquals(List.of(), refusals());
    assertEquals(ORG, files.read(org));
  }

  @Test
  void nothingIsWrittenIfTheUserGivesUp() {
    withViews("");
    open();
    choose("Costs");
    HeadlessFx.run(command(CommandId.EXPORT_REPORT)::run);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("Export the report|report.csv"), asked);
    assertEquals("", status());
    assertTrue(enabled(CommandId.EXPORT_REPORT));
  }

  /** The dialog has asked about the file that was there; one that was not is never lost. */
  @Test
  void aForeignFileIsReplacedOnlyIfTheUserAgreed() {
    withViews("");
    open();
    choose("Costs");
    Path file = files.write(directory.resolve("out.csv"), "foreign".getBytes());

    assertTrue(export(file, false).startsWith("Report not exported: another program made"));
    assertEquals("foreign", files.read(file));
    assertEquals(1, refusals().size());

    assertEquals("Report exported: out.csv", export(file, true));
    assertTrue(files.read(file).contains("garden"));
    assertEquals(List.of(), refusals());
  }

  /** The folder of the Org files may have the report, if the user picks that place; not as Org. */
  @Test
  void anOrgFileIsNeverWrittenAndTheFolderOnlyWithAnotherName() {
    withViews("");
    Path notes = files.write("notes.txt", "* Note\n");
    files.preferences(
        preferences("").replace("roots =", "include = [\"*.org\", \"*.txt\"]\nroots ="));
    open();
    choose("Costs");
    for (Path path : List.of(org, files.root().resolve("new.org"), directory.resolve("x.org"))) {
      assertEquals("Report not exported: the file has the name of an Org file", export(path, true));
      assertTrue(refusals().getFirst().text().contains(path.toString()));
    }
    for (Path path : List.of(notes, files.root().resolve("new.txt"))) {
      assertTrue(
          export(path, true).startsWith("Report not exported: the file is one of the folder"));
    }
    assertEquals(ORG, files.read(org));
    assertEquals("* Note\n", files.read(notes));
    assertFalse(Files.exists(files.root().resolve("new.txt")));
    assertFalse(Files.exists(files.root().resolve("new.org")));
    assertFalse(Files.exists(directory.resolve("x.org")));

    assertEquals("Report exported: r.csv", export(files.root().resolve("r.csv"), false));
  }

  @Test
  void aNameThatWindowsReservesIsNotExported() {
    withViews("");
    open();
    choose("Costs");
    Path file = directory.resolve("nul.csv");
    assertEquals(
        "Report not exported: nul is a name that Windows keeps for a device, not for a file",
        export(file, false));
    assertFalse(Files.exists(file));
  }

  @Test
  void theFolderOfOrgamiItselfIsRefused() {
    withViews("");
    open();
    choose("Costs");
    String before = files.read(files.preferencesFile());
    export(files.preferencesFile(), true);
    export(files.data().resolve("new.csv"), false);
    assertEquals(
        "Report not exported: the folder is the one where orgami keeps its own files", status());
    assertEquals(before, files.read(files.preferencesFile()));
    assertFalse(Files.exists(files.data().resolve("new.csv")));
  }

  private ReportOutcome ask(Path file) {
    AtomicReference<ReportOutcome> outcome = new AtomicReference<>();
    session.exportReport(file, false, new byte[] {1}, outcome::set);
    HeadlessFx.waitUntil("answer", () -> outcome.get() != null);
    return outcome.get();
  }

  @Test
  void aDryRunWritesNothingAndAsksForNoPlace() {
    withViews("[safety]\ndry_run = true\n");
    open();
    choose("Costs");
    Path file = directory.resolve("out.csv");
    assertEquals("Report not exported: this is a dry run", export(file, false));
    assertEquals(
        "The preferences ask for a dry run: nothing is written.", refusals().getFirst().text());
    assertEquals(List.of(), asked);
    // The session refuses by itself too.
    assertEquals(
        new ReportOutcome.NotStarted(ReportOutcome.Reason.DRY_RUN),
        assertInstanceOf(ReportOutcome.NotStarted.class, ask(file)));
    assertFalse(Files.exists(file));
  }

  @Test
  void nothingIsWrittenDuringASynchronisation() {
    withViews("");
    open();
    choose("Costs");
    Path file = directory.resolve("out.csv");
    session.writer().hold();
    assertEquals("Report not exported: a synchronisation is running", export(file, false));
    assertFalse(Files.exists(file));
    session.writer().release();
    assertEquals("Report exported: out.csv", export(file, false));
  }

  /** Every file below the directory of the test, by its path. */
  private Map<Path, String> everything() {
    try (Stream<Path> all = Files.walk(directory)) {
      return all.filter(Files::isRegularFile)
          .filter(file -> !file.startsWith(files.data()))
          .collect(Collectors.toMap(file -> file, file -> HexFormat.of().formatHex(bytes(file))));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The list stays in sight with the preferences that were valid, and so do its commands. */
  @Test
  void nothingIsWrittenOncePreferencesHaveBecomeInvalid() {
    withViews("");
    open();
    choose("Costs");
    files.preferences(preferences("") + "[safety]\ndry_run = 3\n");
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    Map<Path, String> before = everything();

    assertEquals(
        "Report not exported: the preferences have an error",
        export(directory.resolve("out.csv"), false));
    assertEquals("Nothing is written until the error is corrected.", refusals().getFirst().text());
    assertEquals(before, everything());
  }

  /**
   * Preferences that cannot be read are not known to be wrong, but they may ask for a dry run. The
   * window has no view of the user then: the session is asked.
   */
  @Test
  void aSessionThatDoesNotWriteExportsNothing() throws IOException {
    files.write("a.org", ORG);
    Files.createDirectories(files.preferencesFile());
    session = files.session(Optional.of(files.root()));
    session.start();
    SessionState state = TestWorkspace.await(session, reached -> reached.phase() instanceof Ready);
    assertFalse(state.hasInvalidPreferences());
    Map<Path, String> before = everything();

    assertEquals(
        new ReportOutcome.NotStarted(ReportOutcome.Reason.INVALID_PREFERENCES),
        ask(directory.resolve("out.csv")));
    assertEquals(before, everything());
  }

  @Test
  void aFolderThatDoesNotExistIsNotMade() {
    withViews("");
    open();
    choose("Costs");
    assertEquals(
        "Report not exported: the folder of the file does not exist",
        export(directory.resolve("nowhere/out.csv"), false));
    assertFalse(Files.exists(directory.resolve("nowhere")));
  }

  // --- For a person to look at -----------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    Supplier<String> name = () -> "report-" + language.name().toLowerCase(Locale.ROOT) + "-";
    withViews("");
    open();
    choose("Costs");
    Snapshots.save(name.get() + "costs", scene);
    HeadlessFx.run(() -> workbench.list().changePeriod(0, "2026-10-01..2026-11-20"));
    HeadlessFx.waitUntil("other days", () -> total(workbench).equals("320.25"));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(command(CommandId.COPY_REPORT)::run);
    Snapshots.save(name.get() + "range", scene);
    choose("Times");
    pick(messages.text("period.choose"));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save(name.get() + "days", scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    choose("Both");
    Snapshots.save(name.get() + "both", scene);
    export(org, true);
    Snapshots.save(name.get() + "refused", scene);
  }

  private static String total(Workbench workbench) {
    List<BlockReport> all = workbench.list().reportsProperty().get();
    return all.isEmpty() ? "" : all.getFirst().report().total().format();
  }

  @Test
  void theStringsOfAReportHoldNoText() {
    withViews("");
    open();
    choose("Costs");
    assertFalse(reports().toString().toLowerCase(Locale.ROOT).contains("garden"));
  }

  @Test
  void aTitleNamesItsPeriod() {
    withViews("");
    open();
    choose("Times");
    // One block without a title has a line of its own for the period.
    assertInstanceOf(BlockTitle.class, items().getFirst());
  }

  // --- What the preferences choose -------------------------------------------------

  @Test
  void theFormOfTimesAndTheFileAreThoseOfThePreferences() {
    withViews(
        """
        [report]
        csv_separator = "semicolon"
        csv_byte_order_mark = true
        [format]
        duration_display = "decimal"
        """);
    open();
    choose("Times");
    assertTrue(
        items().stream()
            .filter(GroupTitle.class::isInstance)
            .anyMatch(item -> ((GroupTitle) item).total().equals(Optional.of("2.50h"))),
        () -> "" + items());
    assertTrue(copy().contains("2.50h"), copy());

    Path file = directory.resolve("out.csv");
    export(file, false);
    String text = new String(bytes(file), StandardCharsets.UTF_8);
    assertTrue(text.startsWith("\uFEFF"), text);
    assertTrue(text.contains(";2.50h;150;"), text);

    files.preferences(preferences("[report]\ncsv_separator = \"tab\"\n"));
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().report().csvByteOrderMark());
    awaitList();
    export(file, true);
    text = new String(bytes(file), StandardCharsets.UTF_8);
    assertFalse(text.startsWith("\uFEFF"));
    assertTrue(text.contains("\t2:30\t150\t"), text);
  }
}
