package orgami.engine.sync;

import java.util.Objects;

/** What a file in conflict becomes. */
public sealed interface FileResolution {
  /** The file as it is here, byte for byte; none if there is none here. */
  record TakeMine() implements FileResolution {}

  /** The file as the other side has it, byte for byte; none if there is none. */
  record TakeTheirs() implements FileResolution {}

  /** The file is removed. */
  record Deletion() implements FileResolution {}

  /**
   * A content made of the versions.
   *
   * @param bytes as the repository has them, line ends included; not copied
   */
  record Merged(byte[] bytes) implements FileResolution {
    public Merged {
      Objects.requireNonNull(bytes);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Merged[" + bytes.length + "]";
    }
  }
}
