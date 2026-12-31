package orgami.app.history;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.IntConsumer;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;
import orgami.engine.history.Version;

/**
 * The thin bar above the text of a note: the line of time, which version is shown and what it
 * changed. It draws what {@link PastView} says, and asks it for everything; it knows no file.
 */
final class TimeBar extends VBox {
  /** Below this width only the origin is beside the line: the date is under it. */
  private static final double NARROW = 640;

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
    when.setMinWidth(0);
    when.setTooltip(new Tooltip());
    nothing.getStyleClass().add("time-nothing");
    nothing.setWrapText(true);
    nothing.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(nothing, Priority.ALWAYS);
    line = new HBox(older, strip, newer, when, nothing, now, close);
    line.getStyleClass().add("time-line");

    name.getStyleClass().add("time-name");
    name.setMinWidth(0);
    readOnly.getStyleClass().add("time-read-only");
    readOnly.setMinWidth(USE_PREF_SIZE);
    changes.getStyleClass().add("time-changes");
    changes.setMinWidth(0);
    Tooltip whole = new Tooltip();
    whole.textProperty().bind(changes.textProperty());
    changes.setTooltip(whole);
    trouble.getStyleClass().add("time-trouble");
    trouble.setMinWidth(0);
    retry = new Button(messages.text("history.try-again"));
    retry.setMinWidth(USE_PREF_SIZE);
    retry.setOnAction(_ -> owner.tryAgain());
    actions = new BarActions(messages);
    FlowPane said = new FlowPane(8, 0, name, readOnly, changes, trouble, retry);
    name.maxWidthProperty().bind(said.widthProperty());
    changes.maxWidthProperty().bind(said.widthProperty());
    trouble.maxWidthProperty().bind(said.widthProperty());
    said.getStyleClass().add("time-below");
    below = new TimeBelow(said, actions);
    limit.getStyleClass().add("time-limit");
    limit.setWrapText(true);
    limit.setMinHeight(USE_PREF_SIZE);
    for (Label label : List.of(when, nothing, name, readOnly, changes, trouble, limit)) {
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
    fit();
  }

  private void fit() {
    when.setText(getWidth() > 0 && getWidth() < NARROW ? saidShorter : said);
  }

  @Override
  protected void layoutChildren() {
    fit();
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
    return Optional.of(when.getText()).filter(text -> !text.isEmpty());
  }
}
