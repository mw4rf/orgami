package orgami.app.session;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import orgami.app.session.SessionState.Loading;
import orgami.store.Workspace;

/**
 * The count of the files read, between the threads that read them and the interface. The numbers
 * come out of order, and faster than they can be shown: what is shown only rises.
 */
final class LoadingCount {
  private final AtomicReference<Workspace.Progress> waiting = new AtomicReference<>();

  /**
   * Takes a number, on any thread.
   *
   * @return whether {@link #next} must be called for it; otherwise a call is on its way already
   */
  boolean offer(Workspace.Progress progress) {
    return waiting.getAndAccumulate(progress, LoadingCount::further) == null;
  }

  /**
   * Returns what to show now, if it is further than what is shown. Called once for each {@link
   * #offer} that asked for it, whatever is shown by then.
   */
  Optional<Loading> next(SessionState.Phase shown) {
    Workspace.Progress progress = waiting.getAndSet(null);
    // Later passes read what other programs have changed: the content stays in sight.
    if (!(shown instanceof Loading(int read, int total))) {
      return Optional.empty();
    }
    // With another total it is another reading.
    return progress.total() == total && progress.read() <= read
        ? Optional.empty()
        : Optional.of(new Loading(progress.read(), progress.total()));
  }

  private static Workspace.Progress further(Workspace.Progress a, Workspace.Progress b) {
    return a == null || a.total() != b.total() || b.read() > a.read() ? b : a;
  }
}
