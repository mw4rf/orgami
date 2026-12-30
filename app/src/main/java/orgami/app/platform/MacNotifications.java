package orgami.app.platform;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Consumer;

/** The notifications of macOS: what is asked of {@link UserNotifications}, and when. */
final class MacNotifications implements SystemNotifications {
  /** The identifier of the click on a notification itself, {@code UNNotificationDefault…}. */
  static final String CLICK = "com.apple.UNNotificationDefaultActionIdentifier";

  /** How long the user may think before the thread is free again. */
  private static final Duration LONGEST_QUESTION = Duration.ofMinutes(2);

  private final UserNotifications system;

  private volatile Consumer<String> onClick = _ -> {};
  private volatile boolean open;

  /**
   * Whether the system has answered a question without keeping the answer: it does not allow it.
   */
  private boolean declined;

  MacNotifications(UserNotifications system) {
    this.system = system;
  }

  @Override
  public State open(boolean mayAsk) {
    if (!isPackaged(system.bundlePath(), system.bundleIdentifier())) {
      return State.NOT_PACKAGED;
    }
    State state = state(system.status());
    if (state == State.NOT_ASKED && mayAsk) {
      declined = system.ask(LONGEST_QUESTION);
      state = state(system.status());
    }
    if (state == State.NOT_ASKED && declined) {
      return State.REFUSED;
    }
    if (state == State.ALLOWED && !open) {
      // Before the calls: what they leave behind if they fail halfway is for close().
      open = true;
      system.watch(this::answered);
      // Those of a start that did not end in order: nobody knows their keys any more.
      system.removeAll();
    }
    return state;
  }

  private void answered(String action, String key) {
    if (open && action.equals(CLICK)) {
      onClick.accept(key);
    }
  }

  @Override
  public void post(Note note) {
    if (!system.post(note)) {
      throw new IllegalStateException("the system did not take a notification");
    }
  }

  @Override
  public void remove(String key) {
    if (open) {
      system.remove(key);
    }
  }

  @Override
  public void setOnClick(Consumer<String> action) {
    onClick = action;
  }

  /** The system tells nothing: it is asked again before each notification. */
  @Override
  public void setOnChange(Runnable action) {}

  @Override
  public void close() {
    if (!open) {
      return;
    }
    open = false;
    try {
      system.removeAll();
    } finally {
      system.close();
    }
  }

  // --- Without the system ----------------------------------------------------

  /**
   * Whether the notifications may be called at all: outside a bundle the first call ends the
   * process. The identifier alone does not tell, as that of the {@code java} command has one.
   */
  static boolean isPackaged(Optional<String> path, Optional<String> identifier) {
    return path.filter(text -> text.endsWith(".app")).isPresent()
        && identifier.filter(text -> !text.isBlank()).isPresent();
  }

  /** What a {@code UNAuthorizationStatus} means here; one that is not known allows nothing. */
  static State state(long status) {
    return switch (Math.clamp(status, -1, 4)) {
      case 0 -> State.NOT_ASKED;
      // Authorized, and provisional: shown without a sound.
      case 2, 3 -> State.ALLOWED;
      default -> State.REFUSED;
    };
  }
}
