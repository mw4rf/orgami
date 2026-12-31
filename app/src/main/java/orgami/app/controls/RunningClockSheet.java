package orgami.app.controls;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.css.PseudoClass;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockEnd;
import orgami.app.model.ClockWords;
import orgami.engine.clock.RunningClock;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.ClockOut;
import orgami.engine.operations.NoteInput;
import orgami.engine.report.DurationStyle;

/**
 * Asks what becomes of the clock that runs when another one is to start: it stops now or at an
 * earlier time, or its line goes away. Escape starts nothing.
 */
public final class RunningClockSheet extends VBox {
  private final Messages messages;
  private final RunningClock clock;
  private final Supplier<LocalDateTime> now;
  private final DurationStyle style;
  private final Button stop;
  private final Button discard;
  private final TextField time = new SpokenField();
  private final Button stopThen;
  private final Label remark = new Label();
  private final boolean future;
  private Consumer<Optional<ClockIn.Answer>> answer;

  /**
   * @param now gives the time of the change, without time zone
   * @param style how a duration is shown
   * @param answer called once; with nothing if no clock is to start
   */
  public RunningClockSheet(
      Messages messages,
      RunningClock clock,
      Supplier<LocalDateTime> now,
      DurationStyle style,
      Consumer<Optional<ClockIn.Answer>> answer) {
    this.messages = messages;
    this.clock = clock;
    this.now = now;
    this.style = style;
    this.answer = answer;
    LocalDateTime shown = now.get();
    ClockWords words = new ClockWords(messages, shown.toLocalDate());
    future = clock.start().isAfter(shown);
    getStyleClass().addAll("sheet", "running-clock-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    String title = messages.text("clock.running.title");
    String since =
        future
            ? messages.text("clock.running.future", words.when(clock.start()))
            : messages.text(
                "clock.running.since",
                words.when(clock.start()),
                ClockWords.duration(
                    messages, style, Duration.between(clock.start(), shown).toMinutes()));
    stop = new Button(messages.text("clock.running.stop"));
    stop.getStyleClass().add("primary-button");
    stop.setAccessibleHelp(title + " " + clock.entry().title() + ". " + since);
    stop.setOnAction(_ -> answer(Optional.of(new ClockIn.Answer.Close())));
    discard = new Button(messages.text("clock.running.discard"));
    discard.setAccessibleHelp(messages.text("clock.running.discard.help"));
    discard.setOnAction(_ -> answer(Optional.of(new ClockIn.Answer.Cancel())));
    Button nothing = new Button(messages.text("clock.running.nothing"));
    nothing.setOnAction(_ -> answer(Optional.empty()));

    Label name = new Label(messages.text("clock.running.earlier"));
    name.setLabelFor(time);
    time.setAccessibleText(messages.text("clock.running.earlier"));
    time.setPromptText(messages.text("clock.running.example"));
    time.setPrefColumnCount(11);
    time.setOnAction(_ -> stopThen());
    time.textProperty().addListener((_, _, _) -> explain());
    stopThen = new Button(messages.text("clock.running.stop-then"));
    stopThen.setOnAction(_ -> stopThen());
    FlowPane earlier = new FlowPane(name, time, stopThen);
    earlier.getStyleClass().add("earlier-stop");
    remark.getStyleClass().add("clock-remark");
    remark.setWrapText(true);
    FlowPane actions = new FlowPane(stop, discard, nothing);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(title, "sheet-title"),
            label(clock.entry().title(), "sheet-question"),
            label(since, "sheet-text"),
            label(messages.text("clock.running.question"), "sheet-text"));
    if (future) {
      // It cannot stop before it starts: its line can only go away.
      actions.getChildren().remove(stop);
    } else {
      getChildren().addAll(earlier, remark);
    }
    getChildren().add(actions);
    explain();
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(Optional.empty());
          } else if (event.getCode() == KeyCode.ENTER
              && !(event.getTarget() instanceof TextField)) {
            // With a modifier it is a shortcut of the window, pressed once too often.
            event.consume();
            if (!event.isShortcutDown() && event.getTarget() instanceof Button pressed) {
              pressed.fire();
            }
          }
        });
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    return label;
  }

  @Override
  public void requestFocus() {
    (future ? discard : stop).requestFocus();
  }

  private void stopThen() {
    if (read() instanceof ClockEnd.At(LocalDateTime end)) {
      answer(
          Optional.of(
              new ClockIn.Answer.Close(new ClockOut(Optional.of(end), new NoteInput.Unasked()))));
    }
  }

  private ClockEnd read() {
    return ClockEnd.read(time.getText(), clock.start(), now.get());
  }

  /** Says under the field what its text stands for. */
  private void explain() {
    ClockEnd end = read();
    LocalDateTime shown = now.get();
    ClockWords words = new ClockWords(messages, shown.toLocalDate());
    boolean typed = !time.getText().isBlank();
    stopThen.setDisable(!(end instanceof ClockEnd.At));
    remark.pseudoClassStateChanged(
        PseudoClass.getPseudoClass("invalid"), typed && !(end instanceof ClockEnd.At));
    remark.setText(
        !typed
            ? ""
            : switch (end) {
              case ClockEnd.At(LocalDateTime stopped) ->
                  messages.text(
                      "clock.running.stops",
                      words.when(stopped),
                      ClockWords.duration(
                          messages, style, Duration.between(clock.start(), stopped).toMinutes()));
              case ClockEnd.Unreadable _ -> messages.text("clock.running.unreadable");
              case ClockEnd.Outside _ ->
                  messages.text("clock.running.outside", words.when(clock.start()));
            });
    time.setAccessibleHelp(remark.getText());
  }

  private void answer(Optional<ClockIn.Answer> value) {
    Consumer<Optional<ClockIn.Answer>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
