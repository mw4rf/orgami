package orgami.app.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.engine.git.ConnectionCheck;
import orgami.engine.git.ConnectionCheck.Failure;
import orgami.engine.git.ConnectionCheck.Item;
import orgami.engine.git.ConnectionCheck.Report;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.GitPreferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Runs the checks of the connection that the user asks for, one at a time and each on a thread of
 * its own. They only read. For the thread of the session, except {@link #stateProperty}.
 */
final class Connection {
  private static final Log LOG = Log.of(Connection.class);

  /**
   * What a check is about.
   *
   * @param directory the one that is to be a repository
   * @param places where a repository may be made: none under a dry run
   */
  record Subject(
      GitPreferences git,
      Path directory,
      List<Path> places,
      Function<Path, GitProcess> runner,
      GitEnvironment environment) {}

  /** Runs something on the thread of the session. */
  interface Host {
    boolean post(Runnable work);
  }

  private final Host host;
  private final ReadOnlyObjectWrapper<ConnectionState> state =
      new ReadOnlyObjectWrapper<>(this, "state", ConnectionState.NONE);
  private ConnectionState latest = ConnectionState.NONE;
  private Thread thread;

  Connection(Host host) {
    this.host = host;
  }

  /** The current state. For the JavaFX Application Thread. */
  ReadOnlyObjectProperty<ConnectionState> stateProperty() {
    return state.getReadOnlyProperty();
  }

  /** Starts a check; does nothing while another one runs. */
  void check(Subject subject) {
    if (latest.running()) {
      return;
    }
    publish(latest.started());
    thread = Thread.ofPlatform().daemon().name("orgami-connection").start(() -> run(subject));
  }

  /** Ends the git that runs, if there is one. */
  void close() {
    if (thread != null) {
      thread.interrupt();
    }
  }

  private void run(Subject subject) {
    Optional<Report> report = Optional.empty();
    try {
      report =
          Optional.of(
              ConnectionCheck.run(subject.runner(), subject.directory(), subject.environment()));
    } catch (InterruptedException e) {
      // The session is being closed.
    } catch (RuntimeException | Error e) {
      // Its message may have names of files.
      LOG.error("The check of the connection failed: {0}", LogValue.type(e));
    }
    Optional<ConnectionState> found =
        report.map(one ->
            new ConnectionState(false, Optional.of(one), subject.git(), mayCreate(one, subject)));
    host.post(() -> publish(found.orElseGet(latest::stopped)));
  }

  private static boolean mayCreate(Report report, Subject subject) {
    return report.line(Item.REPOSITORY).failure().equals(Optional.of(Failure.NO_REPOSITORY))
        && isOneOf(subject.directory(), subject.places());
  }

  /** Whether a directory is one of others, links resolved. */
  static boolean isOneOf(Path directory, List<Path> others) {
    for (Path other : others) {
      try {
        if (Files.isSameFile(directory, other)) {
          return true;
        }
      } catch (IOException e) {
        // One that is not there is no other's.
      }
    }
    return false;
  }

  private void publish(ConnectionState next) {
    latest = next;
    Platform.runLater(() -> state.set(next));
  }
}
