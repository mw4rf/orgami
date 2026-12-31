package orgami.app.journal;

import java.util.ArrayList;
import java.util.List;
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

  /** What a text that is not in the files yet will have above what is typed. */
  private final List<PageRowNode> drafted = new ArrayList<>();

  PageHead(PageView view, WritingBar bar) {
    this.view = view;
    this.bar = bar;
    getStyleClass().add("page-head");
    setCursor(Cursor.DEFAULT);
    for (ObservableValue<?> cause :
        new ObservableValue<?>[] {
          view.contentProperty(),
          view.whereProperty(),
          view.whenProperty(),
          view.lineForTitleProperty(),
          view.draftProperty(),
          view.editOfferedProperty()
        }) {
      cause.subscribe(this::make);
    }
    addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
  }

  private void make() {
    PageContent content = view.contentProperty().get();
    node = content == null ? null : new PageRowNode(view, content.title());
    boolean draft = view.draftProperty().get();
    pseudoClassStateChanged(PageView.DRAFT, draft);
    drafted.clear();
    if (node == null) {
      getChildren().setAll(bar);
    } else {
      if (draft) {
        content.rows().forEach(row -> drafted.add(new PageRowNode(view, row)));
        drafted.forEach(row -> row.setMouseTransparent(true));
      }
      getChildren().setAll(node, bar);
      getChildren().addAll(1, drafted);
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

  private List<PageRowNode> rows() {
    List<PageRowNode> rows = new ArrayList<>(drafted);
    if (node != null) {
      rows.addFirst(node);
    }
    return rows;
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
    double height = 0;
    for (PageRowNode row : rows()) {
      row.applyCss();
      height += row.prefHeight(width);
    }
    return height;
  }

  @Override
  protected void layoutChildren() {
    double y = 0;
    for (PageRowNode row : rows()) {
      double high = drafted.isEmpty() ? getHeight() : row.prefHeight(getWidth());
      row.resizeRelocate(0, y, getWidth(), high);
      y += high;
    }
    bar.place(getWidth());
  }
}
