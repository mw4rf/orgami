package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.Findings;
import orgami.app.model.Findings.Finding;
import orgami.app.model.Findings.Group;

/**
 * The list of {@link Findings}, each group under its name and its number. A click, Enter or the
 * space bar on a finding hands its place to an action.
 */
public final class DiagnosticsPanel extends StackPane {
  private static final PseudoClass HEADING = PseudoClass.getPseudoClass("heading");

  /** A line: the head of a group, or a finding. */
  private sealed interface Line {}

  private record Head(Group group) implements Line {}

  private record One(Finding finding) implements Line {}

  private final Messages messages;
  private final ListView<Line> list = new ListView<>();
  private final MessagePane nothing;
  private Consumer<Findings.Target> onChoose = _ -> {};
  private BiConsumer<Banner, Banner.Action> onPerform = (_, _) -> {};
  private Findings shown = Findings.EMPTY;

  public DiagnosticsPanel(Messages messages) {
    this.messages = messages;
    nothing =
        new MessagePane(
            messages.text("diagnostics.none.title"), messages.text("diagnostics.none.text"));
    getStyleClass().add("diagnostics-panel");
    setMinSize(0, 0);
    list.getStyleClass().add("finding-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("diagnostics.title"));
    list.setCellFactory(_ -> new Cell());
    list.addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)
              && !event.isShortcutDown()
              && list.getSelectionModel().getSelectedItem() instanceof One(Finding finding)) {
            event.consume();
            onChoose.accept(finding.target());
          }
        });
    getChildren().addAll(list, nothing);
    show(Findings.EMPTY);
  }

  /** Receives the place of the finding that the user chooses. */
  public void setOnChoose(Consumer<Findings.Target> action) {
    onChoose = action;
  }

  /** Receives what the user does about a change that was not made. */
  public void setOnPerform(BiConsumer<Banner, Banner.Action> action) {
    onPerform = action;
  }

  /** Shows other findings; the line that was selected still is, if it is there. */
  public void show(Findings findings) {
    boolean any = !findings.groups().isEmpty();
    list.setVisible(any);
    nothing.setVisible(!any);
    if (findings.equals(shown)) {
      return;
    }
    shown = findings;
    Line selected = list.getSelectionModel().getSelectedItem();
    List<Line> lines = new ArrayList<>();
    for (Group group : findings.groups()) {
      lines.add(new Head(group));
      group.findings().forEach(finding -> lines.add(new One(finding)));
    }
    list.getItems().setAll(lines);
    list.getSelectionModel().clearSelection();
    if (selected != null && lines.contains(selected)) {
      list.getSelectionModel().select(selected);
    } else if (list.isFocused()) {
      selectFirst();
    }
  }

  public Findings findings() {
    return shown;
  }

  /** Selects a finding and brings it into view. */
  public void select(Finding finding) {
    list.getSelectionModel().select(new One(finding));
    list.scrollTo(new One(finding));
  }

  @Override
  public void requestFocus() {
    list.requestFocus();
    selectFirst();
  }

  private void selectFirst() {
    if (list.getSelectionModel().isEmpty() && list.getItems().size() > 1) {
      list.getSelectionModel().select(1);
    }
  }

  private final class Cell extends WrappingCell<Line> {
    private final Label text;
    private final Label count;
    private final Label detail;
    private final FlowPane actions;

    Cell() {
      this(new Label(), new Label(), new Label(), new FlowPane());
    }

    private Cell(Label text, Label count, Label detail, FlowPane actions) {
      super(new VBox(new HBox(text, count), detail, actions));
      this.actions = actions;
      actions.getStyleClass().add("banner-actions");
      this.text = text;
      this.count = count;
      this.detail = detail;
      getStyleClass().add("finding");
      text.getStyleClass().add("finding-text");
      text.setWrapText(true);
      text.setMinWidth(0);
      text.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(text, Priority.ALWAYS);
      count.getStyleClass().add("finding-count");
      count.setMinWidth(USE_PREF_SIZE);
      detail.getStyleClass().add("finding-detail");
      detail.setWrapText(true);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && getItem() instanceof One(Finding finding)) {
          onChoose.accept(finding.target());
        }
      });
    }

    @Override
    protected void updateItem(Line line, boolean empty) {
      super.updateItem(line, empty);
      boolean filled = !empty && line != null;
      getGraphic().setVisible(filled);
      pseudoClassStateChanged(HEADING, filled && line instanceof Head);
      List<Button> buttons =
          filled && line instanceof One(Finding finding)
              ? finding.banner().stream().flatMap(this::buttons).toList()
              : List.of();
      actions.getChildren().setAll(buttons);
      actions.setVisible(!buttons.isEmpty());
      actions.setManaged(!buttons.isEmpty());
      switch (filled ? line : null) {
        case null -> show("", "", "", null);
        case Head(Group group) -> {
          String number = messages.whole(group.findings().size());
          show(
              group.name(),
              number,
              group.explanation(),
              group.name() + ", " + number + ". " + group.explanation());
        }
        case One(Finding finding) ->
            show(finding.text(), "", finding.place(), finding.text() + ", " + finding.place());
      }
    }

    private Stream<Button> buttons(Banner banner) {
      return banner.actions().stream()
          .map(action -> {
            Button button = new Button(action.name());
            // Which one: the line is not read before its button.
            button.setAccessibleHelp(banner.about());
            button.setOnAction(_ -> onPerform.accept(banner, action));
            return button;
          });
    }

    private void show(String first, String number, String second, String spoken) {
      text.setText(first);
      count.setText(number);
      detail.setText(second);
      setAccessibleText(spoken);
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
