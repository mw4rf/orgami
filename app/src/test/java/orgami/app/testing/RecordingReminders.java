package orgami.app.testing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import orgami.app.session.Environment;
import orgami.app.session.ReminderState;
import orgami.app.session.ReminderState.Due;
import orgami.engine.reminders.ReminderId;

/** Follows which reminders are due, and stands in for the instant kept between two starts. */
public final class RecordingReminders implements Environment.LastSeen {
  private final List<String> calls = new CopyOnWriteArrayList<>();
  private final List<ReminderId> open = new CopyOnWriteArrayList<>();

  /** What the next start finds. */
  public volatile Optional<Instant> seen = Optional.empty();

  /** Those that wait, as the next start finds them. */
  public volatile List<Environment.Waiting> waiting = List.of();

  /** How often another instant was saved. */
  public volatile int saves;

  /** Takes a state that was published, and tells what differs, the earliest first. */
  public void accept(ReminderState state) {
    List<ReminderId> now = state.due().stream().map(due -> due.reminder().id()).toList();
    for (ReminderId id : List.copyOf(open)) {
      if (!now.contains(id)) {
        open.remove(id);
        calls.add("gone");
      }
    }
    for (Due due : state.due().reversed()) {
      if (!open.contains(due.reminder().id())) {
        open.add(due.reminder().id());
        calls.add((due.missed() ? "missed " : "due ") + due.reminder().entry().title());
      }
    }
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
  public Optional<Instant> read() {
    return seen;
  }

  @Override
  public void save(Optional<Instant> instant) {
    saves++;
    seen = instant;
  }

  @Override
  public List<Environment.Waiting> waiting() {
    return waiting;
  }

  @Override
  public void saveWaiting(List<Environment.Waiting> all) {
    waiting = all;
  }
}
