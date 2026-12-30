package orgami.orgcore.diary;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.diary.DiaryArgument.Constant;
import orgami.orgcore.diary.DiaryArgument.OneOf;
import orgami.orgcore.diary.DiaryArgument.Whole;
import orgami.orgcore.diary.DiaryExpression.Found;

/** Reads one expression from left to right. It never looks beyond its end. */
final class DiaryReader {
  private static final int MOST_DIGITS = 9;

  /** What ends a symbol or a number for the Lisp reader, besides blanks. */
  private static final String DELIMITERS = "()[]\"';`,#";

  private final String text;
  private final int limit;
  private int at;

  DiaryReader(String text, int offset, int limit) {
    this.text = text;
    this.at = offset;
    this.limit = limit;
  }

  Optional<Found> read() {
    if (!take('(')) {
      return Optional.empty();
    }
    skipBlanks();
    Optional<DiaryForm> form = DiaryForm.named(word());
    if (form.isEmpty()) {
      return Optional.empty();
    }
    List<DiaryArgument> arguments = new ArrayList<>();
    skipBlanks();
    while (!take(')')) {
      Optional<? extends DiaryArgument> argument = argument();
      if (argument.isEmpty()) {
        return Optional.empty();
      }
      arguments.add(argument.get());
      skipBlanks();
    }
    return form.get().takes(arguments.size())
        ? Optional.of(new Found(new DiaryExpression(form.get(), arguments), at))
        : Optional.empty();
  }

  private Optional<? extends DiaryArgument> argument() {
    if (take('"')) {
      return string();
    }
    if (take('\'')) {
      return list();
    }
    String word = word();
    return switch (word) {
      case "t" -> Optional.of(Constant.TRUE);
      case "nil" -> Optional.of(Constant.NIL);
      default -> whole(word);
    };
  }

  /** After the opening quote. */
  private Optional<DiaryArgument> string() {
    while (at < limit && text.charAt(at) != '\n') {
      char c = text.charAt(at++);
      if (c == '"') {
        return Optional.of(Constant.TEXT);
      }
      if (c == '\\' && at < limit && text.charAt(at) != '\n') {
        at++;
      }
    }
    return Optional.empty();
  }

  /** After the quote. */
  private Optional<DiaryArgument> list() {
    if (!take('(')) {
      return Optional.empty();
    }
    List<Long> values = new ArrayList<>();
    skipBlanks();
    while (!take(')')) {
      Optional<Whole> value = whole(word());
      if (value.isEmpty()) {
        return Optional.empty();
      }
      values.add(value.get().value());
      skipBlanks();
    }
    return Optional.of(new OneOf(values));
  }

  /** Reads digits, which may have a sign before them and, as Lisp allows, a full stop after. */
  private static Optional<Whole> whole(String word) {
    int start = word.startsWith("-") || word.startsWith("+") ? 1 : 0;
    int end = word.endsWith(".") ? word.length() - 1 : word.length();
    if (end <= start || end - start > MOST_DIGITS) {
      return Optional.empty();
    }
    long value = 0;
    for (int i = start; i < end; i++) {
      char c = word.charAt(i);
      if (c < '0' || c > '9') {
        return Optional.empty();
      }
      value = 10 * value + c - '0';
    }
    return Optional.of(new Whole(word.startsWith("-") ? -value : value));
  }

  /** Returns what is up to the next blank or delimiter, possibly nothing. */
  private String word() {
    int start = at;
    while (at < limit
        && text.charAt(at) > ' '
        && text.charAt(at) != '\u00A0'
        && DELIMITERS.indexOf(text.charAt(at)) < 0) {
      at++;
    }
    return text.substring(start, at);
  }

  private void skipBlanks() {
    while (at < limit && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) {
      at++;
    }
  }

  private boolean take(char wanted) {
    if (at < limit && text.charAt(at) == wanted) {
      at++;
      return true;
    }
    return false;
  }
}
