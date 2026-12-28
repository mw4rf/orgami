package orgami.app.spike.timegrid;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import orgami.app.spike.timegrid.layout.Box;
import orgami.app.spike.timegrid.layout.Slot;
import orgami.app.spike.timegrid.layout.TimedEntry;

/**
 * One node per entry, over grid lines made of nodes or drawn on a canvas.
 *
 * <p>With recycling, only the entries in the viewport have a chip. A chip that leaves the viewport
 * is hidden and serves the next entry that comes in; chips are never removed from the scene, which
 * would make JavaFX compute their styles again.
 */
final class NodeRenderer implements GridRenderer {
  private final GridState state;
  private final boolean recycling;
  private final CanvasSurface canvas;
  private final Group lines = new Group();
  private final Group chips = new Group();
  private final Region nowLine = line("now-line");
  private final Map<Integer, EntryChip> chipOf = new HashMap<>();
  private final Deque<EntryChip> free = new ArrayDeque<>();

  NodeRenderer(GridState state, boolean recycling, boolean linesOnCanvas) {
    this.state = state;
    this.recycling = recycling;
    canvas = linesOnCanvas ? new CanvasSurface(state, graphics -> {}) : null;
    nowLine.setMouseTransparent(true);
  }

  @Override
  public List<Node> nodes() {
    return List.of(canvas == null ? lines : canvas, chips, nowLine);
  }

  @Override
  public void render(Set<Change> changes) {
    if (changes.contains(Change.LAYOUT)) {
      placeLines();
    }
    if (canvas != null && (changes.contains(Change.LAYOUT) || changes.contains(Change.SCROLL))) {
      canvas.repaint();
    }
    if (changes.contains(Change.LAYOUT) || (recycling && changes.contains(Change.SCROLL))) {
      placeChips();
    } else if (changes.contains(Change.DRAG)) {
      state.preview().ifPresent(this::placeChip);
    }
  }

  private void placeChips() {
    double first = recycling ? state.firstMinute() : 0;
    double last = recycling ? state.lastMinute() : TimedEntry.DAY_MINUTES;
    List<Slot> slots = new ArrayList<>();
    Set<Integer> wanted = new HashSet<>();
    state.model.forEachBetween(
        first,
        last,
        slot -> {
          if (!state.isDragged(slot.entry().id())) {
            slots.add(slot);
            wanted.add(slot.entry().id());
          }
        });
    // Always kept, even out of sight: JavaFX sends the rest of the gesture to this node.
    state
        .preview()
        .ifPresent(slot -> {
          slots.add(slot);
          wanted.add(slot.entry().id());
        });

    chipOf
        .entrySet()
        .removeIf(shown -> {
          if (wanted.contains(shown.getKey())) {
            return false;
          }
          shown.getValue().setVisible(false);
          free.push(shown.getValue());
          return true;
        });
    slots.forEach(this::placeChip);
  }

  private void placeChip(Slot slot) {
    int id = slot.entry().id();
    chipOf
        .computeIfAbsent(id, key -> free.isEmpty() ? newChip() : free.pop())
        .show(slot.entry(), state.geometry.boxOf(slot), state.isDragged(id));
  }

  private EntryChip newChip() {
    EntryChip chip = new EntryChip();
    chips.getChildren().add(chip);
    return chip;
  }

  private void placeLines() {
    double width = state.geometry.width();
    nowLine.resizeRelocate(
        state.geometry.gutter(),
        Math.floor(state.geometry.yOf(state.now)),
        width - state.geometry.gutter(),
        2);
    if (canvas != null) {
      return;
    }
    if (lines.getChildren().isEmpty()) {
      for (int hour = 0; hour < 24; hour++) {
        lines.getChildren().addAll(line("grid-line"), new HourLabel(hour));
      }
      for (int day = 0; day <= state.geometry.days(); day++) {
        lines.getChildren().add(line("grid-line"));
      }
    }
    for (int hour = 0; hour < 24; hour++) {
      double y = Math.floor(state.geometry.yOf(hour * 60));
      lines.getChildren().get(2 * hour).resizeRelocate(state.geometry.gutter(), y, width, 1);
      lines.getChildren().get(2 * hour + 1).resizeRelocate(4, y, state.geometry.gutter() - 4, 14);
    }
    for (int day = 0; day <= state.geometry.days(); day++) {
      lines
          .getChildren()
          .get(48 + day)
          .resizeRelocate(state.geometry.xOf(day), 0, 1, state.geometry.height());
    }
  }

  private static Region line(String styleClass) {
    Region line = new Region();
    line.getStyleClass().add(styleClass);
    line.setManaged(false);
    return line;
  }

  /** JavaFX has already found the node: the chip is the target or one of its ancestors. */
  @Override
  public OptionalInt entryAt(MouseEvent event) {
    Node node = event.getTarget() instanceof Node target ? target : null;
    while (node != null && !(node instanceof EntryChip)) {
      node = node.getParent();
    }
    return node instanceof EntryChip chip ? OptionalInt.of(chip.entry().id()) : OptionalInt.empty();
  }

  @Override
  public int shownEntries() {
    // From the scene and not from the map, so that a chip left behind is counted too.
    return (int)
        chips.getChildren().stream()
            .filter(Node::isVisible)
            .map(Node::getBoundsInParent)
            .filter(box -> box.getMinY() < state.bottom() && box.getMaxY() > state.top)
            .count();
  }

  @Override
  public Optional<Box> shownBox(int id) {
    return Optional.ofNullable(chipOf.get(id)).map(EntryChip::box);
  }

  @Override
  public Node targetAt(double x, double y) {
    return chipOf.values().stream()
        .filter(chip -> chip.box().contains(x, y))
        .findFirst()
        .<Node>map(chip -> chip)
        .orElse(chips.getParent());
  }
}
