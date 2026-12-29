package orgami.app.views;

import java.nio.file.Path;
import orgami.app.i18n.Messages;
import orgami.store.ReadOnlyReason;

/** Says why a file cannot be written. */
public final class ReadOnlyTexts {
  private ReadOnlyTexts() {}

  public static String text(ReadOnlyReason reason, Messages messages) {
    return switch (reason) {
      case ReadOnlyReason.NotUtf8(int offset) ->
          messages.text("read-only.not-utf8", messages.whole(offset + 1L));
      case ReadOnlyReason.NotLossless _ -> messages.text("read-only.not-lossless");
      case ReadOnlyReason.LoneCarriageReturns _ -> messages.text("read-only.carriage-returns");
      case ReadOnlyReason.TooLarge(long size, long limit) ->
          messages.text(
              "read-only.too-large", kilobytes(size, messages), kilobytes(limit, messages));
      case ReadOnlyReason.OutsideRoots(Path real) -> messages.text("read-only.outside", real);
      case ReadOnlyReason.Archive _ -> messages.text("read-only.archive");
      case ReadOnlyReason.WriteProtected _ -> messages.text("read-only.protected");
      case ReadOnlyReason.NoFingerprint(String problem) ->
          messages.text("read-only.unreadable", problem);
    };
  }

  /** Rounded up, so that a file over the limit never shows the number of the limit. */
  private static String kilobytes(long bytes, Messages messages) {
    return messages.whole((bytes + 1023) / 1024);
  }
}
