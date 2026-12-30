package orgami.app.platform;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The application outside its window: an item with a menu in the menu bar, and a shortcut that
 * works in every application (DEC-033).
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

  /** Does what takes time and shows nothing. Away from the JavaFX thread, before anything else. */
  void prepare();

  /** Puts the item in the menu bar with these lines, or gives them to the one that is there. */
  void showMenu(List<Line> lines);

  /** Takes the item out of the menu bar, if it is there. */
  void hideMenu();

  /** Has a shortcut do something in every application, in place of the one before. */
  void setShortcut(GlobalShortcut shortcut, Runnable action);

  void removeShortcut();

  /** Puts the application in front of the others. */
  void bringToFront();

  /** Leaves nothing behind: no item, no shortcut and no thread. Nothing is called after it. */
  void close();

  /** Returns the one of the running system, if it has one; nothing is called of the system yet. */
  static Optional<SystemPresence> current() {
    return isSupported(System::getProperty) ? Optional.of(new MacPresence()) : Optional.empty();
  }

  /**
   * Whether the system has one, given its properties: macOS on Apple Silicon only, and never on the
   * headless platform, which has no screen and does not run the event loop of the system.
   */
  static boolean isSupported(UnaryOperator<String> properties) {
    String system = properties.apply("os.name");
    return system != null
        && system.startsWith("Mac")
        && "aarch64".equals(properties.apply("os.arch"))
        && !"headless".equalsIgnoreCase(properties.apply("glass.platform"));
  }
}
