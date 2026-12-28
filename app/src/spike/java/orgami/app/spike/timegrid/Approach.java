package orgami.app.spike.timegrid;

import java.util.Locale;
import java.util.function.Function;

/** The renderers compared. */
enum Approach {
  /** One node per entry, all of them in the scene. */
  NODES(state -> new NodeRenderer(state, false, false)),
  /** Nodes for the entries in the viewport only, reused while scrolling. */
  RECYCLED(state -> new NodeRenderer(state, true, false)),
  /** One canvas. */
  CANVAS(CanvasRenderer::new),
  /** Grid lines on a canvas, recycled nodes for the entries. */
  MIXED(state -> new NodeRenderer(state, true, true));

  private final Function<GridState, GridRenderer> factory;

  Approach(Function<GridState, GridRenderer> factory) {
    this.factory = factory;
  }

  GridRenderer create(GridState state) {
    return factory.apply(state);
  }

  String label() {
    return name().toLowerCase(Locale.ROOT);
  }
}
