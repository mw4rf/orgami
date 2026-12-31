package orgami.app.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCombination;

/**
 * One command of the registry, with what a menu, a button and the palette need of it. It is
 * disabled until {@link Commands#on} gives it an action. Used on the JavaFX Application Thread.
 */
public final class Command {
  private final CommandId id;
  private final ReadOnlyStringWrapper title;
  private final Optional<KeyCombination> shortcut;
  private final BooleanProperty disabled = new SimpleBooleanProperty(true);
  private final BooleanProperty present = new SimpleBooleanProperty();
  private final BooleanProperty checked = new SimpleBooleanProperty();
  private Runnable action = () -> {};
  private Supplier<String> reason;
  private ObservableBooleanValue available = new SimpleBooleanProperty();
  private final List<Refusal> refusals = new ArrayList<>();

  /** A condition that disables the command, and what the user is told of it. */
  private record Refusal(ObservableBooleanValue condition, Supplier<String> reason) {}

  /**
   * @param reason why it is disabled as long as it has no action
   */
  Command(CommandId id, String title, Optional<KeyCombination> shortcut, String reason) {
    this.id = id;
    this.title = new ReadOnlyStringWrapper(this, "title", title);
    this.shortcut = shortcut;
    this.reason = () -> reason;
    present.set(!id.isOptional());
  }

  public CommandId id() {
    return id;
  }

  /** Returns the name shown to the user. */
  public String title() {
    return title.get();
  }

  /** The name shown to the user; that of undo and redo says what they are about. */
  public ReadOnlyStringProperty titleProperty() {
    return title.getReadOnlyProperty();
  }

  public Optional<KeyCombination> shortcut() {
    return shortcut;
  }

  /** Returns the title, and the shortcut if there is one, for a tooltip. */
  public String description() {
    return shortcut.map(keys -> title() + "  " + keys.getDisplayText()).orElse(title());
  }

  public ObservableBooleanValue disabled() {
    return disabled;
  }

  /** Whether the user is offered the command at all; see {@link CommandId#isOptional}. */
  public ObservableBooleanValue present() {
    return present;
  }

  /** Whether what the command turns on and off is on; see {@link CommandId#isSwitch}. */
  public ObservableBooleanValue checked() {
    return checked;
  }

  /** Returns why the command is disabled, if it is and if that is known. */
  public Optional<String> disabledReason() {
    return refusals.stream()
        .filter(refusal -> refusal.condition().get())
        .findFirst()
        .map(refusal -> refusal.reason().get())
        .or(() -> Optional.of(reason.get()))
        .filter(text -> disabled.get() && !text.isEmpty());
  }

  /** Runs the command, unless it is disabled or absent. */
  public void run() {
    if (present.get() && !disabled.get()) {
      action.run();
    }
  }

  void rename(String name) {
    title.set(name);
  }

  void checkedWhile(ObservableBooleanValue condition) {
    checked.bind(condition);
  }

  void presentWhile(ObservableBooleanValue condition) {
    present.bind(condition);
  }

  void on(Runnable action, ObservableBooleanValue available, String reason) {
    this.action = action;
    this.reason = () -> reason;
    this.available = available;
    followConditions();
  }

  void on(Runnable action, ObservableValue<Optional<String>> obstacle) {
    this.action = action;
    this.reason = () -> obstacle.getValue().orElse("");
    this.available = Bindings.createBooleanBinding(() -> obstacle.getValue().isEmpty(), obstacle);
    followConditions();
  }

  /**
   * Disables the command while a condition holds, whatever else it needs. Of several conditions
   * that hold, the first one that was given is told.
   */
  void refuseWhile(ObservableBooleanValue condition, Supplier<String> why) {
    refusals.add(new Refusal(condition, why));
    followConditions();
  }

  private void followConditions() {
    disabled.unbind();
    BooleanBinding obstructed = Bindings.not(available);
    for (Refusal refusal : refusals) {
      obstructed = obstructed.or(refusal.condition());
    }
    disabled.bind(obstructed);
  }
}
