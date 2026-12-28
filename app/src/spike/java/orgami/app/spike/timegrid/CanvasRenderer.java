package orgami.app.spike.timegrid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import orgami.app.spike.timegrid.layout.Box;
import orgami.app.spike.timegrid.layout.Slot;
import orgami.app.spike.timegrid.layout.TimedEntry;

/** Everything on one canvas, painted again in full whenever something visible changes. */
final class CanvasRenderer implements GridRenderer {
  private static final double BAR = 3;

  private record Painted(int id, Box box) {}

  private final GridState state;
  private final CanvasSurface surface;
  private final TextFitter titles = new TextFitter(11);
  private final TextFitter times = new TextFitter(10);

  /** The entries of the last painting, back to front. */
  private final List<Painted> painted = new ArrayList<>();

  CanvasRenderer(GridState state) {
    this.state = state;
    surface = new CanvasSurface(state, this::paint);
  }

  @Override
  public List<Node> nodes() {
    return List.of(surface);
  }

  @Override
  public void render(Set<Change> changes) {
    surface.repaint();
  }

  private void paint(GraphicsContext graphics) {
    painted.clear();
    state.model.forEachBetween(
        state.firstMinute(),
        state.lastMinute(),
        slot -> {
          if (!state.isDragged(slot.entry().id())) {
            paint(graphics, slot);
          }
        });
    state
        .preview()
        .ifPresent(slot -> {
          graphics.setGlobalAlpha(0.8);
          paint(graphics, slot);
          graphics.setGlobalAlpha(1);
        });
    graphics.setFill(surface.nowColor());
    double left = state.geometry.gutter();
    graphics.fillRect(
        left, Math.floor(state.geometry.yOf(state.now)), state.geometry.width() - left, 2);
  }

  private void paint(GraphicsContext graphics, Slot slot) {
    TimedEntry entry = slot.entry();
    Box box = state.geometry.boxOf(slot);
    painted.add(new Painted(entry.id(), box));

    Color color = surface.categoryColor(entry.category());
    double arc = EntryChip.isNarrow(box) ? 0 : 2 * state.radius;
    graphics.setFill(color.darker());
    graphics.fillRoundRect(box.x(), box.y(), box.width(), box.height(), arc, arc);
    graphics.setFill(color);
    double width = Math.max(0, box.width() - BAR);
    graphics.fillRoundRect(box.x() + BAR, box.y(), width, box.height(), arc, arc);

    double textWidth = box.width() - EntryChip.TEXT_X - 2;
    graphics.setFill(Color.WHITE);
    if (EntryChip.hasTitle(box)) {
      titles.fill(graphics, entry.title(), box.x() + EntryChip.TEXT_X, box.y(), textWidth);
    }
    if (EntryChip.hasTime(box)) {
      double y = box.y() + EntryChip.TITLE_HEIGHT;
      times.fill(graphics, entry.timeText(), box.x() + EntryChip.TEXT_X, y, textWidth);
    }
  }

  /** The canvas is the only target, so the entry is found by its position. */
  @Override
  public OptionalInt entryAt(MouseEvent event) {
    for (Painted entry : painted.reversed()) {
      if (entry.box().contains(event.getX(), event.getY())) {
        return OptionalInt.of(entry.id());
      }
    }
    return OptionalInt.empty();
  }

  @Override
  public int shownEntries() {
    return (int)
        painted.stream()
            .map(Painted::box)
            .filter(box -> box.y() < state.bottom() && box.bottom() > state.top)
            .count();
  }

  @Override
  public Optional<Box> shownBox(int id) {
    return painted.stream().filter(entry -> entry.id() == id).map(Painted::box).findFirst();
  }

  @Override
  public Node targetAt(double x, double y) {
    return surface.getChildrenUnmodifiable().getFirst();
  }
}
