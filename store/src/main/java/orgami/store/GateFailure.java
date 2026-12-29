package orgami.store;

/**
 * Why the {@link Gate} refuses a change. Holds no text of the file.
 *
 * @param reason what is wrong
 * @param offset where, in UTF-16 units, in the text that the reason names
 */
public record GateFailure(Reason reason, int offset) {
  /** The checks of plan/SAFETY.md §4. */
  public enum Check {
    G1_CONTAINMENT,
    G2_REPARSE,
    G3_OUTSIDE_IDENTITY,
    G4_STRUCTURAL_DELTA,
    G5_ENCODING,
    G6_SIZE,
    G7_TARGET,
    G8_SYNTAX
  }

  /** The text that an offset is in. */
  public enum Side {
    BEFORE,
    AFTER
  }

  /** What can be wrong. */
  public enum Reason {
    /** A region is not in the part of the document that it names. */
    REGION_NOT_IN_SCOPE(Check.G1_CONTAINMENT, Side.BEFORE),
    /** An edit goes beyond the regions. */
    EDIT_OUTSIDE_REGIONS(Check.G1_CONTAINMENT, Side.BEFORE),
    /** Text that is in no region is not in the new text, or not in its place. */
    CHANGE_OUTSIDE_REGIONS(Check.G1_CONTAINMENT, Side.BEFORE),

    /** The old document is not what the parser reads with these settings. */
    BASE_READ_DIFFERENTLY(Check.G2_REPARSE, Side.BEFORE),
    /** The parser threw an exception on the new text. */
    PARSER_FAILED(Check.G2_REPARSE, Side.AFTER),
    /** The new document is not one of the new text. */
    PARSED_TEXT_DIFFERS(Check.G2_REPARSE, Side.AFTER),
    /** The new document does not tile. */
    NOT_TILED(Check.G2_REPARSE, Side.AFTER),

    /** The text of a part that is not declared as changed has changed. */
    UNDECLARED_CHANGE(Check.G3_OUTSIDE_IDENTITY, Side.BEFORE),
    /** An entry that is not declared as changed is nowhere, or not in its order. */
    UNDECLARED_LOSS(Check.G3_OUTSIDE_IDENTITY, Side.BEFORE),

    /** The delta names an entry that the old text does not have. */
    DELTA_DOES_NOT_FIT(Check.G4_STRUCTURAL_DELTA, Side.BEFORE),
    /** There are more or fewer entries than declared. */
    ENTRY_COUNT(Check.G4_STRUCTURAL_DELTA, Side.AFTER),
    /** The headline is not the declared one. */
    HEADLINE_DIFFERS(Check.G4_STRUCTURAL_DELTA, Side.AFTER),
    /** The planning line is not the declared one. */
    PLANNING_DIFFERS(Check.G4_STRUCTURAL_DELTA, Side.AFTER),
    /** The properties are not the declared ones. */
    PROPERTIES_DIFFER(Check.G4_STRUCTURAL_DELTA, Side.AFTER),
    /** The drawers are not the declared ones. */
    DRAWERS_DIFFER(Check.G4_STRUCTURAL_DELTA, Side.AFTER),
    /** A part is declared as changed and has the same text. */
    NO_EFFECT(Check.G4_STRUCTURAL_DELTA, Side.AFTER),

    /** The new text cannot be encoded, or is not what its bytes give. */
    NOT_ENCODABLE(Check.G5_ENCODING, Side.AFTER),
    /** A byte order mark at the start came or went. */
    BYTE_ORDER_MARK(Check.G5_ENCODING, Side.AFTER),
    /** The line endings of the file are not alike any more, or are others. */
    LINE_ENDING_STYLE(Check.G5_ENCODING, Side.AFTER),
    /** A line that was replaced has another ending. */
    LINE_ENDING_OF_LINE(Check.G5_ENCODING, Side.BEFORE),
    /** The end of the file is not as declared, or lacks its newline. */
    FINAL_NEWLINE(Check.G5_ENCODING, Side.AFTER),
    /** A region that is a part of one line has a newline in it, or an edit brings one there. */
    NEWLINE_IN_FIELD(Check.G5_ENCODING, Side.BEFORE),

    /** The edits cannot be applied to the old text. */
    EDITS_DO_NOT_FIT(Check.G6_SIZE, Side.BEFORE),
    /** The size does not change by the sum of the edits. */
    SIZE_DIFFERS(Check.G6_SIZE, Side.AFTER),
    /** The size is right and the text is not the old one with the edits. */
    TEXT_DIFFERS(Check.G6_SIZE, Side.AFTER),
    /** The file would be larger than what is accepted for writing. */
    TOO_LARGE(Check.G6_SIZE, Side.AFTER),

    /** The located entry is not the only one that the reference designates. */
    REFERENCE_DIFFERS(Check.G7_TARGET, Side.BEFORE),
    /** The change does nothing to the located entry. */
    TARGET_NOT_AFFECTED(Check.G7_TARGET, Side.BEFORE),
    /** The change affects an entry that has nothing to do with the located one. */
    OTHER_ENTRY_AFFECTED(Check.G7_TARGET, Side.BEFORE),
    /** The located entry has lost its identifier, or shares it. */
    IDENTIFIER_CHANGED(Check.G7_TARGET, Side.BEFORE),

    /** There are more headlines than declared. */
    UNDECLARED_HEADLINE(Check.G8_SYNTAX, Side.AFTER),
    /** A declared title has more than one line. */
    TITLE_OF_SEVERAL_LINES(Check.G8_SYNTAX, Side.AFTER),
    /** A part of a declared title is read as a keyword, a priority, a tag or the like. */
    TITLE_READ_AS_STRUCTURE(Check.G8_SYNTAX, Side.AFTER),
    /** The blocks are not the declared ones. */
    UNDECLARED_BLOCK(Check.G8_SYNTAX, Side.AFTER),
    /** The keyword lines are not the declared ones. */
    UNDECLARED_KEYWORD_LINE(Check.G8_SYNTAX, Side.AFTER),
    /** A line opens or closes a drawer or a block alone, and is not declared. */
    UNBALANCED_DELIMITER(Check.G8_SYNTAX, Side.AFTER);

    private final Check check;
    private final Side side;

    Reason(Check check, Side side) {
      this.check = check;
      this.side = side;
    }

    Check check() {
      return check;
    }

    Side side() {
      return side;
    }
  }

  public GateFailure {
    if (offset < 0) {
      throw new IllegalArgumentException("not an offset: " + offset);
    }
  }

  public Check check() {
    return reason.check();
  }
}
