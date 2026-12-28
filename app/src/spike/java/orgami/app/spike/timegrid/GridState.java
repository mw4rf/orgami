package orgami.app.spike.timegrid;

import java.util.Optional;
import orgami.app.spike.timegrid.layout.GridGeometry;
import orgami.app.spike.timegrid.layout.Slot;
import orgami.app.spike.timegrid.layout.TimedEntry;
import orgami.app.spike.timegrid.layout.WeekModel;

/** What a renderer has to show. Written by {@link WeekGrid} only. */
final class GridState {
  final WeekModel model;

  /** Time of the "now" line, in minutes. Fixed, so that every run draws the same thing. */
  final int now = 11 * 60 + 20;

  /** Radius of the corners of an entry. */
  final double radius;

  GridGeometry geometry;

  /** First visible pixel of the grid. */
  double top;

  double viewportHeight;

  /** The entry being dragged, at the place where a release would leave it; null without a drag. */
  TimedEntry dragged;

  GridState(WeekModel model, GridGeometry geometry, double radius) {
    this.model = model;
    this.geometry = geometry;
    this.radius = radius;
  }

  double bottom() {
    return top + viewportHeight;
  }

  double firstMinute() {
    return geometry.minutesOf(top);
  }

  double lastMinute() {
    return geometry.minutesOf(bottom());
  }

  boolean isDragged(int id) {
    return dragged != null && dragged.id() == id;
  }

  Optional<Slot> preview() {
    return Optional.ofNullable(dragged).map(model::preview);
  }
}
