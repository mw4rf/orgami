package orgami.app.calendar;

import java.util.Optional;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.controls.ReminderMark;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;
import orgami.engine.preferences.CalendarEntries.DoneLook;

/**
 * An entry in a calendar: its keyword, time and title on the colour of its category. It shows one
 * item after another while the grid scrolls. An event of the calendar of the system has it too,
 * with a surface of its own, and so has a reminder of the system, with its circle. Where there is
 * one line, the title follows the keyword; where there are more, it is under the keyword and the
 * time and takes the lines left.
 *
 * <p>One {@link #onLine} lies along the hours: midnight is at its left and right, its time comes
 * first, its text is in the middle of its height, and a deadline has a sign.
 */
final class EntryChip extends Region {
  /** Whether an entry goes on beyond one end of its chip, and why the chip ends there. */
  enum Beyond {
    NO,
    /** The day begins or ends there. */
    MIDNIGHT,
    /** The hours that are shown begin or end there. */
    HOURS;

    private static Beyond of(boolean midnight, boolean hours) {
      return midnight ? MIDNIGHT : hours ? HOURS : NO;
    }

    static Beyond before(DayPart<?> part, HourSpan hours) {
      return of(part.continuesBefore(), hours.cutsStart(part));
    }

    static Beyond after(DayPart<?> part, HourSpan hours) {
      return of(part.continuesAfter(), hours.cutsEnd(part));
    }
  }

  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
  private static final PseudoClass STRUCK = PseudoClass.getPseudoClass("struck");
  private static final PseudoClass BLOCKED = PseudoClass.getPseudoClass("blocked");
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass DEADLINE = PseudoClass.getPseudoClass("deadline");
  private static final PseudoClass BEFORE = PseudoClass.getPseudoClass("continues-before");
  private static final PseudoClass AFTER = PseudoClass.getPseudoClass("continues-after");
  private static final PseudoClass REPEAT = PseudoClass.getPseudoClass("repeat");
  private static final PseudoClass CLOSED = PseudoClass.getPseudoClass("closed");
  private static final PseudoClass SYSTEM_EVENT = PseudoClass.getPseudoClass("event");
  private static final PseudoClass SYSTEM_REMINDER = PseudoClass.getPseudoClass("reminder");
  private static final PseudoClass AWAY = PseudoClass.getPseudoClass("away");
  private static final PseudoClass WRITING = PseudoClass.getPseudoClass("waiting");
  private static final PseudoClass COVERED = PseudoClass.getPseudoClass("covered");
  private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");

  /**
   * Below this width, or height, the corners are square: JavaFX cuts a radius to half the smallest
   * side, and draws those of 1 to 4 pixels many times slower (plan/ARCHITECTURE.md §8).
   */
  private static final double NARROW_SIZE = 14;

  private static final double BAR = 3;
  private static final double LEFT = 9;
  private static final double RIGHT = 4;
  private static final double TOP = 2;
  private static final double GAP = 5;
  private static final double ARROW = 8;
  private static final double SIGN = 9;

  /** What the sign of a closed entry or of a note takes more than the bar, in whose place it is. */
  private static final double CHECK_ROOM = 8;

  /** Where the title begins after the circle of a reminder of the system. */
  private static final double CIRCLE_END = 4 + ReminderMark.SIZE + GAP;

  private final Messages messages;

  /** Whether the time comes first and stays, where the place of the chip does not say it. */
  private final boolean timeFirst;

  /** Whether the hours go from left to right. */
  private final boolean onLine;

  /** Whether it goes over several days of a month. */
  private boolean acrossDays;

  /** Whether the time goes where the first word of the title has no room after it. */
  private boolean timeYields;

  /** A node of its own, so that the stylesheet can make the colour pale with an opacity. */
  private final Region background = part("chip-background");

  private final Region bar = part("chip-bar");
  private final ChipText keyword = new ChipText("chip-keyword");
  private final ChipText time = new ChipText("chip-time");
  private final ChipText title = new ChipText("chip-title");

  /** Only a chip that goes on over midnight has them. */
  private Region arrowBefore;

  private Region arrowAfter;

  /** Only a repeat of a date has it. */
  private Region sign;

  /** Only an entry that is there because it was closed has it. */
  private Region check;

  /** Only a task that is there because it is in the note of the day has it. */
  private Region page;

  /** Only a deadline along the hours has it. */
  private Region limit;

  /** Only a reminder of the system has it. */
  private ReminderMark circle;

  /** Only what several calendars have has it, where its calendar is named: after the time. */
  private ChipText others;

  private GridItem item;
  private DayArrangement.Place place;
  private Beyond before = Beyond.NO;
  private Beyond after = Beyond.NO;
  private boolean selected;
  private int index;

  EntryChip(Messages messages) {
    this(messages, false);
  }

  EntryChip(Messages messages, boolean timeFirst) {
    this(messages, timeFirst, false);
  }

  /**
   * Makes a chip that lies along the hours.
   *
   * @param timeStays whether the time stays where there is no room for the title beside it; that of
   *     a deadline always does
   */
  static EntryChip onLine(Messages messages, boolean timeStays) {
    return new EntryChip(messages, timeStays, true);
  }

  /**
   * Makes a chip that draws an entry over several days of a month. It is only looked at: the days
   * have a chip each, which is under it.
   */
  static EntryChip acrossDays(Messages messages) {
    EntryChip chip = new EntryChip(messages, false, true);
    chip.acrossDays = true;
    chip.getStyleClass().add("month-bar");
    chip.setAccessibleRole(AccessibleRole.NODE);
    chip.setMouseTransparent(true);
    return chip;
  }

  private EntryChip(Messages messages, boolean timeFirst, boolean onLine) {
    this.messages = messages;
    this.timeFirst = timeFirst;
    this.onLine = onLine;
    getStyleClass().add("entry-chip");
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    // Placed by the grid, and a layout root: a change inside does not lay out the grid.
    setManaged(false);
    // JavaFX warns of a colour that is looked up and not found.
    Tint.NEUTRAL.apply(this);
    Tint.NEUTRAL.apply(keyword);
    getChildren().addAll(background, bar, keyword, time, title);
  }

  private static Region part(String styleClass) {
    Region region = new Region();
    region.getStyleClass().add(styleClass);
    region.setMouseTransparent(true);
    region.setManaged(false);
    return region;
  }

  GridItem item() {
    return item;
  }

  /** Whether {@link #show} would change nothing in sight. */
  boolean looksLike(
      GridItem value, DayArrangement.Place where, Beyond continuesBefore, Beyond continuesAfter) {
    return place == where
        && before == continuesBefore
        && after == continuesAfter
        && item.looksLike(value);
  }

  /** Takes another item that looks the same: no text changes. */
  void replace(GridItem value) {
    item = value;
  }

  /** Shows an item whole. */
  void show(GridItem value, DayArrangement.Place where) {
    show(value, where, Beyond.NO, Beyond.NO);
  }

  /**
   * Shows an item.
   *
   * @param continuesBefore whether it began before what is at the top
   * @param continuesAfter whether it goes on after what is at the bottom
   */
  void show(
      GridItem value, DayArrangement.Place where, Beyond continuesBefore, Beyond continuesAfter) {
    item = value;
    place = where;
    before = continuesBefore;
    after = continuesAfter;
    pseudoClassStateChanged(DEADLINE, where == DayArrangement.Place.DEADLINES);
    Optional<DoneLook> done = value.doneLook();
    pseudoClassStateChanged(DONE, done.filter(DoneLook.DIM::equals).isPresent());
    pseudoClassStateChanged(
        STRUCK,
        done.filter(DoneLook.STRIKE::equals).isPresent()
            || value.reminder().filter(SystemReminder::done).isPresent());
    pseudoClassStateChanged(BLOCKED, value.isBlocked());
    pseudoClassStateChanged(SYSTEM_EVENT, value.event().isPresent());
    pseudoClassStateChanged(SYSTEM_REMINDER, value.reminder().isPresent());
    pseudoClassStateChanged(REPEAT, value.isRepeat());
    pseudoClassStateChanged(CLOSED, value.isClosed());
    pseudoClassStateChanged(BEFORE, continuesBefore());
    pseudoClassStateChanged(AFTER, continuesAfter());
    value.tint().apply(this);
    keyword.setText(value.shownKeyword().map(KeywordMark::word).orElse(""));
    value.keyword().ifPresent(mark -> mark.tint().apply(keyword));
    time.setText(value.shownTime());
    title.setText(value.title());
    if (continuesBefore() && arrowBefore == null) {
      arrowBefore = arrow("chip-arrow-before");
    }
    if (continuesAfter() && arrowAfter == null) {
      arrowAfter = arrow("chip-arrow-after");
    }
    if (value.isRepeat() && sign == null) {
      sign = part("chip-repeat");
      getChildren().add(sign);
    }
    if (value.isClosed() && check == null) {
      check = part("chip-check");
      getChildren().add(check);
    }
    if (value.isOfNote() && page == null) {
      page = part("chip-note");
      getChildren().add(page);
    }
    if (onLine && where == DayArrangement.Place.DEADLINES && limit == null) {
      limit = part("chip-limit");
      getChildren().add(limit);
    }
    if (value.reminder().isPresent()) {
      if (circle == null) {
        circle = new ReminderMark();
        circle.setManaged(false);
        getChildren().add(circle);
      }
      circle.show(value.reminder().get());
    }
    requestLayout();
    if (acrossDays) {
      return;
    }
    setAccessibleRoleDescription(
        messages.text(
            value.event().isPresent()
                ? "calendar.item.event"
                : value.reminder().isPresent()
                    ? "calendar.item.reminder"
                    : value.isClosed()
                        ? "calendar.item.closed"
                        : where == DayArrangement.Place.DEADLINES
                            ? "calendar.item.deadline"
                            : "calendar.item.entry"));
    setAccessibleText(
        value.description()
            + beyond(before, "calendar.item.continues-before", "calendar.item.starts-earlier")
            + beyond(after, "calendar.item.continues-after", "calendar.item.ends-later"));
  }

  private String beyond(Beyond end, String midnight, String hours) {
    return end == Beyond.NO ? "" : ", " + messages.text(end == Beyond.MIDNIGHT ? midnight : hours);
  }

  /** Shows another time than that of the item, until the next item; nothing if it is empty. */
  void showTime(String text) {
    if (!time.getText().equals(text)) {
      time.setText(text);
      requestLayout();
    }
  }

  /**
   * Shows how many more calendars have the item, after what is shown as its time, until the next
   * item. Both then have a tooltip.
   *
   * @param more empty for none
   * @param all the names of all of them
   */
  void showOthers(String more, String all) {
    if (more.isEmpty() && others == null) {
      return;
    }
    if (others == null) {
      others = new ChipText("chip-time");
      others.getStyleClass().add("more-calendars");
      getChildren().add(others);
    }
    others.setText(more);
    Tooltip tooltip = more.isEmpty() ? null : new Tooltip(all);
    for (ChipText text : new ChipText[] {time, others}) {
      text.setTooltip(tooltip);
      // Else it is never pointed at. What the mouse does there is told to the chip all the same.
      text.setMouseTransparent(more.isEmpty());
    }
    requestLayout();
  }

  private Region arrow(String styleClass) {
    Region arrow = part(styleClass);
    arrow.getStyleClass().add("chip-arrow");
    getChildren().add(arrow);
    return arrow;
  }

  void mark(boolean value, int position) {
    index = position;
    if (selected != value) {
      selected = value;
      pseudoClassStateChanged(SELECTED, value);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }
  }

  /** Whether the item is drawn elsewhere, where the user has moved it. */
  void markAway(boolean value) {
    pseudoClassStateChanged(AWAY, value);
  }

  /** Whether the item was dropped here, and the file does not have it yet. */
  void markWriting(boolean writing) {
    pseudoClassStateChanged(WRITING, writing);
  }

  /** Whether another chip draws it; the pointer and a screen reader find it as before. */
  boolean isCovered() {
    return getPseudoClassStates().contains(COVERED);
  }

  void markCovered(boolean value) {
    pseudoClassStateChanged(COVERED, value);
  }

  void setTimeYields(boolean value) {
    if (timeYields != value) {
      timeYields = value;
      requestLayout();
    }
  }

  DayArrangement.Place where() {
    return place;
  }

  boolean continuesBefore() {
    return before != Beyond.NO;
  }

  boolean continuesAfter() {
    return after != Beyond.NO;
  }

  void place(double x, double y, double width, double height) {
    pseudoClassStateChanged(NARROW, Math.min(width, height) < NARROW_SIZE);
    resizeRelocate(x, y, width, height);
  }

  @Override
  protected void layoutChildren() {
    if (onLine) {
      layoutOnLine();
      return;
    }
    double width = getWidth();
    double height = getHeight();
    background.resizeRelocate(0, 0, width, height);
    boolean closed = item.isClosed();
    boolean ofNote = item.isOfNote();
    boolean reminder = item.reminder().isPresent();
    double left = reminder ? CIRCLE_END : closed || ofNote ? LEFT + CHECK_ROOM : LEFT;
    bar.setVisible(place != DayArrangement.Place.DEADLINES && !closed && !ofNote && !reminder);
    bar.resizeRelocate(3, 3, BAR, Math.max(0, height - 6));
    placeArrow(arrowBefore, continuesBefore(), 1);
    placeArrow(arrowAfter, continuesAfter(), height - 5);
    double top = TOP + (continuesBefore() ? 4 : 0);
    double bottom = height - 1 - (continuesAfter() ? 5 : 0);
    double line = title.lineHeight();
    double metaLine = Math.max(keyword.lineHeight(), time.lineHeight());
    boolean lane = place != DayArrangement.Place.HOURS;
    boolean oneLine = lane || bottom - top < metaLine + line;
    double room = width - left - RIGHT;
    double signLine = lane ? height : Math.min(bottom - top, metaLine);
    double signTop = Math.round((lane ? 0 : top) + (signLine - SIGN) / 2);
    if (check != null) {
      check.setVisible(closed);
      check.resizeRelocate(4, signTop, SIGN, SIGN);
    }
    if (page != null) {
      page.setVisible(ofNote);
      page.resizeRelocate(4, signTop, SIGN, SIGN);
    }
    if (circle != null) {
      circle.setVisible(reminder);
      circle.resizeRelocate(4, signTop, ReminderMark.SIZE, ReminderMark.SIZE);
    }
    if (sign != null) {
      // Without room for it, the pale bar or the dashed frame says it. The keyword comes first.
      double timeRoom = timeFirst ? time.wantedWidth() : 0;
      boolean keywordStays =
          !hasRoomForKeyword(room, oneLine) || hasRoomForKeyword(room - SIGN - GAP, oneLine);
      sign.setVisible(item.isRepeat() && room - timeRoom > SIGN + 3 * line && keywordStays);
      if (sign.isVisible()) {
        sign.resizeRelocate(left + room - SIGN, signTop, SIGN, SIGN);
        room -= SIGN + GAP;
      }
    }
    if (oneLine) {
      placeLine(lane ? 0 : top, lane ? height : Math.min(bottom - top, line), left, room);
    } else {
      placeLines(top, bottom, left, room, metaLine);
    }
  }

  private void layoutOnLine() {
    double width = getWidth();
    double height = getHeight();
    background.resizeRelocate(0, 0, width, height);
    boolean deadline = place == DayArrangement.Place.DEADLINES;
    boolean signed = false;
    double signTop = Math.round((height - SIGN) / 2);
    Region[] signs = {check, page, limit, circle};
    boolean[] wanted = {item.isClosed(), item.isOfNote(), deadline, item.reminder().isPresent()};
    for (int i = 0; i < signs.length; i++) {
      if (signs[i] != null) {
        signs[i].setVisible(wanted[i] && !signed);
        double size = signs[i] == circle ? ReminderMark.SIZE : SIGN;
        signs[i].resizeRelocate(4, signTop, size, size);
        signed |= wanted[i];
      }
    }
    bar.setVisible(!signed && !continuesBefore());
    bar.resizeRelocate(3, 3, BAR, Math.max(0, height - 6));
    placeSideArrow(arrowBefore, continuesBefore(), 2);
    placeSideArrow(arrowAfter, continuesAfter(), width - 6);
    double left = item.reminder().isPresent() ? CIRCLE_END : signed ? LEFT + CHECK_ROOM : LEFT;
    double room = width - left - RIGHT - (continuesAfter() ? 5 : 0);
    if (sign != null) {
      // Without room for it, the pale bar or the dashed frame says it. The keyword comes first.
      double less = room - SIGN - GAP;
      sign.setVisible(
          item.isRepeat()
              && less > 3 * title.lineHeight()
              && (!hasRoomOnLine(room) || hasRoomOnLine(less)));
      if (sign.isVisible()) {
        sign.resizeRelocate(left + less + GAP, signTop, SIGN, SIGN);
        room = less;
      }
    }
    double line = title.lineHeight();
    double metaLine = Math.max(keyword.lineHeight(), time.lineHeight());
    boolean whole = lengthOnLine(true, true) <= room;
    if (!whole && place == DayArrangement.Place.HOURS && height >= metaLine + line + 2) {
      placeUnder(left, room, metaLine);
      return;
    }
    double end = left + Math.max(0, room);
    boolean withKeyword = !keyword.getText().isEmpty() && (whole || hasRoomOnLine(room));
    double beside = room - (withKeyword ? keyword.wantedWidth() + GAP : 0);
    boolean withTime =
        !time.getText().isEmpty()
            && (whole
                || timeFirst
                || deadline
                || (place == DayArrangement.Place.HOURS || acrossDays)
                    && time.wantedWidth() + GAP + leastTitle() <= beside);
    double x = placeBeside(time, withTime, left, 0, height, end);
    x = placeBeside(keyword, withKeyword, x, 0, height, end);
    title.setWrapText(false);
    title.setAlignment(Pos.CENTER_LEFT);
    title.setTextOverrun(overrunIn(end - x));
    // After a time, less than a few letters is only an ellipsis.
    title.setVisible(whole || end - x > (x > left ? 2 * line : line / 2));
    title.resizeRelocate(x, 0, Math.max(0, end - x), height);
  }

  /** Returns the room without which nothing is put before the title: that of its first word. */
  private double leastTitle() {
    return Math.max(title.leastWidth(), Math.min(title.wantedWidth(), 2 * title.lineHeight() + 1));
  }

  /** Returns the width of the title with what comes before it. */
  private double lengthOnLine(boolean withTime, boolean withKeyword) {
    double length = title.wantedWidth();
    for (ChipText text : new ChipText[] {time, keyword}) {
      if (!text.getText().isEmpty() && (text == time ? withTime : withKeyword)) {
        length += text.wantedWidth() + GAP;
      }
    }
    return length;
  }

  /** In a very short bar, letters say more than an ellipsis in their place. */
  private OverrunStyle overrunIn(double room) {
    return room < 2 * title.lineHeight() ? OverrunStyle.CLIP : OverrunStyle.ELLIPSIS;
  }

  /** Whether the keyword fits with the title, or leaves enough for it. */
  private boolean hasRoomOnLine(double room) {
    double stays = timeFirst || place == DayArrangement.Place.DEADLINES ? time.wantedWidth() : 0;
    double left = room - (stays > 0 ? stays + GAP : 0) - keyword.wantedWidth() - GAP;
    return !keyword.getText().isEmpty()
        && (left >= title.wantedWidth() || left > 4 * title.lineHeight());
  }

  /** Time and keyword above the title, as far as they fit; the time goes first. */
  private void placeUnder(double left, double room, double metaLine) {
    double end = left + Math.max(0, room);
    double keywordWidth = keyword.wantedWidth();
    double timeWidth = time.wantedWidth();
    boolean cut = before == Beyond.HOURS || after == Beyond.HOURS;
    // What is cut has no other sign of its time.
    boolean instead = cut && timeWidth > 0 && timeWidth <= room;
    boolean withKeyword =
        keywordWidth > 0 && keywordWidth + (instead ? timeWidth + GAP : 0) <= room;
    boolean withTime =
        timeWidth > 0
            && timeWidth + (withKeyword ? keywordWidth + GAP : 0) <= room
            && (cut || withKeyword || hasRoomUnderTime(room, metaLine));
    double above = withKeyword || withTime ? metaLine : 0;
    // Where a word would be cut in two, one line and its ellipsis say more.
    title.setWrapText(title.widestWord() <= room);
    title.setTextOverrun(overrunIn(room));
    title.setAlignment(Pos.TOP_LEFT);
    double titleHeight =
        Math.min(getHeight() - 2 - above, title.prefHeight(Math.max(1, Math.floor(room))));
    double y = Math.max(1, Math.round((getHeight() - above - titleHeight) / 2));
    double x = placeBeside(time, withTime, left, y, metaLine, end);
    placeBeside(keyword, withKeyword, x, y, metaLine, end);
    title.setVisible(room > title.lineHeight() / 2);
    title.resizeRelocate(left, y + above, Math.max(0, room), titleHeight);
  }

  /** Whether a time above the title cuts no title that is whole without it, and no first word. */
  private boolean hasRoomUnderTime(double room, double metaLine) {
    double wanted = title.widestWord() <= room ? wrappedHeight(room) : title.lineHeight();
    double height = getHeight() - 2;
    return wanted <= height - metaLine || wanted > height && title.leastWidth() <= room;
  }

  private double wrappedHeight(double room) {
    title.setWrapText(true);
    return title.prefHeight(Math.max(1, Math.floor(room)));
  }

  /** Puts a text at a place if it is wanted, and returns where the next one starts. */
  private static double placeBeside(
      ChipText text, boolean shown, double x, double y, double height, double end) {
    text.setVisible(shown);
    if (!shown) {
      return x;
    }
    double wanted = text.wantedWidth();
    text.resizeRelocate(x, y, Math.max(0, Math.min(wanted, end - x)), height);
    return Math.min(end, x + wanted + GAP);
  }

  private void placeSideArrow(Region arrow, boolean shown, double x) {
    if (arrow != null) {
      arrow.setVisible(shown);
      arrow.resizeRelocate(x, Math.round((getHeight() - ARROW) / 2), 4, ARROW);
    }
  }

  /** Whether a keyword fits: on the line of the title, it must leave enough for the title. */
  private boolean hasRoomForKeyword(double room, boolean oneLine) {
    double width = keyword.wantedWidth();
    if (!oneLine) {
      return width > 0 && width <= room;
    }
    double timeWidth = leadsWithTime(room) ? time.wantedWidth() : 0;
    double left = Math.max(0, room) - (timeWidth > 0 ? timeWidth + GAP : 0);
    return width > 0 && left - width - GAP > 4 * title.lineHeight();
  }

  /** Whether the time comes first. How late a reminder is comes after it, if there is room. */
  private boolean leads() {
    return timeFirst && !item.isLate();
  }

  private boolean leadsWithTime(double room) {
    return leads() && (!timeYields || time.wantedWidth() + GAP + leastTitle() <= room);
  }

  /** Keyword, title, then the time if the title leaves room for it. */
  private void placeLine(double top, double height, double left, double room) {
    double x = left;
    double end = left + Math.max(0, room);
    double line = title.lineHeight();
    double othersWidth = others == null ? 0 : others.wantedWidth();
    double timeWidth = time.wantedWidth() + (othersWidth > 0 ? GAP + othersWidth : 0);
    boolean leads = leadsWithTime(room) && timeWidth > 0;
    if (leads) {
      time.resizeRelocate(x, top, Math.min(timeWidth, end - x), height);
      x += timeWidth + GAP;
    }
    double keywordWidth = keyword.wantedWidth();
    boolean withKeyword = hasRoomForKeyword(room, true);
    keyword.setVisible(withKeyword);
    if (withKeyword) {
      keyword.resizeRelocate(x, top, keywordWidth, height);
      x += keywordWidth + GAP;
    }
    boolean withTime =
        timeWidth > 0
            && (leads
                || !leads()
                    && end - x - timeWidth - GAP
                        >= (item.isLate()
                            ? leastTitle()
                            : Math.min(title.wantedWidth(), 8 * line)));
    time.setVisible(withTime);
    if (withTime && !leads()) {
      time.resizeRelocate(end - timeWidth, top, time.wantedWidth(), height);
      if (othersWidth > 0) {
        others.resizeRelocate(end - othersWidth, top, othersWidth, height);
      }
      end -= timeWidth + GAP;
    }
    if (others != null) {
      others.setVisible(withTime && othersWidth > 0);
    }
    title.setWrapText(false);
    title.setAlignment(Pos.CENTER_LEFT);
    // After a time, less than a few letters is only an ellipsis.
    title.setVisible(end - x > (leads ? 2 * line : line / 2));
    title.resizeRelocate(x, top, Math.max(0, end - x), height);
  }

  /**
   * The place of the chip says the time already, so the time is what goes when the width is not
   * enough for both, and the keyword if it does not fit alone.
   */
  private void placeLines(double top, double bottom, double left, double room, double metaLine) {
    double keywordWidth = keyword.wantedWidth();
    double timeWidth = time.wantedWidth();
    boolean withKeyword = hasRoomForKeyword(room, false);
    double used = withKeyword ? keywordWidth + GAP : 0;
    boolean withTime = timeWidth > 0 && used + timeWidth <= room;
    keyword.setVisible(withKeyword);
    keyword.resizeRelocate(left, top, keywordWidth, metaLine);
    time.setVisible(withTime);
    time.resizeRelocate(left + used, top, timeWidth, metaLine);
    double y = withKeyword || withTime ? top + metaLine : top;
    title.setWrapText(true);
    // Under the time, also where the lines do not fill the height.
    title.setAlignment(Pos.TOP_LEFT);
    title.setVisible(room > title.lineHeight() / 2);
    title.resizeRelocate(
        left, y, Math.max(0, room), Math.min(bottom - y, title.prefHeight(Math.max(1, room))));
  }

  private void placeArrow(Region arrow, boolean shown, double y) {
    if (arrow != null) {
      arrow.setVisible(shown);
      arrow.resizeRelocate(Math.round((getWidth() - ARROW) / 2), y, ARROW, 4);
    }
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case INDEX -> index;
      case SELECTED -> selected;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }
}
