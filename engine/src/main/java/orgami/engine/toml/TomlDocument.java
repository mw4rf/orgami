package orgami.engine.toml;

import java.util.List;
import orgami.engine.phrase.Phrase;

/**
 * The content of a TOML text.
 *
 * @param root what could be read; incomplete when there are errors
 * @param errors the syntax errors, in the order of the text
 * @param comments the text of every comment
 */
public record TomlDocument(TomlNode.Table root, List<SyntaxError> errors, List<String> comments) {
  public TomlDocument {
    errors = List.copyOf(errors);
    comments = List.copyOf(comments);
  }

  /** A breach of the TOML syntax. */
  public record SyntaxError(SourcePosition position, Phrase what) {}
}
