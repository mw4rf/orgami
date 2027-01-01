package orgami.app.views.settings;

import javafx.geometry.Orientation;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * What a sheet has between its title and its buttons. It is as high as its content at its width,
 * and scrolls once the window has less room: the buttons stay in sight.
 */
final class SheetScroll extends ScrollPane {
  private final Region content;

  SheetScroll(Region content) {
    super(content);
    this.content = content;
    getStyleClass().add("sheet-scroll");
    setFitToWidth(true);
    setHbarPolicy(ScrollBarPolicy.NEVER);
    setFocusTraversable(false);
    setMinHeight(0);
    VBox.setVgrow(this, Priority.ALWAYS);
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  @Override
  protected double computePrefHeight(double width) {
    double edges = snappedTopInset() + snappedBottomInset();
    return Math.ceil(content.prefHeight(width)) + edges;
  }
}
