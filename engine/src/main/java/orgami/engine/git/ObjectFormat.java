package orgami.engine.git;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** How a repository makes the identifiers of what it holds. */
public enum ObjectFormat {
  SHA1("SHA-1"),
  SHA256("SHA-256");

  private final String algorithm;

  ObjectFormat(String algorithm) {
    this.algorithm = algorithm;
  }

  /**
   * The identifier that git gives to a content, as {@code git hash-object} says it: of the bytes as
   * the repository has them, which are not those of the file where git converts line ends.
   */
  public String blobId(byte[] content) {
    return id("blob", content);
  }

  /** The tree without a file: every git knows it, though no repository holds it. */
  public String emptyTree() {
    return id("tree", new byte[0]);
  }

  private String id(String type, byte[] content) {
    try {
      MessageDigest digest = MessageDigest.getInstance(algorithm);
      digest.update((type + " " + content.length + "\0").getBytes(StandardCharsets.US_ASCII));
      return HexFormat.of().formatHex(digest.digest(content));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java has it", e);
    }
  }
}
