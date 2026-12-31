package orgami.app.journal;

import java.util.OptionalInt;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Orientation;
import javafx.scene.Cursor;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import orgami.app.journal.PagePart.Kind;

/**
 * The top of a page, for whoever shows the rest of it otherwise: where the page is, its title, its
 * pencil and what is said of it. It is that of a {@link PageView}, and follows it.
 */
final class PageHead extends Region {
  private final PageView view;
  private final WritingBar bar;
  private PageRowNode node;

  PageHead(PageView view, WritingBar bar) {
    this.view = view;
    this.bar = bar;
    setCursor(Cursor.DEFAULT);
    for (ObservableValue<?> cause :
        new ObservableValue<?>[] {
          view.contentProperty(),
          view.whereProperty(),
          view.whenProperty(),
          view.lineForTitleProperty(),
          view.editOfferedProperty()
        }) {
      cause.subscribe(this::make);
    }
    addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
  }

  private void make() {
    PageContent content = view.contentProperty().get();
    node = content == null ? null : new PageRowNode(view, content.title());
    if (node == null) {
      getChildren().setAll(bar);
    } else {
      getChildren().setAll(node, bar);
    }
    requestLayout();
    if (getParent() != null) {
      // Whoever places it does not manage it.
      getParent().requestLayout();
    }
  }

  private void clicked(MouseEvent event) {
    if (node == null || event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    OptionalInt which = node.partOf(event.getPickResult().getIntersectedNode());
    if (which.isPresent() && node.parts().get(which.getAsInt()).kind() != Kind.TITLE) {
      node.parts().get(which.getAsInt()).act().run();
      event.consume();
    }
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  @Override
  protected double computePrefHeight(double width) {
    if (node == null) {
      return 0;
    }
    node.applyCss();
    return node.prefHeight(width);
  }

  @Override
  protected void layoutChildren() {
    if (node != null) {
      node.resizeRelocate(0, 0, getWidth(), getHeight());
    }
    bar.place(getWidth());
  }
}
