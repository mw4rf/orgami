package orgami.orgcore.inline;

import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * An emphasised text.
 *
 * @param text what is between the two markers
 */
public record Emphasis(Span span, Style style, Span text) implements InlineObject {

  /** How the text is emphasised. */
  public enum Style {
    BOLD('*'),
    ITALIC('/'),
    UNDERLINE('_'),
    STRIKE_THROUGH('+'),
    VERBATIM('='),
    CODE('~');

    private final char marker;

    Style(char marker) {
      this.marker = marker;
    }

    public char marker() {
      return marker;
    }

    /** Returns whether the text is taken as it is, without objects in it. */
    public boolean literal() {
      return this == VERBATIM || this == CODE;
    }

    static Optional<Style> of(char marker) {
      return Optional.ofNullable(
          switch (marker) {
            case '*' -> BOLD;
            case '/' -> ITALIC;
            case '_' -> UNDERLINE;
            case '+' -> STRIKE_THROUGH;
            case '=' -> VERBATIM;
            case '~' -> CODE;
            default -> null;
          });
    }
  }

  @Override
  public Optional<Span> contents() {
    return style.literal() ? Optional.empty() : Optional.of(text);
  }
}
