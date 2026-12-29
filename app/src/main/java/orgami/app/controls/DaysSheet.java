package orgami.app.controls;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.DateInput;
import orgami.app.model.DateInput.Rejected;
import orgami.app.model.DateInput.Typed;
import orgami.app.model.DateWords;
import orgami.engine.query.Days;

/**
 * Asks for the first and the last day of a period, typed as every date is. Enter shows the period,
 * Escape changes nothing.
 */
public final class DaysSheet extends VBox {
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

  private final Messages messages;
  private final LocalDate today;
  private final TextField first;
  private final TextField last;
  private final Label remark = new Label();
  private final Button show;
  private Consumer<Optional<Days>> answer;

  /**
   * @param shown the days to start from; one that is no limit is left empty
   * @param answer called once; with nothing if the period stays as it is
   */
  public DaysSheet(
      Messages messages, LocalDate today, Optional<Days> shown, Consumer<Optional<Days>> answer) {
    this.messages = messages;
    this.today = today;
    this.answer = answer;
    getStyleClass().addAll("sheet", "days-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label title = new Label(messages.text("period.sheet.title"));
    title.getStyleClass().add("sheet-title");
    first = field(shown.map(Days::first));
    last = field(shown.map(Days::last));
    GridPane fields = new GridPane();
    fields.getStyleClass().add("days-fields");
    fields.addRow(0, name("period.sheet.first", first), first);
    fields.addRow(1, name("period.sheet.last", last), last);
    remark.getStyleClass().add("days-remark");
    remark.setWrapText(true);
    show = new Button(messages.text("period.sheet.show"));
    show.getStyleClass().add("primary-button");
    show.setOnAction(_ -> accept());
    Button cancel = new Button(messages.text("period.sheet.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(show, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(title, fields, remark, actions);
    explain();
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(Optional.empty());
          } else if (event.getCode() == KeyCode.ENTER) {
            // With a modifier it is a shortcut of the window, pressed once too often.
            event.consume();
            if (!event.isShortcutDown() && cancel.isFocused()) {
              answer(Optional.empty());
            } else if (!event.isShortcutDown()) {
              accept();
            }
          }
        });
  }

  private TextField field(Optional<LocalDate> day) {
    TextField field = new SpokenField();
    field.setText(
        day.filter(some -> !some.equals(LocalDate.MIN) && !some.equals(LocalDate.MAX))
            .map(LocalDate::toString)
            .orElse(""));
    field.setPromptText(messages.text("period.sheet.example"));
    field.textProperty().addListener((_, _, _) -> explain());
    return field;
  }

  private Label name(String key, TextField field) {
    Label name = new Label(messages.text(key));
    name.setLabelFor(field);
    field.setAccessibleText(name.getText());
    return name;
  }

  @Override
  public void requestFocus() {
    first.requestFocus();
    first.selectAll();
  }

  private void accept() {
    days().ifPresent(days -> answer(Optional.of(days)));
  }

  /** Returns the days typed, if both are and they are in order. */
  private Optional<Days> days() {
    Optional<LocalDate> from = day(first);
    Optional<LocalDate> to = day(last);
    return from.isPresent() && to.isPresent() && !to.get().isBefore(from.get())
        ? Optional.of(new Days(from.get(), to.get()))
        : Optional.empty();
  }

  private Optional<LocalDate> day(TextField field) {
    return read(field) instanceof Typed(Optional<LocalDate> day, var times) && times.isEmpty()
        ? day
        : Optional.empty();
  }

  private DateInput.Reading read(TextField field) {
    return new DateInput(messages, today, today).read(field.getText());
  }

  /** Says under the fields what they stand for, or what is wrong with them. */
  private void explain() {
    Optional<Days> days = days();
    List<String> wrong =
        Stream.of(first, last).flatMap(field -> wrong(field).stream()).limit(1).toList();
    boolean both = day(first).isPresent() && day(last).isPresent();
    DateWords words = new DateWords(messages, today);
    remark.setText(
        days.map(some ->
                messages.text("period.range", words.full(some.first()), words.full(some.last())))
            .orElseGet(() ->
                !wrong.isEmpty()
                    ? wrong.getFirst()
                    : both ? messages.text("period.sheet.order") : ""));
    remark.pseudoClassStateChanged(INVALID, days.isEmpty());
    show.setDisable(days.isEmpty());
    last.setAccessibleHelp(remark.getText());
    first.setAccessibleHelp(remark.getText());
  }

  private Optional<String> wrong(TextField field) {
    return switch (read(field)) {
      case Rejected(DateInput.Problem problem, String word) ->
          Optional.of(messages.text(problem.key(), word));
      case Typed(_, var times) ->
          times.map(_ -> messages.text("period.sheet.no-time", field.getText().strip()));
    };
  }

  private void answer(Optional<Days> value) {
    Consumer<Optional<Days>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
