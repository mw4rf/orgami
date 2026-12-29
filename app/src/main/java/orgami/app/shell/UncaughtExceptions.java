package orgami.app.shell;

import java.io.PrintStream;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * What becomes of an exception that nobody catches. The console gets what the JVM would print, with
 * the message; the log gets the classes and the places in the program only, as a message may hold a
 * text of a file.
 */
final class UncaughtExceptions implements Thread.UncaughtExceptionHandler {
  private static final Log LOG = Log.of(UncaughtExceptions.class);

  private final PrintStream console;

  private UncaughtExceptions(PrintStream console) {
    this.console = console;
  }

  /** Handles those of the calling thread, and of every thread that has no handler of its own. */
  static void install(PrintStream console) {
    UncaughtExceptions handler = new UncaughtExceptions(console);
    Thread.setDefaultUncaughtExceptionHandler(handler);
    Thread.currentThread().setUncaughtExceptionHandler(handler);
  }

  @Override
  public void uncaughtException(Thread thread, Throwable e) {
    synchronized (console) {
      console.print("Exception in thread \"" + thread.getName() + "\" ");
      e.printStackTrace(console);
    }
    LOG.error("An exception was not caught: {0}", LogValue.trace(e));
  }
}
