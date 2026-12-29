package orgami.store;

import java.net.InetAddress;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The machine this program runs on. */
final class ThisMachine implements LockFiles.Machine {
  /** Java resolves the name as well, which a badly configured network can make very slow. */
  private static final long PATIENCE_MILLIS = 500;

  private FutureTask<String> name;

  /**
   * Waits a moment at most. The answer is asked for once and kept; one that comes too late serves
   * the next call.
   */
  @Override
  public synchronized Optional<String> hostName() {
    if (name == null) {
      name = new FutureTask<>(() -> InetAddress.getLocalHost().getHostName());
      Thread.ofPlatform().daemon().name("orgami-host-name").start(name);
    }
    try {
      return Optional.of(name.get(PATIENCE_MILLIS, TimeUnit.MILLISECONDS));
    } catch (TimeoutException e) {
      return Optional.empty();
    } catch (ExecutionException e) {
      name = null;
      return Optional.empty();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Optional.empty();
    }
  }

  @Override
  public boolean runs(long process) {
    // Java drops the upper half of a number without a word.
    return process > 0
        && process <= Integer.MAX_VALUE
        && process != ProcessHandle.current().pid()
        && ProcessHandle.of(process).isPresent();
  }
}
