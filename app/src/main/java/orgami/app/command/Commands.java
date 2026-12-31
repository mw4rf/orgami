package orgami.app.command;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCombination;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;

/**
 * The registry of commands: one for each {@link CommandId}, whether it is implemented or not. The
 * menu bar, the buttons of the header and the command palette all show what is here, and nothing
 * else declares a shortcut of the application.
 */
public final class Commands {
  /** An entry of {@code [shortcuts]} that does not apply. */
  public record ShortcutProblem(String action, Kind kind) {
    /** What is wrong with it. */
    public enum Kind {
      UNKNOWN_ACTION,
      INVALID_SHORTCUT,
      /** Another action of the preferences has the same shortcut and keeps it. */
      CONFLICT
    }
  }

  private final Map<CommandId, Command> commands = new EnumMap<>(CommandId.class);
  private final List<ShortcutProblem> problems = new ArrayList<>();

  /**
   * Makes the registry, with every command disabled.
   *
   * @param shortcuts those of the preferences by name of action; an empty text removes the shortcut
   *     of an action. A default shortcut that the preferences give to another action is lost.
   */
  public Commands(Messages messages, Map<String, String> shortcuts) {
    this(messages, shortcuts, OperatingSystem.current());
  }

  /** Makes the registry as it is on a system. */
  public Commands(Messages messages, Map<String, String> shortcuts, OperatingSystem system) {
    Map<CommandId, Optional<KeyCombination>> chosen = new EnumMap<>(CommandId.class);
    Map<KeyCombination, CommandId> taken = new HashMap<>();
    shortcuts.forEach((action, text) -> {
      Optional<CommandId> id = CommandId.of(action);
      Optional<KeyCombination> keys = Shortcuts.parse(text, system);
      if (id.isEmpty()) {
        problems.add(new ShortcutProblem(action, ShortcutProblem.Kind.UNKNOWN_ACTION));
      } else if (text.isEmpty()) {
        chosen.put(id.get(), Optional.empty());
      } else if (keys.isEmpty()) {
        problems.add(new ShortcutProblem(action, ShortcutProblem.Kind.INVALID_SHORTCUT));
      } else if (taken.putIfAbsent(keys.get(), id.get()) != null) {
        problems.add(new ShortcutProblem(action, ShortcutProblem.Kind.CONFLICT));
      } else {
        chosen.put(id.get(), keys);
      }
    });
    for (CommandId id : CommandId.values()) {
      Optional<KeyCombination> keys =
          chosen.containsKey(id)
              ? chosen.get(id)
              : Shortcuts.parse(id.defaultShortcut(system), system)
                  .filter(key -> !taken.containsKey(key));
      commands.put(
          id,
          new Command(
              id,
              messages.text(id.messageKey(system)),
              keys,
              messages.text("palette.reason.missing")));
    }
  }

  /** Returns every command, in the order of {@link CommandId}. */
  public Collection<Command> all() {
    return Collections.unmodifiableCollection(commands.values());
  }

  public Command get(CommandId id) {
    return commands.get(id);
  }

  /** Implements a command. */
  public void on(CommandId id, Runnable action) {
    on(id, action, new SimpleBooleanProperty(true));
  }

  /** Implements a command that is enabled while a condition holds. */
  public void on(CommandId id, Runnable action, ObservableBooleanValue available) {
    on(id, action, available, "");
  }

  /**
   * Implements a command that is enabled while a condition holds.
   *
   * @param reason tells the user what the condition is; may be empty
   */
  public void on(CommandId id, Runnable action, ObservableBooleanValue available, String reason) {
    commands.get(id).on(action, available, reason);
  }

  /**
   * Implements a command that several things can stand in the way of.
   *
   * @param obstacle tells the user which one does; nothing while the command is enabled
   */
  public void on(CommandId id, Runnable action, ObservableValue<Optional<String>> obstacle) {
    commands.get(id).on(action, obstacle);
  }

  /**
   * Disables a command while a condition holds, beside what {@link #on} asks for and what was
   * refused before.
   *
   * @param reason tells the user what the condition is, before any other reason; of several
   *     refusals the first one that holds is told
   */
  public void refuseWhile(CommandId id, ObservableBooleanValue condition, String reason) {
    refuseWhile(id, condition, () -> reason);
  }

  /**
   * Does the same with words that are not always the same.
   *
   * @param reason is asked whenever the user is told
   */
  public void refuseWhile(CommandId id, ObservableBooleanValue condition, Supplier<String> reason) {
    commands.get(id).refuseWhile(condition, reason);
  }

  /**
   * Offers an optional command while a condition holds, and never otherwise.
   *
   * @throws IllegalArgumentException if the command is always there
   */
  public void presentWhile(CommandId id, ObservableBooleanValue condition) {
    if (!id.isOptional()) {
      throw new IllegalArgumentException(id.action());
    }
    commands.get(id).presentWhile(condition);
  }

  /**
   * Marks a command that turns something on and off as long as it is on.
   *
   * @throws IllegalArgumentException if the command turns nothing on
   */
  public void checkedWhile(CommandId id, ObservableBooleanValue condition) {
    if (!id.isSwitch()) {
      throw new IllegalArgumentException(id.action());
    }
    commands.get(id).checkedWhile(condition);
  }

  /** Changes the name that menus show for a command. */
  public void rename(CommandId id, String title) {
    commands.get(id).rename(title);
  }

  /** Returns the shortcuts of the preferences that do not apply. */
  public List<ShortcutProblem> problems() {
    return List.copyOf(problems);
  }
}
