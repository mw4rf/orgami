package orgami.app.testing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.platform.DataDirectory;

/**
 * Runs JavaFX tests without a display. Use with {@link ExtendWith} on the test class, then call the
 * static methods from the test thread.
 *
 * <p>Guarantees:
 *
 * <ul>
 *   <li>The toolkit starts once per test JVM, when the first class using this extension runs, and
 *       only on the JavaFX headless platform: otherwise the tests fail and no window opens.
 *   <li>Every wait has a time limit. When the JavaFX Application Thread does not answer, the test
 *       fails with the stack of that thread, and the calls that follow fail at once until it is
 *       free again. The toolkit never keeps the JVM alive.
 *   <li>What an action throws is thrown in the test thread. Exceptions that reach the handler of
 *       the JavaFX Application Thread (from listeners, pulses or {@code runLater}) are thrown by
 *       the next call, at the latest at the end of the test, but for that of a frame that came late
 *       ({@link #caught}). Errors of the render thread are only printed, and shown in the output of
 *       the build.
 *   <li>All windows are closed after each test. The toolkit survives the last window.
 * </ul>
 *
 * <p>The headless screen measures 1000 by 1000 and cannot be configured in JavaFX 27; a window that
 * leaves it breaks rendering (JDK-8399454), hence the explicit size in {@link #show}.
 */
public final class HeadlessFx implements BeforeAllCallback, AfterEachCallback {
  // Sixty seconds: with many builds on the machine an action that takes 50 ms waited over 10 s.
  private static final Duration TIMEOUT = Duration.ofSeconds(60);

  /** What a wait may last once {@link #LONG_WAITS} of a run were in vain. */
  private static final Duration SHORT_TIMEOUT = Duration.ofSeconds(15);

  /**
   * Where something is wrong everywhere, as on a new system, the run must still come to its end.
   */
  private static final int LONG_WAITS = 10;

  private static final AtomicInteger IN_VAIN = new AtomicInteger();
  private static final Duration START_TIMEOUT = Duration.ofSeconds(60);
  private static final String HEADLESS_GLASS = "com.sun.glass.ui.headless.";

  /** Exceptions that JavaFX handed to the thread instead of throwing them to a caller. */
  private static final Queue<Throwable> UNCAUGHT = new ConcurrentLinkedQueue<>();

  private static boolean started;
  private static volatile Thread fxThread;

  /** The action that exceeded its time limit, if any. */
  private static volatile FutureTask<?> overdue;

  @Override
  public void beforeAll(ExtensionContext context) {
    start();
  }

  @Override
  public void afterEach(ExtensionContext context) {
    // A test gives its session a temporary directory.
    if (Files.exists(DataDirectory.current())) {
      throw new AssertionError("A test wrote in " + DataDirectory.current());
    }
    run(() -> {
      List.copyOf(Window.getWindows()).forEach(Window::hide);
      // The headless platform keeps, in each window, the robot that was active when it was made,
      // and in each robot its last window: without a new robot, the closed windows of every test
      // stay reachable, with all that they show.
      new Robot();
    });
  }

  /** Runs an action on the JavaFX Application Thread and waits for its end. */
  public static void run(Runnable action) {
    call(() -> {
      action.run();
      return null;
    });
  }

  /** Computes a value on the JavaFX Application Thread and waits for it. */
  public static <T> T call(Callable<T> action) {
    return call(action, TIMEOUT);
  }

  static <T> T call(Callable<T> action, Duration timeout) {
    if (Platform.isFxApplicationThread()) {
      throw new IllegalStateException("Call from the test thread");
    }
    FutureTask<?> earlier = overdue;
    if (earlier != null && !earlier.isDone()) {
      throw new AssertionError(
          "The JavaFX Application Thread is still busy with an earlier action");
    }
    FutureTask<T> task = new FutureTask<>(action);
    Platform.runLater(task);
    T result = await(task, timeout);
    throwUncaught();
    return result;
  }

  /** Waits for the end of the action that exceeded its time limit, if any. */
  static void awaitOverdue() {
    FutureTask<?> task = overdue;
    if (task != null) {
      await(task, TIMEOUT);
    }
  }

  /** Waits until a pulse has laid out a scene. Its window must be showing. */
  public static void awaitLayout(Scene scene) {
    CountDownLatch laidOut = new CountDownLatch(1);
    run(() -> {
      scene.addPostLayoutPulseListener(
          new Runnable() {
            @Override
            public void run() {
              scene.removePostLayoutPulseListener(this);
              laidOut.countDown();
            }
          });
      Platform.requestNextPulse();
    });
    try {
      if (!laidOut.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
        throw new AssertionError("No layout pulse after " + TIMEOUT);
      }
    } catch (InterruptedException e) {
      throw interrupted(e);
    }
    throwUncaught();
  }

  /** Waits until a condition, evaluated on the JavaFX Application Thread, holds. */
  public static void waitUntil(String description, BooleanSupplier condition) {
    waitUntil(description, TIMEOUT, condition);
  }

  /** Does the same for what may take longer on a busy machine. */
  public static void waitUntil(String description, Duration timeout, BooleanSupplier condition) {
    // The longer ones are for another JVM, which may need that.
    boolean shorter = IN_VAIN.get() >= LONG_WAITS && timeout.compareTo(TIMEOUT) <= 0;
    Duration limit = shorter && timeout.compareTo(SHORT_TIMEOUT) > 0 ? SHORT_TIMEOUT : timeout;
    long start = System.nanoTime();
    while (!call(condition::getAsBoolean)) {
      if (System.nanoTime() - start > limit.toNanos()) {
        IN_VAIN.incrementAndGet();
        throw new AssertionError(
            "Not true after " + limit + ": " + description + call(HeadlessFx::circumstances));
      }
      try {
        Thread.sleep(10);
      } catch (InterruptedException e) {
        throw interrupted(e);
      }
    }
  }

  /** What the application says of itself, which may tell why something does not come. */
  private static String circumstances() {
    StringBuilder text = new StringBuilder();
    TestWorkspace.describeSessions(text);
    for (Window window : Window.getWindows()) {
      if (window.getScene() == null) {
        continue;
      }
      Parent root = window.getScene().getRoot();
      // Those that ask something: a drawing of an icon has the same style class.
      for (Node title : root.lookupAll(".sheet-title")) {
        Node sheet = title;
        while (!sheet.getStyleClass().contains("sheet") && sheet.getParent() != null) {
          sheet = sheet.getParent();
        }
        text.append("\n  sheet: ").append(sheet.getClass().getSimpleName());
        if (title instanceof Labeled label) {
          text.append(", ").append(label.getText());
        }
      }
      for (Node banner : root.lookupAll(".banner")) {
        text.append("\n  banner:");
        // Not what a title or a line of a file may be in.
        banner.lookupAll(".label").stream()
            .filter(label ->
                label.getStyleClass().contains("banner-title")
                    || label.getStyleClass().contains("banner-text"))
            .filter(Labeled.class::isInstance)
            .map(label -> ((Labeled) label).getText())
            .filter(words -> words != null && !words.isEmpty())
            .forEach(words -> text.append(' ').append(words));
      }
    }
    return text.toString();
  }

  /**
   * Shows a stage in the corner of the headless screen and waits until it is laid out and focused.
   */
  public static void show(Stage stage, double width, double height) {
    run(() -> {
      Rectangle2D screen = Screen.getPrimary().getBounds();
      if (width > screen.getWidth() || height > screen.getHeight()) {
        throw new IllegalArgumentException("The window is larger than the headless screen");
      }
      stage.setX(0);
      stage.setY(0);
      stage.setWidth(width);
      stage.setHeight(height);
      stage.show();
    });
    awaitLayout(call(stage::getScene));
    waitUntil("window focused", stage::isFocused);
  }

  // Each gesture uses a new Robot: that of the headless platform keeps a key pressed forever when
  // the key closes the window.

  /**
   * Looks for a node and clicks it, with nothing in between: a list gives its cells to other items
   * each time that its lines change, so that one that was found before may show another line.
   */
  public static void click(Scene scene, Supplier<Node> wanted) {
    run(() -> {
      scene.getRoot().applyCss();
      scene.getRoot().layout();
      clickNow(wanted.get());
    });
  }

  /** Clicks the centre of a node with the primary button. */
  public static void click(Node node) {
    run(() -> clickNow(node));
  }

  /**
   * Finds a node and clicks its centre while a key is held, in one task. The events are made here:
   * the robot of the headless platform gives none of its keys to those of the mouse.
   */
  public static void click(Scene scene, Modifier held, Supplier<Node> wanted) {
    run(() -> {
      scene.getRoot().applyCss();
      scene.getRoot().layout();
      Node node = wanted.get();
      fireHeld(node, MouseEvent.MOUSE_PRESSED, Set.of(held));
      fireHeld(node, MouseEvent.MOUSE_RELEASED, Set.of(held));
      fireHeld(node, MouseEvent.MOUSE_CLICKED, Set.of(held));
    });
  }

  /** Sends one event of the primary button to the centre of a node, on the thread of JavaFX. */
  public static void fireHeld(Node node, EventType<MouseEvent> type, Set<Modifier> held) {
    Bounds bounds = node.getLayoutBounds();
    Point2D scene = node.localToScene(bounds.getCenterX(), bounds.getCenterY());
    Point2D screen = node.localToScreen(bounds.getCenterX(), bounds.getCenterY());
    boolean shortcut = held.contains(Modifier.SHORTCUT);
    Event.fireEvent(
        node,
        new MouseEvent(
            type,
            scene.getX(),
            scene.getY(),
            screen.getX(),
            screen.getY(),
            MouseButton.PRIMARY,
            1,
            held.contains(Modifier.SHIFT),
            held.contains(Modifier.CONTROL) || shortcut && !HostKeys.COMMAND,
            held.contains(Modifier.ALT),
            shortcut && HostKeys.COMMAND,
            type == MouseEvent.MOUSE_PRESSED,
            false,
            false,
            true,
            false,
            true,
            new PickResult(node, scene.getX(), scene.getY())));
  }

  private static void clickNow(Node node) {
    Bounds bounds = node.localToScreen(node.getLayoutBounds());
    if (bounds == null) {
      throw new IllegalArgumentException("Not in a window: " + node);
    }
    Robot robot = new Robot();
    robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
    robot.mouseClick(MouseButton.PRIMARY);
  }

  /**
   * Drags a node by its centre with the primary button, in two moves with a layout after each.
   *
   * <p>The events are fired at the node instead of going through {@link Robot}: that of the
   * headless platform reports no button down while dragging, so JavaFX sends every move but the
   * first to whatever lies under the pointer. Handlers see the same mouse events as in a real drag,
   * but JavaFX picks no node and starts no drag-and-drop gesture.
   */
  public static void drag(Node node, double deltaX, double deltaY) {
    Scene scene = call(node::getScene);
    Point2D from =
        call(() -> {
          Bounds bounds = node.localToScene(node.getLayoutBounds());
          return new Point2D(bounds.getCenterX(), bounds.getCenterY());
        });
    Point2D to = from.add(deltaX, deltaY);

    run(() -> fire(node, MouseEvent.MOUSE_PRESSED, from, true));
    for (Point2D point : List.of(from.midpoint(to), to)) {
      run(() -> fire(node, MouseEvent.MOUSE_DRAGGED, point, true));
      awaitLayout(scene);
    }
    run(() -> fire(node, MouseEvent.MOUSE_RELEASED, to, false));
  }

  private static void fire(
      Node node, EventType<MouseEvent> type, Point2D point, boolean primaryDown) {
    double x = point.getX();
    double y = point.getY();
    Point2D screen = node.getScene().getRoot().localToScreen(point);
    boolean still = type == MouseEvent.MOUSE_PRESSED;
    Event.fireEvent(
        node,
        new MouseEvent(
            type,
            x,
            y,
            screen.getX(),
            screen.getY(),
            MouseButton.PRIMARY,
            1,
            false,
            false,
            false,
            false,
            primaryDown,
            false,
            false,
            true,
            false,
            still,
            new PickResult(node, x, y)));
  }

  /** Types keys, one after the other, into the focused window. */
  public static void type(KeyCode... keys) {
    run(() -> Stream.of(keys).forEach(new Robot()::keyType));
  }

  /** Types a key while holding the shortcut modifier: Command on macOS, Control elsewhere. */
  public static void typeShortcut(KeyCode key) {
    run(() -> {
      KeyEvent control = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, true, false, false);
      KeyCode modifier = control.isShortcutDown() ? KeyCode.CONTROL : KeyCode.COMMAND;
      Robot robot = new Robot();
      robot.keyPress(modifier);
      robot.keyType(key);
      robot.keyRelease(modifier);
    });
  }

  /**
   * Keeps what JavaFX has handed to the thread, but for a frame that came late. The headless
   * platform draws each frame at the place that the window has when the frame arrives, without
   * looking whether it has the size of the window. Where it goes over the end of the screen
   * although every window is inside, the frame is one of an earlier size: a window that leaves the
   * full screen may have moved since. The next one is right, and no other system draws in this way.
   */
  private static void caught(Throwable e) {
    if (e instanceof IndexOutOfBoundsException
        && Stream.of(e.getStackTrace())
            .anyMatch(frame ->
                frame.getClassName().equals(HEADLESS_GLASS + "HeadlessWindow")
                    && frame.getMethodName().equals("blit"))) {
      Rectangle2D screen = Screen.getPrimary().getBounds();
      List<Rectangle2D> outside =
          Window.getWindows().stream()
              .map(one -> new Rectangle2D(one.getX(), one.getY(), one.getWidth(), one.getHeight()))
              .filter(place -> !screen.contains(place))
              .toList();
      if (!outside.isEmpty()) {
        UNCAUGHT.add(new AssertionError("Outside the headless screen: " + outside, e));
      }
      return;
    }
    UNCAUGHT.add(e);
  }

  private static synchronized void start() {
    if (started) {
      return;
    }
    if (!DataDirectory.home().endsWith(Path.of("build", "test-home"))) {
      throw new IllegalStateException(
          "UI tests need their own user.home, as set by ./og test :app");
    }
    // Checked first: with another platform the toolkit could open windows on the user's screen.
    if (!"headless".equalsIgnoreCase(System.getProperty("glass.platform"))) {
      throw new IllegalStateException(
          "UI tests need -Dglass.platform=headless, as set by ./og test :app");
    }

    FutureTask<StackTraceElement[]> firstAction =
        new FutureTask<>(() -> {
          fxThread = Thread.currentThread();
          fxThread.setUncaughtExceptionHandler((thread, e) -> caught(e));
          Platform.setImplicitExit(false);
          return fxThread.getStackTrace();
        });
    FutureTask<Void> startup = new FutureTask<>(() -> Platform.startup(firstAction), null);
    // The threads of the toolkit inherit the daemon status, so a stuck one cannot block the exit.
    Thread.ofPlatform().daemon().name("toolkit-startup").start(startup);
    await(startup, START_TIMEOUT);
    StackTraceElement[] eventLoop = await(firstAction, START_TIMEOUT);

    // No public API names the platform; the event loop at the bottom of the stack belongs to it.
    if (Stream.of(eventLoop).noneMatch(f -> f.getClassName().startsWith(HEADLESS_GLASS))) {
      throw new IllegalStateException("The headless platform is not in use");
    }
    started = true;
    System.out.println(
        "JavaFX "
            + System.getProperty("javafx.runtime.version")
            + " for UI tests: event loop "
            + HEADLESS_GLASS
            + "*, prism.order "
            + System.getProperty("prism.order")
            + ", "
            + Stage.class.getModule()
            + ", screens "
            + call(() -> Screen.getScreens().stream().map(Screen::getBounds).toList()));
  }

  private static <T> T await(FutureTask<T> task, Duration timeout) {
    try {
      return task.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (ExecutionException e) {
      throw rethrow(e.getCause());
    } catch (TimeoutException e) {
      overdue = task;
      throw new AssertionError(
          "JavaFX Application Thread: no answer after " + timeout + "; it is at" + fxStack());
    } catch (InterruptedException e) {
      throw interrupted(e);
    }
  }

  private static String fxStack() {
    Thread thread = fxThread;
    return thread == null
        ? " (not started)"
        : Stream.of(thread.getStackTrace())
            .map(frame -> "\n    " + frame)
            .collect(Collectors.joining());
  }

  private static void throwUncaught() {
    List<Throwable> failures = new ArrayList<>();
    for (Throwable e = UNCAUGHT.poll(); e != null; e = UNCAUGHT.poll()) {
      failures.add(e);
    }
    if (!failures.isEmpty()) {
      Throwable first = failures.removeFirst();
      failures.stream().filter(e -> e != first).forEach(first::addSuppressed);
      throw rethrow(first);
    }
  }

  /** Throws the exception itself when the compiler allows it, so that assertions stay readable. */
  private static AssertionError rethrow(Throwable e) {
    switch (e) {
      case RuntimeException unchecked -> throw unchecked;
      case Error error -> throw error;
      default -> throw new AssertionError("On the JavaFX Application Thread: " + e, e);
    }
  }

  private static AssertionError interrupted(InterruptedException e) {
    Thread.currentThread().interrupt();
    return new AssertionError("Interrupted while waiting for JavaFX", e);
  }
}
