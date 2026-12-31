package orgami.app.journal;

import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Where the parts of the search page are, from the top: the field, the choices or the row that asks
 * for a name, the results, the preview, and the line of the keys. The Tab key goes from the field
 * to the preview and then to the choices, so they are children in that order.
 */
final class FoundPane extends Region {
  /** The part of the height that the preview has, and between which heights. */
  private static final double PREVIEW = 0.42;

  private static final double LEAST_PREVIEW = 130;
  private static final double MOST_PREVIEW = 380;

  /** A result with its neighbours must be in sight before there is a preview. */
  private static final double LEAST_RESULTS = 120;

  private final Region field;
  private final Region results;
  private final Region preview;
  private final Region choices;
  private final Region saving;
  private final Region keys;
  private boolean previewed;

  FoundPane(
      Region field, Region results, Region preview, Region choices, Region saving, Region keys) {
    this.field = field;
    this.results = results;
    this.preview = preview;
    this.choices = choices;
    this.saving = saving;
    this.keys = keys;
    getStyleClass().add("found-page");
    getChildren().addAll(field, results, preview, choices, saving, keys);
    setMinSize(0, 0);
    setPreviewed(false);
  }

  /** Whether there is a result to be seen as a page. */
  void setPreviewed(boolean value) {
    previewed = value;
    preview.setVisible(value && preview.isVisible());
    requestLayout();
  }

  @Override
  protected void layoutChildren() {
    double width = getWidth();
    double top = 0;
    for (Region part : Stream.of(field, choices, saving).filter(Node::isVisible).toList()) {
      double height = snapSizeY(part.prefHeight(width));
      part.resizeRelocate(0, top, width, height);
      top += height;
    }
    double bottom = getHeight() - snapSizeY(keys.prefHeight(width));
    keys.resizeRelocate(0, bottom, width, getHeight() - bottom);
    double room = Math.max(0, bottom - top);
    double wanted = snapSizeY(Math.clamp(room * PREVIEW, LEAST_PREVIEW, MOST_PREVIEW));
    boolean shown = previewed && room - wanted >= LEAST_RESULTS;
    preview.setVisible(shown);
    double ofPreview = shown ? wanted : 0;
    results.resizeRelocate(0, top, width, room - ofPreview);
    if (shown) {
      preview.resizeRelocate(0, bottom - ofPreview, width, ofPreview);
    }
  }
}
