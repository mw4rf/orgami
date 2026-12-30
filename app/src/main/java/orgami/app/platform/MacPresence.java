package orgami.app.platform;

import java.util.concurrent.CompletableFuture;

/**
 * The presence on macOS, by the Foreign Function and Memory API (DEC-033). What it needs of the
 * system is found when it is first used and not before, so that its absence is a failure of that
 * call.
 *
 * <p>No test runs this class nor those that it uses: they act on the screen of whoever runs them.
 */
final class MacPresence implements SystemPresence {
  /** Those that are null were not asked for yet. */
  private MacCallbacks callbacks;

  private MacMenu menu;
  private MacHotKey hotKey;

  @Override
  public Place place() {
    return Place.MENU_BAR;
  }

  @Override
  public boolean prepare() {
    MacRuntime.load();
    return true;
  }

  private MacCallbacks callbacks() {
    if (callbacks == null) {
      callbacks = new MacCallbacks();
    }
    return callbacks;
  }

  @Override
  public CompletableFuture<Void> showMenu(Menu shown) {
    MacRuntime.requireMainThread();
    if (menu == null) {
      menu = new MacMenu(callbacks());
    }
    menu.show(shown.lines());
    return CompletableFuture.completedFuture(null);
  }

  @Override
  public void hideMenu() {
    if (menu != null) {
      MacRuntime.requireMainThread();
      menu.hide();
    }
  }

  @Override
  public void setShortcut(GlobalShortcut shortcut, Runnable action) {
    MacRuntime.requireMainThread();
    if (hotKey == null) {
      hotKey = new MacHotKey(callbacks());
    }
    hotKey.set(shortcut, action);
  }

  @Override
  public void removeShortcut() {
    if (hotKey != null) {
      MacRuntime.requireMainThread();
      hotKey.remove();
    }
  }

  @Override
  public void bringToFront() {
    MacRuntime.requireMainThread();
    MacRuntime.run(
        MacRuntime.send(MacRuntime.classNamed("NSApplication"), "sharedApplication"),
        "activateIgnoringOtherApps:",
        true);
  }

  @Override
  public void close() {
    try {
      hideMenu();
    } finally {
      try {
        removeShortcut();
      } finally {
        if (callbacks != null) {
          callbacks.close();
        }
      }
    }
  }
}
