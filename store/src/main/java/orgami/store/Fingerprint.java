package orgami.store;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Identifies the content of a file: its size and its SHA-256. Two contents with the same
 * fingerprint are the same content. Holds no time: a file rewritten with the same bytes, or
 * restored with another date, has the same fingerprint.
 *
 * @param size size in bytes
 * @param sha256 64 lower-case hexadecimal digits
 */
public record Fingerprint(long size, String sha256) {
  static final int HASH_BYTES = 32;

  /** Refuses what no content can have. */
  public Fingerprint {
    if (size < 0 || !sha256.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("not a fingerprint");
    }
  }

  /** Returns the fingerprint of this content. */
  public static Fingerprint of(byte[] content) {
    return new Fingerprint(content.length, HexFormat.of().formatHex(sha256(content)));
  }

  static byte[] sha256(byte[]... parts) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      for (byte[] part : parts) {
        digest.update(part);
      }
      return digest.digest();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java platform has SHA-256", e);
    }
  }
}
