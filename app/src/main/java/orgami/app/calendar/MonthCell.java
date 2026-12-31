package orgami.app.calendar;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.calendar.MonthLines.Shown;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/**
 * A day of a month: its number, and under it a chip for each entry as long as there is room, the
 * last line being "+N" if there is not. It shows one day after another, and keeps its chips.
 */
final class MonthCell extends Region {
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final PseudoClass OUTSIDE = PseudoClass.getPseudoClass("outside");
  private static final PseudoClass CURSOR = PseudoClass.getPseudoClass("cursor");
  private static final PseudoClass OPENED = PseudoClass.getPseudoClass("opened");
  private static final PseudoClass LAST_RIGHT = PseudoClass.getPseudoClass("last-right");
  private static final PseudoClass LAST_BELOW = PseudoClass.getPseudoClass("last-below");
  private static final double GAP = 2;

  private final Messages messages;

  /** A node of its own, so that the stylesheet can make the colour pale with an opacity. */
  private final Region shade = new Region();

  private final Label number = new Label();
  private final List<EntryChip> chips = new ArrayList<>();
  private final MoreMark more;

  private MonthDay day;
  private MonthLines.Day lane = MonthLines.Day.EMPTY;
  private String shortNumber = "";
  private String longNumber = "";
  private double lineHeight;

  /** The place of the day among all the days and entries, for a screen reader. */
  private int position;

  private boolean cursor;

  /** What a screen reader says of the day, without that it is open. */
  private String name = "";

  private boolean opened;
  private int bindings;

  MonthCell(Messages messages) {
    this.messages = messages;
    this.more = new MoreMark(messages);
    getStyleClass().add("month-cell");
    number.getStyleClass().add("cell-number");
    number.setManaged(false);
    number.setMouseTransparent(true);
    more.setVisible(false);
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    setAccessibleRoleDescription(messages.text("months.day.role"));
    // Placed by the grid, and a layout root: a change inside does not lay out the grid.
    setManaged(false);
    shade.getStyleClass().add("weekend-shade");
    shade.setManaged(false);
    shade.setMouseTransparent(true);
    shade.setVisible(false);
    getChildren().addAll(shade, number, more);
  }

  /** Returns the height of what is above the entries. */
  double numberHeight() {
    return Math.ceil(number.getFont().getSize() * 1.36) + 6;
  }

  MonthDay day() {
    return day;
  }

  void show(MonthDay value, MonthGridModel model) {
    day = value;
    Texts texts = Texts.of(value, model, messages);
    shortNumber = texts.number();
    longNumber = texts.withMonth();
    number.setText(shortNumber);
    pseudoClassStateChanged(TODAY, value.date().equals(model.today()));
    pseudoClassStateChanged(OUTSIDE, !model.isInMonth(value.date()));
    shade.setVisible(model.look().shaded().contains(value.date().getDayOfWeek()));
    name = texts.name();
    describe();
    requestLayout();
  }

  /** Says beside which edges another day would be, and is not shown: they get a line. */
  void markEdges(boolean right, boolean below) {
    pseudoClassStateChanged(LAST_RIGHT, right);
    pseudoClassStateChanged(LAST_BELOW, below);
  }

  /** Marks the day whose band is under its week. */
  void markOpened(boolean value) {
    if (opened != value) {
      opened = value;
      pseudoClassStateChanged(OPENED, value);
      describe();
    }
  }

  private void describe() {
    setAccessibleText(opened ? messages.text("month.band.day", name) : name);
  }

  private record Texts(String number, String withMonth, String name) {
    static Texts of(MonthDay day, MonthGridModel model, Messages messages) {
      String number = Integer.toString(day.date().getDayOfMonth());
      return new Texts(
          number,
          // Where a month begins, the number alone does not say which one.
          day.date().getDayOfMonth() == 1
              ? messages.text(
                  "date.short",
                  messages.text("date.first"),
                  messages.text("month.short." + day.date().getMonthValue()))
              : number,
          messages.text(
              "calendar.day.name",
              new DateWords(messages, model.today()).title(day.date()),
              SystemEventItems.count(day.items().stream(), messages)));
    }
  }

  /**
   * Gives a chip to the entries for which there is room. A chip that shows the same already is not
   * written again.
   *
   * @param lines what is on which line
   * @param first the position of the day; its entries follow
   * @param styled whether the CSS pass is over: the chips that get another text now would be drawn
   *     once with the styles of the one before
   */
  void fill(MonthLines.Day lines, int index, int first, boolean styled) {
    lane = lines;
    position = first;
    for (int i = 0; i < lane.shown().size(); i++) {
      Shown shown = lane.shown().get(i);
      GridItem item = shown.item();
      DayArrangement.Place place =
          item.isDeadline() ? DayArrangement.Place.DEADLINES : DayArrangement.Place.ALL_DAY;
      boolean added = i == chips.size();
      if (added) {
        EntryChip chip = new EntryChip(messages, true);
        chips.add(chip);
        getChildren().add(chip);
      }
      EntryChip chip = chips.get(i);
      if (!added && chip.looksLike(item, place, EntryChip.Beyond.NO, EntryChip.Beyond.NO)) {
        chip.replace(item);
      } else {
        chip.show(item, place);
        bindings++;
        if (styled) {
          chip.applyCss();
        }
      }
      chip.setTimeYields(lane.beside());
      if (chip.isCovered() != shown.joined()) {
        chip.markCovered(shown.joined());
        if (styled) {
          chip.applyCss();
        }
      }
      chip.setVisible(true);
    }
    for (int i = lane.shown().size(); i < chips.size(); i++) {
      chips.get(i).setVisible(false);
    }
    more.setVisible(!lane.hidden().isEmpty());
    if (!lane.hidden().isEmpty()) {
      more.show(index, lane.hidden());
    }
    requestLayout();
  }

  /** Returns how wide a "+N" beside an entry is, with the gap between them. */
  double markRoom() {
    return more.wantedWidth() + GAP;
  }

  /**
   * Whether a cell has room for a "+N" beside a few letters of an entry.
   *
   * @param width of a cell
   * @param letters the room for the entry
   */
  boolean hasRoomBeside(double width, double letters) {
    return width - 2 * GAP - 1 - markRoom() >= letters;
  }

  void setLineHeight(double value) {
    if (lineHeight != value) {
      lineHeight = value;
      requestLayout();
    }
  }

  /** Returns how many times a chip was given another text so far. */
  int bindings() {
    return bindings;
  }

  /** Returns how many chips and marks there are, the day itself left out. */
  int stops() {
    return lane.shown().size() + (lane.hidden().isEmpty() ? 0 : 1);
  }

  /**
   * Returns which stop shows or hides an entry, or -1. The stops are the chips and the "+N", from
   * the top.
   */
  int lineOf(GridItem item) {
    int line = stopOf(item);
    return line < 0 && lane.hidden().contains(item) ? lane.shown().size() : line;
  }

  private int stopOf(GridItem item) {
    for (int i = 0; i < lane.shown().size(); i++) {
      if (lane.shown().get(i).item() == item) {
        return i;
      }
    }
    return -1;
  }

  /** Returns the line, from the top, on which the chip of an entry is; 0 without a chip. */
  int rowOf(GridItem item) {
    int stop = stopOf(item);
    return stop < 0 ? 0 : lane.shown().get(stop).line();
  }

  /** Returns where the cursor is when it is on a stop. */
  GridCursor cursorAt(int line) {
    boolean hidden = line >= lane.shown().size();
    GridItem item = hidden ? lane.hidden().getFirst() : lane.shown().get(line).item();
    return new GridCursor(Optional.of(day.date()), Optional.of(item), hidden);
  }

  boolean isMore(int line) {
    return line == lane.shown().size();
  }

  /** Returns the chip or the "+N" of a stop; the day itself for -1. */
  Node nodeAt(int line) {
    return line < 0 ? this : isMore(line) ? more : chips.get(line);
  }

  /** Returns the chip of an entry, if there is room for one. */
  Optional<EntryChip> chipOf(GridItem item) {
    int line = stopOf(item);
    return line < 0 ? Optional.empty() : Optional.of(chips.get(line));
  }

  /** Makes the chips pale whose entries are drawn elsewhere. */
  void markAway(Predicate<GridItem> away) {
    for (int i = 0; i < lane.shown().size(); i++) {
      chips.get(i).markAway(away.test(lane.shown().get(i).item()));
    }
  }

  /** Puts a chip of the grid itself over a line of this day. */
  void placeOver(EntryChip chip, int line) {
    chip.place(
        getLayoutX() + 1 + GAP,
        getLayoutY() + numberHeight() + line * lineHeight,
        Math.max(0, getWidth() - 2 * GAP - 1),
        lineHeight - 2);
  }

  /** Marks what the cursor is on, if it is on this day. */
  void mark(GridCursor value) {
    boolean here = day != null && value.day().filter(day.date()::equals).isPresent();
    int line = here ? value.item().map(this::lineOf).orElse(-1) : -1;
    for (int i = 0; i < lane.shown().size(); i++) {
      chips.get(i).mark(i == line, position + 1 + i);
    }
    more.mark(here && line == lane.shown().size(), position + 1 + lane.shown().size());
    boolean onDay = here && line < 0;
    if (cursor != onDay) {
      cursor = onDay;
      pseudoClassStateChanged(CURSOR, onDay);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }
  }

  @Override
  protected void layoutChildren() {
    // Beside the lines at the top and at the left, and those that close the grid.
    shade.resizeRelocate(1, 1, Math.max(0, getWidth() - 1), Math.max(0, getHeight() - 1));
    double top = numberHeight();
    double room = getWidth() - 2 * GAP - 1;
    number.setText(longNumber);
    if (Math.ceil(number.prefWidth(-1)) > room) {
      number.setText(shortNumber);
    }
    number.resizeRelocate(1 + GAP, 2, Math.min(room, Math.ceil(number.prefWidth(-1))), top - 4);
    double chipWidth = Math.max(0, room);
    double markWidth = lane.beside() ? markRoom() : 0;
    for (int i = 0; i < lane.shown().size(); i++) {
      Shown shown = lane.shown().get(i);
      double y = top + shown.line() * lineHeight;
      if (shown.joined()) {
        // A bar goes on over the line between two days.
        chips
            .get(i)
            .place(0, y, getWidth() - (markWidth > 0 ? markWidth + GAP : 0), lineHeight - 2);
      } else {
        chips.get(i).place(1 + GAP, y, chipWidth - markWidth, lineHeight - 2);
      }
    }
    double moreWidth = lane.beside() ? markWidth - GAP : chipWidth;
    more.resizeRelocate(
        1 + GAP + chipWidth - moreWidth,
        top + lane.moreLine() * lineHeight,
        moreWidth,
        lineHeight - 2);
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case INDEX -> position;
      case SELECTED -> cursor;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }
}
