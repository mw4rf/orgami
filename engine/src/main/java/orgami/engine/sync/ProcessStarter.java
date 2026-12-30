package orgami.engine.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Starts a child process. The tests give one that has no {@code git}, or a protected one. */
@FunctionalInterface
public interface ProcessStarter {
  /** Starts the program of the search path that has the name of the first word. */
  ProcessStarter SYSTEM =
      description -> {
        List<String> command = new ArrayList<>(description.command());
        String program = command.getFirst();
        command.set(
            0,
            SearchPath.find(program).orElseThrow(() -> new IOException("not on the search path")));
        return description.command(command).start();
      };

  /**
   * Starts a process whose standard streams are pipes.
   *
   * @throws IOException if there is no such program, or it cannot be started
   */
  Process start(ProcessBuilder description) throws IOException;
}
