package presence;

/** What one variant of the prototype adds to the window. */
interface Presence {
  /** Runs before the JavaFX toolkit starts, on the thread of {@code main}. */
  default void prepare() {}

  /** Runs on the JavaFX application thread, after the first frame. */
  void install(Shell shell);

  /** Runs on the JavaFX application thread, when the main window has closed. */
  void uninstall();
}
