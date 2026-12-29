package orgami.store;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Tiling;
import orgami.store.ReadOnlyReason.Check;
import orgami.store.ReadOnlyReason.LoneCarriageReturns;
import orgami.store.ReadOnlyReason.NotLossless;
import orgami.store.ReadOnlyReason.NotUtf8;

/**
 * The text and the tree of a file whose reading was proved lossless (SAFETY S1): the tree tiles the
 * decoded text, and encoding that text gives the bytes back. {@link #read} makes that proof and is
 * the only way to obtain one.
 */
public final class OrgText implements FileContent {
  /** The parser, replaceable in tests by one that is wrong. */
  @FunctionalInterface
  interface Parser {
    Document parse(SourceText source, SyntaxSettings settings);
  }

  private final Fingerprint fingerprint;
  private final Document document;
  private final SyntaxSettings settings;
  private final Optional<ReadOnlyReason> reason;

  private OrgText(
      Fingerprint fingerprint,
      Document document,
      SyntaxSettings settings,
      Optional<ReadOnlyReason> reason) {
    this.fingerprint = fingerprint;
    this.document = document;
    this.settings = settings;
    this.reason = reason;
  }

  /** Decodes and parses bytes. Gives a {@link DisplayText} if that is not proved lossless. */
  static FileContent read(
      Path file,
      byte[] bytes,
      Fingerprint fingerprint,
      SyntaxResolver settingsResolver,
      Parser parser) {
    return switch (Utf8.decode(bytes)) {
      case Utf8.Decoded.Invalid invalid ->
          new DisplayText(bytes, fingerprint, new NotUtf8(invalid.offset()));
      case Utf8.Decoded.Valid valid ->
          parse(file, bytes, valid.source(), fingerprint, settingsResolver, parser);
    };
  }

  private static FileContent parse(
      Path file,
      byte[] bytes,
      SourceText source,
      Fingerprint fingerprint,
      SyntaxResolver settingsResolver,
      Parser parser) {
    // A defect that shows as an exception must cost one file its writability, not the workspace.
    Check step = Check.SETTINGS;
    try {
      SyntaxSettings settings = Objects.requireNonNull(settingsResolver.settingsOf(file, source));
      step = Check.PARSING;
      Document document = parser.parse(source, settings);
      Optional<Check> failed = firstFailure(bytes, source, document);
      if (failed.isEmpty()) {
        return new OrgText(fingerprint, document, settings, loneCarriageReturns(source));
      }
      step = failed.get();
    } catch (RuntimeException e) {
      // The step reached says what failed; the message of a foreign exception may hold content.
    }
    return new DisplayText(bytes, fingerprint, new NotLossless(step));
  }

  /** Returns the first check of SAFETY S1 and S2 that does not hold. */
  static Optional<Check> firstFailure(byte[] bytes, SourceText decoded, Document document) {
    if (!document.text().equals(decoded.text())) {
      return Optional.of(Check.TEXT);
    }
    if (Tiling.firstDefect(document).isPresent()) {
      return Optional.of(Check.TILING);
    }
    return Arrays.equals(Utf8.encode(document.text()), bytes)
        ? Optional.empty()
        : Optional.of(Check.ENCODING);
  }

  private static Optional<ReadOnlyReason> loneCarriageReturns(SourceText source) {
    LineEndings endings = source.lineEndings();
    return endings.style() == LineEndings.Style.NONE && endings.loneCarriageReturns() > 0
        ? Optional.of(new LoneCarriageReturns(endings.loneCarriageReturns()))
        : Optional.empty();
  }

  public Document document() {
    return document;
  }

  public SourceText source() {
    return document.source();
  }

  /** The settings the document was parsed with. */
  public SyntaxSettings settings() {
    return settings;
  }

  @Override
  public Optional<Fingerprint> fingerprint() {
    return Optional.of(fingerprint);
  }

  @Override
  public Optional<ReadOnlyReason> readOnlyReason() {
    return reason;
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "OrgText[" + document + "]";
  }
}
