package orgami.app.command;

import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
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
  private Runnable action = () -> {};

  Command(CommandId id, String title, Optional<KeyCombination> shortcut) {
    this.id = id;
    this.title = new ReadOnlyStringWrapper(this, "title", title);
    this.shortcut = shortcut;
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

  /** Runs the command, unless it is disabled. */
  public void run() {
    if (!disabled.get()) {
      action.run();
    }
  }

  void rename(String name) {
    title.set(name);
  }

  void on(Runnable action, ObservableBooleanValue available) {
    this.action = action;
    disabled.unbind();
    disabled.bind(Bindings.not(available));
  }
}
