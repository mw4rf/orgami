package orgami.app.journal;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.query.QueryError;

/**
 * Two more ways to write a query in the field of the search page, each the same as a filter of the
 * search language (plan/UI.md §4): {@code :oak:} is {@code tag:oak}, and the words of a period, as
 * {@code this week}, are {@code date:this-week}. This is the only place that knows them: whatever
 * comes after it, a saved view included, has the usual spelling. Immutable.
 *
 * <p>The words of a period are those of the language of the interface and the English ones, without
 * regard to letter case and accents. Between quotes they are a text, as every word of the language
 * is.
 */
public final class SearchWords {
  /** What {@code date:} calls the periods that have words of their own. */
  static final List<String> PERIODS =
      List.of(
          "today",
          "tomorrow",
          "yesterday",
          "this-week",
          "next-week",
          "last-week",
          "this-month",
          "next-month",
          "last-month",
          "this-year",
          "next-year",
          "last-year");

  /** What Org lets a tag be made of. */
  private static final Pattern TAG = Pattern.compile(":([\\p{L}\\p{N}_@#%]+):");

  /** They join conditions, and are none. */
  private static final Set<String> JOINS = Set.of("and", "or", "not");

  private static final Pattern MARKS = Pattern.compile("\\p{M}+");

  /** The words of a period, in the form that {@link #fold} gives. */
  private record Phrase(List<String> words, String period) {}

  /** The longest first: some start with the words of others. */
  private final List<Phrase> phrases;

  public SearchWords(Messages messages) {
    Messages english = Messages.load(Messages.Language.ENGLISH);
    this.phrases =
        PERIODS.stream()
            .flatMap(period ->
                Stream.of(english, messages)
                    .flatMap(some -> Stream.of(some.text("search.period." + period).split("\\|")))
                    .map(words -> new Phrase(List.of(fold(words).split(" ")), period)))
            .distinct()
            .sorted(Comparator.comparingInt((Phrase phrase) -> phrase.words().size()).reversed())
            .toList();
  }

  /** A part of a text, from one offset up to another. */
  public record Part(int start, int end) {}

  /** A part that is written otherwise in the query. */
  private record Change(Part typed, Part written) {}

  /**
   * What was typed.
   *
   * @param query the same in the search language
   * @param conditions the parts of the typed text that are each a condition, in order
   */
  public record Read(String query, List<Part> conditions, List<Change> changes) {
    /** Returns an error of the query as one of the text that was typed. */
    public QueryError inTyped(QueryError error) {
      Part start = typed(error.offset());
      Part end = error.length() == 0 ? start : typed(error.offset() + error.length() - 1);
      return new QueryError(
          error.kind(), start.start(), error.length() == 0 ? 0 : end.end() - start.start());
    }

    /** Returns the character that is at a place of the query, or all that was written otherwise. */
    private Part typed(int offset) {
      int shift = 0;
      for (Change change : changes) {
        if (offset < change.written().start()) {
          break;
        }
        if (offset < change.written().end()) {
          return change.typed();
        }
        shift = change.typed().end() - change.written().end();
      }
      return new Part(offset + shift, offset + shift + 1);
    }

    /** Describes the size only: a query may have words of the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Read[conditions=" + conditions.size() + "]";
    }
  }

  /** Reads what is typed, whatever it is. */
  public Read read(String text) {
    List<Part> parts = parts(text);
    StringBuilder query = new StringBuilder();
    List<Part> conditions = new ArrayList<>();
    List<Change> changes = new ArrayList<>();
    int copied = 0;
    for (int i = 0; i < parts.size(); i++) {
      Part part = parts.get(i);
      String word = text.substring(part.start(), part.end());
      if (JOINS.contains(word)) {
        continue;
      }
      Optional<Phrase> phrase = phrase(text, parts, i);
      Optional<String> filter =
          phrase
              .map(found -> "date:" + found.period())
              .or(() ->
                  Optional.of(TAG.matcher(word))
                      .filter(tag -> tag.matches())
                      .map(tag -> "tag:" + tag.group(1)));
      if (phrase.isPresent()) {
        i += phrase.get().words().size() - 1;
        part = new Part(part.start(), parts.get(i).end());
      }
      conditions.add(part);
      if (filter.isPresent()) {
        query.append(text, copied, part.start());
        int start = query.length();
        query.append(filter.get());
        changes.add(new Change(part, new Part(start, query.length())));
        copied = part.end();
      }
    }
    query.append(text, copied, text.length());
    return new Read(query.toString(), List.copyOf(conditions), List.copyOf(changes));
  }

  /** Returns the period whose words start at a part, with nothing but space between them. */
  private Optional<Phrase> phrase(String text, List<Part> parts, int first) {
    return phrases.stream()
        .filter(phrase -> {
          int size = phrase.words().size();
          if (first + size > parts.size()) {
            return false;
          }
          for (int i = 0; i < size; i++) {
            Part part = parts.get(first + i);
            if (!fold(text.substring(part.start(), part.end())).equals(phrase.words().get(i))
                || i > 0
                    && !text.substring(parts.get(first + i - 1).end(), part.start())
                        .chars()
                        .allMatch(c -> isSpace((char) c))) {
              return false;
            }
          }
          return true;
        })
        .findFirst();
  }

  /** Returns the words with their quoted values, as the search language cuts them. */
  private static List<Part> parts(String text) {
    List<Part> parts = new ArrayList<>();
    int at = 0;
    while (at < text.length()) {
      char c = text.charAt(at);
      if (isSpace(c) || c == '(' || c == ')') {
        at++;
        continue;
      }
      int start = at;
      boolean filter = false;
      if (c == '"') {
        at = afterQuotes(text, at);
      } else {
        while (at < text.length() && !endsWord(text.charAt(at))) {
          filter |= text.charAt(at) == ':';
          at++;
          if (filter && at < text.length() && text.charAt(at) == '"') {
            // The name or the value of a property, or the value of another filter.
            at = afterQuotes(text, at);
          }
        }
      }
      parts.add(new Part(start, at));
    }
    return parts;
  }

  private static int afterQuotes(String text, int start) {
    int at = start + 1;
    while (at < text.length() && text.charAt(at) != '"') {
      at += text.charAt(at) == '\\' ? 2 : 1;
    }
    return Math.min(at + 1, text.length());
  }

  private static boolean endsWord(char c) {
    return isSpace(c) || c == '(' || c == ')' || c == '"';
  }

  private static boolean isSpace(char c) {
    return Character.isWhitespace(c) || Character.isSpaceChar(c);
  }

  private static String fold(String text) {
    return MARKS
        .matcher(Normalizer.normalize(text.replace('’', '\''), Normalizer.Form.NFD))
        .replaceAll("")
        .toLowerCase(Locale.ROOT);
  }
}
