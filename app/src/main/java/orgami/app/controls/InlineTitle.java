package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.model.TitleRun;

/**
 * One line of text in several styles, cut with an ellipsis when it is too long. A {@code TextFlow}
 * would wrap it instead: here each piece is a label, and the first one that lacks room is cut.
 */
final class InlineTitle extends Region {
  /** The labels are kept for the next titles; those not needed are hidden. */
  private final List<Label> labels = new ArrayList<>();

  private List<TitleRun> runs = List.of();

  InlineTitle() {
    getStyleClass().add("inline-title");
    setMouseTransparent(true);
  }

  void show(List<TitleRun> title) {
    if (title.equals(runs)) {
      return;
    }
    runs = title;
    while (labels.size() < title.size()) {
      Label label = new Label();
      label.setManaged(false);
      labels.add(label);
      getChildren().add(label);
    }
    for (int i = 0; i < labels.size(); i++) {
      Label label = labels.get(i);
      boolean used = i < title.size();
      label.setVisible(used);
      label.setText(used ? title.get(i).text() : "");
      if (used) {
        List<String> classes =
            title.get(i).styles().stream()
                .map(style -> "run-" + style.name().toLowerCase(Locale.ROOT).replace('_', '-'))
                .sorted()
                .toList();
        if (!label.getStyleClass().subList(1, label.getStyleClass().size()).equals(classes)) {
          label.getStyleClass().remove(1, label.getStyleClass().size());
          label.getStyleClass().addAll(classes);
        }
      }
    }
    requestLayout();
  }

  @Override
  protected double computePrefWidth(double height) {
    double width = 0;
    for (int i = 0; i < runs.size(); i++) {
      width += labels.get(i).prefWidth(-1);
    }
    return Math.ceil(width);
  }

  @Override
  protected double computePrefHeight(double width) {
    return labels.isEmpty() ? 0 : labels.getFirst().prefHeight(-1);
  }

  @Override
  protected void layoutChildren() {
    double room = getWidth();
    double x = 0;
    for (int i = 0; i < runs.size(); i++) {
      Label label = labels.get(i);
      double wanted = label.prefWidth(-1);
      double height = label.prefHeight(-1);
      double left = room - x;
      boolean last = i == runs.size() - 1;
      // A piece that leaves no room for the ellipsis of the next one is cut in its place.
      double after = last ? 0 : Math.min(ellipsisWidth(), labels.get(i + 1).prefWidth(-1));
      double width = wanted + after <= left + 0.5 ? wanted : left;
      label.setVisible(width > 0.5);
      label.resizeRelocate(x, Math.round((getHeight() - height) / 2), Math.max(0, width), height);
      x += Math.max(0, width);
    }
  }

  private double ellipsisWidth() {
    return labels.getFirst().getFont().getSize() * 1.2;
  }
}
