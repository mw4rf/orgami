package orgami.orgcore.fuzz;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import orgami.orgcore.Fixtures;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * A part of {@code org-core} with the inputs it is given and what must hold for them.
 *
 * @param bytes whether an input stands for bytes, one per character
 * @param check throws if the input breaks a property
 */
record FuzzTarget(
    String name,
    boolean bytes,
    Function<RandomGenerator, String> generator,
    Consumer<String> check) {

  /** Names that a headline can only have if the settings say so, some of which look like syntax. */
  static final SyntaxSettings ODD_SETTINGS =
      new SyntaxSettings(
          Set.of("TODO", "DONE", "WAITING", "\u00C9T\u00C9", "COMMENT", "[#A]", ":a:", "*"));

  private static final List<String> FIXTURES =
      Fixtures.all().stream().map(path -> Fixtures.source(path).text()).toList();

  /** What the parsers look at, so that random texts have structure. */
  private static final List<String> TOKENS =
      List.of(
          "*",
          "* ",
          "** ",
          "\n",
          "\n",
          "\n",
          "\r\n",
          "\r",
          " ",
          " ",
          "\t",
          ":",
          "::",
          ":a:",
          "[",
          "]",
          "[[",
          "]]",
          "][",
          "<",
          ">",
          "<<",
          ">>",
          "-",
          "+",
          "#",
          "#+",
          "|",
          "|-",
          "(",
          ")",
          "{{{",
          "}}}",
          "\\",
          "=",
          "~",
          "_",
          "/",
          "%",
          "@",
          "[#A]",
          "[#1",
          "TODO",
          "DONE ",
          "COMMENT",
          "SCHEDULED:",
          "DEADLINE: ",
          "CLOSED:",
          "<2026-12-02 Wed>",
          "[2026-12-02",
          " 13:00",
          "-18:00",
          " +1w",
          " -3d",
          "--",
          "<%%(",
          "9",
          "\n:PROPERTIES:\n",
          ":END:",
          "\n:END:\n",
          "\n:D:\n",
          "\n:K+: v",
          "\nCLOCK: [2026-12-02]",
          " =>  1:00",
          "\n#+begin_quote",
          "\n#+end_quote",
          "\n#+begin_src",
          "\n#+end_src\n",
          "\n#+begin_x\n",
          "\n#+end_x\n",
          "\n#+begin_verse\n",
          "\n#+end_verse\n",
          "\n#+K: v",
          "\n#+TBLFM: ",
          "\n- ",
          "\n  - [ ] ",
          "\n 1. [@2]",
          " :: ",
          "\n|",
          "\n[fn:1]",
          "[fn:",
          "[fn::",
          "[1/2]",
          "\n# ",
          "\n: ",
          "\n-----",
          "https:",
          "file:",
          "id:",
          "//x",
          "State \"A\" from \"B\"",
          "\u00E9",
          "e\u0301",
          "\u00A0",
          "\u200B",
          "\uFEFF",
          "\uD83D\uDE00",
          "\uD83D",
          "\uDE00",
          "\u05D0",
          "\0",
          "\u2028",
          "x",
          "abc ");

  static List<FuzzTarget> all() {
    return List.of(parser(new DocumentProperties()), inline(), timestamp(), diary(), codec());
  }

  static Optional<FuzzTarget> named(String name) {
    return all().stream().filter(target -> target.name().equals(name)).findFirst();
  }

  static FuzzTarget parser(DocumentProperties properties) {
    return new FuzzTarget(
        "parser",
        false,
        FuzzTarget::documentText,
        text -> {
          SourceText source = SourceText.of(text);
          properties.check(source, SyntaxSettings.DEFAULTS);
          properties.check(source, ODD_SETTINGS);
          CodecProperties.checkText(source);
        });
  }

  static FuzzTarget inline() {
    return inline(new InlineProperties());
  }

  static FuzzTarget inline(InlineProperties properties) {
    return new FuzzTarget(
        "inline",
        false,
        random -> sized(random, OrgGrammar::inline),
        text -> {
          SourceText source = SourceText.of(text);
          int length = text.length();
          properties.check(source, new Span(0, length));
          // The text around a span is not to be looked at beyond its end.
          properties.check(source, new Span(0, boundary(source, length - length / 3)));
          int start = boundary(source, length / 4);
          properties.check(source, new Span(start, boundary(source, length - length / 4)));
        });
  }

  /** Returns an offset, or the one after it if it is between the halves of a character. */
  private static int boundary(SourceText source, int offset) {
    return InlineProperties.notInPair(source, offset) ? offset : offset + 1;
  }

  static FuzzTarget timestamp() {
    return new FuzzTarget(
        "timestamp",
        false,
        random -> sized(random, OrgGrammar::timestamp),
        TimestampProperties::check);
  }

  static FuzzTarget diary() {
    return new FuzzTarget(
        "diary",
        false,
        random -> sized(random, DiaryProperties::expression),
        DiaryProperties::check);
  }

  static FuzzTarget codec() {
    return new FuzzTarget(
        "codec",
        true,
        FuzzTarget::byteText,
        text -> CodecProperties.checkBytes(text.getBytes(StandardCharsets.ISO_8859_1)));
  }

  String input(long seed) {
    return generator.apply(new SplittableRandom(seed));
  }

  /** Returns the bytes that keep an input exactly: a text may have unpaired surrogates. */
  byte[] encode(String input) {
    return input.getBytes(bytes ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16BE);
  }

  private static String documentText(RandomGenerator random) {
    return sized(
        random,
        generator ->
            switch (generator.nextInt(4)) {
              case 0 -> Mutator.mutate(generator, fixture(generator), fixture(generator));
              case 1 ->
                  Mutator.mutate(generator, OrgGrammar.document(generator), fixture(generator));
              default -> OrgGrammar.document(generator);
            });
  }

  /** Returns some lines of a fixture; seldom all of them, as the demo file is long. */
  private static String fixture(RandomGenerator random) {
    String text = FIXTURES.get(random.nextInt(FIXTURES.size()));
    if (random.nextInt(50) == 0) {
      return text;
    }
    SourceText source = SourceText.of(text);
    int first = random.nextInt(source.lineCount());
    int last = Math.min(source.lineCount() - 1, first + random.nextInt(40));
    return text.substring(source.lineStart(first), source.lineEnd(last));
  }

  /** Returns a text of the generator, of random tokens or of random characters, or a long one. */
  private static String sized(RandomGenerator random, Function<RandomGenerator, String> generator) {
    return switch (random.nextInt(8)) {
      case 0 -> tokens(random, random.nextInt(60));
      case 1 -> characters(random);
      case 2 -> random.nextInt(20) == 0 ? repeated(random, generator) : tokens(random, 12);
      default -> generator.apply(random);
    };
  }

  private static String tokens(RandomGenerator random, int count) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < count; i++) {
      text.append(TOKENS.get(random.nextInt(TOKENS.size())));
    }
    return text.toString();
  }

  private static String characters(RandomGenerator random) {
    // ASCII, the first scripts, or any UTF-16 unit.
    int bound = List.of(0x80, 0x800, 0x10000).get(random.nextInt(3));
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(100); i > 0; i--) {
      text.append((char) random.nextInt(bound));
    }
    return text.toString();
  }

  /** Something short again and again: a scan that starts anew each time shows in the time taken. */
  private static String repeated(
      RandomGenerator random, Function<RandomGenerator, String> generator) {
    String unit = tokens(random, random.nextInt(1, 5));
    String start = random.nextBoolean() ? tokens(random, 2) : generator.apply(random);
    String end = random.nextBoolean() ? "" : tokens(random, 3);
    int length = 1 << random.nextInt(14, 19);
    return start + unit.repeat(length / unit.length()) + end;
  }

  private static String byteText(RandomGenerator random) {
    if (random.nextInt(4) == 0) {
      byte[] bytes = new byte[random.nextInt(40)];
      random.nextBytes(bytes);
      return new String(bytes, StandardCharsets.ISO_8859_1);
    }
    String text = sized(random, FuzzTarget::documentText);
    // Encoding replaces an unpaired surrogate, so the bytes are valid here.
    String bytes = new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    return random.nextBoolean() || bytes.isEmpty() ? bytes : damaged(random, bytes);
  }

  /** Changes, removes or adds some bytes. */
  private static String damaged(RandomGenerator random, String bytes) {
    StringBuilder result = new StringBuilder(bytes);
    for (int i = random.nextInt(1, 4); i > 0 && !result.isEmpty(); i--) {
      int at = random.nextInt(result.length());
      switch (random.nextInt(3)) {
        case 0 -> result.setCharAt(at, (char) random.nextInt(0x100));
        case 1 -> result.deleteCharAt(at);
        default -> result.insert(at, (char) random.nextInt(0x80, 0x100));
      }
    }
    return result.toString();
  }
}
