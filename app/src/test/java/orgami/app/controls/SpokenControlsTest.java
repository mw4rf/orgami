package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.util.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** What a screen reader is told of the controls, and that a banner waits for its reader. */
@ExtendWith(HeadlessFx.class)
class SpokenControlsTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

  private final Messages messages = Messages.load(Language.ENGLISH);

  private static <T> T fx(Callable<T> question) {
    return HeadlessFx.call(question);
  }

  private static Object spoken(Node node) {
    return node.queryAccessibleAttribute(AccessibleAttribute.TEXT);
  }

  private static String nameOf(Node node) {
    return ((Label) node.queryAccessibleAttribute(AccessibleAttribute.LABELED_BY)).getText();
  }

  @Test
  void aFieldSaysItsNameAndItsContent() {
    for (TextInputControl field :
        List.<TextInputControl>of(fx(SpokenField::new), fx(SpokenArea::new))) {
      Snapshots.show(fx(() -> new VBox(field)), 200, 200);
      HeadlessFx.run(() -> {
        field.setAccessibleText("Name");
        field.setPromptText("prompt");
        assertEquals("prompt", spoken(field));
        field.setText("content");
        assertEquals("content", spoken(field));
        assertEquals("Name", nameOf(field));
        Node label = (Node) field.queryAccessibleAttribute(AccessibleAttribute.LABELED_BY);
        assertEquals(field.getScene(), label.getScene());

        // One that is seen comes first.
        Label seen = new Label("Seen");
        ((VBox) field.getParent()).getChildren().add(seen);
        seen.setLabelFor(field);
        assertEquals("Seen", nameOf(field));
        field.getScene().getWindow().hide();
      });
    }
  }

  @Test
  void aChoiceSaysItsNameAndItsValue() {
    HeadlessFx.run(() -> {
      ChoiceButton button = new ChoiceButton("State");
      assertEquals("State", spoken(button));
      button.show("TODO", List.of(new Choice("DONE", false, () -> {})));
      assertEquals("State, TODO", spoken(button));
      button.show("State", List.of());
      assertEquals("State", spoken(button));
    });
  }

  @Test
  void eachDayOfTheMonthHasItsDate() {
    MiniMonth month = fx(() -> new MiniMonth(messages, TODAY));
    HeadlessFx.run(() -> {
      month.setMarked(Set.of(LocalDate.of(2026, 3, 5)));
      List<Node> days = List.copyOf(month.lookupAll(".month-day"));
      assertTrue(days.stream().allMatch(day -> day.getAccessibleRole() == AccessibleRole.BUTTON));
      assertEquals(42, days.stream().map(Node::getAccessibleText).distinct().count());
      Node fifth =
          days.stream()
              .filter(day -> day.getAccessibleText().contains("Thursday 5 March 2026"))
              .findFirst()
              .orElseThrow();
      assertEquals(
          messages.text("month.day-with-entries", "Thursday 5 March 2026"),
          fifth.getAccessibleText());
      LocalDate[] chosen = new LocalDate[1];
      month.setOnDay(day -> chosen[0] = day);
      fifth.executeAccessibleAction(AccessibleAction.FIRE);
      assertEquals(LocalDate.of(2026, 3, 5), chosen[0]);

      // A day of the month after shows that month, and is still the one that is chosen.
      Node other =
          month.lookupAll(".month-day").stream()
              .filter(day -> day.getAccessibleText().contains("Thursday 2 April 2026"))
              .findFirst()
              .orElseThrow();
      other.executeAccessibleAction(AccessibleAction.FIRE);
      assertEquals(LocalDate.of(2026, 4, 2), chosen[0]);
    });
  }

  @Test
  void anInformationWaitsWhileItHasTheFocus() {
    BannerBar bar = fx(() -> new BannerBar(messages, Duration.millis(150)));
    Button other = fx(() -> new Button("Other"));
    Scene scene = Snapshots.show(fx(() -> new VBox(bar, other)), 500, 200);
    // The pointer is where it is not under the banner.
    HeadlessFx.run(() -> new Robot().mouseMove(400, 195));
    Banner banner =
        new Banner(
            Banner.Tone.INFORMATION,
            Banner.Subject.of(Banner.Subject.Kind.CLOCK),
            "Title",
            "Text",
            List.of(new Banner.Action("Action", () -> {})));
    HeadlessFx.run(() -> bar.show(banner));
    HeadlessFx.run(() -> bar.lookup(".banner-actions > .button").requestFocus());
    long start = System.nanoTime();
    HeadlessFx.waitUntil("later", () -> System.nanoTime() - start > 600_000_000L);
    assertEquals(List.of(banner), fx(bar::banners));
    HeadlessFx.run(other::requestFocus);
    HeadlessFx.waitUntil("gone", () -> bar.banners().isEmpty());

    HeadlessFx.run(() -> bar.show(banner));
    HeadlessFx.awaitLayout(scene);
    Node line = fx(() -> bar.lookup(".banner"));
    pointAt(line);
    long again = System.nanoTime();
    HeadlessFx.waitUntil("later", () -> System.nanoTime() - again > 600_000_000L);
    assertEquals(List.of(banner), fx(bar::banners));
    HeadlessFx.run(() -> scene.getWindow().hide());
  }

  private static void pointAt(Node node) {
    HeadlessFx.run(() -> {
      Bounds place = node.localToScreen(node.getLayoutBounds());
      new Robot().mouseMove(place.getCenterX(), place.getMaxY() - 2);
    });
  }

  @Test
  void theNoteSaysHowItIsLeft() {
    HeadlessFx.run(() -> {
      NoteSheet sheet = new NoteSheet(messages, "Title", "About", false, _ -> {});
      assertEquals("Control-Tab leaves the text", sheet.text().getAccessibleHelp());
      assertTrue(
          sheet.getChildren().stream()
              .anyMatch(node ->
                  node instanceof Label label
                      && label.getText().equals("Control-Tab leaves the text")));
      sheet.showRefused("typed", "The reason");
      assertEquals("The reason. Control-Tab leaves the text", sheet.text().getAccessibleHelp());
      assertEquals(Optional.of("typed"), Optional.of(sheet.text().getText()));
    });
  }
}
