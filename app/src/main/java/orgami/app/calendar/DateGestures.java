package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.calendar.DayArrangement.Place;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.EntryMatches;
import orgami.app.platform.SystemEvent;
import orgami.app.write.TimeBlock;
import orgami.engine.index.EntryInfo;

/**
 * Moves and resizes entries: what is held now, what was dropped and is being written, and what the
 * user is told of it. It knows days and minutes, not pixels, and holds items, never their nodes,
 * which show other items while the grid scrolls.
 */
final class DateGestures {
  /** What of an item is held. */
  enum Part {
    WHOLE,
    START,
    END
  }

  /**
   * What the user is told, in the grid itself.
   *
   * @param refusal whether something was not possible; else it says where a key has taken an entry
   */
  record Notice(String text, boolean refusal) {
    static final Notice NONE = new Notice("", false);

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Notice[length=" + text.length() + "]";
    }
  }

  /**
   * Where an item is drawn that is not there in the file, or not yet.
   *
   * @param origin the item of the model
   * @param shown the same with the time of the new place
   * @param writing whether it was dropped
   */
  record Ghost(GridItem origin, GridItem shown, Place place, Slot slot, boolean writing) {}

  /** An item that is held or was dropped. */
  private static final class Move {
    private GridItem item;
    private MovableDate date;
    private final Place place;

    /** Whether its time can change too. */
    private final boolean timed;

    /** The day of the part that is held. */
    private final LocalDate day;

    private final Slot from;
    private Slot to;

    Move(GridItem item, MovableDate date, Place place, boolean timed, LocalDate day, Slot from) {
      this.item = item;
      this.date = date;
      this.place = place;
      this.timed = timed;
      this.day = day;
      this.from = from;
      this.to = from;
    }
  }

  /** What the user holds, with the pointer or with the keyboard. */
  private static final class Hold {
    private final Move move;
    private final Part part;
    private final boolean keys;

    Hold(Move move, Part part, boolean keys) {
      this.move = move;
      this.part = part;
      this.keys = keys;
    }
  }

  /** What was dropped, until the grid shows the file that has it. */
  private static final class Writing {
    private final Move move;

    /** The entry in the model that is shown, and whether its file was read again since. */
    private EntryInfo entry;

    private boolean readAgain;
    private boolean written;

    /** Nothing if the days shown do not have the item. */
    private boolean inSight = true;

    Writing(Move move) {
      this.move = move;
      this.entry = move.item.row().entry();
    }

    boolean isOver() {
      return written && readAgain;
    }
  }

  /** What comes from a list, over a place of the calendar. */
  private record Coming(TimeBlock block, Ghost ghost) {}

  private final Messages messages;

  /** Draws again what depends on this. */
  private Runnable changed = () -> {};

  private Optional<CalendarChanges> changes = Optional.empty();
  private TimeGridModel model = TimeGridModel.EMPTY;
  private DateWords words;
  private Hold hold;
  private Optional<Coming> coming = Optional.empty();
  private final List<Writing> writings = new ArrayList<>();
  private final ReadOnlyObjectWrapper<Notice> notice =
      new ReadOnlyObjectWrapper<>(this, "notice", Notice.NONE);

  DateGestures(Messages messages) {
    this.messages = messages;
    this.words = new DateWords(messages, model.today());
  }

  void setChanges(CalendarChanges value) {
    changes = Optional.of(value);
  }

  void setOnChanged(Runnable action) {
    changed = action;
  }

  ReadOnlyObjectProperty<Notice> noticeProperty() {
    return notice.getReadOnlyProperty();
  }

  /** Forgets what the user was told. Returns whether there was something. */
  boolean clearNotice() {
    boolean shown = !notice.get().equals(Notice.NONE);
    notice.set(Notice.NONE);
    return shown;
  }

  /** Tells what something else than a move does. */
  void tell(String text) {
    notice.set(new Notice(text, false));
  }

  /** Tells why something is not possible. */
  void refuse(String text) {
    notice.set(new Notice(text, true));
  }

  // --- What is possible --------------------------------------------------------

  /** Whether anything can be changed at all from this grid. */
  boolean isEnabled() {
    return changes.isPresent();
  }

  /** Says why what is of another calendar stays where it is. */
  private String ofOthers(GridItem item) {
    return messages.text(
        item.reminder().isPresent()
            ? "calendar.move.reminder"
            : item.event().filter(SystemEvent::holiday).isPresent()
                ? "calendar.move.holiday"
                : "calendar.move.event");
  }

  /** Returns why an item stays where it is, in words for the user; nothing if it can be moved. */
  Optional<String> obstacle(GridItem item) {
    if (item.isForeign()) {
      return Optional.of(ofOthers(item));
    }
    return changes.flatMap(outside -> obstacle(new MovableDate(item), item, outside));
  }

  private Optional<String> obstacle(MovableDate date, GridItem item, CalendarChanges outside) {
    return outside
        .obstacle(date.entry())
        .or(() ->
            date.obstacle()
                .map(reason ->
                    switch (reason) {
                      case REPEAT ->
                          messages.text(
                              reason.key(), words.full(item.reason().date().orElseThrow()));
                      case LOG_RECORD ->
                          messages.text(
                              reason.key(), words.full(item.reason().day().orElseThrow()));
                      default -> messages.text(reason.key());
                    }))
        .or(() ->
            writings.stream().anyMatch(writing -> writing.entry == item.row().entry())
                ? Optional.of(messages.text("calendar.move.writing"))
                : Optional.empty());
  }

  /** Returns the parts of an item on the grid that the mouse can hold apart from the whole. */
  List<Part> edges(GridItem item) {
    if (!isEnabled() || !model.hours().gestures().dragEntries() || obstacle(item).isPresent()) {
      return List.of();
    }
    Optional<Slot> slot = timedSlot(new MovableDate(item), item);
    // Without a range, the end that is drawn is only that of the default length.
    return slot.isEmpty()
        ? List.of()
        : slot.get().end().isEmpty() ? List.of(Part.END) : List.of(Part.START, Part.END);
  }

  /** Returns where an item is on the grid if its time is the one written in its timestamp. */
  private Optional<Slot> timedSlot(MovableDate date, GridItem item) {
    return gridSlot(item).filter(slot -> date.written().filter(slot::equals).isPresent());
  }

  private Optional<Slot> gridSlot(GridItem item) {
    return model.days().stream()
        .flatMap(day -> day.timed().stream())
        .filter(occurrence -> occurrence.key() == item)
        .findFirst()
        .map(occurrence -> new Slot(occurrence.start(), occurrence.end()));
  }

  // --- Holding -----------------------------------------------------------------

  boolean isHolding() {
    return hold != null;
  }

  boolean isHoldingWithKeys() {
    return hold != null && hold.keys;
  }

  /** Whether the height of the pointer matters to what is held. */
  boolean isHoldingTime() {
    return hold != null && !hold.keys && hold.move.timed;
  }

  /**
   * Takes hold of an item, or says why not.
   *
   * @param day the day of the part that the user has taken
   * @param keys whether it is with the keyboard
   */
  boolean take(GridItem item, Place place, LocalDate day, Part part, boolean keys) {
    hold = null;
    clearNotice();
    if (!keys && !model.hours().gestures().dragEntries()) {
      return false;
    }
    if (!isEnabled() || model.days().stream().noneMatch(shown -> shown.contains(item))) {
      return false;
    }
    if (item.isForeign()) {
      refuse(ofOthers(item));
      return false;
    }
    MovableDate date = new MovableDate(item);
    Optional<String> obstacle = obstacle(date, item, changes.get());
    if (obstacle.isPresent()) {
      refuse(obstacle.get());
      return false;
    }
    boolean timed = place == Place.HOURS && timedSlot(date, item).isPresent();
    Slot from = place == Place.HOURS ? gridSlot(item).orElseThrow() : Slot.day(day);
    hold = new Hold(new Move(item, date, place, timed, day, from), timed ? part : Part.WHOLE, keys);
    if (place == Place.HOURS && !timed && !keys) {
      sayDayOnly();
    }
    return true;
  }

  private void sayDayOnly() {
    refuse(
        messages.text(
            hold.move.place == Place.HOURS
                ? "calendar.move.title-time"
                : "calendar.move.day-only"));
  }

  /**
   * Follows the pointer.
   *
   * @param day the one under the pointer
   * @param minutes how far it is from where it took hold, on the grid
   * @param fine whether to take the finer steps
   */
  void drag(LocalDate day, double minutes, boolean fine) {
    Move move = hold.move;
    long days = ChronoUnit.DAYS.between(move.day, day);
    int step = model.hours().step(fine);
    HourSpan hours = model.hours().span();
    LocalDateTime end = move.from.shownEnd(model.hours().defaultLength());
    place(
        switch (hold.part) {
          case WHOLE ->
              move.timed
                  ? move.from
                      .moved(move.day, days, minutes, step, move.date.lastEnd())
                      .within(hours, day, move.from.plusDays(days), step)
                  : move.from.plusDays(days);
          case START -> move.from.withStart(minutes, step).startWithin(hours, move.from, step);
          case END ->
              move.from
                  .withEnd(end, move.day, minutes, step, move.date.lastEnd())
                  .endWithin(hours, move.day, end, step);
        });
  }

  /** Puts what is held back in its place, without letting it go. */
  void dragHome() {
    place(hold.move.from);
  }

  private void place(Slot slot) {
    if (!slot.equals(hold.move.to)) {
      hold.move.to = slot;
      changed.run();
    }
  }

  /**
   * Moves what the keyboard holds by some days, not out of the days shown. Those that are left out
   * among them are passed over.
   */
  void stepDays(int step) {
    Move move = hold.move;
    LocalDate day = heldDay(move);
    List<LocalDate> shown = model.days().stream().map(GridDay::date).toList();
    if (!shown.isEmpty()) {
      LocalDate next = day.plusDays(step);
      while (!shown.contains(next)
          && next.isAfter(shown.getFirst())
          && next.isBefore(shown.getLast())) {
        next = next.plusDays(step);
      }
      if (shown.contains(next)) {
        place(move.to.plusDays(ChronoUnit.DAYS.between(day, next)));
      }
    }
    sayPlace();
  }

  /** Returns the day where the part is now that was taken. */
  private static LocalDate heldDay(Move move) {
    return move.day.plusDays(
        ChronoUnit.DAYS.between(move.from.start().toLocalDate(), move.to.start().toLocalDate()));
  }

  /** Moves what the keyboard holds to the next step of time. */
  void stepTime(int direction, boolean end) {
    Move move = hold.move;
    if (!move.timed) {
      sayDayOnly();
      return;
    }
    long limit = move.date.lastEnd();
    int step = model.hours().step(false);
    HourSpan hours = model.hours().span();
    LocalDateTime shownEnd = move.to.shownEnd(model.hours().defaultLength());
    place(
        end
            ? move.to
                .endStepped(shownEnd, direction, step, limit)
                .endWithin(hours, shownEnd.minusMinutes(1).toLocalDate(), shownEnd, step)
            : move.to.stepped(direction, step, limit).within(hours, heldDay(move), move.to, step));
    sayPlace();
  }

  private void sayPlace() {
    Move move = hold.move;
    String day = words.full(move.to.start().toLocalDate());
    String time = time(move);
    notice.set(
        new Notice(time.isEmpty() ? day : messages.text("calendar.move.to", day, time), false));
  }

  private String time(Move move) {
    return move.timed ? move.date.time(move.to, words) : move.item.time();
  }

  /** Lets go, and nothing has happened. */
  void cancel() {
    if (hold != null) {
      hold = null;
      changed.run();
    }
  }

  /** Lets go where the item is now. Writes nothing if that is where it was. */
  void drop() {
    if (hold == null) {
      return;
    }
    Move move = hold.move;
    if (isHoldingWithKeys() && !notice.get().refusal()) {
      clearNotice();
    }
    hold = null;
    changed.run();
    if (move.to.equals(move.from)) {
      return;
    }
    Writing writing = new Writing(move);
    writings.add(writing);
    changes
        .orElseThrow()
        .submit(
            move.date.change(move.from, move.to),
            result -> {
              switch (result) {
                case CalendarChanges.Result.Written _ -> writing.written = true;
                case CalendarChanges.Result.Nothing _ -> writings.remove(writing);
                case CalendarChanges.Result.Refused(String text) -> {
                  writings.remove(writing);
                  refuse(text);
                }
              }
              writings.removeIf(Writing::isOver);
              changed.run();
            });
  }

  // --- From a list ---------------------------------------------------------------

  /** Shows where entries of a list would be if the user let go of them now. */
  void bring(ComingEntries entries, TimeBlock block) {
    if (coming.filter(shown -> shown.block().equals(block)).isPresent()) {
      return;
    }
    clearNotice();
    GridItem item = entries.item(block, messages, words);
    Place place = block.start().isPresent() ? Place.HOURS : Place.ALL_DAY;
    coming =
        Optional.of(new Coming(block, new Ghost(item, item, place, entries.slot(block), false)));
    changed.run();
  }

  /** Nothing comes from a list any more, or it is over no place of the calendar. */
  void sendAway() {
    if (coming.isPresent()) {
      coming = Optional.empty();
      changed.run();
    }
  }

  /** Returns where the entries of a list are now. */
  Optional<TimeBlock> comingTo() {
    return coming.map(Coming::block);
  }

  // --- Drawing -----------------------------------------------------------------

  /** Whether an item is drawn elsewhere too. */
  boolean isAway(GridItem item) {
    return away().anyMatch(move -> move.item == item);
  }

  private Stream<Move> away() {
    return Stream.concat(
            writings.stream().filter(writing -> writing.inSight).map(writing -> writing.move),
            Stream.ofNullable(hold).map(held -> held.move))
        .filter(move -> !move.to.equals(move.from));
  }

  List<Ghost> ghosts() {
    return Stream.concat(
            away()
                .map(move ->
                    new Ghost(
                        move.item,
                        move.item.at(time(move)),
                        move.place,
                        move.to,
                        hold == null || hold.move != move)),
            coming.stream().map(Coming::ghost))
        .toList();
  }

  // --- Another model -------------------------------------------------------------

  /**
   * The same for a month, whose entries are all in lanes: only their day changes.
   *
   * @see #show(TimeGridModel, EntryMatches, Optional)
   */
  Optional<GridCursor> show(
      MonthGridModel value, EntryMatches matches, Optional<GridItem> selected) {
    List<GridDay> days =
        value.days().stream()
            .filter(day -> value.isShown(day.date()))
            .map(day ->
                new GridDay(
                    day.date(),
                    List.of(),
                    day.items().stream().filter(item -> !item.isDeadline()).toList(),
                    day.items().stream().filter(GridItem::isDeadline).toList()))
            .toList();
    TimeGridModel.Hours none = TimeGridModel.EMPTY.hours();
    TimeGridModel.Hours hours =
        new TimeGridModel.Hours(
            none.start(), none.end(), none.defaultLength(), none.look(), value.look().gestures());
    return show(new TimeGridModel(days, value.rows(), hours, value.today()), matches, selected);
  }

  /**
   * Finds in another model what is held and what was dropped.
   *
   * @param selected the item of the cursor so far
   * @return where the cursor goes, if that item was dropped and is now where the file has it
   */
  Optional<GridCursor> show(
      TimeGridModel value, EntryMatches matches, Optional<GridItem> selected) {
    model = value;
    words = new DateWords(messages, value.today());
    coming =
        coming.filter(
            from -> value.days().stream().anyMatch(day -> day.date().equals(from.block().day())));
    if (hold != null && !find(hold.move, matches.now(hold.move.item.row().entry()))) {
      hold = null;
      refuse(messages.text("calendar.move.changed"));
    }
    Optional<GridCursor> cursor = Optional.empty();
    for (Writing writing : List.copyOf(writings)) {
      Optional<EntryInfo> now = matches.now(writing.entry);
      writing.readAgain |= now.filter(entry -> entry == writing.entry).isEmpty();
      if (writing.readAgain && selected.filter(item -> item == writing.move.item).isPresent()) {
        cursor = now.flatMap(entry -> dropped(writing.move, entry));
      }
      now.ifPresent(entry -> writing.entry = entry);
      writing.inSight = find(writing.move, now);
    }
    writings.removeIf(Writing::isOver);
    return cursor;
  }

  /** Looks for the item of the same date of the same entry, which is not the same object. */
  private boolean find(Move move, Optional<EntryInfo> entry) {
    for (GridDay day : model.days()) {
      for (GridItem item : day.items().toList()) {
        if (entry.filter(now -> GridItem.of(now).test(item)).isPresent()) {
          MovableDate date = new MovableDate(item);
          if (date.obstacle().isEmpty() && date.isSameDateAs(move.date)) {
            move.item = item;
            move.date = date;
            return true;
          }
        }
      }
    }
    return false;
  }

  private Optional<GridCursor> dropped(Move move, EntryInfo entry) {
    LocalDate day = move.to.start().toLocalDate();
    return model.days().stream()
        .filter(shown -> shown.date().equals(day))
        .flatMap(shown ->
            shown
                .items()
                .filter(item ->
                    GridItem.of(entry).test(item)
                        && item.hasKindOf(move.item)
                        && (!move.timed || gridSlot(item).equals(Optional.of(move.to))))
                .map(item -> GridCursor.on(day, item)))
        .findFirst();
  }
}
