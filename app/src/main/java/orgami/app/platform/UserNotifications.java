package orgami.app.platform;

import java.time.Duration;
import java.util.Optional;
import java.util.function.BiConsumer;
import orgami.app.platform.SystemNotifications.Note;

/**
 * What {@link MacNotifications} needs of macOS, call by call, so that what it decides is tested
 * without the system. Any method may fail with any exception or error, none of which has a text of
 * a notification. All are for the thread of the notifications.
 */
interface UserNotifications {
  /** Returns the path of the bundle of the application. Asks the notifications nothing. */
  Optional<String> bundlePath();

  /** Returns its identifier. Asks the notifications nothing. */
  Optional<String> bundleIdentifier();

  /** Returns the {@code UNAuthorizationStatus}. Asks the user nothing. */
  long status();

  /**
   * Has the system ask the user, and waits for the answer for a while.
   *
   * @return whether there was an answer
   */
  boolean ask(Duration limit);

  /**
   * Tells, on another thread, of each answer to a notification, with the identifier of the action
   * and the key.
   */
  void watch(BiConsumer<String, String> answered);

  /** Shows a notification, and returns whether the system has taken it. */
  boolean post(Note note);

  void remove(String key);

  /** Takes all those of the application away, also those of another start. */
  void removeAll();

  /** Ends {@link #watch}. */
  void close();
}
