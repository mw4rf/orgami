package orgami.app.platform;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;
import javafx.application.Platform;

/**
 * The application outside its window: an item with a menu in the menu bar or in the tray of the
 * system, and a shortcut that works in every application (DEC-033, DEC-041).
 *
 * <p>Any method may fail with any exception or error: the system may lack what it needs. The caller
 * catches it, and the application goes on without. All methods but {@link #prepare} are for the
 * JavaFX Application Thread, on which the actions run too.
 */
public interface SystemPresence {
  /**
   * A line of the menu.
   *
   * @param text what it says; empty for a line that separates
   * @param action what choosing it does; nothing for a line that only says something
   */
  record Line(String text, Optional<Runnable> action) {
    public static final Line SEPARATOR = new Line("", Optional.empty());

    /** Describes the size only: the text may be a title of a file (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Line[length=" + text.length() + ", action=" + action.isPresent() + "]";
    }
  }

  /**
   * What the item has.
   *
   * @param tooltip what the pointer shows over it, where the system does that
   * @param open what a double click on it does, where there is one
   */
  record Menu(String tooltip, List<Line> lines, Runnable open) {
    public Menu {
      lines = List.copyOf(lines);
    }

    @Override
    public String toString() {
      return "Menu[lines=" + lines.size() + "]";
    }
  }

  /** Where a system has room for the item. */
  enum Place {
    /** The menu bar of macOS. */
    MENU_BAR,
    /** The tray of the system, if it has one: some desktops have none. */
    TRAY,
    NONE;

    /** Whether a shortcut can work in every application: plain Java has no such thing. */
    public boolean hasShortcut() {
      return this == MENU_BAR;
    }
  }

  /** Returns where the item is, or would be: nothing is called of the system for it. */
  Place place();

  /**
   * Does what takes time and shows nothing. Away from the JavaFX thread, before anything else.
   *
   * @return whether the system has a place for the item
   */
  boolean prepare();

  /**
   * Installs the item with this menu, or gives it to the one that is there.
   *
   * @return completed on the JavaFX Application Thread, when the system has it or has refused it
   */
  CompletableFuture<Void> showMenu(Menu menu);

  /** Takes the item away, if it is there. */
  void hideMenu();

  /**
   * Has a shortcut do something in every application, in place of the one before. Only where the
   * {@link #place} has one.
   */
  void setShortcut(GlobalShortcut shortcut, Runnable action);

  void removeShortcut();

  /** Puts the application in front of the others. */
  void bringToFront();

  /** Leaves nothing behind: no item, no shortcut and no thread. Nothing is called after it. */
  void close();

  /** Returns the one of the running system, if it has one; nothing is called of the system yet. */
  static Optional<SystemPresence> current() {
    return switch (placeOf(System::getProperty)) {
      case MENU_BAR -> Optional.of(new MacPresence());
      case TRAY ->
          Optional.of(new TrayPresence(new AwtTray(), Platform::runLater, System::nanoTime));
      case NONE -> Optional.empty();
    };
  }

  /**
   * Returns where the item of a system is, given its properties. macOS on Intel has none: the
   * native calls are made for Apple Silicon, and AWT, which has the tray, may block JavaFX on
   * macOS, as both want its main thread. Without a screen there is none either.
   */
  static Place placeOf(UnaryOperator<String> properties) {
    String system = properties.apply("os.name");
    if (isSupported(properties)) {
      return Place.MENU_BAR;
    }
    boolean without =
        system == null
            || system.startsWith("Mac")
            || "headless".equalsIgnoreCase(properties.apply("glass.platform"))
            || "true".equalsIgnoreCase(properties.apply("java.awt.headless"));
    return without ? Place.NONE : Place.TRAY;
  }

  /**
   * Whether the calls of macOS can be made on a system, given its properties: macOS on Apple
   * Silicon only, and never on the headless platform, which has no screen and does not run the
   * event loop of the system.
   */
  static boolean isSupported(UnaryOperator<String> properties) {
    String system = properties.apply("os.name");
    return system != null
        && system.startsWith("Mac")
        && "aarch64".equals(properties.apply("os.arch"))
        && !"headless".equalsIgnoreCase(properties.apply("glass.platform"));
  }
}
