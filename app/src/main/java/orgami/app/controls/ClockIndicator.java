package orgami.app.controls;

import java.lang.ref.WeakReference;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockState;
import orgami.app.model.ClockWords;
import orgami.engine.clock.RunningClock;
import orgami.engine.report.DurationStyle;

/**
 * The clock that runs: the title of its entry, which a click goes to, the time since its start, and
 * what stops it. What is wrong with the clocks is said in words, without any duration. It takes no
 * place if no clock runs.
 *
 * <p>The time changes with the minute, at once and without animation; nothing is scheduled as long
 * as no clock runs.
 */
public final class ClockIndicator extends HBox {
  /** What is left of the title in a narrow window, in the size of the text. */
  private static final double NARROW_TITLE = 4;

  private final Messages messages;
  private final Supplier<LocalDateTime> now;
  private final Supplier<DurationStyle> style;
  private final Consumer<RunningClock> goTo;
  private final Region mark = new Region();
  private final Hyperlink title = new Hyperlink();
  private final Label time = new Label();
  private final Button stop;
  private final ReadOnlyObjectWrapper<ClockState> state =
      new ReadOnlyObjectWrapper<>(this, "state", new ClockState.None());

  private List<RunningClock> clocks = List.of();

  /** Counts what was shown: the minute of an earlier one is not waited for any more. */
  private int shown;

  /**
   * @param now gives the time that changes record
   * @param style gives how a duration is shown
   * @param goTo shows the entry of a clock
   * @param stopping stops the clock that runs
   */
  public ClockIndicator(
      Messages messages,
      Supplier<LocalDateTime> now,
      Supplier<DurationStyle> style,
      Consumer<RunningClock> goTo,
      Consumer<RunningClock> stopping) {
    this.messages = messages;
    this.now = now;
    this.style = style;
    this.goTo = goTo;
    getStyleClass().add("clock-indicator");
    mark.getStyleClass().add("clock-mark");
    title.setMnemonicParsing(false);
    title.setMinWidth(0);
    title.setOnAction(_ -> {
      title.setVisited(false);
      go();
    });
    time.getStyleClass().add("clock-time");
    time.setMinWidth(Region.USE_PREF_SIZE);
    stop = new Button(messages.text("command.clock-out"));
    stop.getStyleClass().add("quiet-button");
    stop.setMinWidth(Region.USE_PREF_SIZE);
    stop.setOnAction(_ -> {
      if (state.get() instanceof ClockState.Running(RunningClock clock, _)) {
        stopping.accept(clock);
      }
    });
    getChildren().addAll(mark, title, time, stop);
    show(List.of());
  }

  /** What is said of the clocks; it follows them and the time. */
  public ReadOnlyObjectProperty<ClockState> stateProperty() {
    return state.getReadOnlyProperty();
  }

  /** The button that stops the clock. */
  public Button stop() {
    return stop;
  }

  /** Uses the shorter words of a narrow window. */
  public void setNarrow(boolean narrow) {
    stop.setText(messages.text(narrow ? "clock.indicator.stop.short" : "command.clock-out"));
    title.setMinWidth(narrow ? NARROW_TITLE * title.getFont().getSize() : 0);
  }

  /**
   * @param running all the clocks that run
   */
  public void show(List<RunningClock> running) {
    clocks = List.copyOf(running);
    refresh();
  }

  /** Says again for how long the clock runs. */
  public void refresh() {
    shown++;
    LocalDateTime at = now.get();
    ClockState next = ClockState.of(clocks, at);
    state.set(next);
    boolean running = next instanceof ClockState.Running;
    boolean wrong = next instanceof ClockState.Future || next instanceof ClockState.Several;
    present(this, running || wrong);
    present(time, running);
    present(stop, running);
    pseudoClassStateChanged(PseudoClass.getPseudoClass("wrong"), wrong);
    switch (next) {
      case ClockState.None _ -> title.setText("");
      case ClockState.Running(RunningClock clock, long minutes) -> {
        title.setText(name(clock));
        time.setText(ClockWords.duration(messages, style.get(), minutes));
        title.setAccessibleText(
            messages.text(
                "clock.indicator.name", name(clock), ClockWords.spoken(messages, minutes)));
        stop.setAccessibleText(messages.text("clock.indicator.stop", name(clock)));
      }
      case ClockState.Future(RunningClock clock) ->
          problem(
              messages.text(
                  "clock.indicator.future",
                  name(clock),
                  new ClockWords(messages, at.toLocalDate()).when(clock.start())));
      case ClockState.Several(List<RunningClock> several) ->
          problem(messages.count("clock.indicator.several", several.size()));
    }
    if (!clocks.isEmpty()) {
      waitForNextMinute(new WeakReference<>(this), shown, at);
    }
  }

  private void problem(String text) {
    title.setText(text);
    title.setAccessibleText(text);
  }

  private String name(RunningClock clock) {
    String text = clock.entry().title();
    return text.isBlank() ? messages.text("clock.untitled") : text;
  }

  private static void present(Region node, boolean there) {
    node.setVisible(there);
    node.setManaged(there);
  }

  /** Not with an animation, which would keep the pulses of JavaFX going. */
  private static void waitForNextMinute(
      WeakReference<ClockIndicator> indicator, int shown, LocalDateTime at) {
    CompletableFuture.delayedExecutor(
            60_000 - 1000L * at.getSecond() - at.getNano() / 1_000_000,
            TimeUnit.MILLISECONDS,
            Platform::runLater)
        .execute(() -> {
          ClockIndicator known = indicator.get();
          if (known != null && known.shown == shown) {
            known.refresh();
          }
        });
  }

  private void go() {
    if (clocks.size() == 1) {
      goTo.accept(clocks.getFirst());
    } else if (!clocks.isEmpty()) {
      ChoiceButton.menu(
              clocks.stream()
                  .map(clock ->
                      new ChoiceButton.Choice(name(clock), false, () -> goTo.accept(clock)))
                  .toList())
          .show(title, Side.TOP, 0, 0);
    }
  }
}
