package orgami.store;

import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Pattern;
import orgami.store.GateTarget.Extent;

/**
 * One change of one file.
 *
 * @param name name of the operation, for the journal and the log: lower-case letters, digits, dots
 *     and hyphens, so that it cannot hold text of the file
 * @param file absolute path, as in {@link FileSnapshot#path}
 * @param overridesPolicy whether to write although the {@link WritePolicy} refuses; its reason is
 *     then a warning. Nothing else can be overridden.
 */
public record WriteRequest(
    String name, Path file, WriteTarget target, Operation operation, boolean overridesPolicy) {
  private static final Pattern NAME = Pattern.compile("[a-z0-9.-]{1,64}");

  /**
   * @throws IllegalArgumentException if the name is not one
   */
  public WriteRequest {
    Objects.requireNonNull(file);
    Objects.requireNonNull(target);
    Objects.requireNonNull(operation);
    if (!NAME.matcher(name).matches()) {
      throw new IllegalArgumentException("not a name of an operation");
    }
  }

  /** A change of an entry. */
  public static WriteRequest entry(
      String name, Path file, EntryRef ref, Extent extent, Operation operation) {
    return new WriteRequest(name, file, new WriteTarget.Entry(ref, extent), operation, false);
  }

  /** A change of an existing file that is for no entry in particular. */
  public static WriteRequest wholeFile(String name, Path file, Operation operation) {
    return new WriteRequest(name, file, new WriteTarget.WholeFile(false), operation, false);
  }

  /** The creation of a file. */
  public static WriteRequest newFile(String name, Path file, Operation operation) {
    return new WriteRequest(name, file, new WriteTarget.NewFile(false), operation, false);
  }

  /** The same change, although the {@link WritePolicy} refuses it: the user has insisted. */
  public WriteRequest overridingPolicy() {
    return new WriteRequest(name, file, target, operation, true);
  }

  /** Describes the request without the reference, which holds text of the file. */
  @Override
  public String toString() {
    return "WriteRequest[" + name + ", " + file + ", " + target + "]";
  }
}
