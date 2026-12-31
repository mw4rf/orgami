package orgami.app.history;

import java.util.List;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.history.ChangeMarks.Since;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/** The bar over the text of today: since when its changes are marked, and how many there are. */
final class SinceBar extends VBox {
  /** What the bar asks for. */
  interface Owner {
    void choose(Since since);

    /** Asks for a day, then chooses it. */
    void askDay(Node beside);

    void step(int by);

    void close();
  }

  private final ToggleButton exchange;
  private final ToggleButton yesterday;
  private final ToggleButton day;

  /** What was chosen last, or null. */
  private ToggleButton chosen;

  private final Label said = new Label();
  private final Label place = new Label();
  private final Button previous;
  private final Button next;

  SinceBar(Messages messages, Owner owner) {
    getStyleClass().add("since-bar");
    Label name = new Label(messages.text("history.since.title"));
    name.getStyleClass().add("since-name");
    name.setMinWidth(USE_PREF_SIZE);
    name.setAccessibleText(messages.text("history.since.title.spoken"));
    exchange =
        choice(
            messages.text("history.since.exchange"), () -> owner.choose(new Since.LastExchange()));
    yesterday =
        choice(messages.text("history.since.yesterday"), () -> owner.choose(new Since.Yesterday()));
    day = choice(messages.text("history.since.day"), () -> {});
    day.setOnAction(_ -> act(() -> owner.askDay(day)));
    said.getStyleClass().add("since-said");
    said.setMinWidth(0);
    said.setMaxWidth(Double.MAX_VALUE);
    said.setTooltip(new Tooltip());
    HBox.setHgrow(said, Priority.ALWAYS);
    place.getStyleClass().add("since-said");
    place.setMinWidth(USE_PREF_SIZE);
    previous = icon(messages.text("history.marks.previous"), Icon.BACK, () -> owner.step(-1));
    next = icon(messages.text("history.marks.next"), Icon.FORWARD, () -> owner.step(1));
    Button close = icon(messages.text("history.since.close"), Icon.CLOSE, owner::close);
    Region between = new Region();
    HBox.setHgrow(between, Priority.ALWAYS);
    HBox choices = new HBox(name, exchange, yesterday, day, between, previous, next, close);
    choices.getStyleClass().add("since-row");
    HBox result = new HBox(said, place);
    result.getStyleClass().add("since-row");
    result.visibleProperty().bind(said.textProperty().isNotEmpty());
    result.managedProperty().bind(result.visibleProperty());
    getChildren().addAll(choices, result);
    place.visibleProperty().bind(place.textProperty().isNotEmpty());
    place.managedProperty().bind(place.visibleProperty());
    addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            owner.close();
          }
        });
  }

  private ToggleButton choice(String text, Runnable action) {
    ToggleButton button = new ToggleButton(text);
    button.setMnemonicParsing(false);
    button.setMinWidth(USE_PREF_SIZE);
    button.setOnAction(_ -> act(action));
    return button;
  }

  /** A press chooses what the owner says, and leaves what was chosen if it says nothing. */
  private void act(Runnable action) {
    action.run();
    select();
  }

  /** Not a group, whose buttons the Tab key does not reach one by one. */
  private void select() {
    for (ToggleButton one : List.of(exchange, yesterday, day)) {
      one.setSelected(one == chosen);
    }
  }

  static Button icon(String name, Icon icon, Runnable action) {
    Button button = new Button("", icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().add("icon-button");
    button.setMinWidth(USE_PREF_SIZE);
    button.setAccessibleText(name);
    button.setTooltip(new Tooltip(name));
    button.setOnAction(_ -> action.run());
    return button;
  }

  /**
   * @param since what is chosen
   * @param result what was found, in a few words
   * @param from which version the text is compared with
   */
  void show(Optional<Since> since, String result, String from, boolean steps) {
    chosen =
        since
            .<ToggleButton>map(one ->
                switch (one) {
                  case Since.LastExchange _ -> exchange;
                  case Since.Yesterday _ -> yesterday;
                  case Since.Day _ -> day;
                })
            .orElse(null);
    select();
    String text = from.isEmpty() ? result : result + " · " + from;
    said.setText(text);
    said.getTooltip().setText(text);
    place.setText("");
    if (!steps && (previous.isFocused() || next.isFocused())) {
      focus();
    }
    previous.setDisable(!steps);
    next.setDisable(!steps);
  }

  /** Says which change was gone to. */
  void showPlace(String text) {
    place.setText(text);
  }

  void focus() {
    (chosen == null ? exchange : chosen).requestFocus();
  }

  /** Gives the keyboard to what goes through the changes, if it is in the bar. */
  void focusResult() {
    if (isFocusWithin() && !next.isDisabled()) {
      next.requestFocus();
    }
  }

  /** What is said, for the tests. */
  List<String> texts() {
    return List.of(said.getText(), place.getText());
  }
}
