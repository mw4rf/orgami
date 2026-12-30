package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** The audit finds what is wrong, and nothing where all is well. */
@ExtendWith(HeadlessFx.class)
class AccessibilityAuditTest {
  private static final Set<String> FRAMES = Set.of("frame .button in", "frame .text-field");

  private static AccessibilityAudit look(Node... nodes) {
    AccessibilityAudit audit = new AccessibilityAudit();
    VBox box = HeadlessFx.call(() -> new VBox(20, nodes));
    Scene scene = Snapshots.show(box, 400, 400);
    HeadlessFx.run(nodes[0]::requestFocus);
    HeadlessFx.run(() -> audit.readNames("page", box));
    HeadlessFx.run(() -> audit.readSizes("page", box));
    audit.measure("page", scene, () -> box);
    audit.walk("page", scene, () -> box);
    return audit;
  }

  /** Every frame of the application is too weak today. */
  private static Stream<String> contrast(AccessibilityAudit audit) {
    return audit.contrast().stream()
        .filter(finding -> FRAMES.stream().noneMatch(finding::startsWith));
  }

  @Test
  void theRatioIsThatOfTheGuidelines() {
    assertEquals(21, AccessibilityAudit.ratio(0xff000000, 0xffffffff), 0.001);
    assertEquals(1, AccessibilityAudit.ratio(0xff123456, 0xff123456), 0.001);
    assertEquals(4.54, AccessibilityAudit.ratio(0xff767676, 0xffffffff), 0.005);
  }

  @Test
  void whatIsWellHasNoFinding() {
    AccessibilityAudit audit = look(new Button("One"), new Label("Text"), new Button("Two"));
    assertEquals(Set.of(), audit.names());
    assertEquals(Set.of(), audit.keys());
    assertEquals(Set.of(), audit.sizes());
    assertEquals(0, contrast(audit).count());
  }

  /** However many there are, the last one included. */
  @Test
  void aLongPageIsWalkedToItsEnd() {
    Node[] many =
        IntStream.range(0, 300)
            .mapToObj(i -> {
              Button button = new Button("Button " + i);
              button.setMinHeight(2);
              button.setMaxHeight(2);
              button.setStyle("-fx-padding: 0; -fx-font-size: 1px");
              return button;
            })
            .toArray(Node[]::new);
    AccessibilityAudit audit = new AccessibilityAudit();
    VBox box = HeadlessFx.call(() -> new VBox(many));
    Scene scene = Snapshots.show(box, 400, 700);
    HeadlessFx.run(many[0]::requestFocus);
    audit.walk("page", scene, () -> box);
    assertEquals(Set.of(), audit.keys());
  }

  /** What makes a new control for each one that has the focus has no end. */
  @Test
  void aPageWithoutAnEndIsFound() {
    AccessibilityAudit audit = new AccessibilityAudit();
    VBox box = HeadlessFx.call(() -> new VBox(new Button("First"), new Button("Second")));
    Scene scene = Snapshots.show(box, 400, 700);
    HeadlessFx.run(() -> {
      box.getChildren().getFirst().requestFocus();
      scene
          .focusOwnerProperty()
          .addListener((_, _, now) -> {
            if (now == box.getChildren().getLast()) {
              box.getChildren().add(new Button("Another"));
            }
          });
    });
    audit.walk("page", scene, () -> box);
    assertEquals(
        Set.of(
            "page | the Tab key does not come round",
            "page | Button.button in .root | not reached by the Tab key"),
        audit.keys());
  }

  @Test
  void whatIsWrongIsFound() {
    Button unnamed = new Button();
    Button key = new Button("some.missing.text");
    Button skipped = new Button("Skipped");
    skipped.setFocusTraversable(false);
    TextField field = new TextField("value");
    field.setAccessibleText("Name");
    Region clicked = new Region();
    clicked.setMinHeight(20);
    clicked.setOnMouseClicked(_ -> {});
    Label pale = new Label("Pale");
    pale.setStyle("-fx-text-fill: #808080");
    pale.getStyleClass().add("pale");
    Button flat = new Button("Flat");
    flat.setStyle("-fx-border-color: transparent; -fx-border-width: 0");
    flat.getStyleClass().add("flat");
    Label narrow = new Label("Something long");
    narrow.setMaxWidth(40);
    narrow.getStyleClass().add("narrow");
    Button choice = new Button("Value");
    choice.setAccessibleText("Name");
    choice.getStyleClass().add("choice");
    TextArea area = new TextArea();
    area.setAccessibleText("Area");
    AccessibilityAudit audit =
        look(unnamed, key, skipped, field, clicked, pale, narrow, flat, choice, area);
    assertEquals(
        Set.of(
            "page | Button.button in .root | no name",
            "page | Button.button in .root | a key in place of a text",
            "page | Button.button in .root | never has the focus",
            "page | TextField.text-field.text-input in .root | the name is read in place of the value",
            "page | Button.button.choice in .root | what it shows is not read",
            "page | Region in .root | no name",
            "page | Region in .root | no role"),
        audit.names());
    assertEquals(Set.of("page | Label.label.narrow in .root | is cut"), audit.sizes());
    assertEquals(
        Set.of(
            "page | TextArea.text-area.text-input in .root | nothing says that Control-Tab leaves it"),
        audit.keys());
    assertTrue(
        contrast(audit).anyMatch("text .label.pale in .root | light 3.66:1"::equals),
        audit.contrast()::toString);
    assertTrue(
        contrast(audit).anyMatch(line -> line.startsWith("focus Button.button.flat")),
        audit.contrast()::toString);
  }
}
