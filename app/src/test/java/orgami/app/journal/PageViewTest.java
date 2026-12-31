package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.testing.HeadlessFx.call;
import static orgami.app.testing.HeadlessFx.run;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.journal.PageRequest.Edit;
import orgami.app.journal.PageRequest.Fold;
import orgami.app.journal.PageRequest.Follow;
import orgami.app.journal.PageRequest.Toggle;
import orgami.app.journal.PageView.Where;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Measures;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;

@ExtendWith(HeadlessFx.class)
class PageViewTest {
  private final List<PageRequest> asked = new ArrayList<>();
  private final List<String> gone = new ArrayList<>();
  private PageView view;
  private Scene scene;

  private void show(PageContent content, double width, double height) {
    view = call(() -> new PageView(SamplePage.MESSAGES));
    run(() -> {
      view.setOnRequest(asked::add);
      view.whereProperty()
          .set(
              List.of(
                  new Where("Journal", () -> gone.add("Journal")),
                  new Where("Garden", () -> gone.add("Garden"))));
      view.setContent(content);
    });
    // The size of the text of the root is that of the preferences, and the page has its own.
    scene = Snapshots.show(call(() -> new StackPane(view)), width, height);
    run(view::requestFocus);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private static PageContent garden(String settings) {
    return page(SamplePage.GARDEN, "Visit of the orchard", settings);
  }

  private static PageContent page(String text, String title, String settings) {
    Preferences preferences = new PreferencesReader().read("[ui.page]\n" + settings).preferences();
    FileOutline file = SampleAgenda.outline(preferences, text);
    return PageContent.of(
        file, SamplePage.entry(file, title), preferences, SamplePage.MESSAGES, SamplePage.TODAY);
  }

  /** {@code ui.page.keep_line_breaks}, also while the page is shown. */
  @Test
  void theLinesOfAParagraphAreBelowEachOtherIfThePreferencesSaySo() {
    String text = "* A\nThe light comes\nin the morning.\n";
    show(page(text, "A", ""), 700, 300);
    double height = paragraph();
    run(() -> view.setContent(page(text, "A", "keep_line_breaks = true")));
    HeadlessFx.awaitLayout(scene);
    assertTrue(paragraph() > height * 1.5, "two lines");
    run(() -> view.setContent(page(text, "A", "")));
    HeadlessFx.awaitLayout(scene);
    assertEquals(height, paragraph(), 0.5);
  }

  /** {@code ui.page.facts}, also while the page is shown. */
  @Test
  void whatThePreferencesLeaveOutIsNeitherDrawnNorSpoken() {
    show(garden(""), 700, 600);
    assertTrue(isDrawn("priority-mark") && isDrawn("page-date"));
    String all = spokenTitle();
    run(() -> view.setContent(garden("facts = [\"tags\"]\nkeep_line_breaks = true")));
    HeadlessFx.awaitLayout(scene);
    assertFalse(isDrawn("priority-mark") || isDrawn("page-date"));
    String less = spokenTitle();
    assertTrue(all.contains("TODO") && !less.contains("TODO"));
    assertTrue(less.contains("outside"));
    Snapshots.save("page-tags-only", scene);
    run(() -> view.setContent(garden("facts = []")));
    HeadlessFx.awaitLayout(scene);
    assertFalse(isDrawn("page-facts"));
    run(() -> view.setContent(garden("")));
    HeadlessFx.awaitLayout(scene);
    assertEquals(all, spokenTitle());
  }

  private String spokenTitle() {
    return call(() ->
        view.lookupAll("*").stream()
            .map(Node::getAccessibleText)
            .filter(text -> text != null && text.startsWith("Visit of the orchard"))
            .findFirst()
            .orElse(""));
  }

  private boolean isDrawn(String style) {
    return call(() ->
        view.lookupAll("." + style).stream().anyMatch(node -> node.isVisible() && isShown(node)));
  }

  private static boolean isShown(Node node) {
    return node.getParent() == null || node.getParent().isVisible() && isShown(node.getParent());
  }

  /** The height of the first paragraph. */
  private double paragraph() {
    return call(() ->
        view.lookupAll(".page-flow").stream()
            .filter(flow ->
                flow.lookupAll(".page-run").stream()
                    .anyMatch(run ->
                        run instanceof Text text && text.getText().startsWith("The light comes")))
            .findFirst()
            .orElseThrow()
            .getLayoutBounds()
            .getHeight());
  }

  private String focused() {
    return call(() ->
        view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM) instanceof Node node
            ? node.getAccessibleText()
            : "");
  }

  private Node box(String text) {
    return view.lookupAll(".page-box").stream()
        .filter(node -> node.getAccessibleText().startsWith(text))
        .findFirst()
        .orElseThrow();
  }

  private Node words(String text) {
    return view.lookupAll(".page-run").stream()
        .filter(node -> node instanceof Text words && words.getText().contains(text))
        .findFirst()
        .orElseThrow();
  }

  private boolean isShown(String text) {
    return call(() ->
        view.lookupAll(".page-run").stream()
            .anyMatch(node -> node instanceof Text words && words.getText().contains(text)));
  }

  private String line(Toggle toggle) {
    return toggle.box().item().text().strip();
  }

  // --- The pointer --------------------------------------------------------------

  @Test
  void aClickOnABoxTellsItsPlaceAlsoWhenNested() {
    show(SamplePage.garden(), 640, 900);
    HeadlessFx.click(scene, () -> box("Height"));
    HeadlessFx.click(scene, () -> box("Without"));
    assertEquals(
        List.of("- [ ] Height of the trellis", "2. [ ] Without it, [[file:gate.org]]"),
        asked.stream().map(one -> line((Toggle) one)).toList());
    Toggle nested = (Toggle) asked.getLast();
    assertTrue(SamplePage.GARDEN.startsWith("  2. [ ] Without", nested.box().offset()));
    assertEquals(5, nested.box().item().line());
    assertEquals("To check", nested.box().entry().orElseThrow().title());
  }

  @Test
  void aSectionFoldsAndItsBoxesAreTheSameOnceItIsOpenAgain() {
    show(SamplePage.garden(), 640, 900);
    HeadlessFx.click(scene, () -> words("To check"));
    HeadlessFx.awaitLayout(scene);
    assertFalse(isShown("Height of the trellis"));
    assertTrue(isShown("Tools"));
    assertTrue(((Fold) asked.getLast()).folded());

    // Another state of the text, with the same headings.
    run(() ->
        view.setContent(
            SamplePage.of(
                SamplePage.GARDEN.replace("[1/3]", "[2/3]").replace("Before", "Long before"),
                "Visit of the orchard")));
    HeadlessFx.awaitLayout(scene);
    assertFalse(isShown("Height of the trellis"));

    HeadlessFx.click(scene, () -> words("To check"));
    HeadlessFx.awaitLayout(scene);
    asked.clear();
    HeadlessFx.click(scene, () -> box("Height"));
    assertEquals("- [ ] Height of the trellis", line((Toggle) asked.getFirst()));
    assertEquals(
        SamplePage.GARDEN.indexOf("- [ ] Height") + "Long ".length(),
        ((Toggle) asked.getFirst()).box().offset());
  }

  /** What a section that is folded holds is hidden with those in it. */
  @Test
  void aFoldedSectionHidesThoseInIt() {
    show(SamplePage.garden(), 640, 900);
    HeadlessFx.click(scene, () -> words("Tools"));
    HeadlessFx.awaitLayout(scene);
    assertFalse(isShown("Deeper"));
    assertFalse(isShown("Rake"));
    assertTrue(isShown("Empty"));
    run(() -> view.reveal(SamplePage.GARDEN.indexOf("Text of the deepest")));
    HeadlessFx.awaitLayout(scene);
    assertTrue(isShown("Text of the deepest"));
  }

  @Test
  void aLinkIsFollowedAndAPlaceGoneTo() {
    show(SamplePage.garden(), 640, 900);
    HeadlessFx.click(scene, () -> words("the guide"));
    Follow follow = (Follow) asked.getFirst();
    assertEquals("https://example.org/gates", follow.source().text(follow.link().target()));
    assertEquals("To check", follow.entry().orElseThrow().title());
    HeadlessFx.click(
        scene,
        () -> view.lookupAll(".page-where-place").stream().skip(1).findFirst().orElseThrow());
    assertEquals(List.of("Garden"), gone);
  }

  @Test
  void thePencilAsksToWriteAndADoubleClickToEditAtThePlace() {
    show(SamplePage.garden(), 640, 900);
    HeadlessFx.click(scene, () -> view.lookup(".page-pencil"));
    assertEquals(List.of(new PageRequest.Write()), asked);
    asked.clear();
    run(() -> {
      Node word = words("north");
      var bounds = word.localToScreen(word.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(bounds.getMinX() + 1, bounds.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    assertEquals(List.of(new Edit(SamplePage.GARDEN.indexOf("north_"))), asked);
  }

  @Test
  void whereAClickEditsATitleIsEditedAndItsTriangleFolds() {
    show(SamplePage.garden(), 640, 900);
    run(() -> view.editedOnClickProperty().set(true));
    HeadlessFx.click(scene, () -> words("north"));
    assertEquals(1, asked.size());
    int at = ((Edit) asked.getFirst()).offset();
    int word = SamplePage.GARDEN.indexOf("north_");
    assertTrue(word <= at && at <= word + "north".length(), "at " + at);
    asked.clear();
    HeadlessFx.click(scene, () -> view.lookup(".page-triangle"));
    assertTrue(asked.getFirst() instanceof PageRequest.Fold, asked.toString());
  }

  @Test
  void aPageToReadOnlyHasItsBoxesAndNothingToChange() {
    show(SamplePage.garden(), 640, 900);
    run(() -> {
      view.boxesDisabledProperty().set(true);
      view.editOfferedProperty().set(false);
    });
    HeadlessFx.awaitLayout(scene);
    assertEquals(5, call(() -> view.lookupAll(".page-box").size()));
    assertTrue(call(() -> box("Height").isDisabled()));
    HeadlessFx.click(scene, () -> box("Height"));
    assertTrue(call(() -> view.lookup(".page-pencil") == null));
    type(KeyCode.ENTER);
    assertEquals(List.of(), asked);
  }

  // --- The keyboard ---------------------------------------------------------------

  @Test
  void theArrowsWalkEveryPart() {
    show(SamplePage.garden(), 640, 1000);
    List<String> walked = new ArrayList<>(List.of(focused()));
    for (int i = 0; i < 40; i++) {
      type(KeyCode.DOWN);
      if (!walked.getLast().equals(focused())) {
        walked.add(focused());
      }
    }
    assertEquals(
        List.of(
            "Visit of the orchard [1/3], title",
            "Plan of the beds, link to Plan of the beds",
            "To check, heading of level 1, unfolded",
            "Access to the yard, checked",
            "Height of the trellis, not checked",
            "Width of the gate, see the guide, partly checked",
            "the guide, link to https://example.org/gates",
            "With the post, checked",
            "Without it, file:gate.org, not checked",
            "file:gate.org, link to file:gate.org",
            "Tools, heading of level 1, unfolded, TODO, Deadline Monday 11 January 2027, overdue,"
                + " shed",
            "Deeper, heading of level 2, unfolded",
            "<2027-02-01 Mon>, go to Monday 1 February 2027",
            "Empty, heading of level 1"),
        walked);
    type(KeyCode.HOME, KeyCode.UP);
    assertEquals("Go to Garden", focused());
    type(KeyCode.ENTER);
    assertEquals(List.of("Garden"), gone);
  }

  @Test
  void spaceChecksAndEnterFollowsFoldsOrEdits() {
    show(SamplePage.garden(), 640, 1000);
    type(KeyCode.ENTER);
    assertInstanceOf(Edit.class, asked.removeFirst());
    type(KeyCode.DOWN, KeyCode.ENTER);
    assertInstanceOf(Follow.class, asked.removeFirst());
    type(KeyCode.DOWN, KeyCode.ENTER);
    assertTrue(((Fold) asked.removeFirst()).folded());
    type(KeyCode.RIGHT);
    assertFalse(((Fold) asked.removeFirst()).folded());
    type(KeyCode.SPACE);
    assertEquals(List.of(), asked);
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.SPACE);
    assertEquals("- [ ] Height of the trellis", line((Toggle) asked.removeFirst()));

    // The box that was checked keeps the keyboard.
    run(() ->
        view.setContent(
            SamplePage.of(
                SamplePage.GARDEN.replace("[1/3]", "[2/3]").replace("[ ] Height", "[X] Height"),
                "Visit of the orchard")));
    HeadlessFx.awaitLayout(scene);
    assertEquals("Height of the trellis, checked", focused());
  }

  /** A page without a link, a box or a section is read with the arrows too. */
  @Test
  void theArrowsScrollALongText() {
    show(SamplePage.of("* Long\n" + "One paragraph.\n\n".repeat(100), "Long"), 640, 400);
    ScrollBar bar = call(() -> (ScrollBar) view.lookup(".scroll-bar"));
    type(KeyCode.DOWN, KeyCode.DOWN);
    double some = call(bar::getValue);
    assertTrue(some > 0);
    type(KeyCode.PAGE_DOWN);
    assertTrue(call(bar::getValue) > some + 200);
    type(KeyCode.END);
    assertEquals(call(bar::getMax), call(bar::getValue), 1);
    type(KeyCode.HOME);
    assertEquals(0, call(bar::getValue));
  }

  // --- Other pages -------------------------------------------------------------------

  @Test
  void aTitleAloneIsAPageAndNothingIsNone() {
    show(SamplePage.of("* Alone", "Alone"), 640, 300);
    assertEquals("Alone, title", focused());
    type(KeyCode.DOWN, KeyCode.PAGE_DOWN, KeyCode.END, KeyCode.LEFT, KeyCode.SPACE);
    assertEquals("Alone, title", focused());
    run(() -> view.setContent(null));
    HeadlessFx.awaitLayout(scene);
    type(KeyCode.DOWN, KeyCode.ENTER);
    assertEquals(List.of(), asked);
    run(() -> view.setContent(SamplePage.whole("")));
    HeadlessFx.awaitLayout(scene);
    assertEquals("Garden, title", focused());
  }

  @Test
  void aPageIsAsHighAsItsText() {
    show(SamplePage.of("* Short\nOne line.", "Short"), 640, 700);
    double height = call(() -> view.prefHeight(640));
    assertTrue(height > 100 && height < 250, "" + height);
  }

  // --- Work --------------------------------------------------------------------------

  /** A file of 5,000 lines has the nodes that fit in the window, wherever it is. */
  @Test
  void aLongFileScrollsWithTheRowsInSight() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; text.toString().lines().count() < 5_000; i++) {
      text.append("* Section ").append(i).append(" of the garden\n");
      for (int j = 0; j < 100; j++) {
        text.append("Some *words* that are long enough to go over the end of a line, ")
            .append("with [[https://example.org][a link]] in them.\n\n")
            .append("- [ ] A box\n- [X] Another one\n\n");
      }
    }
    long start = System.nanoTime();
    PageContent page = SamplePage.whole(text.toString());
    double read = (System.nanoTime() - start) / 1e6;
    show(page, 640, 700);
    ScrollBar bar = call(() -> (ScrollBar) view.lookup(".scroll-bar"));
    int[] most = new int[1];
    Runnable count = () -> most[0] = Math.max(most[0], view.lookupAll(".page-row").size());
    PulseRecorder.Work wheel =
        PulseRecorder.record(
            scene,
            60,
            300,
            _ -> {
              bar.setValue(bar.getValue() + 47);
              count.run();
            });
    PulseRecorder.Work jumps =
        PulseRecorder.record(
            scene,
            30,
            200,
            pulse -> {
              bar.setValue(bar.getMax() * ((pulse * 37) % 331) / 331);
              count.run();
            });
    Measures measures = new Measures("page-scrolling");
    measures.add("lines", text.toString().lines().count());
    measures.add("rows", page.rows().size());
    measures.add("row nodes at most", most[0]);
    measures.addMillis("reading the page", List.of(read));
    measures.add("47 px per pulse", wheel);
    measures.add("whole viewport per pulse", jumps);
    measures.write();
    assertTrue(page.rows().size() > 3_000);
    assertTrue(most[0] > 5 && most[0] <= 40, most[0] + " row nodes");
  }

  // --- Accessibility and images ----------------------------------------------------------

  @Test
  void theRowsAndPartsSayWhatTheyAre() {
    show(SamplePage.garden(), 640, 900);
    run(() -> {
      assertEquals("Page: Visit of the orchard [1/3]", view.getAccessibleText());
      Node box = box("Width");
      assertEquals(AccessibleRole.CHECK_BOX, box.getAccessibleRole());
      assertEquals(true, box.queryAccessibleAttribute(AccessibleAttribute.INDETERMINATE));
      assertEquals(true, box("Access").queryAccessibleAttribute(AccessibleAttribute.SELECTED));
      assertEquals(AccessibleRole.HYPERLINK, words("the guide").getAccessibleRole());
      assertEquals(
          true,
          view.lookup(".page-heading").queryAccessibleAttribute(AccessibleAttribute.EXPANDED));
    });
  }

  @Test
  void theAuditFindsNothing() {
    PageView page = call(() -> new PageView(SamplePage.MESSAGES));
    VBox root =
        call(() -> {
          page.whereProperty().set(List.of(new Where("Journal", () -> {})));
          page.setContent(SamplePage.garden());
          VBox.setVgrow(page, Priority.ALWAYS);
          return new VBox(new Button("Before"), page);
        });
    Scene shown = Snapshots.show(root, 640, 900);
    AccessibilityAudit audit = new AccessibilityAudit();
    run(() -> audit.readNames("page", page));
    run(() -> audit.readSizes("page", page));
    audit.measure("page", shown, () -> page);
    run(page::requestFocus);
    audit.walk("page", shown, () -> page);
    assertEquals(Set.of(), audit.names());
    assertEquals(Set.of(), audit.keys());
    assertEquals(Set.of(), audit.sizes());
    assertEquals(Set.of(), audit.contrast());
  }

  @Test
  void images() {
    show(SamplePage.garden(), 640, 700);
    Snapshots.save("page-entry", scene);
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    Snapshots.save("page-focus", scene);
    type(KeyCode.END);
    Snapshots.save("page-entry-end", scene);
    run(() -> view.setContent(SamplePage.whole(SamplePage.GARDEN)));
    type(KeyCode.HOME);
    Snapshots.save("page-file", scene);

    String small =
        """
        * Visit of the orchard
        ** Observations
        The light comes through the branches in the morning.
        Keep the north wall free for the pears.

        /See also/ [[Plan of the beds]]
        ** To check
        - [X] Access to the yard
        - [ ] Height of the trellis
        - [ ] Width of the gate
        """;
    run(() -> view.setContent(SamplePage.of(small, "Visit of the orchard")));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(scene, () -> words("Visit"));
    Snapshots.save("page-simple", scene);

    FileOutline demo = SampleAgenda.demo();
    EntryInfo quoted = SamplePage.entry(demo, "Obtenir le jugement");
    run(() ->
        view.setContent(
            PageContent.of(
                demo,
                quoted,
                SampleAgenda.preferences(),
                SamplePage.MESSAGES,
                SampleAgenda.TODAY)));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("page-demo", scene);
  }

  /** The left edge and the width of the first paragraph, in the page. */
  private double[] paragraphPlace() {
    HeadlessFx.awaitLayout(scene);
    return call(() -> {
      Node flow =
          view.lookupAll(".page-flow").stream()
              .filter(one ->
                  one.lookupAll(".page-run").stream()
                      .anyMatch(run ->
                          run instanceof Text text && text.getText().startsWith("The light")))
              .findFirst()
              .orElseThrow();
      var bounds = view.sceneToLocal(flow.localToScene(flow.getLayoutBounds()));
      return new double[] {bounds.getMinX(), bounds.getWidth()};
    });
  }

  /** {@code ui.page.text_width}. */
  @Test
  void theTextIsInTheMiddleAndNoWiderThanThePreferencesSay() {
    show(page("* A\n" + "The light comes. ".repeat(30) + "\n", "A", ""), 900, 400);
    double[] whole = paragraphPlace();
    assertEquals(28, whole[0], 1);
    double height = call(() -> view.prefHeight(900));

    run(() -> view.textWidthProperty().set(30));
    double[] column = paragraphPlace();
    double em = call(() -> ((Text) view.lookup(".page-unit")).getFont().getSize());
    assertTrue(column[1] <= 30 * em + 1 && column[1] > 25 * em, "of 30 ems: " + column[1]);
    assertEquals((900 - 30 * em) / 2, column[0], 2);
    assertTrue(call(() -> view.prefHeight(900)) > height * 1.3, "the page is longer");

    // There is less room than that: the text has all of it.
    run(() -> scene.getWindow().setWidth(320));
    assertEquals(28, paragraphPlace()[0], 1);
    run(() -> {
      scene.getWindow().setWidth(900);
      view.textWidthProperty().set(0);
    });
    assertEquals(whole[1], paragraphPlace()[1], 1);
  }
}
