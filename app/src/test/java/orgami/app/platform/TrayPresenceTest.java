package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.platform.SystemPresence.Line;
import orgami.app.platform.SystemPresence.Menu;

/** The presence by the tray, without a tray: nothing of AWT is called here. */
class TrayPresenceTest {
  /** What waits on the two threads, which run only when a test says so. */
  private final Queue<Runnable> toolkitThread = new ArrayDeque<>();

  private final Queue<Runnable> interfaceThread = new ArrayDeque<>();
  private final List<String> calls = new ArrayList<>();
  private final List<String> done = new ArrayList<>();
  private Optional<Menu> shown = Optional.empty();
  private long now = -5;
  private boolean supported = true;
  private Optional<Error> failure = Optional.empty();

  private final TrayPresence presence =
      new TrayPresence(
          new TrayToolkit() {
            @Override
            public boolean isSupported() {
              calls.add("supported");
              return supported;
            }

            @Override
            public void later(Runnable work) {
              toolkitThread.add(work);
            }

            @Override
            public void show(Menu menu) {
              calls.add("show");
              failure.ifPresent(error -> {
                throw error;
              });
              shown = Optional.of(menu);
            }

            @Override
            public void message(String title, String body) {
              calls.add("message " + title + ", " + body);
              failure.ifPresent(error -> {
                throw error;
              });
            }

            @Override
            public void remove() {
              calls.add("remove");
              failure.ifPresent(error -> {
                throw error;
              });
              shown = Optional.empty();
            }
          },
          interfaceThread::add,
          () -> now);

  private static void run(Queue<Runnable> thread) {
    while (!thread.isEmpty()) {
      thread.remove().run();
    }
  }

  private CompletableFuture<Void> show() {
    return presence.showMenu(
        new Menu(
            "The day",
            List.of(
                new Line("The day", Optional.empty()),
                Line.SEPARATOR,
                new Line("An entry", Optional.of(() -> done.add("entry")))),
            () -> done.add("open")));
  }

  @Test
  void nothingIsAskedOfTheToolkitBeforeItIsWanted() {
    assertEquals(SystemPresence.Place.TRAY, presence.place());
    presence.hideMenu();
    presence.removeShortcut();
    presence.bringToFront();
    presence.close();

    assertEquals(List.of(), calls);
    assertTrue(toolkitThread.isEmpty());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theSystemSaysWhetherItHasATray(boolean has) {
    supported = has;
    assertEquals(has, presence.prepare());
  }

  @Test
  void theMenuIsMadeOnTheThreadOfTheToolkitAndAnsweredOnTheOther() {
    CompletableFuture<Void> answer = show();
    assertEquals(List.of(), calls);

    run(toolkitThread);
    assertEquals(List.of("show"), calls);
    assertEquals("The day", shown.orElseThrow().tooltip());
    assertEquals(
        List.of("The day", "", "An entry"),
        shown.orElseThrow().lines().stream().map(Line::text).toList());
    assertEquals(
        List.of(false, false, true),
        shown.orElseThrow().lines().stream().map(line -> line.action().isPresent()).toList());
    assertFalse(answer.isDone());

    run(interfaceThread);
    assertTrue(answer.isDone() && !answer.isCompletedExceptionally());
  }

  @Test
  void whatIsChosenRunsOnTheThreadOfTheInterface() {
    show();
    run(toolkitThread);
    run(interfaceThread);

    shown.orElseThrow().lines().getLast().action().orElseThrow().run();
    shown.orElseThrow().open().run();
    assertEquals(List.of(), done);

    run(interfaceThread);
    assertEquals(List.of("entry", "open"), done);
  }

  @Test
  void aRefusalComesBackAsAnAnswer() {
    failure = Optional.of(new NoClassDefFoundError("made by the test"));
    CompletableFuture<Void> answer = show();
    run(toolkitThread);
    assertFalse(answer.isDone());

    run(interfaceThread);
    assertInstanceOf(NoClassDefFoundError.class, answer.exceptionNow());

    // Taking away what is not there is not another failure.
    presence.hideMenu();
    run(toolkitThread);
    assertEquals(List.of("show", "remove"), calls);
  }

  /** The process would not end with the icon there. */
  @Test
  void theEndTakesTheIconAway() {
    show();
    run(toolkitThread);
    presence.close();
    run(toolkitThread);

    assertEquals(List.of("show", "remove"), calls);
    assertEquals(Optional.empty(), shown);
  }

  @Test
  void nothingComesBackAfterTheEnd() {
    show();
    run(toolkitThread);
    shown.orElseThrow().lines().getLast().action().orElseThrow().run();
    // Asked for, and not made yet when the window closes.
    show();
    presence.close();
    run(toolkitThread);
    run(interfaceThread);

    assertEquals(List.of("show", "remove"), calls);
    assertEquals(List.of(), done);
  }

  /** AWT makes a separator of an item that is a hyphen. */
  @ParameterizedTest
  @CsvSource({"-, –", "- a, - a", "a, a"})
  void aTitleIsNoSeparator(String text, String label) {
    assertEquals(label, TrayPresence.label(new Line(text, Optional.empty())));
  }

  @Test
  void aMenuDoesNotTellItsTexts() {
    show();
    run(toolkitThread);
    String text = shown.orElseThrow().toString();
    assertFalse(text.contains("The day") || text.contains("An entry"));
  }

  @ParameterizedTest
  @CsvSource({"16, 16", "22, 22", "24, 24", "32, 32", "48, 48", "20, 24"})
  void theIconIsAPageWithADay(int width, int height) {
    int[] pixels = TrayPresence.icon(width, height);

    assertEquals(width * height, pixels.length);
    assertEquals(0, pixels[0], "a corner is clear");
    assertEquals(3, Arrays.stream(pixels).distinct().count());
    int white = pixels[(height / 2) * width + width / 4];
    int day = pixels[(height * 7 / 10) * width + width * 13 / 20];
    assertEquals(0xffffffff, white);
    assertEquals(0xff, day >>> 24);
    assertTrue(day != white);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 5, 8})
  void aSmallTrayHasAnIconToo(int size) {
    assertEquals(size * size, TrayPresence.icon(size, size).length);
  }
}
