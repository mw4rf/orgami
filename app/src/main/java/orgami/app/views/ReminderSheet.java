package orgami.app.views;

import java.time.LocalDate;
import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ListFocusRing;
import orgami.app.i18n.Messages;
import orgami.app.session.ReminderState;
import orgami.app.session.ReminderState.Due;
import orgami.app.theme.Icon;
import orgami.engine.preferences.ReminderPreferences.LeadTime;

/**
 * The reminders that are due, the latest first. Enter or a click goes to the entry; Delete, or the
 * cross of a line, dismisses it; Escape closes the list and changes nothing. If the preferences
 * have times for it, the bell of a line, or a button for the one that is selected, puts it off.
 */
public final class ReminderSheet extends VBox {
  private static final PseudoClass MISSED = PseudoClass.getPseudoClass("missed");
  private static final int ROWS = 6;

  /** What the user can do with the list. */
  public interface Handler {
    /** Shows the entry of a reminder in the window. */
    void open(Due due);

    /** Takes reminders off the list. */
    void dismiss(List<Due> due);

    /** Takes a reminder off the list for a while. */
    void putOff(Due due, LeadTime time);

    /** Closes the list. */
    void close();
  }

  private final Messages messages;
  private final ReminderTexts texts;
  private final Handler handler;
  private final ListView<Due> list = new ListView<>();
  private final Label none;
  private final VBox problems = new VBox();
  private final Button again;
  private final Button dismissAll;
  private final Button close;
  private LocalDate today = LocalDate.EPOCH;

  /** After how long a reminder can come back; none if it cannot. */
  private final ObservableList<LeadTime> times = FXCollections.observableArrayList();

  public ReminderSheet(Messages messages, Handler handler) {
    this.messages = messages;
    this.texts = new ReminderTexts(messages);
    this.handler = handler;
    getStyleClass().addAll("sheet", "reminder-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    list.getStyleClass().add("reminder-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("reminders.title"));
    list.setAccessibleHelp(messages.text("reminders.help"));
    list.setCellFactory(_ -> new Cell());
    list.prefHeightProperty()
        .bind(
            list.fixedCellSizeProperty()
                .multiply(Bindings.max(1, Bindings.min(ROWS, Bindings.size(list.getItems()))))
                .add(3));
    none = label(messages.text("reminders.none"), "sheet-text");
    again = new Button(messages.text("reminders.again"));
    again.setOnAction(_ -> offer(again, list.getSelectionModel().getSelectedItem()));
    again.visibleProperty().bind(Bindings.isNotEmpty(times));
    again.managedProperty().bind(again.visibleProperty());
    again.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
    dismissAll = new Button(messages.text("reminders.dismiss-all"));
    dismissAll.setOnAction(_ -> {
      handler.dismiss(List.copyOf(list.getItems()));
      handler.close();
    });
    close = new Button(messages.text("sheet.close"));
    close.getStyleClass().add("primary-button");
    close.setOnAction(_ -> handler.close());
    FlowPane actions = new FlowPane(close, again, dismissAll);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(messages.text("reminders.title"), "sheet-title"), none, list, problems, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            handler.close();
          }
        });
    list.addEventFilter(KeyEvent.KEY_PRESSED, this::press);
  }

  private void press(KeyEvent event) {
    Due selected = list.getSelectionModel().getSelectedItem();
    if (selected == null || event.isShortcutDown()) {
      return;
    }
    switch (event.getCode()) {
      case ENTER -> {
        event.consume();
        handler.open(selected);
      }
      case DELETE, BACK_SPACE -> {
        event.consume();
        handler.dismiss(List.of(selected));
      }
      default -> {}
    }
  }

  /** Asks for how long a reminder is to be put off. */
  private void offer(Node button, Due due) {
    if (due == null) {
      return;
    }
    ChoiceButton.menu(
            times.stream()
                .map(time ->
                    new ChoiceButton.Choice(
                        texts.duration(time), false, () -> handler.putOff(due, time)))
                .toList())
        .show(button, Side.BOTTOM, 0, 0);
  }

  /**
   * Shows the reminders as they are now. The one that is selected stays so, or its neighbour.
   *
   * @param snooze after how long one can come back
   */
  public void show(ReminderState state, LocalDate day, List<LeadTime> snooze) {
    if (!times.equals(snooze)) {
      times.setAll(snooze);
      list.refresh();
    }
    if (!day.equals(today) || !list.getItems().equals(state.due())) {
      today = day;
      Due selected = list.getSelectionModel().getSelectedItem();
      int before = list.getSelectionModel().getSelectedIndex();
      list.getItems().setAll(state.due());
      int place = selected == null ? -1 : indexOf(selected);
      list.getSelectionModel()
          .clearAndSelect(
              place >= 0 ? place : Math.clamp(before, 0, Math.max(0, state.due().size() - 1)));
    }
    boolean empty = state.due().isEmpty();
    boolean focused = list.isFocused();
    present(none, empty);
    present(list, !empty);
    dismissAll.setDisable(empty);
    if (empty && focused) {
      close.requestFocus();
    }
    problems
        .getChildren()
        .setAll(
            state.problems().stream()
                .map(problem -> label(texts.problem(problem), "reminder-problem"))
                .toList());
    present(problems, !state.problems().isEmpty());
  }

  private int indexOf(Due due) {
    List<Due> all = list.getItems();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).reminder().id().equals(due.reminder().id())) {
        return i;
      }
    }
    return -1;
  }

  @Override
  public void requestFocus() {
    if (list.isVisible()) {
      list.requestFocus();
    } else {
      close.requestFocus();
    }
  }

  private static void present(Region node, boolean there) {
    node.setVisible(there);
    node.setManaged(there);
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  /** A reminder on three lines: the title and when it was due, the date, the rule. */
  private final class Cell extends ListCell<Due> {
    private final Label title = line("reminder-title");
    private final Label when = line("reminder-when");
    private final Label date = line("reminder-date");
    private final Label rule = line("reminder-rule");
    private final Button putOff = new Button();
    private final Button dismiss = new Button();
    private final HBox content;

    Cell() {
      getStyleClass().add("reminder-row");
      when.setMinWidth(USE_PREF_SIZE);
      HBox.setHgrow(title, Priority.ALWAYS);
      title.setMaxWidth(Double.MAX_VALUE);
      HBox first = new HBox(title, when);
      first.getStyleClass().add("reminder-first-line");
      VBox lines = new VBox(first, date, rule);
      lines.getStyleClass().add("reminder-lines");
      lines.setMinWidth(0);
      HBox.setHgrow(lines, Priority.ALWAYS);
      dismiss.setGraphic(Icon.CLOSE.node());
      dismiss.getStyleClass().add("icon-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      dismiss.setMinHeight(USE_PREF_SIZE);
      // The keyboard has a key for it.
      dismiss.setFocusTraversable(false);
      dismiss.setMinWidth(USE_PREF_SIZE);
      dismiss.setOnAction(_ -> {
        if (getItem() != null) {
          handler.dismiss(List.of(getItem()));
        }
      });
      putOff.setGraphic(Icon.BELL.node());
      putOff.getStyleClass().add("icon-button");
      // The keyboard has the button below the list.
      putOff.setFocusTraversable(false);
      putOff.setMinWidth(USE_PREF_SIZE);
      putOff.setOnAction(_ -> offer(putOff, getItem()));
      content = new HBox(lines, dismiss);
      content.getStyleClass().add("reminder-line");
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(content);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && getItem() != null) {
          handler.open(getItem());
        }
      });
    }

    private static Label line(String styleClass) {
      Label label = new Label();
      label.getStyleClass().add(styleClass);
      label.setMinWidth(0);
      return label;
    }

    @Override
    protected void updateItem(Due due, boolean empty) {
      super.updateItem(due, empty);
      if (times.isEmpty()) {
        content.getChildren().remove(putOff);
      } else if (!content.getChildren().contains(putOff)) {
        content.getChildren().add(1, putOff);
      }
      boolean shown = !empty && due != null;
      content.setVisible(shown);
      pseudoClassStateChanged(MISSED, shown && due.missed());
      if (!shown) {
        setAccessibleText(null);
        return;
      }
      title.setText(texts.title(due));
      when.setText(texts.when(due, today));
      date.setText(texts.date(due, today));
      rule.setText(texts.rule(due));
      putOff.setAccessibleText(messages.text("reminders.again.of", title.getText()));
      dismiss.setAccessibleText(messages.text("reminders.dismiss", title.getText()));
      setAccessibleText(
          String.join(", ", title.getText(), date.getText(), when.getText(), rule.getText()));
    }
  }
}
