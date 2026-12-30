package orgami.app.platform;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The presence in plain Java, by the tray of the system (DEC-041). The tray has a toolkit and a
 * thread of its own: neither that thread nor that of JavaFX ever waits for the other.
 */
final class TrayPresence implements SystemPresence {
  private static final Log LOG = Log.of(TrayPresence.class);

  private final TrayToolkit toolkit;

  /** Runs something on the JavaFX Application Thread. */
  private final Consumer<Runnable> interfaceThread;

  /** Whether the thread of the toolkit was asked for anything. */
  private boolean used;

  private volatile boolean closed;

  TrayPresence(TrayToolkit toolkit, Consumer<Runnable> interfaceThread) {
    this.toolkit = toolkit;
    this.interfaceThread = interfaceThread;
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
            handedOver(menu.open()));
    CompletableFuture<Void> shown = new CompletableFuture<>();
    used = true;
    toolkit.later(() -> {
      try {
        if (!closed) {
          toolkit.show(handed);
        }
        interfaceThread.accept(() -> shown.complete(null));
      } catch (Exception | Error e) {
        interfaceThread.accept(() -> shown.completeExceptionally(e));
      }
    });
    return shown;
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
