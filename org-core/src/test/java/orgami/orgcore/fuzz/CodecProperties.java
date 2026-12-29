package orgami.orgcore.fuzz;

import static orgami.orgcore.fuzz.PropertyViolation.require;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.OptionalInt;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.TextPosition;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.text.Utf8.Decoded;

/** What must hold for any bytes and for the text they hold, if they do (SAFETY S1). */
final class CodecProperties {
  private CodecProperties() {}

  static void checkBytes(byte[] bytes) {
    // The decoder of the platform replaces what is not valid, so the bytes come back only if all
    // is.
    byte[] replaced = new String(bytes, StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_8);
    boolean valid = Arrays.equals(bytes, replaced);
    switch (TimeBudget.DEFAULT.run("decode", bytes.length, () -> Utf8.decode(bytes))) {
      case Decoded.Valid(SourceText source) -> {
        require(valid, "codec accepts invalid bytes", 0);
        require(Arrays.equals(bytes, Utf8.encode(source.text())), "codec round trip", 0);
        checkText(source);
      }
      case Decoded.Invalid(int offset) -> {
        require(!valid, "codec rejects valid bytes", offset);
        require(offset >= 0 && offset < bytes.length, "codec offset", offset);
        boolean soundBefore = Utf8.decode(Arrays.copyOf(bytes, offset)) instanceof Decoded.Valid;
        require(soundBefore, "codec first invalid offset", offset);
      }
    }
  }

  /** Checks the index of lines and the encoding of a text, which may have unpaired surrogates. */
  static void checkText(SourceText source) {
    String text = source.text();
    OptionalInt unpaired = Utf8.firstUnpairedSurrogate(text);
    require(
        unpaired.isEmpty() == StandardCharsets.UTF_8.newEncoder().canEncode(text),
        "codec unpaired surrogate",
        unpaired.orElse(0));

    int covered = 0;
    int terminated = 0;
    for (int line = 0; line < source.lineCount(); line++) {
      int start = source.lineStart(line);
      int contentEnd = source.lineContentEnd(line);
      int end = source.lineEnd(line);
      require(start == covered && end > start, "lines tile", start);
      require(contentEnd >= start && contentEnd <= end, "line content", start);
      int newline = text.indexOf('\n', start);
      require(newline < 0 ? end == text.length() : end == newline + 1, "line end", start);
      terminated += newline < 0 ? 0 : 1;
      covered = end;
    }
    require(covered == text.length(), "lines tile", covered);

    LineEndings endings = source.lineEndings();
    require(
        endings.lineFeeds() + endings.carriageReturnLineFeeds() == terminated, "line endings", 0);
    long carriageReturns = text.chars().filter(c -> c == '\r').count();
    require(
        endings.carriageReturnLineFeeds() + endings.loneCarriageReturns() == carriageReturns,
        "line endings",
        0);

    int step = Math.max(1, text.length() / 100);
    for (int offset = 0; offset <= text.length(); offset += step) {
      TextPosition position = source.positionAt(offset);
      require(source.offsetOf(position) == offset, "position", offset);
    }
  }
}
