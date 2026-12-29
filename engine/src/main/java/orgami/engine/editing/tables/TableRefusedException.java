package orgami.engine.editing.tables;

import java.io.Serial;

/** Ends a command inside this package; {@link TableCommand} makes a result of it. */
final class TableRefusedException extends Exception {
  @Serial private static final long serialVersionUID = 1L;

  private final TableRefusal reason;

  /** The line of the table, from 0. */
  private final int line;

  TableRefusedException(TableRefusal reason, int line) {
    super(reason + " in line " + line + " of the table", null, false, false);
    this.reason = reason;
    this.line = line;
  }

  TableRefusal reason() {
    return reason;
  }

  int line() {
    return line;
  }
}
