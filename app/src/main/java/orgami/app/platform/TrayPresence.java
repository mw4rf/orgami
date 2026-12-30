package orgami.app.platform;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The presence in plain Java, by the tray of the system (DEC-041). The tray has a toolkit and a
 * thread of its own: neither that thread nor that of JavaFX ever waits for the other.
 */
final class TrayPresence implements SystemPresence {
  private static final Log LOG = Log.of(TrayPresence.class);

  /** How long a message may be in sight. */
  static final Duration MESSAGE_STAYS = Duration.ofMinutes(1);

  /** How long the toolkit may take for one. */
  private static final Duration LONGEST_MESSAGE = Duration.ofSeconds(10);

  private final TrayToolkit toolkit;

  /** Runs something on the JavaFX Application Thread. */
  private final Consumer<Runnable> interfaceThread;

  /** Gives the time in nanoseconds, as {@link System#nanoTime} does. */
  private final LongSupplier time;

  /** Whether the icon is in the tray, as far as is known. */
  private volatile boolean icon;

  /** Told when that changes, on the JavaFX Application Thread. */
  private volatile Runnable onIcon = () -> {};

  /** What a click means as long as a message may be there; null without one. */
  private volatile Message message;

  /** Whether the thread of the toolkit was asked for anything. */
  private boolean used;

  private volatile boolean closed;

  /**
   * @param clicked what a click on it does
   * @param since when it was shown
   */
  private record Message(Runnable clicked, long since) {}

  TrayPresence(TrayToolkit toolkit, Consumer<Runnable> interfaceThread, LongSupplier time) {
    this.toolkit = toolkit;
    this.interfaceThread = interfaceThread;
    this.time = time;
  }

  @Override
  public Place place() {
    return Place.TRAY;
  }

  @Override
  public boolean prepare() {
    return toolkit.isSupported();
  }

  @Override
  public CompletableFuture<Void> showMenu(Menu menu) {
    Menu handed =
        new Menu(
            menu.tooltip(),
            menu.lines().stream()
                .map(line -> new Line(line.text(), line.action().map(this::handedOver)))
                .toList(),
            handedOver(() -> opened(menu.open())));
    CompletableFuture<Void> shown = new CompletableFuture<>();
    used = true;
    toolkit.later(() -> {
      try {
        if (!closed) {
          toolkit.show(handed);
          setIcon(true);
        }
        interfaceThread.accept(() -> shown.complete(null));
      } catch (Exception | Error e) {
        interfaceThread.accept(() -> shown.completeExceptionally(e));
      }
    });
    return shown;
  }

  private void setIcon(boolean there) {
    if (icon != there) {
      icon = there;
      interfaceThread.accept(() -> onIcon.run());
    }
  }

  // --- Messages --------------------------------------------------------------

  /** Whether there is an icon at which a message can be shown. From any thread. */
  boolean hasIcon() {
    return icon;
  }

  void setOnIcon(Runnable action) {
    onIcon = action;
  }

  /**
   * Shows a message at the icon, and waits until the toolkit has taken it: on neither of the two
   * threads. Fails without the icon.
   *
   * @param clicked runs on the JavaFX Application Thread
   */
  void tell(String title, String body, Runnable clicked) {
    CompletableFuture<Void> told = new CompletableFuture<>();
    toolkit.later(() -> {
      try {
        if (!icon) {
          throw new IllegalStateException("no icon");
        }
        message = new Message(clicked, time.getAsLong());
        toolkit.message(title, body);
        told.complete(null);
      } catch (RuntimeException | Error e) {
        told.completeExceptionally(e);
      }
    });
    told.orTimeout(LONGEST_MESSAGE.toMillis(), TimeUnit.MILLISECONDS).join();
  }

  /**
   * A click on a message comes as one on the icon: the first one soon after it is taken as such.
   */
  private void opened(Runnable open) {
    Message last = message;
    message = null;
    if (last != null && time.getAsLong() - last.since() < MESSAGE_STAYS.toNanos()) {
      last.clicked().run();
    } else {
      open.run();
    }
  }

  /** What the user chose just before the end is not done after it. */
  private Runnable handedOver(Runnable action) {
    return () ->
        interfaceThread.accept(() -> {
          if (!closed) {
            action.run();
          }
        });
  }

  @Override
  public void hideMenu() {
    if (used) {
      toolkit.later(() -> {
        setIcon(false);
        try {
          toolkit.remove();
        } catch (RuntimeException | Error e) {
          LOG.warning("The tray kept the icon: {0}", LogValue.trace(e));
        }
      });
    }
  }

  @Override
  public void setShortcut(GlobalShortcut shortcut, Runnable action) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void removeShortcut() {}

  /** The stage comes to the front by itself, as far as the system lets it. */
  @Override
  public void bringToFront() {}

  /** The process does not end as long as the icon is there. */
  @Override
  public void close() {
    closed = true;
    hideMenu();
  }

  /** The items of a menu: a line of the user is never taken for one that separates. */
  static String label(Line line) {
    return line.text().equals("-") ? "\u2013" : line.text();
  }

  // --- The icon --------------------------------------------------------------

  private static final int EDGE = 0xff2f6fde;
  private static final int PAGE = 0xffffffff;

  /**
   * Draws a page of a calendar with a day marked, for a dark and for a light tray.
   *
   * @param width in pixels, as the height
   * @return the colours as {@code 0xaarrggbb}, line by line
   */
  static int[] icon(int width, int height) {
    int[] pixels = new int[width * height];
    int line = Math.max(1, Math.min(width, height) / 12);
    int head = Math.max(line + 1, height * 3 / 10);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        boolean corner = (x < line || x >= width - line) && (y < line || y >= height - line);
        boolean edge = x < line || x >= width - line || y < head || y >= height - line;
        boolean day =
            x >= width * 11 / 20
                && x < width - 2 * line
                && y >= height * 13 / 20
                && y < height - 2 * line;
        pixels[y * width + x] = corner ? 0 : edge || day ? EDGE : PAGE;
      }
    }
    return pixels;
  }
}
