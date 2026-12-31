package orgami.app.calendar;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import orgami.app.calendar.DayArrangement.Place;
import orgami.app.calendar.EntryChip.Beyond;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.i18n.Messages;

/**
 * The chips and the "+N" of one parent, those not needed now included: a chip that leaves the sight
 * is hidden and serves the next one that comes in, and is never removed.
 */
final class ChipPool {
  /** What a node is for: an entry on one of the days. */
  record Spot(int day, GridItem item) {}

  /** How a chip is drawn, beside its item. */
  record Look(Place place, Beyond before, Beyond after) {
    /** That of what is whole. */
    static Look whole(Place place) {
      return new Look(place, Beyond.NO, Beyond.NO);
    }

    /** That of a part of an entry in the hours. */
    static Look of(DayPart<GridItem> part, HourSpan hours) {
      return new Look(Place.HOURS, Beyond.before(part, hours), Beyond.after(part, hours));
    }
  }

  private record Wanted(
      Look look, Optional<String> time, double x, double y, double width, double height) {}

  private final Pane parent;
  private final Messages messages;
  private final Supplier<EntryChip> maker;
  private final Map<Spot, Wanted> wanted = new LinkedHashMap<>();
  private final Map<Spot, EntryChip> shown = new LinkedHashMap<>();
  private final Deque<EntryChip> free = new ArrayDeque<>();
  private final List<MoreMark> marks = new ArrayList<>();
  private int marksUsed;
  private int bindings;

  ChipPool(Pane parent, Messages messages, Supplier<EntryChip> maker) {
    this.parent = parent;
    this.messages = messages;
    this.maker = maker;
  }

  /** Returns how many times a chip was given another text so far. */
  int bindings() {
    return bindings;
  }

  void begin() {
    wanted.clear();
    marksUsed = 0;
  }

  void want(Spot spot, Look look, double x, double y, double chipWidth, double chipHeight) {
    wanted.put(spot, new Wanted(look, Optional.empty(), x, y, chipWidth, chipHeight));
  }

  /**
   * The same with another time than that of the item.
   *
   * @param time as shown, empty for none
   */
  void want(
      Spot spot, Look look, String time, double x, double y, double chipWidth, double chipHeight) {
    wanted.put(spot, new Wanted(look, Optional.of(time), x, y, chipWidth, chipHeight));
  }

  Optional<Node> nodeOf(Spot spot) {
    return Optional.<Node>ofNullable(shown.get(spot))
        .or(() ->
            marks.stream()
                .limit(marksUsed)
                .filter(mark -> mark.day() == spot.day() && mark.items().contains(spot.item()))
                .<Node>map(mark -> mark)
                .findFirst());
  }

  /**
   * Tells each chip whether it is selected and drawn elsewhere, and its place among all.
   *
   * @param away accepts what is drawn elsewhere too
   */
  void mark(GridCursor cursor, Map<Spot, Integer> positions, Predicate<GridItem> away) {
    GridItem selected = cursor.item().orElse(null);
    shown.forEach((spot, chip) -> {
      chip.mark(spot.item() == selected, positions.get(spot));
      chip.markAway(away.test(spot.item()));
    });
    for (MoreMark mark : marks.subList(0, marksUsed)) {
      mark.mark(
          selected != null && mark.items().contains(selected),
          positions.get(new Spot(mark.day(), mark.items().getFirst())));
    }
  }

  /** Puts a number in the place of entries for which there is no room. */
  void more(
      int day, List<GridItem> hidden, double x, double y, double markWidth, double markHeight) {
    more(day, hidden, Place.HOURS, x, y, markWidth, markHeight);
  }

  /**
   * The same for what is not in the hours that are shown.
   *
   * @param place {@link Place#EARLIER} or {@link Place#LATER}, or another for want of room
   */
  void more(
      int day,
      List<GridItem> hidden,
      Place place,
      double x,
      double y,
      double markWidth,
      double markHeight) {
    if (marksUsed == marks.size()) {
      MoreMark mark = new MoreMark(messages);
      marks.add(mark);
      parent.getChildren().add(mark);
    }
    MoreMark mark = marks.get(marksUsed++);
    mark.setVisible(true);
    mark.show(day, hidden, place);
    mark.resizeRelocate(x, y, markWidth, markHeight);
  }

  /** Gives a chip to each spot: its own, else one that looks the same, else any other. */
  void end(boolean styled) {
    for (int i = marksUsed; i < marks.size(); i++) {
      marks.get(i).setVisible(false);
    }
    List<Map.Entry<Spot, EntryChip>> aside = new ArrayList<>();
    for (Iterator<Map.Entry<Spot, EntryChip>> all = shown.entrySet().iterator(); all.hasNext(); ) {
      Map.Entry<Spot, EntryChip> chip = all.next();
      if (!wanted.containsKey(chip.getKey())) {
        aside.add(Map.entry(chip.getKey(), chip.getValue()));
        all.remove();
      }
    }
    List<Spot> missing = new ArrayList<>();
    wanted.forEach((spot, place) -> {
      EntryChip chip = shown.get(spot);
      if (chip == null) {
        chip = reuse(aside, spot, place.look());
      }
      if (chip == null) {
        missing.add(spot);
      } else {
        shown.put(spot, chip);
        place.time().ifPresent(chip::showTime);
        chip.place(place.x(), place.y(), place.width(), place.height());
      }
    });
    // Only now, so that no spot takes the chip of one that is drawn already.
    for (Map.Entry<Spot, EntryChip> chip : aside) {
      chip.getValue().setVisible(false);
      free.push(chip.getValue());
    }
    for (Spot spot : missing) {
      Wanted place = wanted.get(spot);
      EntryChip chip = take();
      chip.show(spot.item(), place.look().place(), place.look().before(), place.look().after());
      place.time().ifPresent(chip::showTime);
      chip.place(place.x(), place.y(), place.width(), place.height());
      chip.setVisible(true);
      shown.put(spot, chip);
      bindings++;
      if (styled) {
        chip.applyCss();
      }
    }
  }

  private EntryChip reuse(List<Map.Entry<Spot, EntryChip>> aside, Spot spot, Look look) {
    for (Iterator<Map.Entry<Spot, EntryChip>> chips = aside.iterator(); chips.hasNext(); ) {
      EntryChip chip = chips.next().getValue();
      if (chip.looksLike(spot.item(), look.place(), look.before(), look.after())) {
        chips.remove();
        chip.replace(spot.item());
        return chip;
      }
    }
    return null;
  }

  private EntryChip take() {
    if (!free.isEmpty()) {
      return free.pop();
    }
    EntryChip chip = maker.get();
    parent.getChildren().add(chip);
    return chip;
  }
}
