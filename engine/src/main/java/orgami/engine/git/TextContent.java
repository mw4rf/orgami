package orgami.engine.git;

import orgami.orgcore.text.SourceText;

/** The text of a file in a commit, decoded as strictly as a file of the workspace. */
public sealed interface TextContent {
  /** The bytes are valid UTF-8, and encoding the text gives them back. */
  record Found(SourceText source) implements TextContent {
    /** Without the text. */
    @Override
    public String toString() {
      return "Found[" + source.text().length() + "]";
    }
  }

  /**
   * The bytes are not valid UTF-8.
   *
   * @param offset of the first byte that cannot be read
   */
  record NotText(int offset) implements TextContent {}

  /**
   * More than {@link Repository#MAX_CONTENT} bytes.
   *
   * @param size in bytes
   */
  record TooLarge(long size) implements TextContent {}

  /** The commit has no file of this path, or there is no such commit. */
  record Absent() implements TextContent {}
}
