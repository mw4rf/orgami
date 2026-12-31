package orgami.app.platform;

import java.util.Optional;
import java.util.function.Consumer;
import orgami.app.platform.SystemPresence.Place;

/**
 * The notifications of the system, for reminders (DEC-033, DEC-041).
 *
 * <p><b>Threads.</b> All but {@link #setOnClick} and {@link #setOnChange}, which are called once
 * and first, may take their time, {@link #open} even until the user has answered a question of the
 * system: they are called one after the other on a thread that is made for them, never on the
 * JavaFX Application Thread.
 *
 * <p><b>Permission.</b> The system may only ask the user during {@code open(true)}.
 *
 * <p><b>Texts.</b> A note may have the title of an entry. It goes to the system and nowhere else:
 * not into a log nor a message of an exception.
 */
public interface SystemNotifications {
  /** Whether notifications can be shown. */
  enum State {
    /** They are not wanted, or there is no answer yet. Never the answer of {@link #open}. */
    OFF,
    /** The user was never asked. */
    NOT_ASKED,
    /** {@link SystemNotifications#post} can be called. */
    ALLOWED,
    /** The user or the system does not allow it. */
    REFUSED,
    /** The application is not packaged, which the system asks for. */
    NOT_PACKAGED,
    /** They need the icon in the tray, which is not there. */
    NO_ICON,
    /** Something went wrong. */
    FAILED,
    /**
     * They ended the application the last time and are left alone ({@link NativeTrials}). Never the
     * answer of {@link #open}.
     */
    ENDED_THE_APPLICATION
  }

  /**
   * A notification.
   *
   * @param key tells it from the others, and says nothing of its entry
   * @param sound whether it may make a sound, where a notification has a say in that
   */
  record Note(String key, String title, String body, boolean sound) {
    /** Describes the key only. */
    @Override
    public String toString() {
      return "Note[" + key + "]";
    }
  }

  /** Returns those of this system, which go with its presence; nothing is called of it yet. */
  static Optional<SystemNotifications> of(SystemPresence presence) {
    if (presence instanceof TrayPresence tray) {
      return Optional.of(new TrayNotifications(tray));
    }
    return presence.place() == Place.MENU_BAR
        ? Optional.of(new MacNotifications(new MacUserNotifications()))
        : Optional.empty();
  }

  /**
   * Gets ready, and says whether notifications can be shown. It is called again to ask for the
   * state: what is open already stays so.
   *
   * @param mayAsk whether the system may ask the user for the permission now, if it never did
   */
  State open(boolean mayAsk);

  /** Shows a notification at once. Only after {@link #open} has answered {@link State#ALLOWED}. */
  void post(Note note);

  /** Takes a notification away, as far as the system can. */
  void remove(String key);

  /** Sets what is told, on any thread, of the key of a notification that the user has clicked. */
  void setOnClick(Consumer<String> action);

  /** Sets what is told, on any thread, when {@link #open} may give another answer. */
  void setOnChange(Runnable action);

  /** Takes every notification away and lets go. {@link #open} may be called again later. */
  void close();
}
