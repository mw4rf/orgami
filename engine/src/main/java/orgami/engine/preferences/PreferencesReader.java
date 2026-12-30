package orgami.engine.preferences;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.util.List;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlSyntax;
import orgami.engine.toml.tomlj.TomljSyntax;

/**
 * Turns the content of a preferences file into {@link Preferences}. Total and pure: it opens no
 * file, and whatever is wrong with the content is in the result. An empty text gives the defaults.
 */
public final class PreferencesReader {
  static final TomlSyntax SYNTAX = new TomljSyntax();

  /** What some editors put at the start of a file; TOML does not know it. */
  private static final String BYTE_ORDER_MARK = "\ufeff";

  /** Makes a reader, which keeps nothing between two calls. */
  public PreferencesReader() {}

  /** Reads the bytes of a file, which must be valid UTF-8. */
  public PreferencesResult read(byte[] content) {
    CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
    CharBuffer text = CharBuffer.allocate(content.length);
    CoderResult outcome = decoder.decode(ByteBuffer.wrap(content), text, true);
    text.flip();
    if (outcome.isError()) {
      String valid = text.toString();
      int lineStart = valid.lastIndexOf('\n') + 1;
      int line = 1 + (int) valid.chars().filter(c -> c == '\n').count();
      int column = 1 + valid.codePointCount(lineStart, valid.length());
      return invalid(List.of(syntaxError(line, column, Phrase.of(Kind.NOT_UTF_8))));
    }
    return read(text.toString());
  }

  /** Reads a text; a byte order mark at its start is ignored. */
  public PreferencesResult read(String text) {
    TomlDocument document = SYNTAX.parse(text.substring(markLength(text)));
    if (!document.errors().isEmpty()) {
      return invalid(
          document.errors().stream()
              .map(e -> syntaxError(e.position().line(), e.position().column(), e.what()))
              .toList());
    }
    Problems problems = new Problems();
    Preferences preferences = new PreferencesDecoder(problems).decode(document.root());
    return problems.hasErrors()
        ? invalid(problems.sorted())
        : new PreferencesResult(preferences, problems.sorted());
  }

  /**
   * Returns whether a text gives a value itself, where {@link #read} would put a default. False if
   * the text is not TOML.
   */
  public boolean isSet(String text, PreferencePath path) {
    TomlDocument document = SYNTAX.parse(text.substring(markLength(text)));
    return document.errors().isEmpty()
        && PreferencesEditor.find(document.root(), path.steps()).isPresent();
  }

  /** Returns 1 if the text starts with a byte order mark, else 0. */
  static int markLength(String text) {
    return text.startsWith(BYTE_ORDER_MARK) ? 1 : 0;
  }

  private static PreferencesResult invalid(List<PreferenceProblem> problems) {
    return new PreferencesResult(Preferences.DEFAULTS, problems);
  }

  private static PreferenceProblem syntaxError(int line, int column, Phrase message) {
    return new PreferenceProblem(PreferenceProblem.Severity.ERROR, line, column, "", message);
  }
}
