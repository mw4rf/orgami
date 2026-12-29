package orgami.app.editor.org;

import java.util.Locale;
import java.util.Optional;

/**
 * Finds what to colour in the code of one language, line after line. It only reads: nothing is
 * executed (DEC-034). What is behind this interface may be replaced by a grammar engine
 * (plan/DEPENDENCIES.md, Source-block highlighting).
 */
interface CodeTokeniser {
  /** The state before the first line of a block. */
  int START = 0;

  /** Gets the ranges of a line, in order and without overlap. */
  @FunctionalInterface
  interface Sink {
    void add(int start, int end, String styleClass);
  }

  /**
   * Reads one line.
   *
   * @param state what the line before returned, or {@link #START}
   * @return the state at the end of the line, such as being in a comment that goes on
   */
  int read(String text, int start, int end, int state, Sink sink);

  /** Returns the tokeniser of a language, by the name written after {@code #+begin_src}. */
  static Optional<CodeTokeniser> of(String language) {
    return Optional.ofNullable(CodeGrammar.BY_NAME.get(language.toLowerCase(Locale.ROOT)));
  }
}
