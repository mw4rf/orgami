package orgami.engine.git;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Starts a child process. The tests give one that has no {@code git}, or a protected one. */
@FunctionalInterface
public interface ProcessStarter {
  /**
   * Starts the program that the first word stands for: a whole path, or a name that is looked for
   * in the search path that the process gets.
   */
  ProcessStarter SYSTEM =
      description -> {
        List<String> command = new ArrayList<>(description.command());
        String program = command.getFirst();
        if (!SearchPath.isProgram(program)) {
          // Windows calls the variable "Path", and the description knows it by that name only.
          String path =
              Objects.requireNonNullElseGet(
                  description.environment().get("PATH"),
                  () -> Objects.requireNonNullElse(System.getenv("PATH"), ""));
          command.set(
              0,
              SearchPath.find(program, path)
                  .orElseThrow(() -> new IOException("not on the search path")));
        }
        return description.command(command).start();
      };

  /**
   * Starts a process whose standard streams are pipes.
   *
   * @throws IOException if there is no such program, or it cannot be started
   */
  Process start(ProcessBuilder description) throws IOException;
}
