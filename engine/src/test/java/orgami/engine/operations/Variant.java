package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Predicate;

/** The same file with other line endings, mark or end of file. */
enum Variant {
  CRLF(texts -> texts.before().indexOf('\r') < 0 && texts.before().indexOf('\n') >= 0) {
    @Override
    Texts of(Texts texts) {
      return new Texts(texts.before().replace("\n", "\r\n"), texts.after().replace("\n", "\r\n"));
    }
  },
  /** Any change adds the newline; without one the file stays as it is. */
  NO_FINAL_NEWLINE(texts -> texts.before().matches("(?s).*[^\r\n]\n")) {
    @Override
    Texts of(Texts texts) {
      String before = texts.before().substring(0, texts.before().length() - 1);
      return new Texts(before, texts.changes() ? texts.after() : before);
    }
  },
  BYTE_ORDER_MARK(texts -> !texts.before().startsWith("\uFEFF")) {
    @Override
    Texts of(Texts texts) {
      return new Texts("\uFEFF" + texts.before(), "\uFEFF" + texts.after());
    }
  },
  /** One line of the file ends otherwise; new lines get the ending of the others. */
  MIXED(texts -> texts.before().indexOf('\r') < 0 && texts.before().endsWith("\n")) {
    @Override
    Texts of(Texts texts) {
      return new Texts(texts.before() + "* zz\r\n", texts.after() + "* zz\r\n");
    }
  },
  /**
   * Every line of the case is of the other kind; what is not new keeps its ending. Only for a text
   * without tags, drawers, blank lines and blanks at the end of a line: the carriage return is then
   * a character of the line, and hides them from Emacs and from orgami (plan/SAFETY.md §2).
   */
  MIXED_CARRIAGE_RETURNS(texts ->
      MIXED.applies(texts)
          && texts.before().lines().noneMatch(line -> line.isBlank() || line.matches(".*[: \t]"))) {
    @Override
    Texts of(Texts texts) {
      return new Texts(texts.before().replace("\n", "\r\n") + "* zz\n", texts.after() + "* zz\n");
    }

    @Override
    void check(Texts texts, String text) {
      assertEquals(texts.after(), text.replace("\r\n", "\n"));
      List<String> old = List.of(texts.before().split("(?<=\n)"));
      for (String line : text.split("(?<=\n)")) {
        String other = line.endsWith("\r\n") ? line : line.replace("\n", "\r\n");
        // A line that is there before and after has its ending; a new one has a newline alone.
        assertTrue(old.contains(line) || !old.contains(other) || line.equals("* zz\n"));
      }
    }
  };

  /** A file before a change and as it must be after it. */
  record Texts(String before, String after) {
    boolean changes() {
      return !before.equals(after);
    }
  }

  private final Predicate<Texts> applies;

  Variant(Predicate<Texts> applies) {
    this.applies = applies;
  }

  boolean applies(Texts texts) {
    return applies.test(texts);
  }

  abstract Texts of(Texts texts);

  /** Compares the result with what {@link #of} gave. */
  void check(Texts texts, String text) {
    assertEquals(texts.after(), text);
  }
}
