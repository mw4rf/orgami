package orgami.engine.operations;

/** The spaces and tabs at the start of a line, as Emacs writes them. */
public final class Indentation {
  /** {@code tab-width}, which Org wants to be 8. */
  private static final int TAB = 8;

  private Indentation() {}

  /** Returns the column after some spaces and tabs at the start of a line. */
  public static int column(String blanks) {
    return DisplayWidth.column(blanks);
  }

  /**
   * Returns the blanks that lead to a column, as {@code indent-line-to}: those that are there
   * already stay as far as they can, and what is new has tabs from the first tab stop on (oracle
   * {@code *-adapt-indentation-tabs}).
   *
   * @param blanks the spaces and tabs that are there
   */
  public static String to(String blanks, int column) {
    int old = column(blanks);
    if (old == column) {
      return blanks;
    }
    String kept = blanks;
    if (old > column) {
      while (column(kept) > column) {
        kept = kept.substring(0, kept.length() - 1);
      }
    } else if (column / TAB > old / TAB) {
      while (kept.endsWith(" ")) {
        kept = kept.substring(0, kept.length() - 1);
      }
      kept += "\t".repeat(column / TAB - column(kept) / TAB);
    }
    return kept + " ".repeat(column - column(kept));
  }
}
