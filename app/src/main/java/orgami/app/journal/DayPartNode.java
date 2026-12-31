package orgami.app.journal;

import java.util.List;
import java.util.Optional;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Orientation;
import javafx.geometry.VPos;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.Disclosure;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.JournalPreferences.Part;

/**
 * A part of the column of a day: a head with its name, its count, a fold and the place of one
 * action, then its lines. It stays the same node while the lines change, and with it the action.
 */
final class DayPartNode extends VBox {
  private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current");
  private static final PseudoClass FOLDED = PseudoClass.getPseudoClass("folded");

  /** What a part asks of the column. */
  interface Owner {
    /** Folds the part, or unfolds it. */
    void fold(DayPartNode part);

    /** Gives the head the keyboard among the lines. */
    void go(DayPartNode part);

    int indexOf(Node node);
  }

  private final Part part;
  private final Messages messages;
  private final Head head;
  private final VBox body = new VBox();
  private List<DayLineNode> lines = List.of();
  private boolean open = true;

  DayPartNode(Part part, Messages messages, Owner owner) {
    this(part, messages, owner, true);
  }

  /**
   * @param folds whether the head folds the part; else it is a text only
   */
  DayPartNode(Part part, Messages messages, Owner owner, boolean folds) {
    this.part = part;
    this.messages = messages;
    this.head = new Head(owner, folds);
    getStyleClass().add("day-part");
    body.getStyleClass().add("day-part-lines");
    getChildren().addAll(head, body);
  }

  Part part() {
    return part;
  }

  Node head() {
    return head;
  }

  /** The entries, folded or not. */
  List<DayLineNode> lines() {
    return lines;
  }

  /** Where the lines and what is between them are. */
  VBox body() {
    return body;
  }

  /**
   * @param all the lines, events included
   * @param entries those of them that are entries
   */
  void show(String name, List<Node> all, List<DayLineNode> entries) {
    lines = List.copyOf(entries);
    body.getChildren().setAll(all);
    head.show(name, all.size());
  }

  /**
   * Shows something above the lines, in the place of some of them, which are counted all the same.
   *
   * @param size how many there are, events included
   * @param instead stays where it is if it is there already, with the keyboard if it has it
   * @param under the lines that are left
   * @param entries all the entries
   */
  void showInstead(
      String name, int size, Node instead, List<Node> under, List<DayLineNode> entries) {
    lines = List.copyOf(entries);
    List<Node> shown = body.getChildren();
    if (!shown.isEmpty() && shown.getFirst() == instead) {
      shown.subList(1, shown.size()).clear();
      shown.addAll(under);
    } else {
      body.getChildren().setAll(instead);
      shown.addAll(under);
    }
    head.show(name, size);
  }

  boolean isOpen() {
    return open;
  }

  void setOpen(boolean value) {
    open = value;
    body.setVisible(value);
    body.setManaged(value);
    pseudoClassStateChanged(FOLDED, !value);
    head.say();
  }

  /** Whether the head has the keyboard, and not a line. */
  void setCurrent(boolean value) {
    head.pseudoClassStateChanged(CURRENT, value);
  }

  /**
   * Puts the action of the part at the right of its head, or under the name if both have no room
   * side by side; or takes it away.
   */
  void setAction(Optional<Node> action) {
    head.action.getChildren().setAll(action.stream().toList());
  }

  /**
   * The fold, the name and the action of a head. The name stays on one line as long as the column
   * has the room for it: the action goes under it before.
   */
  private static final class HeadLine extends Pane {
    private static final double GAP = 4;

    private final Region fold;
    private final Region name;
    private final StackPane action;

    HeadLine(Region fold, Region name, StackPane action) {
      this.fold = fold;
      this.name = name;
      this.action = action;
      setMinWidth(0);
      getChildren().addAll(fold, name, action);
    }

    private double before() {
      return snapSizeX(fold.prefWidth(-1)) + GAP;
    }

    private boolean isUnder(double width) {
      return !action.getChildren().isEmpty()
          && before() + snapSizeX(name.prefWidth(-1)) + GAP + snapSizeX(action.prefWidth(-1))
              > width;
    }

    private double nameWidth(double width) {
      double beside = isUnder(width) ? 0 : GAP + snapSizeX(action.prefWidth(-1));
      return Math.max(0, width - before() - beside);
    }

    private double lineHeight(double width) {
      double height = Math.max(fold.prefHeight(-1), name.prefHeight(nameWidth(width)));
      return snapSizeY(isUnder(width) ? height : Math.max(height, action.prefHeight(-1)));
    }

    @Override
    public Orientation getContentBias() {
      return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefWidth(double height) {
      return before() + snapSizeX(name.prefWidth(-1)) + GAP + snapSizeX(action.prefWidth(-1));
    }

    @Override
    protected double computePrefHeight(double width) {
      double given = width < 0 ? prefWidth(-1) : width;
      double under = isUnder(given) ? GAP + snapSizeY(action.prefHeight(-1)) : 0;
      return lineHeight(given) + under;
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }

    @Override
    protected void layoutChildren() {
      double width = getWidth();
      double line = lineHeight(width);
      layoutInArea(fold, 0, 0, before() - GAP, line, 0, HPos.LEFT, VPos.CENTER);
      layoutInArea(name, before(), 0, nameWidth(width), line, 0, HPos.LEFT, VPos.CENTER);
      double wide = snapSizeX(action.prefWidth(-1));
      if (isUnder(width)) {
        double high = snapSizeY(action.prefHeight(-1));
        layoutInArea(action, before(), line + GAP, wide, high, 0, HPos.LEFT, VPos.TOP);
      } else {
        layoutInArea(action, width - wide, 0, wide, line, 0, HPos.RIGHT, VPos.CENTER);
      }
    }
  }

  private final class Head extends HBox {
    private final Owner owner;
    private final Disclosure disclosure = new Disclosure();
    private final Label name = new Label();
    private final Label count = new Label();
    private final StackPane action = new StackPane();
    private final boolean folds;
    private int size;

    Head(Owner owner, boolean folds) {
      this.owner = owner;
      this.folds = folds;
      getStyleClass().add("day-part-head");
      setAccessibleRole(folds ? AccessibleRole.LIST_ITEM : AccessibleRole.TEXT);
      name.getStyleClass().add("day-column-title");
      name.setMinWidth(0);
      name.setWrapText(true);
      count.getStyleClass().add("day-part-count");
      count.setMinWidth(USE_PREF_SIZE);
      action.getStyleClass().add("day-part-action");
      action.setMinWidth(USE_PREF_SIZE);
      HBox names = new HBox(name, count);
      names.getStyleClass().add("day-part-names");
      names.setMinWidth(0);
      HBox.setHgrow(names, Priority.ALWAYS);
      if (!folds) {
        getChildren().add(names);
        return;
      }
      HeadLine line = new HeadLine(disclosure, names, action);
      HBox.setHgrow(line, Priority.ALWAYS);
      getChildren().add(line);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY) {
          event.consume();
          owner.fold(DayPartNode.this);
        }
      });
      // What is done with the action is no click on the head.
      action.addEventHandler(
          MouseEvent.MOUSE_CLICKED,
          event -> {
            if (!action.getChildren().isEmpty()) {
              event.consume();
            }
          });
    }

    void show(String text, int number) {
      name.setText(text);
      size = number;
      count.setText(messages.whole(number));
      say();
    }

    private void say() {
      String lines = messages.count("journal.part.lines", size);
      if (!folds) {
        setAccessibleText(name.getText() + ", " + lines);
        return;
      }
      disclosure.show(open, messages.text(open ? "journal.part.fold" : "journal.part.unfold"));
      setAccessibleText(
          messages.text(open ? "journal.part.open" : "journal.part.folded", name.getText(), lines));
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case INDEX -> owner.indexOf(this);
        case EXPANDED -> open;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }

    @Override
    public void executeAccessibleAction(AccessibleAction kind, Object... parameters) {
      if (!folds) {
        super.executeAccessibleAction(kind, parameters);
        return;
      }
      switch (kind) {
        case FIRE, EXPAND, COLLAPSE -> owner.fold(DayPartNode.this);
        case REQUEST_FOCUS -> owner.go(DayPartNode.this);
        default -> super.executeAccessibleAction(kind, parameters);
      }
    }
  }
}
