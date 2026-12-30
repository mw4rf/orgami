package orgami.app.controls;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import orgami.app.model.AgendaList;
import orgami.app.model.DateMark;

/**
 * Where the parts of a row are: one for the whole list at a given width, so that they align from
 * one row to the next. From the left: state, keyword, priority, title and tags; from the right:
 * dates, columns of the view, category, and the graph of a habit, whose room the titles of the
 * other rows take. What does not fit beside a readable title is left out: first the category, then
 * the columns of the dates but one, which all the kinds then share, then the graph, then that one,
 * and last the columns of the view, which it asks for.
 *
 * @param keywordWidth 0 when no row has a keyword; so for the other widths
 * @param titleX where titles start
 * @param titleEnd where the title and its tags end, in a row without a graph
 * @param habitX where the graph of a habit starts
 * @param habitWidth 0 when no row has one, or when there is no room
 * @param cells of each column shown, where it starts
 * @param cellWidths of the columns shown
 * @param indent the margin that each level of a hierarchy adds
 * @param sharedDates whether there is one place for all the kinds of dates: a row shows one
 */
record RowLayout(
    double width,
    double keywordX,
    double keywordWidth,
    double priorityX,
    double priorityWidth,
    double titleX,
    double titleEnd,
    double habitX,
    double habitWidth,
    double categoryX,
    double categoryWidth,
    List<Double> cells,
    List<Double> cellWidths,
    double scheduledX,
    double deadlineX,
    double otherX,
    boolean sharedDates,
    double dateWidth,
    double indent) {
  static final double PADDING = 12;
  static final double GAP = 8;
  static final double STATE_WIDTH = 20;
  static final double DISCLOSURE_WIDTH = 16;
  static final double TREE_GAP = 6;

  /** Part of the room that the margin of a deep entry may take. */
  private static final double DEEPEST = 0.3;

  /** What is kept for a title and its tags, in sizes of the text. */
  static final double MIN_TITLE = 15;

  /** The bounds of a column of the view, in sizes of the text. */
  static final double MIN_COLUMN = 3;

  static final double MAX_COLUMN = 14;

  /** What a date may take, in sizes of the text; a longer one is cut. */
  static final double MAX_DATE = 15;

  /**
   * Computes the layout.
   *
   * @param em the size of the text, from which the widths of the columns follow
   * @param keywordWidth of the longest badge of the list
   * @param longestDate how wide the longest date of the list is, with its icon; 0 without any
   */
  static RowLayout of(
      double width, double em, double keywordWidth, double longestDate, AgendaList list) {
    double keywordX = PADDING + STATE_WIDTH + GAP;
    double priorityWidth = list.hasPriorities() ? 1.4 * em : 0;
    double priorityX = after(keywordX, keywordWidth);
    double titleX = after(priorityX, priorityWidth);

    double dateWidth = Math.min(longestDate, MAX_DATE * em);
    // From the longest text, as measuring every one would take too long; a longer one is cut.
    double categoryWidth = Math.min(9.5, 0.62 * list.longestCategory()) * em;
    List<Double> widths = new ArrayList<>();
    for (int length : list.columnLengths()) {
      widths.add(Math.clamp(0.5 + 0.54 * length, MIN_COLUMN, MAX_COLUMN) * em);
    }
    double habitWidth = Math.ceil(HabitGraphNode.width(list.longestHabit(), em));
    Set<DateMark.Kind> dates = list.dates();
    boolean scheduled = dates.contains(DateMark.Kind.SCHEDULED);
    boolean deadline = dates.contains(DateMark.Kind.DEADLINE);
    // No row has both.
    boolean other = dates.contains(DateMark.Kind.CLOSED) || dates.contains(DateMark.Kind.OTHER);

    double room = width - PADDING - titleX - MIN_TITLE * em;
    double wanted =
        taken(categoryWidth)
            + taken(habitWidth)
            + widths.stream().mapToDouble(RowLayout::taken).sum()
            + (scheduled ? taken(dateWidth) : 0)
            + (deadline ? taken(dateWidth) : 0)
            + (other ? taken(dateWidth) : 0);
    if (wanted > room && categoryWidth > 0) {
      wanted -= taken(categoryWidth);
      categoryWidth = 0;
    }
    int columns = (scheduled ? 1 : 0) + (deadline ? 1 : 0) + (other ? 1 : 0);
    boolean shared = wanted > room && columns > 1;
    if (shared) {
      wanted -= (columns - 1) * taken(dateWidth);
    }
    if (wanted > room && habitWidth > 0) {
      wanted -= taken(habitWidth);
      habitWidth = 0;
    }
    if (wanted > room && columns > 0) {
      wanted -= taken(dateWidth);
      shared = false;
      scheduled = false;
      deadline = false;
      other = false;
    }
    while (wanted > room && !widths.isEmpty()) {
      wanted -= taken(widths.removeLast());
    }

    double x = width - PADDING;
    double otherX = -1;
    double deadlineX = -1;
    double scheduledX = -1;
    if (shared) {
      x -= dateWidth;
      otherX = other ? x : -1;
      deadlineX = deadline ? x : -1;
      scheduledX = scheduled ? x : -1;
      x -= GAP;
      other = false;
      deadline = false;
      scheduled = false;
    }
    if (other) {
      x -= dateWidth;
      otherX = x;
      x -= GAP;
    }
    if (deadline) {
      x -= dateWidth;
      deadlineX = x;
      x -= GAP;
    }
    if (scheduled) {
      x -= dateWidth;
      scheduledX = x;
      x -= GAP;
    }
    LinkedList<Double> cells = new LinkedList<>();
    for (double cellWidth : widths.reversed()) {
      x -= cellWidth;
      cells.addFirst(x);
      x -= GAP;
    }
    if (categoryWidth > 0) {
      x -= categoryWidth;
    }
    double categoryX = x;
    if (categoryWidth > 0) {
      x -= GAP;
    }
    return new RowLayout(
        width,
        keywordX,
        keywordWidth,
        priorityX,
        priorityWidth,
        titleX,
        x,
        x - habitWidth,
        habitWidth,
        categoryX,
        categoryWidth,
        List.copyOf(cells),
        List.copyOf(widths),
        scheduledX,
        deadlineX,
        otherX,
        shared,
        dateWidth,
        1.4 * em);
  }

  /** Returns where the arrow of an entry is in a hierarchy; what follows it is not aligned. */
  double disclosureX(int depth) {
    return PADDING + Math.min(depth * indent, Math.max(0, titleEnd - PADDING) * DEEPEST);
  }

  /** Returns where the title of a row ends. */
  double titleEnd(boolean habit) {
    return habit && habitWidth > 0 ? habitX - GAP : titleEnd;
  }

  /** Returns where a date is, or -1 if it is left out. */
  double dateX(DateMark.Kind kind) {
    return switch (kind) {
      case SCHEDULED -> scheduledX;
      case DEADLINE -> deadlineX;
      case CLOSED, OTHER -> otherX;
    };
  }

  private static double after(double x, double width) {
    return width > 0 ? x + width + GAP : x;
  }

  private static double taken(double width) {
    return width > 0 ? width + GAP : 0;
  }
}
