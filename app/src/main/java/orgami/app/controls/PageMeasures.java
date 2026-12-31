package orgami.app.controls;

/**
 * Where the parts of a page of text are, the same while it is read and while it is written. Sizes
 * are given and returned in pixels; {@code em} is the size of the text of the page.
 */
public final class PageMeasures {
  /** From the text of an item to the text of an item in it. */
  private static final double LIST_STEP = 1.75;

  /** From the text of a section to that of a section in it. */
  private static final double STEP = 1.3;

  /** Where the text of the highest sections starts; their triangle is before it. */
  private static final double GUTTER = 1.6;

  /** Deeper sections have the margin of these. */
  private static final int MAX_STEPS = 4;

  /** What a row of a page has of its own on both sides of the text. */
  private static final double MARGINS = 56;

  private PageMeasures() {}

  /** The margin on each side of the text of a page. */
  public static double side() {
    return MARGINS / 2;
  }

  /**
   * The width of the text of a page with its margins.
   *
   * @param wanted in units of the size of the text; 0 for all there is
   * @param width what there is
   */
  public static double column(double em, int wanted, double width) {
    return wanted <= 0 ? width : Math.min(width, Math.ceil(wanted * em) + MARGINS);
  }

  /** Where the text of the sections of a depth starts; 0 is the page itself. */
  public static double margin(double em, int depth) {
    return depth == 0 ? 0 : Math.round(em * (GUTTER + STEP * (Math.min(depth, MAX_STEPS) - 1)));
  }

  /** Where the items of a list start that is in {@code indent - 1} others. */
  public static double list(double em, int indent) {
    return Math.round(em * LIST_STEP * Math.max(0, indent - 1));
  }

  /** The room of a bullet or of a box before the text of its item. */
  public static double sign(double em) {
    return Math.round(em * LIST_STEP);
  }

  /** The room of a number that is so wide. */
  public static double number(double em, double wide) {
    return Math.ceil(Math.max(em * LIST_STEP, wide + em * 0.45));
  }

  /** How far before the text of a section its triangle starts. */
  public static double gutter(double em) {
    return Math.round(em * GUTTER);
  }

  public static double triangle(double em) {
    return Math.round(em * 0.75);
  }

  public static double box(double em) {
    return Math.round(em * 1.15);
  }

  public static double bullet(double em) {
    return Math.round(em * 0.35);
  }

  /** From the start of an item to its bullet. */
  public static double beforeBullet(double em) {
    return Math.round(em * 0.4);
  }

  /** Between the ground of a table or of a block and its text. */
  public static double block(double em) {
    return Math.round(em * 0.8);
  }

  /** The height that a sign is in the middle of, beside a text of a size. */
  public static double line(double size) {
    return size * 1.28;
  }
}
