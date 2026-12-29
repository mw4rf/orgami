package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** The editor of Org text as a user has it: what is folded, what Tab does, what is said. */
@ExtendWith(HeadlessFx.class)
class OrgModeTest {
  private static final String DRAWERS =
      """
      * A
      :PROPERTIES:
      :ID: 1
      :END:
      body
      ** B
      :LOGBOOK:
      - note
      :END:
      more
      ** C
      * D
      end
      """;

  private EditorDriver driver;
  private EditorControl editor;

  private void show(String text) {
    driver = EditorDriver.show(text);
    editor = driver.editor;
    driver.run(() -> OrgMode.install(editor, OrgSample.SETTINGS));
  }

  private List<Integer> folded() {
    return HeadlessFx.call(() -> editor.document().foldHeaders());
  }

  private void tab(int line) {
    driver.moveTo(line, 0);
    driver.press(KeyCode.TAB);
  }

  // Drawers

  @Test
  void drawersAreFoldedWhenATextIsLoaded() {
    show(DRAWERS);
    List<String> expected =
        List.of(
            "* A",
            ":PROPERTIES: …",
            "body",
            "** B",
            ":LOGBOOK: …",
            "more",
            "** C",
            "* D",
            "end",
            "");
    assertEquals(expected, driver.displayed());
    assertEquals(DRAWERS, driver.text());

    driver.run(() -> editor.unfold(1));
    driver.run(() -> editor.load("x\n" + DRAWERS));
    assertEquals(List.of(2, 7), folded());
    driver.run(() -> editor.load("no drawer"));
    assertEquals(List.of(), folded());
  }

  /** The caret may be in a drawer when the styles come after the text. */
  @Test
  void aDrawerFoldedAtTheStartTakesTheCaretOut() {
    driver = EditorDriver.show(DRAWERS);
    editor = driver.editor;
    driver.moveTo(7, 2);
    driver.run(() -> OrgMode.install(editor, OrgSample.SETTINGS));
    assertEquals(List.of(1, 6), folded());
    assertEquals(new TextPoint(6, 9), driver.caret());
  }

  /** What the user writes stays open, and so does what an undo brings back. */
  @Test
  void onlyALoadFoldsDrawers() {
    show("* A\n");
    driver.moveTo(1, 0);
    driver.run(() -> editor.type(":NOTES:\nx\n:END:\n"));
    assertEquals(List.of(), folded());
    driver.replace(0, 0, 4, 0, "");
    driver.run(editor::undo);
    assertEquals(List.of(), folded());
  }

  @Test
  void editsElsewhereKeepAFold() {
    show(DRAWERS);
    driver.replace(0, 3, 0, 3, "\nnew line");
    // The headline is no longer directly above, but the drawer still is one.
    assertEquals(List.of(2, 7), folded());
    driver.replace(5, 0, 6, 0, "");
    assertEquals(List.of(2, 6), folded());
    // Inside the drawer, by a command.
    driver.replace(3, 0, 3, 0, ":CATEGORY: x\n");
    assertEquals(List.of(2, 7), folded());
    assertEquals(OptionalInt.of(5), HeadlessFx.call(() -> editor.document().foldOf(2)));
  }

  @Test
  void aDrawerWithoutItsEndOpens() {
    show(DRAWERS);
    driver.replace(8, 0, 9, 0, "");
    assertEquals(List.of(1), folded());
    assertTrue(driver.displayed().contains("- note"));

    // The end that follows was meant for something else: the drawer is longer than its fold.
    show(":A:\nx\n:END:\ny\n:END:\n");
    driver.replace(2, 0, 3, 0, "");
    assertEquals(List.of(), folded());
  }

  @Test
  void aBlockWithoutItsEndOpens() {
    show("#+begin_src sh\nls\n#+end_src\nafter\n");
    assertEquals(List.of(), folded(), "blocks are open at first");
    tab(0);
    assertEquals(List.of("#+begin_src sh …", "after", ""), driver.displayed());
    driver.replace(2, 0, 2, 2, "");
    assertEquals(List.of(), folded());
  }

  @Test
  void aSubtreeThatGetsMoreLinesOpens() {
    show("* A\nbody\n* B\nother\n* C\n");
    tab(0);
    assertEquals(List.of(0), folded());
    driver.replace(4, 0, 4, 0, "x");
    assertEquals(List.of(0), folded(), "an edit of another subtree");
    driver.replace(2, 0, 2, 1, "**");
    assertEquals(List.of(), folded());
  }

  // Tab

  @Test
  void tabCyclesASubtree() {
    show(DRAWERS);
    tab(0);
    assertEquals(List.of("* A …", "* D", "end", ""), driver.displayed());
    driver.press(KeyCode.TAB);
    assertEquals(
        List.of("* A", ":PROPERTIES: …", "body", "** B …", "** C", "* D", "end", ""),
        driver.displayed());
    driver.press(KeyCode.TAB);
    assertEquals(List.of(1, 6), folded(), "all of the subtree but its drawers");
    driver.press(KeyCode.TAB);
    assertEquals("* A …", driver.displayed().getFirst());
    assertEquals(DRAWERS, driver.text());
    assertEquals(new TextPoint(0, 0), driver.caret());
  }

  @Test
  void tabShowsEveryChildButNoGrandchild() {
    show("* A\nintro\n** B\nb\n*** B1\nb1\n** C\nc\n** D\nd\n*** D1\nd1\n* E\ne");
    tab(0);
    assertEquals(List.of("* A …", "* E", "e"), driver.displayed());
    driver.press(KeyCode.TAB);
    assertEquals(
        List.of("* A", "intro", "** B …", "** C …", "** D …", "* E", "e"), driver.displayed());
    driver.press(KeyCode.TAB);
    assertEquals(
        List.of(
            "* A", "intro", "** B", "b", "*** B1", "b1", "** C", "c", "** D", "d", "*** D1", "d1",
            "* E", "e"),
        driver.displayed());
  }

  /**
   * As {@code org-fold-show-children} does: a headline is a child if none before it in the subtree
   * is of a higher rank, so B is one although it is deeper than C, and C1 is not.
   */
  @Test
  void tabShowsChildrenWhoseLevelsSkip() {
    show("* A\n*** B\nb\n**** B1\nb1\n** C\nc\n*** C1\nc1\n** D\nd\n* E\ne");
    tab(0);
    assertEquals(List.of("* A …", "* E", "e"), driver.displayed());
    driver.press(KeyCode.TAB);
    assertEquals(List.of("* A", "*** B …", "** C …", "** D …", "* E", "e"), driver.displayed());
    driver.press(KeyCode.TAB);
    assertEquals(
        List.of(
            "* A", "*** B", "b", "**** B1", "b1", "** C", "c", "*** C1", "c1", "** D", "d", "* E",
            "e"),
        driver.displayed());
  }

  @Test
  void tabWithoutChildrenHasTwoStates() {
    show(DRAWERS);
    tab(11);
    assertTrue(folded().contains(11));
    driver.press(KeyCode.TAB);
    assertFalse(folded().contains(11));
    // Nothing below: Tab neither writes nor leaves the editor.
    tab(10);
    assertEquals(DRAWERS, driver.text());
    assertTrue(HeadlessFx.call(editor::isFocused));
  }

  @Test
  void tabOnADrawerOpensAndFoldsIt() {
    show(DRAWERS);
    tab(1);
    assertEquals(List.of(6), folded());
    driver.press(KeyCode.TAB);
    assertEquals(List.of(1, 6), folded());
  }

  @Test
  void tabElsewhereDoesWhatItDid() {
    show(DRAWERS);
    driver.moveTo(4, 4);
    driver.press(KeyCode.TAB);
    assertEquals("body\t", HeadlessFx.call(() -> editor.document().line(4)));
    driver.select(0, 2, 0, 3);
    driver.press(KeyCode.TAB);
    assertEquals("* \t", HeadlessFx.call(() -> editor.document().line(0)));
  }

  @Test
  void tabFoldsInAReadOnlyEditor() {
    show(DRAWERS);
    driver.run(() -> editor.editableProperty().set(false));
    tab(0);
    assertTrue(folded().contains(0));
  }

  @Test
  void aClickOnTheSignOpensADrawer() {
    show(DRAWERS);
    Point2D end = driver.pointOf(1, 12);
    driver.click(end.add(14, 0), 1, false);
    assertEquals(List.of(6), folded());
  }

  // Styles

  @Test
  void theLinesAreDisplayedWithTheirStyles() {
    show("* DONE a\ntext");
    RowView row = driver.rows().getFirst();
    assertEquals(
        List.of("line", "org-headline", "org-level-1", "org-headline-done"),
        List.copyOf(row.getStyleClass()));
    assertEquals(
        List.of("text", "org-done"), List.copyOf(row.getChildren().get(2).getStyleClass()));
    driver.replace(0, 2, 0, 6, "TODO");
    row = driver.rows().getFirst();
    assertEquals(
        List.of("text", "org-todo"), List.copyOf(row.getChildren().get(2).getStyleClass()));
  }

  // Screen readers

  private Object ask(AccessibleAttribute attribute) {
    return HeadlessFx.call(() -> editor.queryAccessibleAttribute(attribute));
  }

  @Test
  void aFoldedLineSaysSo() {
    show(DRAWERS);
    List<AccessibleAttribute> told = new ArrayList<>();
    assertNull(ask(AccessibleAttribute.HELP));
    driver.run(() -> editor.announcer = told::add);

    driver.moveTo(1, 0);
    assertEquals("Folded, 2 lines hidden.", ask(AccessibleAttribute.HELP));
    assertTrue(told.contains(AccessibleAttribute.HELP));
    told.clear();
    driver.press(KeyCode.TAB);
    assertNull(ask(AccessibleAttribute.HELP));
    assertEquals(List.of(AccessibleAttribute.HELP), told);

    driver.run(() -> editor.setAccessibleHelp("Notes"));
    assertEquals("Notes", ask(AccessibleAttribute.HELP));
    driver.press(KeyCode.TAB);
    assertEquals("Folded, 2 lines hidden. Notes", ask(AccessibleAttribute.HELP));
  }

  @Test
  void aScreenReaderFindsTheSignsAndOpensThem() {
    show(DRAWERS);
    ObservableList<?> children = (ObservableList<?>) ask(AccessibleAttribute.CHILDREN);
    assertEquals(4, children.size(), "two scroll bars and two folds");
    Node sign = (Node) children.get(2);
    assertEquals(
        AccessibleRole.BUTTON,
        HeadlessFx.call(() -> sign.queryAccessibleAttribute(AccessibleAttribute.ROLE)));
    assertEquals(
        "Folded, 2 lines hidden.",
        HeadlessFx.call(() -> sign.queryAccessibleAttribute(AccessibleAttribute.TEXT)));
    driver.run(() -> sign.executeAccessibleAction(AccessibleAction.FIRE));
    assertEquals(List.of(6), folded());
  }

  @Test
  void imagesForReview() {
    show(OrgSample.TEXT);
    Snapshots.save("editor-org-folded", driver.scene);
    driver.run(() -> List.copyOf(editor.document().foldHeaders()).forEach(editor::unfold));
    HeadlessFx.run(() -> editor.getScene().getWindow().setHeight(1_000));
    HeadlessFx.run(() -> editor.getScene().getWindow().setWidth(860));
    driver.select(37, 4, 38, 20);
    driver.run(() -> editor.scrollByPages(-3));
    Snapshots.save("editor-org-styles", driver.scene);
    tab(4);
    Snapshots.save("editor-org-subtree", driver.scene);
  }
}
