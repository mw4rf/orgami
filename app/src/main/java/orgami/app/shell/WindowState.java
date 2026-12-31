package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javafx.geometry.Rectangle2D;
import orgami.app.calendar.Period;
import orgami.app.controls.PaneLayout;
import orgami.app.history.Received;
import orgami.app.model.CapturePlace;
import orgami.app.model.SidebarOrders;
import orgami.app.model.TagFilter;
import orgami.engine.preferences.CalendarPreferences.ReopenAt;
import orgami.engine.preferences.RefilePreferences;

/**
 * What a window remembers. A value; {@link StateFile} keeps it between two starts.
 *
 * @param position nothing to let the system choose it
 * @param sidebarGroups the groups of the sidebar that the user has closed, or opened
 * @param shown what the middle pane showed last
 * @param captured where the last new entries went, the latest first
 * @param closedEntries whether the calendar shows the entries closed on its days
 * @param systemEvents whether the events of the calendar of the system are in sight, if the
 *     preferences ask for them
 * @param sidebarOrders the orders of the notes and of the files in the sidebar
 * @param entriesColumn whether a list of entries is beside the calendar
 * @param tags the tags that the lists are filtered by
 * @param strip the size and place of the window as a strip, if it ever was one; the others are
 *     those of the wide window
 * @param columns the widths of the columns inside the pages, if the user has given them any
 * @param calendar what the user has made larger or smaller in the calendar
 * @param refiled the headings that entries were moved under last, the latest first, if the
 *     preferences want them kept
 * @param journal how the user has the day of the Journal
 * @param received what other machines brought: identifiers of commits only
 * @param textAge whether the age of the lines is beside the text of a note
 */
public record WindowState(
    double width,
    double height,
    Optional<Position> position,
    boolean fullScreen,
    PaneLayout panes,
    Set<String> sidebarGroups,
    Optional<Shown> shown,
    List<CapturePlace> captured,
    boolean closedEntries,
    boolean systemEvents,
    SidebarOrders sidebarOrders,
    boolean entriesColumn,
    TagFilter tags,
    Optional<StripFrame> strip,
    ColumnWidths columns,
    CalendarSizes calendar,
    List<CapturePlace> refiled,
    JournalChoices journal,
    Received received,
    boolean textAge) {
  public static final double MIN_WIDTH = 640;
  public static final double MIN_HEIGHT = 400;
  private static final double GRIP = 80;

  public static final WindowState DEFAULT =
      new WindowState(
          1200,
          760,
          Optional.empty(),
          false,
          PaneLayout.DEFAULT,
          Set.of(),
          Optional.empty(),
          List.of(),
          false,
          true,
          SidebarOrders.DEFAULT,
          false,
          TagFilter.NONE);

  /** Makes the state of a window that never was a strip and whose columns were never moved. */
  public WindowState(
      double width,
      double height,
      Optional<Position> position,
      boolean fullScreen,
      PaneLayout panes,
      Set<String> sidebarGroups,
      Optional<Shown> shown,
      List<CapturePlace> captured,
      boolean closedEntries,
      boolean systemEvents,
      SidebarOrders sidebarOrders,
      boolean entriesColumn,
      TagFilter tags) {
    this(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        Optional.empty(),
        ColumnWidths.NONE);
  }

  /** Makes the state of a window in whose calendar nothing was made larger or smaller. */
  public WindowState(
      double width,
      double height,
      Optional<Position> position,
      boolean fullScreen,
      PaneLayout panes,
      Set<String> sidebarGroups,
      Optional<Shown> shown,
      List<CapturePlace> captured,
      boolean closedEntries,
      boolean systemEvents,
      SidebarOrders sidebarOrders,
      boolean entriesColumn,
      TagFilter tags,
      Optional<StripFrame> strip,
      ColumnWidths columns) {
    this(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        CalendarSizes.NONE);
  }

  /** Makes the state of a window that keeps no heading from one start to the next. */
  public WindowState(
      double width,
      double height,
      Optional<Position> position,
      boolean fullScreen,
      PaneLayout panes,
      Set<String> sidebarGroups,
      Optional<Shown> shown,
      List<CapturePlace> captured,
      boolean closedEntries,
      boolean systemEvents,
      SidebarOrders sidebarOrders,
      boolean entriesColumn,
      TagFilter tags,
      Optional<StripFrame> strip,
      ColumnWidths columns,
      CalendarSizes calendar) {
    this(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        calendar,
        List.of());
  }

  /**
   * Makes the state of a window in whose Journal nothing was folded or unfolded, and to which no
   * other machine has brought anything.
   */
  public WindowState(
      double width,
      double height,
      Optional<Position> position,
      boolean fullScreen,
      PaneLayout panes,
      Set<String> sidebarGroups,
      Optional<Shown> shown,
      List<CapturePlace> captured,
      boolean closedEntries,
      boolean systemEvents,
      SidebarOrders sidebarOrders,
      boolean entriesColumn,
      TagFilter tags,
      Optional<StripFrame> strip,
      ColumnWidths columns,
      CalendarSizes calendar,
      List<CapturePlace> refiled) {
    this(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        calendar,
        refiled,
        JournalChoices.NONE,
        Received.NONE);
  }

  /** Makes the state of a window to which no other machine has brought anything. */
  public WindowState(
      double width,
      double height,
      Optional<Position> position,
      boolean fullScreen,
      PaneLayout panes,
      Set<String> sidebarGroups,
      Optional<Shown> shown,
      List<CapturePlace> captured,
      boolean closedEntries,
      boolean systemEvents,
      SidebarOrders sidebarOrders,
      boolean entriesColumn,
      TagFilter tags,
      Optional<StripFrame> strip,
      ColumnWidths columns,
      CalendarSizes calendar,
      List<CapturePlace> refiled,
      JournalChoices journal) {
    this(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        calendar,
        refiled,
        journal,
        Received.NONE);
  }

  /** Makes the state of a window whose texts do not say how old their lines are. */
  public WindowState(
      double width,
      double height,
      Optional<Position> position,
      boolean fullScreen,
      PaneLayout panes,
      Set<String> sidebarGroups,
      Optional<Shown> shown,
      List<CapturePlace> captured,
      boolean closedEntries,
      boolean systemEvents,
      SidebarOrders sidebarOrders,
      boolean entriesColumn,
      TagFilter tags,
      Optional<StripFrame> strip,
      ColumnWidths columns,
      CalendarSizes calendar,
      List<CapturePlace> refiled,
      JournalChoices journal,
      Received received) {
    this(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        calendar,
        refiled,
        journal,
        received,
        false);
  }

  /** Returns this with something else brought by other machines. */
  WindowState with(Received received) {
    return new WindowState(
        width,
        height,
        position,
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        calendar,
        refiled,
        journal,
        received,
        textAge);
  }

  /** The top left corner of the window, on the whole of the screens. */
  public record Position(double x, double y) {}

  /** A page that can be shown again. */
  public sealed interface Shown {}

  /** The list of a view, by its name in the preferences. */
  public record ShownView(String name) implements Shown {}

  /** The outline of a file. */
  public record ShownFile(Path path) implements Shown {}

  /**
   * The calendar around a date.
   *
   * @param seen the day on which it was shown
   */
  public record ShownCalendar(Period.Kind kind, LocalDate date, LocalDate seen) implements Shown {
    /** Returns the date with which the calendar comes back when the window opens again. */
    LocalDate dateOn(LocalDate today, ReopenAt wanted) {
      return switch (wanted) {
        case SAME_DAY -> WindowState.dateOn(today, date, seen);
        case TODAY -> today;
        case LAST -> date;
      };
    }
  }

  /**
   * The page of the note of a day.
   *
   * @param seen the day on which it was shown
   */
  public record ShownNote(LocalDate date, LocalDate seen) implements Shown {
    LocalDate dateOn(LocalDate today) {
      return WindowState.dateOn(today, date, seen);
    }
  }

  /** The user goes on where they were on the same day; on another one they start with today. */
  private static LocalDate dateOn(LocalDate today, LocalDate date, LocalDate seen) {
    return seen.equals(today) ? date : today;
  }

  /**
   * Returns the state for screens that may have changed: a window out of sight is lost, and one
   * larger than any screen cannot be handled. The strip sees to itself; see {@link StripFrame#on}.
   */
  WindowState on(List<Rectangle2D> screens) {
    double widest = screens.stream().mapToDouble(Rectangle2D::getWidth).max().orElse(width);
    double highest = screens.stream().mapToDouble(Rectangle2D::getHeight).max().orElse(height);
    return new WindowState(
        Math.min(width, widest),
        Math.min(height, highest),
        position.filter(place -> isVisible(place, screens)),
        fullScreen,
        panes,
        sidebarGroups,
        shown,
        captured,
        closedEntries,
        systemEvents,
        sidebarOrders,
        entriesColumn,
        tags,
        strip,
        columns,
        calendar,
        refiled,
        journal,
        received,
        textAge);
  }

  /** Whether enough of the header is on a screen to move the window with it. */
  private boolean isVisible(Position place, List<Rectangle2D> screens) {
    return screens.stream()
        .anyMatch(screen ->
            place.y() >= screen.getMinY()
                && place.y() + GRIP <= screen.getMaxY()
                && place.x() + width - GRIP >= screen.getMinX()
                && place.x() + GRIP <= screen.getMaxX());
  }

  public WindowState {
    width = Math.max(width, MIN_WIDTH);
    height = Math.max(height, MIN_HEIGHT);
    sidebarGroups = Set.copyOf(sidebarGroups);
    captured = captured.stream().distinct().limit(CapturePlace.REMEMBERED).toList();
    refiled = refiled.stream().distinct().limit(RefilePreferences.MOST_RECENT).toList();
  }
}
