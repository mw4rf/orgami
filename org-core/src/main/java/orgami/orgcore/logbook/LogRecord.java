package orgami.orgcore.logbook;

import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.TimestampNode;

/**
 * What Org wrote in a logbook about one event (plan/ORG-FORMAT.md §5): a view of the text of a list
 * item, made on demand. It points into the text and changes nothing in the tree.
 *
 * <p>The wordings are Org's defaults. A record with another wording that ends with a timestamp is a
 * {@link LogNote}.
 */
public sealed interface LogRecord permits StateChange, PlanningChange, LogNote {
  /** Returns the span of the record, from after the bullet to the end of the item. */
  Span span();

  /** Returns when the event took place. */
  TimestampNode at();

  /**
   * Returns the lines below the first one, which hold the note of the user, without the blank lines
   * at the end.
   */
  Optional<Span> note();

  /**
   * Returns the text of the note, empty if there is none, without the indentation its lines share.
   * Lines are separated by {@code \n}.
   */
  default String noteText(SourceText source) {
    return note().map(span -> LogRecordParser.unindent(source, span)).orElse("");
  }

  /**
   * Reads the text of a list item, without its bullet.
   *
   * @return nothing if the first line is not a record
   */
  static Optional<LogRecord> parse(SourceText source, Span item) {
    return new LogRecordParser(source, item).parse();
  }
}
