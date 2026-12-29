package orgami.store;

import static orgami.store.GateFailure.Reason.BASE_READ_DIFFERENTLY;
import static orgami.store.GateFailure.Reason.BYTE_ORDER_MARK;
import static orgami.store.GateFailure.Reason.EDITS_DO_NOT_FIT;
import static orgami.store.GateFailure.Reason.FINAL_NEWLINE;
import static orgami.store.GateFailure.Reason.LINE_ENDING_OF_LINE;
import static orgami.store.GateFailure.Reason.LINE_ENDING_STYLE;
import static orgami.store.GateFailure.Reason.NEWLINE_IN_FIELD;
import static orgami.store.GateFailure.Reason.NOT_ENCODABLE;
import static orgami.store.GateFailure.Reason.NOT_TILED;
import static orgami.store.GateFailure.Reason.PARSED_TEXT_DIFFERS;
import static orgami.store.GateFailure.Reason.PARSER_FAILED;
import static orgami.store.GateFailure.Reason.SIZE_DIFFERS;
import static orgami.store.GateFailure.Reason.TEXT_DIFFERS;
import static orgami.store.GateFailure.Reason.TOO_LARGE;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import java.util.function.Function;
import orgami.orgcore.edit.EditDefect;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.Tiling;

/**
 * The checks between the computation of a change and the disk (plan/SAFETY.md §4). The gate knows
 * no operation. It takes the old document, the new text and the plan, and believes none of them: a
 * mistake in any of the three gives a refusal.
 *
 * <p>Every check runs and every failure is returned. G3, G4, G7 and G8 compare documents, so they
 * are left out when G2 has refused the new one.
 */
public final class Gate {
  private static final String BYTE_ORDER_MARK_CHARACTER = "\uFEFF";

  private final BiFunction<SourceText, SyntaxSettings, Document> parser;
  private final Function<String, byte[]> encoder;
  private final long maxBytes;

  /**
   * @param maxBytes the size above which a file is read-only (plan/SAFETY.md §9): a change must not
   *     lead there
   */
  public Gate(long maxBytes) {
    this(OrgParser::parse, Utf8::encode, maxBytes);
  }

  /** With another parser and encoder, for the tests of the checks that no right one can fail. */
  Gate(
      BiFunction<SourceText, SyntaxSettings, Document> parser,
      Function<String, byte[]> encoder,
      long maxBytes) {
    this.parser = parser;
    this.encoder = encoder;
    this.maxBytes = maxBytes;
  }

  public GateVerdict check(GateInput input) {
    EditPlan plan = input.plan();
    SourceText before = input.before().source();
    SourceText after = input.after();
    OwnSpans parts = OwnSpans.of(input.before());

    List<GateFailure> failures =
        new ArrayList<>(GateContainment.check(before.text(), after.text(), parts, plan));

    List<GateFailure> reparse = new ArrayList<>();
    Optional<Reparsed> parsed = reparse(input, reparse);
    failures.addAll(reparse);

    Optional<GateStructure> structure =
        parsed
            .filter(_ -> reparse.isEmpty())
            .map(both -> new GateStructure(both.before(), both.after(), plan.expectedDelta()));
    structure.ifPresent(one -> {
      failures.addAll(one.outsideIdentity());
      failures.addAll(one.structuralDelta());
    });

    Optional<byte[]> content = encode(after.text());
    if (content.isEmpty()) {
      int at = Utf8.firstUnpairedSurrogate(after.text()).orElse(0);
      failures.add(new GateFailure(NOT_ENCODABLE, at));
    }
    failures.addAll(lineEndings(before, after, plan));
    failures.addAll(size(before, after, plan));

    structure.ifPresent(one -> {
      failures.addAll(
          GateIdentity.check(
              input.before(),
              one.oldOutline(),
              one.newOutline(),
              one.aligned(),
              plan.expectedDelta(),
              input.target()));
      failures.addAll(one.syntaxSafety());
    });

    return failures.isEmpty()
        ? new GateVerdict.Passed(parsed.orElseThrow().after(), content.orElseThrow())
        : new GateVerdict.Refused(failures);
  }

  /** The two texts as the gate itself has read them. */
  private record Reparsed(Document before, Document after) {}

  /**
   * Check G2: the new text is read, whole, as a tree that tiles it (SAFETY S1, S2). The old text is
   * read again too: the digest does not hold all that G8 compares, so the document that was given
   * is not used for it.
   */
  private Optional<Reparsed> reparse(GateInput input, List<GateFailure> failures) {
    Document base;
    Document document;
    try {
      base = parser.apply(input.before().source(), input.settings());
      document = parser.apply(input.after(), input.settings());
    } catch (RuntimeException e) {
      failures.add(new GateFailure(PARSER_FAILED, 0));
      return Optional.empty();
    }
    if (!StructureDigest.of(base).equals(StructureDigest.of(input.before()))) {
      failures.add(new GateFailure(BASE_READ_DIFFERENTLY, 0));
    }
    if (!document.source().equals(input.after())) {
      int at = GateContainment.commonPrefix(document.text(), input.after().text());
      failures.add(new GateFailure(PARSED_TEXT_DIFFERS, at));
    }
    Tiling.firstDefect(document)
        .ifPresent(defect -> failures.add(new GateFailure(NOT_TILED, defect.offset())));
    return Optional.of(new Reparsed(base, document));
  }

  /** Check G5, first part: returns the bytes, if decoding them gives the text again. */
  private Optional<byte[]> encode(String text) {
    if (Utf8.firstUnpairedSurrogate(text).isPresent()) {
      return Optional.empty();
    }
    byte[] bytes = encoder.apply(text);
    return Utf8.decode(bytes) instanceof Utf8.Decoded.Valid(SourceText decoded)
            && decoded.text().equals(text)
        ? Optional.of(bytes)
        : Optional.empty();
  }

  /** Check G5, second part: byte order mark, line endings, lines of a single line. */
  private static List<GateFailure> lineEndings(SourceText before, SourceText after, EditPlan plan) {
    List<GateFailure> failures = new ArrayList<>();
    if (before.text().startsWith(BYTE_ORDER_MARK_CHARACTER)
        != after.text().startsWith(BYTE_ORDER_MARK_CHARACTER)) {
      failures.add(new GateFailure(BYTE_ORDER_MARK, 0));
    }
    if (!keepsStyle(before.lineEndings().style(), after.lineEndings().style())) {
      failures.add(new GateFailure(LINE_ENDING_STYLE, 0));
    }
    // Also required of an operation that forgets it: a write adds the missing newline.
    FinalNewline finalNewline = FinalNewline.between(before.text(), after.text());
    if (finalNewline != plan.expectedDelta().finalNewline()
        || finalNewline == FinalNewline.ABSENT) {
      failures.add(new GateFailure(FINAL_NEWLINE, after.length()));
    }
    SpanUnion all = SpanUnion.of(plan.regions().stream().map(Region::span).toList());
    SpanUnion lines =
        SpanUnion.of(
            plan.regions().stream()
                .filter(region -> region.extent() == Region.Extent.LINES)
                .map(Region::span)
                .toList());
    for (Region region : plan.regions()) {
      // It would let an edit join two lines, or remove one, in what is said to be a field.
      if (region.extent() == Region.Extent.WITHIN_LINE
          && region.span().end() <= before.length()
          && before.text(region.span()).indexOf('\n') >= 0) {
        failures.add(new GateFailure(NEWLINE_IN_FIELD, region.span().start()));
      }
    }
    for (TextEdit edit : plan.edits()) {
      // Outside all regions, the edit is the matter of G1.
      if (edit.replacement().indexOf('\n') >= 0
          && all.covers(edit.span())
          && !lines.covers(edit.span())) {
        failures.add(new GateFailure(NEWLINE_IN_FIELD, edit.start()));
      }
      if (edit.end() <= before.length()
          && !keepsLineEndings(
              terminators(before.text(edit.span())), terminators(edit.replacement()))) {
        failures.add(new GateFailure(LINE_ENDING_OF_LINE, edit.start()));
      }
    }
    return failures;
  }

  /**
   * A file whose lines all end alike stays so. One without any line ending takes either style, and
   * one with both may lose one of them with the lines that had it.
   */
  private static boolean keepsStyle(LineEndings.Style before, LineEndings.Style after) {
    return switch (before) {
      case MIXED -> true;
      case NONE -> after != LineEndings.Style.MIXED;
      case LF, CRLF -> after == before || after == LineEndings.Style.NONE;
    };
  }

  /** Returns one character for each line ending of a text: {@code r} for {@code \r\n}. */
  private static String terminators(String text) {
    StringBuilder found = new StringBuilder();
    for (int at = text.indexOf('\n'); at >= 0; at = text.indexOf('\n', at + 1)) {
      found.append(at > 0 && text.charAt(at - 1) == '\r' ? 'r' : 'n');
    }
    return found.toString();
  }

  /**
   * Returns whether lines were only added or only removed: the endings of one text are those of the
   * other with some left out. This matters in a file with mixed line endings.
   */
  private static boolean keepsLineEndings(String old, String now) {
    String few = old.length() <= now.length() ? old : now;
    String many = old.length() <= now.length() ? now : old;
    int next = 0;
    for (int i = 0; i < many.length() && next < few.length(); i++) {
      if (many.charAt(i) == few.charAt(next)) {
        next++;
      }
    }
    return next == few.length();
  }

  /**
   * Check G6: the size changes by the sum of the edits. The stricter reading: the new text is the
   * old one with the edits, which are also what the inverse of the journal is made from.
   */
  private List<GateFailure> size(SourceText before, SourceText after, EditPlan plan) {
    List<GateFailure> failures = new ArrayList<>();
    long size = bytes(after.text());
    Optional<EditDefect> defect = plan.defectIn(before);
    if (defect.isPresent()) {
      int at = plan.edits().get(defect.get().edit()).start();
      failures.add(new GateFailure(EDITS_DO_NOT_FIT, at));
    } else {
      long expected = bytes(before.text());
      for (TextEdit edit : plan.edits()) {
        expected += bytes(edit.replacement()) - bytes(before.text(edit.span()));
      }
      if (size != expected) {
        failures.add(new GateFailure(SIZE_DIFFERS, after.length()));
      } else {
        OptionalInt difference = difference(plan.apply(before).text().text(), after.text());
        difference.ifPresent(at -> failures.add(new GateFailure(TEXT_DIFFERS, at)));
      }
    }
    if (size > maxBytes) {
      failures.add(new GateFailure(TOO_LARGE, after.length()));
    }
    return failures;
  }

  private static long bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }

  private static OptionalInt difference(String one, String other) {
    return one.equals(other)
        ? OptionalInt.empty()
        : OptionalInt.of(GateContainment.commonPrefix(one, other));
  }
}
