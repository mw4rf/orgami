package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminders;
import orgami.app.work.Background;

/**
 * All the reminders of one source, kept in memory and read in the background. Used on the JavaFX
 * Application Thread.
 */
final class ReminderReading {
  private final Background.Slot slot;
  private final SystemReminders source;
  private final Consumer<Boolean> onRead;
  private final Consumer<Throwable> onFailure;

  /** From which day on those that are done are on their way, or were read; null for no reading. */
  private LocalDate wanted;

  private boolean known;
  private List<SystemReminder> reminders = List.of();

  /**
   * @param onRead told whether anything is different
   */
  ReminderReading(
      Background background,
      SystemReminders source,
      Consumer<Boolean> onRead,
      Consumer<Throwable> onFailure) {
    this.slot = background.slot();
    this.source = source;
    this.onRead = onRead;
    this.onFailure = onFailure;
  }

  /** Returns those that are known. */
  List<SystemReminder> all() {
    return reminders;
  }

  /** Reads them, unless those that are done since a day are known or on their way. */
  void need(LocalDate doneSince) {
    if (wanted == null || doneSince.isBefore(wanted)) {
      read(doneSince);
    }
  }

  /** Reads them, whatever is known. */
  void read(LocalDate doneSince) {
    wanted = doneSince;
    slot.submit(
        () -> List.copyOf(source.reminders(doneSince)),
        found -> {
          boolean same = known && found.equals(reminders);
          known = true;
          reminders = found;
          onRead.accept(!same);
        },
        onFailure);
  }

  void cancel() {
    slot.cancel();
  }

  void forget() {
    slot.cancel();
    wanted = null;
    known = false;
    reminders = List.of();
  }
}
