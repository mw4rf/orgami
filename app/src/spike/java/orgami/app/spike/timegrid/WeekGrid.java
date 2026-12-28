package orgami.app.spike.timegrid;

import java.net.URL;
import java.util.Collection;
import java.util.EnumSet;
import java.util.OptionalInt;
import java.util.Set;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import orgami.app.spike.timegrid.GridRenderer.Change;
import orgami.app.spike.timegrid.layout.Box;
import orgami.app.spike.timegrid.layout.EntryDrag;
import orgami.app.spike.timegrid.layout.GridGeometry;
import orgami.app.spike.timegrid.layout.TimedEntry;
import orgami.app.spike.timegrid.layout.WeekModel;

/**
 * The week: a scroll pane, the model and the drag, common to all renderers.
 *
 * <p>Changes are collected and given to the renderer once per pulse, before the CSS pass, however
 * many mouse or scroll events arrived since the last one.
 */
final class WeekGrid extends ScrollPane {
  static final int DAYS = 7;
  static final int STEP_MINUTES = 15;
  static final double HOUR_HEIGHT = 60;

  /** Height of the zones that resize an entry, at its top and bottom. */
  static final double EDGE = 5;

  private static final double GUTTER = 48;

  private final Pane content = new Pane();
  private final GridState state;
  private final GridRenderer renderer;
  private final Set<Change> changes = EnumSet.noneOf(Change.class);
  private final Runnable beforePulse = this::renderChanges;
  private int renderCount;

  // The drag in progress; dragStart is null without one.
  private TimedEntry dragStart;
  private EntryDrag drag;
  private double pressX;
  private double pressY;

  /**
   * Two settings that decide the cost of rendering.
   *
   * @param radius corners of the entries, in pixels
   * @param viewportCache whether the scroll pane keeps an image of its viewport, as JavaFX does by
   *     default; that image is drawn again in full whenever anything in it changes
   */
  record Look(double radius, boolean viewportCache) {
    static final Look DEFAULT = new Look(5, false);
  }

  WeekGrid(Approach approach, Collection<TimedEntry> entries, Look look) {
    state =
        new GridState(
            new WeekModel(DAYS, entries, STEP_MINUTES),
            GridGeometry.fitting(GUTTER + DAYS, DAYS, GUTTER, HOUR_HEIGHT),
            look.radius());
    renderer = approach.create(state);

    content.getChildren().setAll(renderer.nodes());
    content.setPrefHeight(state.geometry.height());
    getStyleClass().add("time-grid");
    getStylesheets().add(stylesheet());
    if (look.radius() != Look.DEFAULT.radius()) {
      String rule = ".entry-chip { -fx-background-radius: " + look.radius() + "; }";
      getStylesheets().add("data:text/css," + rule.replace(" ", "%20"));
    }
    setContent(content);
    setFitToWidth(true);
    setHbarPolicy(ScrollBarPolicy.NEVER);
    setVbarPolicy(ScrollBarPolicy.ALWAYS);

    // The skin exists from the first CSS pass on.
    skinProperty()
        .subscribe(() -> {
          Node viewport = lookup(".viewport");
          if (viewport != null) {
            viewport.setCache(look.viewportCache());
          }
        });
    viewportBoundsProperty().subscribe(this::viewportResized);
    vvalueProperty()
        .subscribe(() -> {
          state.top = getVvalue() * maxTop();
          changed(Change.SCROLL);
        });
    sceneProperty().subscribe(this::sceneChanged);

    content.addEventHandler(MouseEvent.MOUSE_MOVED, this::hover);
    content.addEventHandler(MouseEvent.MOUSE_PRESSED, this::press);
    content.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::drag);
    content.addEventHandler(MouseEvent.MOUSE_RELEASED, this::release);
  }

  private static String stylesheet() {
    URL url = WeekGrid.class.getResource("/orgami/app/spike/timegrid/time-grid.css");
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet");
    }
    return url.toExternalForm();
  }

  GridState state() {
    return state;
  }

  GridRenderer renderer() {
    return renderer;
  }

  /** The node whose coordinates are those of the whole grid. */
  Pane content() {
    return content;
  }

  /** Number of pulses in which the renderer had something to do. */
  int renderCount() {
    return renderCount;
  }

  double maxTop() {
    return Math.max(0, state.geometry.height() - state.viewportHeight);
  }

  /** Scrolls so that a pixel of the grid is at the top of the viewport. */
  void scrollTo(double top) {
    setVvalue(maxTop() == 0 ? 0 : Math.clamp(top / maxTop(), 0, 1));
  }

  private void sceneChanged(Scene oldScene, Scene newScene) {
    if (oldScene != null) {
      oldScene.removePreLayoutPulseListener(beforePulse);
    }
    if (newScene != null) {
      newScene.addPreLayoutPulseListener(beforePulse);
    }
  }

  private void viewportResized(Bounds viewport) {
    if (viewport.getWidth() <= 0 || viewport.getHeight() <= 0) {
      return;
    }
    state.geometry = GridGeometry.fitting(viewport.getWidth() - 1, DAYS, GUTTER, HOUR_HEIGHT);
    state.viewportHeight = viewport.getHeight();
    state.top = getVvalue() * maxTop();
    changed(Change.LAYOUT);
  }

  private void changed(Change change) {
    changes.add(change);
    Platform.requestNextPulse();
  }

  private void renderChanges() {
    if (!changes.isEmpty() && state.viewportHeight > 0) {
      Set<Change> current = EnumSet.copyOf(changes);
      changes.clear();
      renderCount++;
      renderer.render(current);
    }
  }

  private void hover(MouseEvent event) {
    OptionalInt id = renderer.entryAt(event);
    content.setCursor(
        id.isEmpty()
            ? Cursor.DEFAULT
            : handleAt(id.getAsInt(), event.getY()) == EntryDrag.MOVE
                ? Cursor.HAND
                : Cursor.V_RESIZE);
  }

  private EntryDrag handleAt(int id, double y) {
    Box box = state.geometry.boxOf(state.model.slot(id));
    // A short entry keeps a middle part to move it, and its end for resizing.
    if (y >= box.bottom() - EDGE) {
      return EntryDrag.RESIZE_END;
    }
    return y < box.y() + EDGE && box.height() > 4 * EDGE ? EntryDrag.RESIZE_START : EntryDrag.MOVE;
  }

  private void press(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY) {
      return;
    }
    renderer
        .entryAt(event)
        .ifPresent(id -> {
          dragStart = state.model.slot(id).entry();
          drag = handleAt(id, event.getY());
          pressX = event.getX();
          pressY = event.getY();
        });
  }

  private void drag(MouseEvent event) {
    if (dragStart == null) {
      return;
    }
    int days = state.geometry.dayAt(event.getX()) - state.geometry.dayAt(pressX);
    double minutes = state.geometry.minutesOf(event.getY() - pressY);
    TimedEntry preview = drag.apply(dragStart, days, minutes, STEP_MINUTES, DAYS);
    if (!preview.equals(state.dragged)) {
      state.dragged = preview;
      changed(Change.DRAG);
    }
  }

  private void release(MouseEvent event) {
    if (state.dragged != null) {
      state.model.replace(state.dragged);
      state.dragged = null;
      changed(Change.LAYOUT);
    }
    dragStart = null;
  }
}
