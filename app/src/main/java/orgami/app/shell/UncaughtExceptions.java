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

  UncaughtExceptions(PrintStream console) {
    this.console = console;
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
