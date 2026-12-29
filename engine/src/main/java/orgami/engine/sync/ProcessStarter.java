package orgami.engine.sync;

import java.io.IOException;

/** Starts a child process. The tests give one that has no {@code git}, or a protected one. */
@FunctionalInterface
public interface ProcessStarter {
  /** Starts the program as it is described. */
  ProcessStarter SYSTEM = ProcessBuilder::start;

  /**
   * Starts a process whose standard streams are pipes.
   *
   * @throws IOException if there is no such program, or it cannot be started
   */
  Process start(ProcessBuilder description) throws IOException;
}
