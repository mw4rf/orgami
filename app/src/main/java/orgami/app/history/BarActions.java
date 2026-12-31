package orgami.app.history;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;

/**
 * What can be done with the version that is shown: a row of buttons in a given order. Those that
 * have no room are in a menu at the end of it, in the same order.
 */
final class BarActions extends Region {
  private static final double GAP = 4;

  /**
   * @param item stands for it in the menu; null for a node that always stays in the row
   */
  private record Part(int order, Region node, MenuItem item) {}

  private final List<Part> parts = new ArrayList<>();
  private final MenuButton more = new MenuButton();

  BarActions(Messages messages) {
    getStyleClass().add("time-actions");
    more.setText("…");
    // With what it shows, for who speaks to the computer.
    more.setAccessibleText(messages.text("history.more") + "…");
    more.setTooltip(new Tooltip(messages.text("history.more")));
    more.getStyleClass().add("time-more");
    more.setVisible(false);
    getChildren().add(more);
  }

  /** Adds a command, which is offered while a condition holds. */
  Button add(int order, String title, Runnable run, ObservableBooleanValue available) {
    Button button = new Button(title);
    button.setMnemonicParsing(false);
    button.disableProperty().bind(javafx.beans.binding.Bindings.not(available));
    button.setOnAction(_ -> run.run());
    MenuItem item = new MenuItem(title);
    item.setMnemonicParsing(false);
    item.textProperty().bind(button.textProperty());
    item.disableProperty().bind(button.disableProperty());
    item.setOnAction(_ -> button.fire());
    add(new Part(order, button, item));
    return button;
  }

  /** Adds a command that turns something on and off, which is told by a condition. */
  ToggleButton addToggle(
      int order,
      String title,
      Runnable run,
      ObservableBooleanValue available,
      ObservableBooleanValue on) {
    ToggleButton button = new ToggleButton(title);
    button.setMnemonicParsing(false);
    button.disableProperty().bind(javafx.beans.binding.Bindings.not(available));
    button.setOnAction(_ -> run.run());
    CheckMenuItem item = new CheckMenuItem(title);
    item.setMnemonicParsing(false);
    item.disableProperty().bind(button.disableProperty());
    item.setOnAction(_ -> run.run());
    on.subscribe(value -> {
      button.setSelected(value);
      item.setSelected(value);
    });
    // A click turns them by itself, whatever the command does.
    button.selectedProperty().addListener((_, _, _) -> button.setSelected(on.get()));
    item.selectedProperty().addListener((_, _, _) -> item.setSelected(on.get()));
    add(new Part(order, button, item));
    return button;
  }

  /** Adds something else, which never goes into the menu. */
  void add(int order, Region node) {
    add(new Part(order, node, null));
  }

  private void add(Part part) {
    parts.add(part);
    parts.sort(Comparator.comparingInt(Part::order));
    // The keyboard goes through them in this order too.
    getChildren()
        .setAll(
            Stream.concat(parts.stream().map(Part::node), Stream.of(more))
                .map(Node.class::cast)
                .toList());
    requestLayout();
  }

  private static double width(Region node) {
    return Math.ceil(node.prefWidth(-1));
  }

  private static double sum(List<Part> of) {
    return of.stream().mapToDouble(part -> width(part.node()) + GAP).sum();
  }

  @Override
  protected void layoutChildren() {
    List<Part> shown = parts.stream().filter(part -> part.node().isManaged()).toList();
    List<Part> inRow = new ArrayList<>(shown);
    double room = getWidth() + GAP;
    if (sum(inRow) > room + 0.5) {
      double withMenu = room - width(more) - GAP;
      for (int i = shown.size() - 1; i >= 0 && sum(inRow) > withMenu; i--) {
        if (shown.get(i).item() != null) {
          inRow.remove(shown.get(i));
        }
      }
    }
    List<MenuItem> hidden =
        shown.stream().filter(part -> !inRow.contains(part)).map(Part::item).toList();
    if (!more.getItems().equals(hidden)) {
      more.getItems().setAll(hidden);
    }
    more.setVisible(!hidden.isEmpty());
    for (Part part : parts) {
      if (part.item() != null && !part.node().isManaged()) {
        part.node().setVisible(false);
      }
    }
    double x = getWidth() - sum(inRow) + GAP - (hidden.isEmpty() ? 0 : width(more) + GAP);
    for (Part part : shown) {
      boolean there = inRow.contains(part);
      if (part.item() != null) {
        part.node().setVisible(there);
      }
      if (there) {
        x = put(part.node(), x);
      }
    }
    if (more.isVisible()) {
      put(more, x);
    }
  }

  private double put(Region node, double x) {
    double width = width(node);
    double height = Math.min(getHeight(), Math.ceil(node.prefHeight(width)));
    node.resizeRelocate(Math.round(x), Math.round((getHeight() - height) / 2), width, height);
    return x + width + GAP;
  }

  @Override
  protected double computePrefWidth(double height) {
    return Math.max(0, sum(parts.stream().filter(part -> part.node().isManaged()).toList()) - GAP);
  }

  @Override
  protected double computeMinWidth(double height) {
    List<Part> managed = parts.stream().filter(part -> part.node().isManaged()).toList();
    List<Part> fixed = managed.stream().filter(part -> part.item() == null).toList();
    double least = sum(fixed) + (fixed.size() == managed.size() ? 0 : width(more) + GAP);
    return Math.max(0, Math.min(least - GAP, computePrefWidth(height)));
  }

  @Override
  protected double computePrefHeight(double width) {
    return parts.stream()
        .filter(part -> part.node().isManaged())
        .mapToDouble(part -> Math.ceil(part.node().prefHeight(-1)))
        .max()
        .orElse(0);
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }

  /** The nodes of the row, and the menu if there is one; for the tests. */
  List<Node> inRow() {
    return getChildren().stream().filter(Node::isVisible).toList();
  }

  List<MenuItem> inMenu() {
    return List.copyOf(more.getItems());
  }
}
