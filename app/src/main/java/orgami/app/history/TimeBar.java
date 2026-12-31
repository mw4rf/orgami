package orgami.app.history;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.IntConsumer;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;
import orgami.engine.history.Version;

/**
 * The thin bar above the text of a note: the line of time, which version is shown and what it
 * changed. It draws what {@link PastView} says, and asks it for everything; it knows no file.
 */
final class TimeBar extends VBox {
  /** What the line of time keeps before anything is said beside it. */
  private static final double LEAST_LINE = 160;

  /** What the bar asks for. */
  interface Owner {
    /**
     * Shows a version by its place in the list.
     *
     * @param index as in {@link VersionStrip}
     */
    void go(int index);

    /** Reads the list again after it could not be read. */
    void tryAgain();

    void close();
  }

  private final Messages messages;
  private final Owner owner;
  private final VersionStrip strip;
  private final Button older;
  private final Button newer;
  private final Button now;
  private final Button close;
  private final Label when = new Label();

  /** Where the version comes from, if there is no room for it beside the line. */
  private final Label whence = new Label();

  /** Tells how wide the words beside the line would be. */
  private final Text measure = new Text();

  /** In the place of the line of time: why there is none. */
  private final Label nothing = new Label();

  /** The words that somebody gave to the version. */
  private final Label name = new Label();

  private final Label readOnly = new Label();
  private final Label changes = new Label();
  private final Label trouble = new Label();
  private final Button retry;
  private final HBox line;
  private final TimeBelow below;
  private final BarActions actions;

  /** Why there may be more versions than the list has. */
  private final Label limit = new Label();

  /** What letters do while the keyboard is in the bar. */
  private final Map<KeyCode, Runnable> letters = new EnumMap<>(KeyCode.class);

  private int versions;

  /** What is said beside the line, and in a bar that has no room for it. */
  private String said = "";

  private String saidShorter = "";

  TimeBar(Messages messages, Owner owner) {
    this.messages = messages;
    this.owner = owner;
    getStyleClass().add("time-bar");
    IntConsumer go = owner::go;
    strip = new VersionStrip(messages, go);
    HBox.setHgrow(strip, Priority.ALWAYS);
    older = icon("history.older", Icon.BACK, () -> step(1));
    newer = icon("history.newer", Icon.FORWARD, () -> step(-1));
    now = new Button(messages.text("history.now"));
    now.getStyleClass().add("quiet-button");
    now.setMinWidth(USE_PREF_SIZE);
    now.setAccessibleText(messages.text("history.back"));
    now.setTooltip(new Tooltip(messages.text("history.back")));
    now.setOnAction(_ -> go(VersionStrip.NOW));
    close = icon("history.close", Icon.CLOSE, owner::close);
    when.getStyleClass().add("time-when");
    // It has only what there is room for: the line of time is what gives way.
    when.setMinWidth(USE_PREF_SIZE);
    when.setTooltip(new Tooltip());
    whence.getStyleClass().add("time-when");
    whence.setTooltip(when.getTooltip());
    nothing.getStyleClass().add("time-nothing");
    nothing.setWrapText(true);
    nothing.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(nothing, Priority.ALWAYS);
    line = new HBox(older, strip, newer, when, nothing, now, close);
    line.getStyleClass().add("time-line");

    name.getStyleClass().add("time-name");
    readOnly.getStyleClass().add("time-read-only");
    changes.getStyleClass().add("time-changes");
    trouble.getStyleClass().add("time-trouble");
    retry = new Button(messages.text("history.try-again"));
    retry.setMinWidth(USE_PREF_SIZE);
    retry.setOnAction(_ -> owner.tryAgain());
    actions = new BarActions(messages);
    below = new TimeBelow(new SaidFlow(whence, name, readOnly, changes, trouble, retry), actions);
    limit.getStyleClass().add("time-limit");
    limit.setWrapText(true);
    limit.setMinHeight(USE_PREF_SIZE);
    for (Label label : List.of(when, whence, nothing, name, readOnly, changes, trouble, limit)) {
      label.managedProperty().bind(label.visibleProperty());
      label.visibleProperty().bind(label.textProperty().isNotEmpty());
    }
    for (Node node : List.of(strip, older, newer, now, retry, below)) {
      node.managedProperty().bind(node.visibleProperty());
    }
    for (Node node : List.of(older, newer, now)) {
      node.visibleProperty().bind(strip.visibleProperty());
    }
    below.visibleProperty().bind(Bindings.or(strip.visibleProperty(), retry.visibleProperty()));
    actions.visibleProperty().bind(strip.visibleProperty());
    actions.managedProperty().bind(strip.visibleProperty());
    getChildren().addAll(line, below, limit);
    addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    showNothing("");
    select(VersionStrip.NOW);
    retry.setVisible(false);
  }

  private Button icon(String key, Icon icon, Runnable action) {
    Button button = new Button("", icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().add("icon-button");
    button.setMinWidth(USE_PREF_SIZE);
    button.setMinHeight(USE_PREF_SIZE);
    button.setAccessibleText(messages.text(key));
    button.setTooltip(new Tooltip(messages.text(key)));
    button.setOnAction(_ -> action.run());
    return button;
  }

  private void go(int index) {
    owner.go(index);
    if (older.isDisabled() && newer.isDisabled() || !strip.isFocused()) {
      // A button that is disabled now would lose the keyboard to something else of the window.
      strip.requestFocus();
    }
  }

  /** Goes to an older version, or to a newer one if it is negative. */
  private void step(int by) {
    int index = selectedPlace() + by;
    if (index >= VersionStrip.NOW && index < versions) {
      go(index);
    }
  }

  private int selectedPlace() {
    return strip.chosen().index();
  }

  private void keyPressed(KeyEvent event) {
    boolean plain =
        !event.isShortcutDown()
            && !event.isAltDown()
            && !event.isControlDown()
            && !event.isMetaDown()
            && !event.isShiftDown();
    // A choice that another part of the bar has uses the arrows itself.
    if (!plain
        || !strip.isVisible()
        || event.getTarget() != strip && !(event.getTarget() instanceof ButtonBase)) {
      return;
    }
    switch (event.getCode()) {
      case LEFT -> step(1);
      case RIGHT -> step(-1);
      case HOME -> {
        if (versions > 0) {
          go(versions - 1);
        }
      }
      case END -> go(VersionStrip.NOW);
      default -> {
        Runnable letter = letters.get(event.getCode());
        if (letter == null) {
          return;
        }
        letter.run();
      }
    }
    event.consume();
  }

  // --- What is shown ---------------------------------------------------------

  /** Shows a list, which may have grown; the version that is shown keeps its place. */
  void showVersions(List<Version> list, VersionWords words) {
    // It had the keyboard for want of the line of time.
    boolean waited = !strip.isVisible() && close.isFocused();
    versions = list.size();
    nothing.setText("");
    strip.setVisible(true);
    strip.show(list, words);
    enable();
    if (waited) {
      strip.requestFocus();
    }
  }

  /** Has one line in place of the versions. */
  void showNothing(String why) {
    boolean had = strip.isFocused();
    versions = 0;
    strip.show(List.of(), null);
    strip.setVisible(false);
    nothing.setText(why);
    if (had) {
      close.requestFocus();
    }
  }

  /** Marks a version by its place in the list. */
  void select(int index) {
    strip.select(index);
    enable();
  }

  private void enable() {
    older.setDisable(selectedPlace() + 1 >= versions);
    newer.setDisable(selectedPlace() == VersionStrip.NOW);
    now.setDisable(selectedPlace() == VersionStrip.NOW);
  }

  /**
   * @param shortly which version is marked, and where it comes from
   * @param shorter where it comes from only
   * @param whole the same with the full date
   */
  void showWhen(String shortly, String shorter, String whole) {
    said = shortly;
    saidShorter = shorter;
    when.getTooltip().setText(whole);
    fit(getWidth());
    requestLayout();
  }

  /**
   * Says beside the line what there is room for: when and whence, else whence only, as the date is
   * under the line too. If even that would be cut, it goes there as well.
   */
  private void fit(double width) {
    double room = width <= 0 ? Double.MAX_VALUE : roomBeside(width);
    boolean beside = widthOf(saidShorter) <= room;
    when.setText(widthOf(said) <= room ? said : beside ? saidShorter : "");
    whence.setText(beside ? "" : saidShorter);
  }

  private double roomBeside(double width) {
    double taken = Math.max(strip.minWidth(-1), LEAST_LINE) + line.getSpacing();
    for (Region part : List.of(older, newer, now, close)) {
      taken += Math.ceil(part.prefWidth(-1)) + line.getSpacing();
    }
    return width - snappedLeftInset() - snappedRightInset() - taken;
  }

  private double widthOf(String words) {
    measure.setFont(when.getFont());
    measure.setText(words);
    return Math.ceil(measure.getLayoutBounds().getWidth());
  }

  // The height depends on where it is said: that is settled before anybody is told of it.

  @Override
  protected double computeMinHeight(double width) {
    fit(width > 0 ? width : getWidth());
    return super.computeMinHeight(width);
  }

  @Override
  protected double computePrefHeight(double width) {
    fit(width > 0 ? width : getWidth());
    return super.computePrefHeight(width);
  }

  @Override
  protected void layoutChildren() {
    fit(getWidth());
    super.layoutChildren();
  }

  /** Says how somebody called the version that is marked; empty if nobody did. */
  void showName(String text) {
    name.setText(text);
  }

  /** Says that the text is one of the past; empty for that of now. */
  void showReadOnly(String text) {
    readOnly.setText(text);
  }

  void showChanges(String text) {
    changes.setText(text);
  }

  /**
   * Says what could not be done.
   *
   * @param text empty if nothing is wrong
   * @param again whether trying again may help
   */
  void showTrouble(String text, boolean again) {
    trouble.setText(text);
    if (!again && retry.isFocused()) {
      focus();
    }
    retry.setVisible(again);
  }

  void showLimit(String text) {
    limit.setText(text);
  }

  /** Gives the keyboard to the line of time, or to what is there without one. */
  void focus() {
    (strip.isVisible() ? strip : close).requestFocus();
  }

  /** Has a letter do something while the keyboard is in the bar, wherever the button for it is. */
  void onLetter(KeyCode letter, Runnable action) {
    letters.put(letter, action);
  }

  BarActions actions() {
    return actions;
  }

  VersionStrip strip() {
    return strip;
  }

  /** The place of the version that is marked, unless the list has not come to it yet. */
  OptionalInt selected() {
    return strip.selected();
  }

  /** What the bar says of the version, for the tests. */
  Optional<String> said() {
    return Stream.of(when, whence).map(Label::getText).filter(text -> !text.isEmpty()).findFirst();
  }
}
