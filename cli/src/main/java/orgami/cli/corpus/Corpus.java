package orgami.cli.corpus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.TextPosition;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.text.Utf8.Decoded;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Leaf;
import orgami.orgcore.tree.Tiling;
import orgami.orgcore.tree.Trees;

/**
 * Reads files one after the other and keeps what the report says of them: numbers and places. The
 * only thing it does with a file is to read all its bytes, once.
 */
final class Corpus {
  /**
   * Something wrong at a place of a file.
   *
   * @param what a text that never comes from the file
   */
  record Problem(Path file, String what) {}

  record Size(Path file, long bytes, int lines) {}

  private final Path root;
  private final Keywords keywords;
  private final BiFunction<SourceText, SyntaxSettings, Document> parser;

  private final EngineInventory engine;

  final Inventory inventory;
  final Tally lineEndings = new Tally();
  final List<Size> sizes = new ArrayList<>();
  final List<Problem> notUtf8 = new ArrayList<>();
  final List<Problem> unreadable = new ArrayList<>();
  final List<Problem> failures = new ArrayList<>();
  long bytes;
  long lines;
  long characters;
  int byteOrderMarks;
  int withoutFinalNewline;
  int loneCarriageReturns;

  /** Time spent decoding and parsing, without the reading of the files. */
  long nanos;

  Corpus(
      Path root,
      Keywords keywords,
      BiFunction<SourceText, SyntaxSettings, Document> parser,
      EngineInventory engine) {
    this.root = root;
    this.keywords = keywords;
    this.parser = parser;
    this.engine = engine;
    this.inventory = new Inventory(keywords);
    for (LineEndings.Style style : LineEndings.Style.values()) {
      lineEndings.with(style.name());
    }
  }

  void add(Path file) {
    byte[] content;
    try {
      content = Files.readAllBytes(root.resolve(file));
    } catch (IOException e) {
      unreadable.add(new Problem(file, e.getClass().getSimpleName()));
      return;
    }
    long start = System.nanoTime();
    Decoded decoded = Utf8.decode(content);
    nanos += System.nanoTime() - start;
    switch (decoded) {
      case Decoded.Invalid(int offset) ->
          notUtf8.add(new Problem(file, "not UTF-8 at byte " + offset));
      case Decoded.Valid(SourceText source) -> {
        addText(file, content, source);
        engine.add(file, source);
      }
    }
  }

  private void addText(Path file, byte[] content, SourceText source) {
    bytes += content.length;
    lines += source.lineCount();
    characters += source.length();
    sizes.add(new Size(file, content.length, source.lineCount()));
    LineEndings endings = source.lineEndings();
    lineEndings.add(endings.style().name());
    byteOrderMarks += source.length() > 0 && source.charAt(0) == '\uFEFF' ? 1 : 0;
    withoutFinalNewline += source.length() > 0 && !endings.finalNewline() ? 1 : 0;
    loneCarriageReturns += endings.loneCarriageReturns() > 0 ? 1 : 0;

    int difference = Arrays.mismatch(content, Utf8.encode(source.text()));
    if (difference >= 0) {
      failures.add(new Problem(file, "encoding differs at byte " + difference));
    }
    try {
      long start = System.nanoTime();
      Document document = parser.apply(source, keywords.settings());
      nanos += System.nanoTime() - start;
      Optional<String> failure = check(source, document);
      if (failure.isPresent()) {
        failures.add(new Problem(file, failure.get()));
      } else {
        inventory.add(document);
      }
    } catch (RuntimeException | StackOverflowError e) {
      // Its message may quote the file.
      failures.add(new Problem(file, "exception " + e.getClass().getName()));
    }
  }

  /** Checks SAFETY S1 and S2: the text comes back, from the document and from its leaves. */
  private static Optional<String> check(SourceText source, Document document) {
    int difference = mismatch(source.text(), document.text());
    if (difference >= 0) {
      return Optional.of("text differs at " + place(source, difference));
    }
    Optional<Tiling.Defect> defect = Tiling.firstDefect(document);
    if (defect.isPresent()) {
      return Optional.of(
          "tiling " + defect.get().fault().name() + " at " + place(source, defect.get().offset()));
    }
    StringBuilder leaves = new StringBuilder(source.length());
    for (Leaf leaf : Trees.leaves(document)) {
      leaves.append(source.text(leaf.span()));
    }
    difference = mismatch(source.text(), leaves.toString());
    return difference < 0
        ? Optional.empty()
        : Optional.of("leaves differ at " + place(source, difference));
  }

  private static int mismatch(String expected, String actual) {
    return Arrays.mismatch(expected.toCharArray(), actual.toCharArray());
  }

  /** Describes an offset, with the line and the column that an editor shows, from 1. */
  private static String place(SourceText source, int offset) {
    TextPosition position = source.positionAt(Math.clamp(offset, 0, source.length()));
    return "offset "
        + offset
        + " (line "
        + (position.line() + 1)
        + ", column "
        + (position.column() + 1)
        + ")";
  }
}
