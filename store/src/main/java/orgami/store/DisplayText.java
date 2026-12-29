package orgami.store;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * A text to show and nothing else, because the bytes of the file could not be read without loss.
 * Invalid bytes appear as U+FFFD. It has no document and no {@code SourceText}, and always a reason
 * to be read-only: nothing that writes accepts it (plan/SAFETY.md §2).
 */
public final class DisplayText implements FileContent {
  private final Fingerprint fingerprint;
  private final String text;
  private final ReadOnlyReason reason;

  DisplayText(byte[] bytes, Fingerprint fingerprint, ReadOnlyReason reason) {
    this.fingerprint = fingerprint;
    this.text = new String(bytes, StandardCharsets.UTF_8);
    this.reason = reason;
  }

  /** The text to show. It may differ from the file: never write it. */
  public String displayOnly() {
    return text;
  }

  @Override
  public Optional<Fingerprint> fingerprint() {
    return Optional.of(fingerprint);
  }

  @Override
  public Optional<ReadOnlyReason> readOnlyReason() {
    return Optional.of(reason);
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "DisplayText[length=" + text.length() + "]";
  }
}
