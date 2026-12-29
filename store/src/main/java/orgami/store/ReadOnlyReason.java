package orgami.store;

import java.nio.file.Path;

/**
 * Why a file cannot be written (plan/SAFETY.md §9). Holds paths, offsets and counts, never content.
 * For a whole workspace that cannot be written, see {@link ReadOnly}.
 */
public sealed interface ReadOnlyReason {
  /**
   * The bytes are not valid UTF-8.
   *
   * @param offset index of the first invalid byte
   */
  record NotUtf8(int offset) implements ReadOnlyReason {}

  /** Reading the file did not prove lossless (SAFETY S1, S2): a defect of the application. */
  record NotLossless(Check failed) implements ReadOnlyReason {}

  /**
   * Every line end is a lone carriage return: Emacs sees lines where orgami sees one
   * (plan/ORG-FORMAT.md §11, V-08).
   */
  record LoneCarriageReturns(int count) implements ReadOnlyReason {}

  /** The file is larger than the configured limit. Both numbers are in bytes. */
  record TooLarge(long size, long limit) implements ReadOnlyReason {}

  /** A link leads out of the configured directories. */
  record OutsideRoots(Path realPath) implements ReadOnlyReason {}

  /** Only the archive operation writes archive files (DEC-029). */
  record Archive() implements ReadOnlyReason {}

  /** The file or its directory is write-protected. */
  record WriteProtected() implements ReadOnlyReason {}

  /**
   * The content could not be read, so that nothing identifies it.
   *
   * @param problem what failed, with the path
   */
  record NoFingerprint(String problem) implements ReadOnlyReason {}

  /** What a file must pass, in this order, to be known to be read without loss. */
  enum Check {
    /** The settings of the file could be computed. */
    SETTINGS,
    /** The parser gave a document. */
    PARSING,
    /** The text of the document is the decoded text. */
    TEXT,
    /** The nodes of the document cover its text exactly. */
    TILING,
    /** Encoding the text gives the bytes back. */
    ENCODING
  }
}
