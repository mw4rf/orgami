package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** The guarantees of {@link HeadlessFx}. */
@ExtendWith(HeadlessFx.class)
class HeadlessFxTest {
  private Button button;
  private TextField field;

  @Test
  void robotClicksAndTypes() {
    showControls();
    HeadlessFx.run(() -> button.setOnAction(event -> button.setText("clicked")));

    HeadlessFx.click(button);
    assertEquals("clicked", HeadlessFx.call(button::getText));

    HeadlessFx.click(field);
    HeadlessFx.type(KeyCode.O, KeyCode.R, KeyCode.G);
    assertEquals("org", HeadlessFx.call(field::getText));
  }

  @Test
  void failureOfAnActionReachesTheTest() {
    IllegalStateException unchecked = new IllegalStateException("unchecked");
    AssertionError error = new AssertionError("error");
    IOException checked = new IOException("checked");

    assertSame(unchecked, assertThrows(IllegalStateException.class, () -> fail(unchecked)));
    assertSame(error, assertThrows(AssertionError.class, () -> fail(error)));
    assertSame(checked, assertThrows(AssertionError.class, () -> fail(checked)).getCause());
  }

  @Test
  void failureCaughtByJavafxReachesTheTest() {
    IllegalStateException inListener = new IllegalStateException("listener");
    SimpleBooleanProperty property = new SimpleBooleanProperty();
    property.subscribe(value -> {
      if (value) {
        throw inListener;
      }
    });
    assertSame(
        inListener,
        assertThrows(IllegalStateException.class, () -> HeadlessFx.run(() -> property.set(true))));

    IllegalStateException later = new IllegalStateException("later");
    Platform.runLater(() -> {
      throw later;
    });
    assertSame(later, assertThrows(IllegalStateException.class, () -> HeadlessFx.run(() -> {})));
  }

  @Test
  void busyThreadFailsTheTestInsteadOfHangingIt() {
    CountDownLatch release = new CountDownLatch(1);
    try {
      AssertionError timeout =
          assertThrows(
              AssertionError.class,
              () ->
                  HeadlessFx.call(
                      () -> {
                        release.await();
                        return null;
                      },
                      Duration.ofMillis(100)));
      assertTrue(timeout.getMessage().contains("no answer after PT0.1S"), timeout.getMessage());
      assertTrue(
          timeout.getMessage().contains(HeadlessFxTest.class.getName()), timeout.getMessage());

      AssertionError next = assertThrows(AssertionError.class, () -> HeadlessFx.run(() -> {}));
      assertTrue(next.getMessage().contains("still busy"), next.getMessage());
    } finally {
      release.countDown();
      HeadlessFx.awaitOverdue();
    }
    HeadlessFx.run(() -> {});
  }

  @Test
  void windowsAreClosedAfterATest() {
    showControls();

    new HeadlessFx().afterEach(null);

    assertTrue(HeadlessFx.call(() -> Window.getWindows().isEmpty()));
    assertNull(HeadlessFx.call(() -> null), "the toolkit still answers");
  }

  @Test
  void oversizedWindowIsRefused() {
    Stage stage = HeadlessFx.call(Stage::new);
    assertThrows(IllegalArgumentException.class, () -> HeadlessFx.show(stage, 1001, 100));
    assertFalse(HeadlessFx.call(stage::isShowing));
  }

  /** The platform cannot draw it; it is not the fault of a window that is inside the screen. */
  @Test
  void aFrameThatComesLateIsNoFailure() {
    showControls();
    Platform.runLater(() -> {
      throw late();
    });
    HeadlessFx.run(() -> {});
    IndexOutOfBoundsException other = new IndexOutOfBoundsException("other");
    Platform.runLater(() -> {
      throw other;
    });
    assertSame(
        other, assertThrows(IndexOutOfBoundsException.class, () -> HeadlessFx.run(() -> {})));
  }

  private static IndexOutOfBoundsException late() {
    IndexOutOfBoundsException late = new IndexOutOfBoundsException();
    late.setStackTrace(
        new StackTraceElement[] {
          new StackTraceElement(
              "com.sun.glass.ui.headless.HeadlessWindow", "blit", "HeadlessWindow.java", 333)
        });
    return late;
  }

  @Test
  void aWindowOutsideTheScreenIsAFailure() {
    Stage stage =
        HeadlessFx.call(() -> {
          Stage result = new Stage();
          result.setScene(new Scene(new VBox()));
          return result;
        });
    HeadlessFx.show(stage, 1000, 1000);
    AssertionError error =
        assertThrows(
            AssertionError.class,
            () -> {
              HeadlessFx.run(() -> {
                stage.setY(60);
                stage.getScene().setFill(Color.RED);
              });
              HeadlessFx.waitUntil("a frame", Duration.ofSeconds(10), () -> false);
            });
    assertTrue(error.getMessage().startsWith("Outside the headless screen"), error.getMessage());
  }

  private void showControls() {
    Stage stage =
        HeadlessFx.call(() -> {
          button = new Button("click");
          field = new TextField();
          Stage result = new Stage();
          result.setScene(new Scene(new VBox(button, field)));
          return result;
        });
    HeadlessFx.show(stage, 300, 200);
  }

  private static void fail(Throwable cause) {
    HeadlessFx.call(() -> {
      switch (cause) {
        case Error error -> throw error;
        case Exception exception -> throw exception;
        default -> throw new IllegalArgumentException(cause);
      }
    });
  }
}
