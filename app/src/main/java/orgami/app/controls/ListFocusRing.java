package orgami.app.controls;

import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.Control;
import javafx.scene.control.ListView;
import javafx.scene.control.SkinBase;
import javafx.scene.layout.Region;

/**
 * Shows that a list has the keyboard while no row of it does, as in an empty one or before the
 * first arrow: a list marks its current row only. It is the ring of the other controls, drawn above
 * the rows and inside the list, so that nothing moves when it comes and goes.
 */
public final class ListFocusRing extends Region {
  private ListFocusRing(Control list, ObservableBooleanValue marksRow) {
    getStyleClass().add("list-focus-ring");
    setManaged(false);
    setMouseTransparent(true);
    setViewOrder(-2);
    visibleProperty().bind(list.focusVisibleProperty().and(Bindings.not(marksRow)));
    list.layoutBoundsProperty()
        .subscribe(bounds -> resizeRelocate(0, 0, bounds.getWidth(), bounds.getHeight()));
  }

  /**
   * Gives a list its ring, once it has a skin.
   *
   * @param marksRow whether a row shows by itself that it has the keyboard
   */
  static void on(Control list, ObservableBooleanValue marksRow) {
    ListFocusRing ring = new ListFocusRing(list, marksRow);
    list.skinProperty()
        .subscribe(skin -> {
          if (skin instanceof SkinBase<?> base) {
            base.getChildren().add(ring);
          }
        });
  }

  /** The same for a list of JavaFX, whose selected row has the ring. */
  public static void on(ListView<?> list) {
    on(list, Bindings.isNotNull(list.getSelectionModel().selectedItemProperty()));
  }
}
