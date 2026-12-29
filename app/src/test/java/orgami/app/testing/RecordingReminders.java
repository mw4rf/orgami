package orgami.app.testing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import orgami.app.platform.ReminderNotifier;
import orgami.app.session.Environment;
import orgami.engine.reminders.Reminder;
import orgami.engine.reminders.ReminderId;

/** Stands in for the notifications and for the instant kept between two starts. */
public final class RecordingReminders implements ReminderNotifier, Environment.LastSeen {
  private final List<String> calls = new CopyOnWriteArrayList<>();
  private final List<ReminderId> open = new CopyOnWriteArrayList<>();

  /** What the next start finds. */
  public volatile Optional<Instant> seen = Optional.empty();

  /** Whether the instant was ever read or saved. */
  public volatile boolean used;

  public Environment.Reminding services() {
    return new Environment.Reminding(this, this);
  }

  /** Returns what was told since the last time, such as {@code due a} or {@code gone 1}. */
  public List<String> calls() {
    List<String> all = new ArrayList<>(calls);
    calls.clear();
    return all;
  }

  /** How many reminders the user would see now. */
  public int open() {
    return open.size();
  }

  @Override
  public void due(Reminder reminder, boolean missed) {
    open.add(reminder.id());
    calls.add((missed ? "missed " : "due ") + reminder.entry().title());
  }

  @Override
  public void gone(ReminderId reminder) {
    if (!open.remove(reminder)) {
      throw new AssertionError("was not told, or is gone already");
    }
    calls.add("gone");
  }

  @Override
  public Optional<Instant> read() {
    used = true;
    return seen;
  }

  @Override
  public void save(Optional<Instant> instant) {
    used = true;
    seen = instant;
  }
}
