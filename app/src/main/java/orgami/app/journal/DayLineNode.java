package orgami.app.journal;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import orgami.app.controls.HabitGraphNode;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.model.DateMark;
import orgami.app.model.HabitMark;
import orgami.app.model.LineSign;
import orgami.app.model.SignWords;
import orgami.app.theme.Icon;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/**
 * A line of the column of a day: its time, its mark, its title with the place under it, and at the
 * right why it is there. Something more can be put under them, over the whole width.
 */
final class DayLineNode extends VBox {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass OPEN = PseudoClass.getPseudoClass("open");
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
  private static final PseudoClass UNDER_WAY = PseudoClass.getPseudoClass("under-way");
  private static final PseudoClass SOON = PseudoClass.getPseudoClass("soon");
  private static final PseudoClass LATE = PseudoClass.getPseudoClass("late");
  private static final PseudoClass OVERDUE = PseudoClass.getPseudoClass("overdue");

  /** What a line asks of the column. */
  interface Owner {
    void select(DayLineNode line);

    /** Gives the line the keyboard. */
    default void focus(DayLineNode line) {
      select(line);
    }

    /** Shows the page of the entry. */
    void open(DayLineNode line);

    void toggle(EntryLine line);

    /** Shows what is under the line, or takes it away. */
    void unfold(DayLineNode line, boolean open);

    void menu(DayLineNode line);

    /** Returns the place among what the column shows, for a screen reader. */
    int indexOf(Node node);
  }

  private final EntryLine line;
  private final int index;
  private final Messages messages;
  private final SignWords words;
  private final Owner owner;
  private final DayMark mark;
  private final VBox signs = new VBox();

  /** The clock that runs, at the end of the signs; null if none does. */
  private Label clock;

  private boolean selected;

  /** What is under the line; null if there is nothing. */
  private Node under;

  private boolean open;

  /** Whether it was open before the click that may be the first one of two. */
  private boolean wasOpen;

  /**
   * @param index the place among all the entries of the day
   */
  DayLineNode(EntryLine line, int index, Messages messages, SignWords words, Owner owner) {
    this.line = line;
    this.index = index;
    this.messages = messages;
    this.words = words;
    this.owner = owner;
    getStyleClass().add("journal-row");
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    HBox parts = new HBox();
    parts.getStyleClass().add("journal-row-parts");
    if (!line.time().isEmpty()) {
      Label time = new Label(line.time());
      time.getStyleClass().add("journal-row-time");
      time.setMinWidth(USE_PREF_SIZE);
      parts.getChildren().add(time);
    }
    boolean goesOn = line.part() == NamedPart.UNDER_WAY;
    mark =
        new DayMark(
            line.row(),
            goesOn || !line.time().isEmpty(),
            line.writable(),
            messages,
            () -> owner.toggle(line));
    VBox texts = texts();
    HBox.setHgrow(texts, Priority.ALWAYS);
    // The line itself says what a click does.
    texts.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clickedOnTitle);
    signs.getStyleClass().add("journal-row-signs");
    signs.setMinWidth(USE_PREF_SIZE);
    line.sign().filter(sign -> !sign.under()).map(DayLineNode::label).ifPresent(this::add);
    parts.getChildren().addAll(mark, texts, signs);
    getChildren().add(parts);
    pseudoClassStateChanged(DONE, line.row().done());
    setOnMouseClicked(this::clicked);
    setOnContextMenuRequested(event -> {
      event.consume();
      owner.select(this);
      owner.menu(this);
    });
  }

  private VBox texts() {
    VBox texts = new VBox(DayColumn.words(line.row().plainTitle(), "journal-row-title"));
    texts.setMinWidth(0);
    String under =
        Stream.of(line.sign().filter(LineSign::under).map(LineSign::text).orElse(""), line.place())
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(" · "));
    if (!under.isEmpty()) {
      texts.getChildren().add(DayColumn.words(under, "journal-row-place"));
    }
    line.row().habit().map(Graph::new).ifPresent(texts.getChildren()::add);
    return texts;
  }

  private void add(Label label) {
    signs.getChildren().add(label);
  }

  /** Returns a sign as it stands at the end of a line. */
  private static Label label(LineSign sign) {
    Label label = new Label();
    label.getStyleClass().add("journal-row-sign");
    label.setMinWidth(USE_PREF_SIZE);
    show(label, sign);
    switch (sign.glyph()) {
      case FLAG -> label.setGraphic(Icon.DEADLINE.node());
      case CLOCK -> label.setGraphic(Icon.CLOCK.node());
      case NONE -> {}
    }
    label.pseudoClassStateChanged(SOON, sign.tone() == DateMark.Tone.SOON);
    label.pseudoClassStateChanged(LATE, sign.tone() == DateMark.Tone.LATE);
    label.pseudoClassStateChanged(OVERDUE, sign.tone() == DateMark.Tone.OVERDUE);
    return label;
  }

  private static void show(Label label, LineSign sign) {
    label.setText(sign.text());
    label.setAccessibleText(sign.description());
  }

  EntryLine line() {
    return line;
  }

  int index() {
    return index;
  }

  /**
   * Has the line as it is at a time: whether it is under way, and for how long its clock runs.
   *
   * @param today whether the day that is shown is that of the time
   */
  void at(LocalDateTime now, boolean today) {
    boolean started = today && line.isUnderWay(JournalDay.minute(now.toLocalTime()));
    pseudoClassStateChanged(UNDER_WAY, started);
    mark.underWay(started || line.part() == NamedPart.UNDER_WAY);
    Optional<LineSign> running =
        line.running().map(clockLine -> words.running(clockLine.since(), now));
    if (running.isPresent()) {
      if (clock == null) {
        clock = label(running.get());
        clock.getStyleClass().add("journal-row-running");
        add(clock);
      }
      show(clock, running.get());
    }
    List<String> said = new ArrayList<>();
    said.add(line.time());
    said.add(started ? messages.text("journal.under-way") : "");
    said.add(line.row().description());
    // The dates of the entry say a deadline of the day already.
    line.sign()
        .filter(sign -> !sign.text().isEmpty())
        .map(LineSign::description)
        .ifPresent(said::add);
    running.map(LineSign::description).ifPresent(said::add);
    said.add(line.place());
    setAccessibleText(
        said.stream().filter(text -> !text.isEmpty()).collect(Collectors.joining(", ")));
  }

  void setSelected(boolean value) {
    selected = value;
    pseudoClassStateChanged(SELECTED, value);
  }

  /** Puts something under the line, or takes it away. */
  void setUnder(Optional<Node> node) {
    Node wanted = node.orElse(null);
    if (wanted == under) {
      return;
    }
    getChildren().remove(under);
    under = wanted;
    if (wanted != null) {
      getChildren().add(wanted);
    }
  }

  /** Has the line open or closed; {@link #setUnder} puts there what it shows then. */
  void setOpen(boolean value) {
    if (open != value) {
      open = value;
      pseudoClassStateChanged(OPEN, value);
      notifyAccessibleAttributeChanged(AccessibleAttribute.EXPANDED);
    }
  }

  /** What is under the line, if there is something. */
  Optional<Node> under() {
    return Optional.ofNullable(under);
  }

  /** Whether a node is the mark of the line or is under it: neither is the line. */
  boolean isApart(Node node) {
    for (Node one = node; one != null && one != this; one = one.getParent()) {
      if (one == mark || one == under) {
        return true;
      }
    }
    return false;
  }

  /** The first click of two opens the line or closes it; the second one takes that back. */
  private void clickedOnTitle(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    event.consume();
    if (event.getClickCount() == 1) {
      wasOpen = open;
      owner.unfold(this, !open);
    } else if (event.getClickCount() == 2) {
      if (open != wasOpen) {
        owner.unfold(this, wasOpen);
      }
      owner.open(this);
    }
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    if (event.getClickCount() == 2) {
      owner.open(this);
    } else if (event.getClickCount() == 1) {
      owner.select(this);
    }
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case INDEX -> owner.indexOf(this);
      case SELECTED -> selected;
      case EXPANDED -> open;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    switch (action) {
      case FIRE -> owner.select(this);
      case REQUEST_FOCUS -> owner.focus(this);
      case EXPAND -> owner.unfold(this, true);
      case COLLAPSE -> owner.unfold(this, false);
      default -> super.executeAccessibleAction(action, parameters);
    }
  }

  /** The graph of a habit, as wide as its days need and no wider than the line. */
  private static final class Graph extends Region {
    private final HabitGraphNode graph = new HabitGraphNode();
    private final int days;

    /** For the size of the text. */
    private final Text unit = new Text(" ");

    Graph(HabitMark mark) {
      days = mark.graph().days().size();
      graph.show(mark);
      unit.setVisible(false);
      unit.setManaged(false);
      getStyleClass().add("journal-row-habit");
      getChildren().addAll(graph, unit);
    }

    private double em() {
      return unit.getFont().getSize();
    }

    @Override
    protected void layoutChildren() {
      double top = snappedTopInset();
      graph.resizeRelocate(
          0, top, Math.min(getWidth(), HabitGraphNode.width(days, em())), getHeight() - top);
    }

    @Override
    protected double computeMinWidth(double height) {
      return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
      return HabitGraphNode.width(days, em());
    }

    @Override
    protected double computePrefHeight(double width) {
      return snappedTopInset() + Math.ceil(em());
    }
  }
}
