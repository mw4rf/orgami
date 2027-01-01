package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.scene.text.TextBoundsType;
import javafx.scene.text.TextFlow;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.IconButtons;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.engine.preferences.InterfacePreferences;

/**
 * Every page of the journal layout in a narrow window, with the face of the system and with a wider
 * one, as other systems have: nothing is cut without saying so, no control is cut at all, nothing
 * is outside its place, and no text is over another.
 */
@ExtendWith(HeadlessFx.class)
class JournalFitTest {
  /** The longest name of a day, of a month and of a number in both languages, or nearly. */
  private static final LocalDate TODAY = LocalDate.of(2026, 9, 23);

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      ** DONE Review of the drawings
      CLOSED: [2026-09-23 Wed 08:20] SCHEDULED: <2026-09-23 Wed 08:30-09:15>
      ** TODO Visit of the building site
      SCHEDULED: <2026-09-23 Wed 09:30-11:00>
      :PROPERTIES:
      :CUSTOM_ID: visit
      :END:
      The scaffold is up on the south side, and the first beams of the roof
      are there. See also [[*Choose the tiles][the tiles]] and [[file:notes/roof.org][the roof]].
      - [X] Way to the yard
      - [ ] Height of the rails
      *** TODO Measure the kitchen
      ** TODO Choose the tiles
      * Work
      ** TODO Call the carpenter
      SCHEDULED: <2026-09-23 Wed 14:00>
      ** Reading group
      <2026-09-24 Thu 18:30-20:00>
      ** TODO Compare the quotes of the painters
      SCHEDULED: <2026-09-23 Wed>
      ** TODO Send the statement of the account
      DEADLINE: <2026-09-25 Fri -5d>
      """;

  private static final String NOTE =
      """
      #+title: 2026-09-23
      The ground was frozen this morning. More on [[file:../notes/garden/hedges.org][the hedges]].
      - [ ] Ask who lends a small digger
      """;

  private static final String ROOF =
      """
      #+title: The roof
      Beams of larch, and slates from the old barn, as for [[file:../house.org::#visit][the visit]].
      * To do before the winter
      - [ ] Clean the gutter
      """;

  /** The names that the user gives may be cut, by an ellipsis; no words of the interface. */
  private static final Set<String> CONTENT =
      Set.of(
          // Around the words that matter, under a note, it gives way to them.
          "under-note-place",
          "under-note-text",
          "chip-title",
          "sidebar-name",
          "found-title",
          "found-file",
          "status-file");

  @TempDir private Path directory;
  private Messages messages;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  /** What the preferences have besides, before and among those of the notes of the days. */
  private String more = "";

  private String daily = "";

  /** How the names of the images begin; empty for none. */
  private String images;

  private final List<String> problems = new ArrayList<>();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock("2026-09-23T09:40:00", ZoneOffset.UTC);
    files.write("house.org", HOUSE);
    files.write("days/2026-09-23.org", NOTE);
    files.write("notes/roof.org", ROOF);
    files.write("notes/plan.org", "#+title: Plan of the lake room\nIt depends on The roof.\n");
    files.write("notes/garden/hedges.org", "#+title: The hedges\nHornbeam and yew.\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(double width, Language language, double scale, Typeface font) {
    messages = Messages.load(language);
    images =
        font == Typeface.SYSTEM
            ? ""
            : "journal-fit-%d-%s-%d-"
                .formatted(
                    (int) width, language.name().toLowerCase(Locale.ROOT), (int) (scale * 100));
    files.preferences(
        font.in(
            more
                + "[ui]\nfont_scale = "
                + scale
                + "\n[notes]\nfile_id = false\nroots = [\"notes\"]\n"
                + "[notes.daily]\ndirectory = \"days\"\n"
                + daily
                + "[workspace]\nroots = ["
                + TestWorkspace.quoted(files.root())
                + "]"
                + EntryWindow.ALL));
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 760);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void awaitPage() {
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", workbench::isComplete);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    awaitPage();
  }

  private void resize(double height) {
    HeadlessFx.run(() -> window.stage().setHeight(height));
    HeadlessFx.awaitLayout(scene);
  }

  /** Entries of several days, and days with more than their lines. */
  private void addToTheMonth() {
    files.write(
        "trips.org",
        """
        * TODO Walk along the coast with the neighbours
        <2026-09-23 Wed>--<2026-09-30 Wed>
        * Night at the observatory
        <2026-09-11 Fri 21:00>--<2026-09-12 Sat 06:30>
        * Fair
        <2026-09-12 Sat>--<2026-09-13 Sun>
        * Market of the village
        <2026-09-16 Wed 10:15>
        * Choir
        <2026-09-16 Wed 18:00>
        """);
    session.refresh();
    HeadlessFx.waitUntil(
        "trips",
        () ->
            fx(() ->
                workbench.calendar().month().lookupAll(".month-bar").stream()
                    .anyMatch(EntryWindow::isInSight)));
    awaitPage();
  }

  private void search(String text) {
    HeadlessFx.run(() -> workbench.foundPage().field().setText(text));
    HeadlessFx.waitUntil("results", workbench.foundPage()::isReady);
    HeadlessFx.awaitLayout(scene);
  }

  // --- The rules -------------------------------------------------------------

  /** What is drawn of a text, and where: what is scrolled out of sight is left out. */
  private record Drawn(Node node, Bounds bounds) {}

  private void check(String page) {
    check(page, scene.getRoot());
  }

  /** Looks at a part of the window only: what is over the page covers its texts. */
  private void check(String page, Node part) {
    HeadlessFx.awaitLayout(scene);
    if (!images.isEmpty()) {
      Snapshots.save(images + page, scene);
    }
    HeadlessFx.run(() -> {
      List<Drawn> texts = new ArrayList<>();
      EntryWindow.all(part)
          .filter(EntryWindow::isInSight)
          .forEach(node -> {
            if (node instanceof Labeled label) {
              checkCut(page, label);
            }
            if (node instanceof TextFlow flow && isOpaque(flow)) {
              // Its words are laid out by itself, in its width.
              place(page, flow).ifPresent(bounds -> texts.add(new Drawn(flow, bounds)));
            }
            if (node instanceof ButtonBase || node instanceof TextField) {
              place(page, node).ifPresent(bounds -> texts.add(new Drawn(node, bounds)));
            }
            if (node instanceof Text text
                && !(text.getParent() instanceof TextFlow)
                && !text.getText().isBlank()
                && isOpaque(text)) {
              place(page, text).ifPresent(bounds -> texts.add(new Drawn(text, bounds)));
            }
          });
      for (int i = 0; i < texts.size(); i++) {
        for (Drawn other : texts.subList(i + 1, texts.size())) {
          Bounds one = texts.get(i).bounds();
          double wide =
              Math.min(one.getMaxX(), other.bounds().getMaxX())
                  - Math.max(one.getMinX(), other.bounds().getMinX());
          double high =
              Math.min(one.getMaxY(), other.bounds().getMaxY())
                  - Math.max(one.getMinY(), other.bounds().getMinY());
          if (wide > 1
              && high > 3
              && !isIn(other.node(), texts.get(i).node())
              && !isIn(texts.get(i).node(), other.node())) {
            tell(page, "is over " + name(other.node()), texts.get(i).node());
          }
        }
      }
    });
  }

  private void checkFolded() {
    files.write("days/2025-09-23.org", "#+title: 2025-09-23\nThe first leaves are down.\n");
    files.write("ladder.org", "* The ladder\nIt was lent on [2026-09-23 Wed] to the neighbours.\n");
    session.refresh();
    HeadlessFx.waitUntil("lists", () -> workbench.journalView().under().heads().size() == 2);
    awaitPage();
    check("journal-under");
    HeadlessFx.run(
        () -> workbench.journalView().under().setFolded(Set.of("linked", "on-this-day")));
    HeadlessFx.awaitLayout(scene);
    check("journal-under-folded");
    HeadlessFx.run(() -> {
      Bounds lists = inScene(there(".page-links-scroll"));
      for (Node head : workbench.journalView().under().heads()) {
        assertTrue(inScene(head).getMaxY() <= lists.getMaxY() + 1, "the head is whole");
      }
      workbench.journalView().under().setFolded(Set.of());
    });
    HeadlessFx.awaitLayout(scene);
  }

  /** The days of the week have their marks, which leave the names free. */
  private void checkMarks(String page) {
    HeadlessFx.run(() -> {
      Set<Node> signs = new HashSet<>(scene.getRoot().lookupAll(".week-day > .day-dot"));
      signs.addAll(scene.getRoot().lookupAll(".week-day > .day-corner"));
      signs.removeIf(sign -> !sign.isVisible());
      // The entries of the 23rd, 24th and 25th, and the note of the 23rd.
      assertEquals(4, signs.size(), page);
      for (Node sign : signs) {
        Bounds mark = sign.localToScene(sign.getLayoutBounds());
        Text name = (Text) sign.getParent().lookup(".week-day-name").lookup(".text");
        Text ink = new Text(name.getText());
        ink.setFont(name.getFont());
        ink.setBoundsType(TextBoundsType.VISUAL);
        Bounds place = name.localToScene(ink.getLayoutBounds());
        if (place.intersects(mark)) {
          tell(page, "has its mark over it", name);
        }
      }
    });
  }

  private void checkSmallMonth(String page) {
    HeadlessFx.waitUntil("small month", () -> workbench.smallMonth().isPresent());
    check(page, fx(() -> workbench.smallMonth().orElseThrow()));
  }

  private void checkCut(String page, Labeled label) {
    if (label.getText() == null
        || label.getText().isBlank()
        || CONTENT.stream().anyMatch(label.getStyleClass()::contains)) {
      return;
    }
    label.getChildrenUnmodifiable().stream()
        .filter(node -> node instanceof Text && node.isVisible())
        .map(node -> ((Text) node).getText())
        .filter(drawn -> !drawn.equals(label.getText()))
        .forEach(drawn -> tell(page, "is cut to " + drawn, label));
  }

  private static boolean isIn(Node node, Node other) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (one == other) {
        return true;
      }
    }
    return false;
  }

  private static boolean isOpaque(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (one.getOpacity() == 0) {
        return false;
      }
    }
    return true;
  }

  /** Returns where a text is in the window, and tells if a side of it is outside its place. */
  private Optional<Bounds> place(String page, Node node) {
    Bounds bounds = node.localToScene(node.getLayoutBounds());
    Bounds seen = bounds;
    boolean out = false;
    if (isLeftOut(node)) {
      return Optional.empty();
    }
    for (Parent parent = node.getParent(); parent != null; parent = parent.getParent()) {
      if (!(parent instanceof Region) && parent.getClip() == null) {
        continue;
      }
      Bounds in =
          parent.localToScene(
              parent.getClip() == null
                  ? parent.getLayoutBounds()
                  : parent.getClip().getBoundsInParent());
      out |= bounds.getMinX() < in.getMinX() - 1 || bounds.getMaxX() > in.getMaxX() + 1;
      if (parent.getClip() != null) {
        double left = Math.max(seen.getMinX(), in.getMinX());
        double top = Math.max(seen.getMinY(), in.getMinY());
        double wide = Math.min(seen.getMaxX(), in.getMaxX()) - left;
        double high = Math.min(seen.getMaxY(), in.getMaxY()) - top;
        if (wide <= 0 || high <= 0) {
          return Optional.empty();
        }
        seen = new BoundingBox(left, top, wide, high);
      }
    }
    if (out) {
      tell(page, "is outside its place", node);
    }
    return Optional.of(seen);
  }

  /**
   * The hours are scrolled, and end anywhere; what is wrong with a query is told over the page, as
   * long as it is wrong.
   */
  private static boolean isLeftOut(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (one.getStyleClass().stream()
          .anyMatch(Set.of("line-scale", "grid-viewport", "query-problem")::contains)) {
        return true;
      }
    }
    return false;
  }

  private void tell(String page, String what, Node node) {
    problems.add(page + ": " + name(node) + " " + what);
  }

  private static String name(Node node) {
    String text =
        switch (node) {
          case Text one -> one.getText();
          case Labeled one -> one.getText();
          default ->
              node.getAccessibleText() != null
                  ? node.getAccessibleText()
                  : node.getClass().getSimpleName();
        };
    StringBuilder path = new StringBuilder();
    int steps = 0;
    for (Node one = node; one != null && steps < 5; one = one.getParent(), steps++) {
      path.insert(0, "/" + String.join(".", one.getStyleClass()));
    }
    return "'" + text + "' (" + path + ")";
  }

  @ParameterizedTest
  @CsvSource({
    "640, ENGLISH, 1.0, SYSTEM",
    "640, FRENCH, 1.0, SYSTEM",
    "760, ENGLISH, 1.3, SYSTEM",
    "760, FRENCH, 1.3, SYSTEM",
    "640, ENGLISH, 1.0, WIDE",
    "640, FRENCH, 1.0, WIDE",
    "760, ENGLISH, 1.0, WIDE",
    "760, FRENCH, 1.0, WIDE",
    "760, ENGLISH, 1.3, WIDE",
    "760, FRENCH, 1.3, WIDE",
  })
  void everyPageHasRoomForItsTexts(double width, Language language, double scale, Typeface font) {
    open(width, language, scale, font);
    check("journal");
    checkMarks("journal");
    checkFolded();
    run(CommandId.SHOW_SMALL_MONTH);
    checkSmallMonth("small-month");
    HeadlessFx.type(KeyCode.ESCAPE);
    run(CommandId.GO_TO_DATE);
    HeadlessFx.run(
        () -> ((TextField) scene.lookup(".month-popover .text-field")).setText("2026-09-30"));
    checkSmallMonth("go-to-date");
    HeadlessFx.run(
        () -> ((TextField) scene.lookup(".month-popover .text-field")).setText("smarch"));
    checkSmallMonth("go-to-date-wrong");
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.click(scene, () -> scene.lookup(".journal-row-title"));
    awaitPage();
    check("journal-selected");
    HeadlessFx.type(KeyCode.ENTER);
    awaitPage();
    check("journal-line");
    HeadlessFx.click(scene, () -> workbench.journalView().pane().lookup(".page-pencil"));
    HeadlessFx.waitUntil("editor", () -> workbench.journalView().pane().isEditor());
    check("journal-written");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitPage();
    // Without a note of the period, whose mode is off.
    run(CommandId.SHOW_JOURNAL_WEEK);
    check("journal-of-week");
    run(CommandId.SHOW_JOURNAL_MONTH);
    check("journal-of-month");
    run(CommandId.SHOW_JOURNAL_YEAR);
    check("journal-of-year");
    run(CommandId.SHOW_JOURNAL_ALL);
    check("journal-all");
    run(CommandId.SHOW_JOURNAL_DAY);
    run(CommandId.SHOW_AGENDA);
    check("week");
    HeadlessFx.run(
        () -> workbench.calendar().lines().select(row -> row.plainTitle().startsWith("Visit")));
    awaitPage();
    check("week-entry");
    run(CommandId.SHOW_DAY);
    check("day");
    run(CommandId.SHOW_MONTH);
    check("month");
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(TODAY);
      workbench.calendar().requestFocus();
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "open",
        () -> workbench.calendar().month().openedDayProperty().get().equals(Optional.of(TODAY)));
    awaitPage();
    check("month-day");
    HeadlessFx.run(workbench.calendar().month()::closeDay);
    addToTheMonth();
    check("month-bars");
    resize(420);
    check("month-one-line");
    resize(760);
    run(CommandId.SHOW_WIKI);
    check("wiki");
    HeadlessFx.run(() -> {
      workbench.wikiView().field().requestFocus();
      workbench.wikiView().field().setText("roof");
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("note", () -> workbench.wikiView().file().isPresent());
    HeadlessFx.run(workbench.wikiView().field()::clear);
    awaitPage();
    check("wiki-note");
    HeadlessFx.click(scene, () -> workbench.wikiView().pane().lookup(".page-pencil"));
    HeadlessFx.waitUntil("editor", () -> workbench.wikiView().pane().isEditor());
    check("wiki-written");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitPage();
    HeadlessFx.run(window.commands().get(CommandId.SEARCH)::run);
    check("search-empty");
    search("roof or todo:any");
    check("search");
    HeadlessFx.type(KeyCode.TAB);
    HeadlessFx.awaitLayout(scene);
    check("search-preview");
    HeadlessFx.type(KeyCode.ESCAPE);
    search("roof or todo:any and (");
    check("search-wrong");
    assertEquals("", String.join("\n", problems));
  }

  /** Under 40 em the lines are over the note, which has the most of the height. */
  @ParameterizedTest
  @CsvSource({"ENGLISH, SYSTEM", "FRENCH, SYSTEM", "ENGLISH, WIDE", "FRENCH, WIDE"})
  void aNarrowPageHasItsLinesOverItsNote(Language language, Typeface font) {
    open(1000, language, 1.0, font);
    HeadlessFx.run(() -> {
      window.stage().setMinWidth(0);
      window.stage().setWidth(560);
    });
    awaitPage();
    Region page = workbench.journalView();
    check("journal-narrow", page);
    HeadlessFx.run(() -> {
      Region column = (Region) page.lookup(".day-column");
      Region pane = workbench.journalView().pane();
      double days = ((Region) page.lookup(".week-row")).getHeight();
      assertEquals(page.getWidth(), column.getWidth());
      assertEquals(page.getWidth(), pane.getWidth());
      assertTrue(pane.getLayoutY() >= column.getLayoutY() + column.getHeight());
      assertTrue(column.getHeight() <= 0.4 * (page.getHeight() - days) + 1);
    });
    HeadlessFx.click(scene, () -> scene.lookup(".journal-row-title"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitPage();
    check("journal-narrow-line", page);
    for (CommandId level :
        List.of(
            CommandId.SHOW_JOURNAL_WEEK,
            CommandId.SHOW_JOURNAL_MONTH,
            CommandId.SHOW_JOURNAL_YEAR)) {
      run(level);
      check("narrow-" + level.name().toLowerCase(Locale.ROOT).replace('_', '-'), page);
      assertTrue(
          fx(() -> {
            Node scroll = page.lookup(".period-column .day-column-scroll");
            Node row = page.lookup(".period-row:selected");
            Bounds place = scroll.sceneToLocal(row.localToScene(row.getLayoutBounds()));
            return place.getMinY() >= -1
                && place.getMaxY() <= scroll.getLayoutBounds().getMaxY() + 1;
          }),
          "the row of today is in sight: " + level);
    }
    assertEquals("", String.join("\n", problems));
  }

  /** Everything that a day and a period can have, with the longest words of it. */
  private void writeAll() {
    more =
        """
        [[todo.sequence]]
        active = ["TODO", "ONGOING"]
        done = ["DONE"]
        [[property]]
        key = "Mood"
        type = "enum"
        values = ["good", "low"]
        [[property]]
        key = "Sleep"
        type = "duration"
        [[property]]
        key = "Weather"
        [[agenda.holiday]]
        name = "Feast of the lamps"
        date = "09-23"
        """;
    daily = "properties = [\"Mood\", \"Sleep\", \"Weather\"]\n";
    for (String period : List.of("weekly", "monthly", "yearly")) {
      daily += "[notes." + period + "]\nmode = \"file\"\ndirectory = \"periods\"\n";
    }
    daily +=
        "[ui.journal]\nunder_way = \"todo:ONGOING\"\n[[ui.journal.section]]\nname = \"Bench\"\n"
            + "query = \"tag:bench\"\non = \"today\"\n";
    files.write(
        "house.org",
        HOUSE
            + """
            ** TODO Remind the notary of the letter
            SCHEDULED: <2026-09-08 Tue>
            ** TODO Pay the insurance of the building site
            DEADLINE: <2026-09-20 Sun>
            ** ONGOING Write the report of the survey
            :LOGBOOK:
            CLOCK: [2026-09-23 Wed 09:05]
            :END:
            ** TODO Sand the bench :bench:
            ** Walk along the coast
            <2026-09-21 Mon>--<2026-09-30 Wed>
            ** TODO Water the plants of the hall
            SCHEDULED: <2026-09-23 Wed .+2d/4d>
            :PROPERTIES:
            :STYLE: habit
            :END:
            - State "DONE"       from "TODO"       [2026-09-21 Mon 18:00]
            """);
    files.write(
        "days/2026-09-23.org",
        ":PROPERTIES:\n:Mood: good\n:Sleep: 7:30\n:Weather: rain, then a long clear evening\n:END:\n"
            + NOTE
            + "* TODO Order the bulbs\n");
    files.write(
        "days/2026-09-21.org",
        ":PROPERTIES:\n:Sleep: 6:45\n:END:\n#+title: 2026-09-21\nRain.\n"
            + "* TODO Ask who lends a small digger for the hedges\n");
    files.write("days/2025-09-23.org", "#+title: 2025-09-23\nThe first leaves are down.\n");
    files.write(
        "notes/pond.org",
        "#+title: The pond behind the house\nAs [[file:../days/2026-09-23.org][the note of that"
            + " morning]] says.\n* Depth\nMeasured on [2026-09-23 Wed 10:00], and noted.\n");
    files.write("periods/2026-W39.org", "#+title: 2026-W39\nThe week of the roof.\n");
    files.write("periods/2026-09.org", "#+title: 2026-09\nA quiet month.\n");
  }

  /** The levels of the Journal with all that each can show. */
  @ParameterizedTest
  @CsvSource({
    "640, ENGLISH, 1.0, SYSTEM",
    "640, FRENCH, 1.0, SYSTEM",
    "760, ENGLISH, 1.0, SYSTEM",
    "760, FRENCH, 1.0, SYSTEM",
    "640, ENGLISH, 1.0, WIDE",
    "640, FRENCH, 1.0, WIDE",
    "760, ENGLISH, 1.0, WIDE",
    "760, FRENCH, 1.0, WIDE",
  })
  void everyLevelOfTheJournalHasRoomForAllThatItShows(
      double width, Language language, double scale, Typeface font) {
    writeAll();
    open(width, language, scale, font);
    walkTheLevels("full", workbench.journalView());
    assertEquals("", String.join("\n", problems));
  }

  @ParameterizedTest
  @CsvSource({"ENGLISH, SYSTEM", "FRENCH, SYSTEM", "ENGLISH, WIDE", "FRENCH, WIDE"})
  void everyLevelOfANarrowPageHasRoomForAllThatItShows(Language language, Typeface font) {
    writeAll();
    open(1000, language, 1.0, font);
    HeadlessFx.run(() -> {
      window.stage().setMinWidth(0);
      window.stage().setWidth(560);
    });
    awaitPage();
    walkTheLevels("stacked", workbench.journalView());
    assertEquals("", String.join("\n", problems));
  }

  private void walkTheLevels(String name, Node part) {
    check(name + "-day", part);
    assertTrue(isThere(".journal-property-value") && isThere(".journal-add"), name);
    // Every part open, and the column from its top to its end.
    HeadlessFx.run(() -> workbench.journalView().focusLines());
    HeadlessFx.type(KeyCode.HOME);
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.waitUntil("open line", () -> isThere(".open-line"));
    awaitPage();
    check(name + "-day-open-line", part);
    HeadlessFx.type(KeyCode.END);
    awaitPage();
    check(name + "-day-end", part);
    // What is under the note.
    HeadlessFx.run(() -> {
      ScrollPane under = (ScrollPane) workbench.journalView().pane().lookup(".page-links-scroll");
      assertTrue(under.isVisible());
      under.setVvalue(1);
    });
    awaitPage();
    check(name + "-day-under", part);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    HeadlessFx.waitUntil("hours", () -> isThere(".grid-viewport"));
    check(name + "-day-hours", part);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    HeadlessFx.run(() -> workbench.journalView().days().requestFocus());
    HeadlessFx.type(KeyCode.RIGHT);
    awaitPage();
    HeadlessFx.waitUntil("pale", () -> workbench.journalView().pane().isDraft());
    check(name + "-day-pale", part);
    for (CommandId level :
        List.of(
            CommandId.SHOW_JOURNAL_WEEK,
            CommandId.SHOW_JOURNAL_MONTH,
            CommandId.SHOW_JOURNAL_YEAR,
            CommandId.SHOW_JOURNAL_ALL)) {
      run(level);
      run(CommandId.GO_TODAY);
      check(name + "-" + level.name().toLowerCase(Locale.ROOT).replace('_', '-'), part);
    }
  }

  private boolean isThere(String selector) {
    return fx(() -> scene.getRoot().lookupAll(selector).stream().anyMatch(EntryWindow::isInSight));
  }

  /**
   * The text that an icon button does not show has a height that JavaFX rounds or not from one time
   * to the next: what is beside the button or under it moved by a pixel.
   */
  @ParameterizedTest
  @CsvSource({
    "11, SYSTEM",
    "13, SYSTEM",
    "14.5, SYSTEM",
    "16, SYSTEM",
    "18.2, SYSTEM",
    "20.8, SYSTEM",
    "13, WIDE",
    "16.9, WIDE"
  })
  void anIconButtonIsAsHighAsItsIcon(double size, Typeface font) {
    open(760, Language.ENGLISH, 1, font);
    HeadlessFx.run(() -> scene.getRoot().setStyle("-fx-font-size: " + size + "px"));
    checkIconButtons("top-bar", 2);
    checkIconButtons("week-row", 3);
    run(CommandId.SHOW_AGENDA);
    checkIconButtons("page-head", 2);
    checkIconButtons("zoom-buttons", 2);
    HeadlessFx.run(
        () -> workbench.calendar().lines().select(row -> row.plainTitle().startsWith("Visit")));
    awaitPage();
    checkIconButtons("agenda-panel", 1);
    run(CommandId.SHOW_MONTH);
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(TODAY);
      workbench.calendar().requestFocus();
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("open", () -> workbench.openedBand().isPresent());
    awaitPage();
    checkIconButtons("band-head", 1);
    run(CommandId.SHOW_WIKI);
    checkIconButtons("wiki-tools", 2);
    HeadlessFx.run(window.commands().get(CommandId.SHOW_LINK_MAP)::run);
    HeadlessFx.waitUntil("map", () -> scene.lookup(".map-bar") != null);
    checkIconButtons("map-bar", 3);
  }

  /** A part has some buttons without a text, whose least height is the one that they prefer. */
  private void checkIconButtons(String part, int count) {
    assertEquals(
        count,
        IconButtons.check(scene.lookup("." + part)).stream()
            .filter(button -> button.getStyleClass().contains("icon-button"))
            .count(),
        part);
  }

  // --- The note, the field and the lists ---------------------------------------

  private static final double PIXEL = 1;

  private Bounds inScene(Node node) {
    return node.localToScene(node.getLayoutBounds());
  }

  private Node there(String selector) {
    return workbench.journalView().pane().lookup(selector);
  }

  private boolean hasEdge() {
    return fx(() -> there(".page-edge").isVisible());
  }

  private Node topEdge() {
    return workbench.journalView().pane().lookupAll(".page-edge").stream()
        .filter(node -> node != there(".page-edge"))
        .findFirst()
        .orElseThrow();
  }

  private boolean hasTopEdge() {
    return fx(() -> topEdge().isVisible());
  }

  /** The right end of the line that is drawn of a node, inside its bounds. */
  private double endOfLine(String selector) {
    Region node = (Region) there(selector);
    double inset =
        node.getBorder() != null && !node.getBorder().getStrokes().isEmpty()
            ? node.getBorder().getStrokes().getFirst().getInsets().getRight()
            : node.getBackground().getFills().getFirst().getInsets().getRight();
    return inScene(node).getMaxX() - inset;
  }

  /**
   * The lists under a note leave it its first lines, down to their own first line, and what is
   * hidden of the text is so under an edge; the lines around the field end where the text does.
   */
  @ParameterizedTest
  @CsvSource({
    "1280, 800, ENGLISH",
    "1280, 800, FRENCH",
    "1000, 700, ENGLISH",
    "1000, 700, FRENCH",
    "560, 760, ENGLISH",
    "560, 760, FRENCH"
  })
  void theNoteKeepsItsLinesAndIsCutAtAnEdge(double width, double height, Language language) {
    writeAll();
    files.write(
        "days/2026-09-23.org",
        "#+title: 2026-09-23\n" + "One line of the day.\n\n".repeat(30) + "The last one.\n");
    open(1000, language, 1.0, Typeface.SYSTEM);
    HeadlessFx.run(() -> {
      window.stage().setMinWidth(0);
      window.stage().setWidth(width);
      window.stage().setHeight(height);
    });
    awaitPage();
    HeadlessFx.waitUntil("lists", () -> isThere(".row-button"));
    HeadlessFx.awaitLayout(scene);

    HeadlessFx.run(() -> {
      Bounds text = inScene(workbench.journalView().pane().page());
      Bounds lists = inScene(there(".page-links-scroll"));
      double title = inScene(there(".page-pencil")).getMaxY() - text.getMinY();
      double lines = (text.getHeight() - title) / (1.5 * 17);
      double first = inScene(workbench.journalView().under().stops().getFirst()).getMaxY();
      boolean least = Math.abs(first - lists.getMaxY()) <= 2;
      if (width > 560) {
        assertTrue(first <= lists.getMaxY() + PIXEL, "the first line of the lists is whole");
        assertTrue(lines >= 8 || least, lines + " lines");
      }
      assertTrue(
          lists.getHeight() <= 0.34 * (text.getHeight() + lists.getHeight()) + PIXEL, "the lists");
      Bounds edge = inScene(there(".page-edge"));
      assertEquals(text.getMaxY(), edge.getMaxY(), PIXEL);
      assertEquals(endOfLine(".journal-add"), edge.getMaxX(), 0.01);
      assertEquals(endOfLine(".journal-add"), endOfLine(".page-links"), 0.01);
    });
    assertTrue(hasEdge(), "at the start");
    assertFalse(hasTopEdge(), "at the start");
    HeadlessFx.run(() -> {
      Bounds top = inScene(topEdge());
      Bounds text = inScene(workbench.journalView().pane().page());
      assertEquals(text.getMinY(), top.getMinY(), PIXEL);
      assertEquals(inScene(there(".page-edge")).getMinX(), top.getMinX());
      assertEquals(inScene(there(".page-edge")).getMaxX(), top.getMaxX());
      Bounds prompt = inScene(there(".journal-add").lookup(".text"));
      assertEquals(top.getMinX(), prompt.getMinX(), 0.01, "the prompt");
    });
    HeadlessFx.run(() -> workbench.journalView().pane().page().requestFocus());
    HeadlessFx.type(KeyCode.END);
    HeadlessFx.awaitLayout(scene);
    assertFalse(hasEdge(), "at the end");
    assertTrue(hasTopEdge(), "at the end");
    HeadlessFx.type(KeyCode.HOME);
    HeadlessFx.awaitLayout(scene);
    assertTrue(hasEdge(), "at the start again");
    assertFalse(hasTopEdge(), "at the start again");

    HeadlessFx.click(scene, () -> there(".page-pencil"));
    HeadlessFx.waitUntil("editor", () -> workbench.journalView().pane().isEditor());
    HeadlessFx.run(() -> workbench.notes().editor().moveTo(0));
    HeadlessFx.awaitLayout(scene);
    assertTrue(hasEdge(), "written");
    assertFalse(hasTopEdge(), "written");
    HeadlessFx.run(workbench.notes().editor()::moveToEnd);
    HeadlessFx.awaitLayout(scene);
    assertFalse(hasEdge(), "written, at the end");
    assertTrue(hasTopEdge(), "written, at the end");
  }

  @Test
  void aTextThatIsWholeHasNoEdgeAndAShortListTheSameLine() {
    open(1000, Language.ENGLISH, 1.0, Typeface.SYSTEM);
    HeadlessFx.waitUntil("page", () -> isThere(".page-view"));
    assertFalse(hasEdge());
    files.write("days/2025-09-23.org", "#+title: 2025-09-23\nThe first leaves are down.\n");
    session.refresh();
    HeadlessFx.waitUntil("list", () -> isThere(".row-button"));
    awaitPage();
    HeadlessFx.run(() -> {
      ScrollPane under = (ScrollPane) there(".page-links-scroll");
      assertTrue(
          under.lookupAll(".scroll-bar").stream().noneMatch(Node::isVisible), "no scroll bar");
      assertEquals(endOfLine(".journal-add"), endOfLine(".page-links"), 0.01);
    });
    assertFalse(hasEdge());
  }
}
