package orgami.engine.links;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Node;

/**
 * The places of a text where Org reads no link though orgami's own reader, which does not know
 * them, sees plain text: LaTeX fragments and environments, source code and calls in a line, export
 * snippets, citations and expressions of the diary. A link written there breaks a formula or
 * changes code.
 *
 * <p>The rules are those of {@code org-element.el}, but where they need what is around an object to
 * tell, the place is one of them. Each mark that could open an object is taken for itself, also
 * inside another object: what Org reads is always among what is found. So a word may be left out
 * that Org would read as text, and never the reverse. The oracle has both: {@code
 * oracle/cases/links/mentions}.
 *
 * <p>The time is about linear in the length of the text.
 */
final class UnreadPlaces {
  private static final Pattern ENVIRONMENT =
      Pattern.compile("\\\\(begin|end)\\{([a-z0-9*]+)}", Pattern.CASE_INSENSITIVE);
  private static final String DIARY = "%%(";
  private static final String CITATION = "[cite";
  private static final String SOURCE = "src_";
  private static final String CALL = "call_";

  /** In the order of the text; none has a character of another one. */
  private final List<Span> spans;

  private UnreadPlaces(List<Span> found) {
    this.spans = joined(found);
  }

  /** Returns the places of a body: an environment may have several paragraphs. */
  static UnreadPlaces ofBody(SourceText source, Node body) {
    List<Span> found = new ArrayList<>();
    addLines(source.text(), body.span(), found);
    ObjectTexts.of(body).forEach(text -> new Objects(source.text(), text).addTo(found));
    return new UnreadPlaces(found);
  }

  /** Returns the places of a title. */
  static UnreadPlaces ofTitle(SourceText source, Span title) {
    List<Span> found = new ArrayList<>();
    new Objects(source.text(), title).addTo(found);
    return new UnreadPlaces(found);
  }

  /** Returns the places of the text of an entry, title and body, or of that before all entries. */
  static UnreadPlaces of(FileOutline file, Optional<EntryInfo> entry) {
    SourceText source = file.file().document().source();
    List<Span> found = new ArrayList<>();
    entry
        .flatMap(one -> one.entry().headline().title())
        .ifPresent(title -> found.addAll(ofTitle(source, title).spans));
    Optional<? extends Node> body =
        entry.isPresent() ? entry.get().entry().section() : file.file().document().zerothSection();
    body.ifPresent(node -> found.addAll(ofBody(source, node).spans));
    return new UnreadPlaces(found);
  }

  /**
   * Returns each place by itself, also those that are inside another one, in the order of the text.
   *
   * @param lines the body, where whole lines may be such a place
   * @param objects the texts that have objects
   */
  static List<Span> each(String text, Optional<Span> lines, List<Span> objects) {
    List<Span> found = new ArrayList<>();
    lines.ifPresent(body -> addLines(text, body, found));
    objects.forEach(one -> new Objects(text, one).addTo(found));
    found.sort(Comparator.comparingInt(Span::start).thenComparingInt(Span::end));
    return found;
  }

  /** Returns whether a text has no character of any of the places. */
  boolean leave(Span text) {
    int low = 0;
    int high = spans.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (spans.get(middle).end() <= text.start()) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low == spans.size() || spans.get(low).start() >= text.end();
  }

  /**
   * Returns whether these places are those that were there before some words became a longer text,
   * and that text has nothing of them.
   */
  boolean areThoseOf(UnreadPlaces before, Span words, Span longer) {
    if (!before.leave(words) || !leave(longer)) {
      return false;
    }
    int by = longer.length() - words.length();
    return spans.equals(
        before.spans.stream()
            .map(span ->
                span.start() < words.end() ? span : new Span(span.start() + by, span.end() + by))
            .toList());
  }

  private static List<Span> joined(List<Span> found) {
    List<Span> joined = new ArrayList<>();
    found.stream()
        .sorted(Comparator.comparingInt(Span::start))
        .forEach(span -> {
          if (joined.isEmpty() || joined.getLast().end() <= span.start()) {
            joined.add(span);
          } else if (joined.getLast().end() < span.end()) {
            joined.add(new Span(joined.removeLast().start(), span.end()));
          }
        });
    return List.copyOf(joined);
  }

  // --- Whole lines -----------------------------------------------------------

  /**
   * Adds the environments and the expressions of the diary, which are elements.
   *
   * <p>Org wants {@code \begin{name}} at the start of a line, and an {@code \end{name}} after it
   * that ends a line, before the end of what holds it. Here it may start anywhere, as after a
   * bullet, and an end inside a line will do if there is no other one.
   */
  private static void addLines(String text, Span body, List<Span> found) {
    Matcher marks = ENVIRONMENT.matcher(text).region(body.start(), body.end());
    List<Integer> starts = new ArrayList<>();
    List<Integer> ends = new ArrayList<>();
    List<String> names = new ArrayList<>();
    while (marks.find()) {
      starts.add(marks.start());
      // Only the end of an environment has one here.
      ends.add(marks.group(1).equalsIgnoreCase("end") ? marks.end() : -1);
      names.add(marks.group(2).toLowerCase(Locale.ROOT));
    }
    Map<String, Integer> next = new HashMap<>();
    Map<String, Integer> nextOfLine = new HashMap<>();
    for (int i = starts.size() - 1; i >= 0; i--) {
      String name = names.get(i);
      int end = ends.get(i);
      if (end >= 0) {
        next.put(name, end);
        if (endsLine(text, end, body.end())) {
          nextOfLine.put(name, end);
        }
      } else if (next.containsKey(name)) {
        found.add(new Span(starts.get(i), nextOfLine.getOrDefault(name, next.get(name))));
      }
    }
    for (int at = text.indexOf(DIARY, body.start(), body.end());
        at >= 0;
        at = text.indexOf(DIARY, at + 1, body.end())) {
      if (at == 0 || text.charAt(at - 1) == '\n') {
        int end = text.indexOf('\n', at, body.end());
        found.add(new Span(at, end < 0 ? body.end() : end));
      }
    }
  }

  private static boolean endsLine(String text, int from, int limit) {
    int at = from;
    while (at < limit && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) {
      at++;
    }
    return at == limit || isLineEnd(text.charAt(at));
  }

  private static boolean isLineEnd(char c) {
    return c == '\n' || c == '\r';
  }

  private static boolean isBlank(char c) {
    return c == ' ' || c == '\t' || isLineEnd(c);
  }

  // --- In a line -------------------------------------------------------------

  /** The objects of a paragraph, a title, a term or a cell. */
  private static final class Objects {
    private final String text;
    private final int start;
    private final int end;
    private final Next dollar;
    private final Next dollars;
    private final Next round;
    private final Next square;
    private final Next snippetEnd;
    private final Next nameEnd;
    private final Next citationKey;
    private final Pairs curlyPairs;
    private final Pairs squarePairs;
    private final Pairs roundPairs;

    Objects(String text, Span span) {
      this.text = text;
      this.start = span.start();
      this.end = span.end();
      this.dollar = new Next(at -> text.charAt(at) == '$');
      this.dollars = new Next(at -> has("$$", at));
      this.round = new Next(at -> has("\\)", at));
      this.square = new Next(at -> has("\\]", at));
      this.snippetEnd = new Next(at -> has("@@", at));
      this.nameEnd =
          new Next(at -> isBlank(text.charAt(at)) || "[{(".indexOf(text.charAt(at)) >= 0);
      this.citationKey =
          new Next(at -> text.charAt(at) == '@' && at + 1 < end && !isBlank(text.charAt(at + 1)));
      this.curlyPairs = new Pairs('{', '}');
      this.squarePairs = new Pairs('[', ']');
      this.roundPairs = new Pairs('(', ')');
    }

    void addTo(List<Span> found) {
      for (int at = start; at < end; at++) {
        int close =
            switch (text.charAt(at)) {
              case '$' -> dollarEnd(at);
              case '\\' -> backslashEnd(at);
              case 's' -> sourceEnd(at);
              case 'c' -> callEnd(at);
              case '@' -> snippetEnd(at);
              case '[' -> citationEnd(at);
              default -> -1;
            };
        if (close >= 0) {
          found.add(new Span(at, close));
        }
      }
    }

    private boolean has(String mark, int at) {
      return at + mark.length() <= end && text.startsWith(mark, at);
    }

    /**
     * After {@code $$}, the next one. Else no dollar before it, no blank or punctuation inside, and
     * no letter or digit after the next dollar: Org asks for a character of some classes there.
     */
    private int dollarEnd(int at) {
      if (has("$$", at)) {
        int close = dollars.from(at + 2);
        return close < 0 ? -1 : close + 2;
      }
      if (at > start && text.charAt(at - 1) == '$'
          || at + 1 >= end
          || isBlank(text.charAt(at + 1))
          || ",.;".indexOf(text.charAt(at + 1)) >= 0) {
        return -1;
      }
      int close = dollar.from(at + 1);
      if (close < 0
          || isBlank(text.charAt(close - 1))
          || ",.".indexOf(text.charAt(close - 1)) >= 0) {
        return -1;
      }
      return close + 1 < end && Character.isLetterOrDigit(text.codePointAt(close + 1))
          ? -1
          : close + 1;
    }

    /** A formula in brackets, or a command with its arguments, which has no end to look for. */
    private int backslashEnd(int at) {
      if (has("\\(", at) || has("\\[", at)) {
        int close = (text.charAt(at + 1) == '(' ? round : square).from(at + 2);
        return close < 0 ? -1 : close + 2;
      }
      int last = at + 1;
      while (last < end && isAsciiLetter(text.charAt(last))) {
        last++;
      }
      if (last == at + 1) {
        return -1;
      }
      if (has("*", last)) {
        last++;
      }
      for (int next = argumentEnd(last); next >= 0; next = argumentEnd(last)) {
        last = next;
      }
      return last;
    }

    /** Brackets on one line, without other ones inside. */
    private int argumentEnd(int at) {
      if (!has("[", at) && !has("{", at)) {
        return -1;
      }
      String others = text.charAt(at) == '[' ? "[{}" : "{";
      char close = text.charAt(at) == '[' ? ']' : '}';
      for (int next = at + 1; next < end; next++) {
        char c = text.charAt(next);
        if (c == close) {
          return next + 1;
        }
        if (c == '\n' || others.indexOf(c) >= 0) {
          return -1;
        }
      }
      return -1;
    }

    /** {@code src_language[header]{code}}: brackets are counted, whatever is between them. */
    private int sourceEnd(int at) {
      if (!has(SOURCE, at)) {
        return -1;
      }
      int name = nameEnd(at + SOURCE.length(), '(');
      if (name < 0) {
        return -1;
      }
      int code = squarePairs.after(name);
      return has("{", code) ? curlyPairs.closed(code) : -1;
    }

    /** {@code call_name[header](arguments)[header]}. */
    private int callEnd(int at) {
      if (!has(CALL, at)) {
        return -1;
      }
      int name = nameEnd(at + CALL.length(), '{');
      if (name < 0) {
        return -1;
      }
      int arguments = squarePairs.after(name);
      int close = has("(", arguments) ? roundPairs.closed(arguments) : -1;
      return close < 0 ? -1 : squarePairs.after(close);
    }

    /**
     * Returns where the name of a language or of a block ends.
     *
     * @param inName the one of the opening brackets that is a character of the name
     */
    private int nameEnd(int from, char inName) {
      int at = nameEnd.from(from);
      while (at >= 0 && text.charAt(at) == inName) {
        at = nameEnd.from(at + 1);
      }
      return at <= from || isBlank(text.charAt(at)) ? -1 : at;
    }

    private int snippetEnd(int at) {
      if (!has("@@", at)) {
        return -1;
      }
      int name = at + 2;
      while (name < end
          && (isAsciiLetter(text.charAt(name))
              || text.charAt(name) >= '0' && text.charAt(name) <= '9'
              || text.charAt(name) == '-')) {
        name++;
      }
      int close = name > at + 2 && has(":", name) ? snippetEnd.from(name + 1) : -1;
      return close < 0 ? -1 : close + 2;
    }

    /** {@code [cite/style:text @key text]}, with one key at least. */
    private int citationEnd(int at) {
      if (at + CITATION.length() >= end
          || !text.regionMatches(true, at, CITATION, 0, CITATION.length())) {
        return -1;
      }
      int colon = at + CITATION.length();
      if (has("/", colon)) {
        while (colon < end
            && (Character.isLetterOrDigit(text.charAt(colon))
                || Character.isSurrogate(text.charAt(colon))
                || "/_-".indexOf(text.charAt(colon)) >= 0)) {
          colon++;
        }
      }
      int close = has(":", colon) ? squarePairs.closed(at) : -1;
      int key = close < 0 ? -1 : citationKey.from(colon + 1);
      return key >= 0 && key < close ? close : -1;
    }

    private static boolean isAsciiLetter(char c) {
      return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /**
     * Finds the next offset that satisfies a condition, without a second look at what it passed.
     */
    private final class Next {
      private final IntPredicate condition;
      private int from = -1;
      private int found = -1;

      Next(IntPredicate condition) {
        this.condition = condition;
      }

      /** Returns the first offset that is {@code offset} or after it, or -1. */
      int from(int offset) {
        if (from < 0 || offset < from || found >= 0 && offset > found) {
          from = offset;
          found = offset;
          while (found < end && !condition.test(found)) {
            found++;
          }
          found = found < end ? found : -1;
        }
        return found;
      }
    }

    /** Which bracket closes which, when only those of one kind count. */
    private final class Pairs {
      private final char open;
      private final char close;
      private int[] ends;

      Pairs(char open, char close) {
        this.open = open;
        this.close = close;
      }

      /** Returns where the pair that opens at an offset ends, or -1. */
      int closed(int at) {
        if (ends == null) {
          ends = new int[end - start];
          int[] waiting = new int[end - start];
          int depth = 0;
          for (int i = start; i < end; i++) {
            if (text.charAt(i) == open) {
              waiting[depth++] = i;
            } else if (text.charAt(i) == close && depth > 0) {
              ends[waiting[--depth] - start] = i + 1;
            }
          }
        }
        int closed = ends[at - start];
        return closed == 0 ? -1 : closed;
      }

      /** Returns the end of the pair that opens at an offset, or the offset if none does. */
      int after(int at) {
        int closed = at < end && text.charAt(at) == open ? closed(at) : -1;
        return closed < 0 ? at : closed;
      }
    }
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "UnreadPlaces[" + spans.size() + "]";
  }
}
