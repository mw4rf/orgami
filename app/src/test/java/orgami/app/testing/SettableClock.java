package orgami.app.testing;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** A clock that stands still until a test sets it, forward or back. For any thread. */
public final class SettableClock extends Clock {
  private final ZoneId zone;
  private volatile Instant now;

  /** Makes a clock that shows a local time such as {@code 2026-12-02T09:30}. */
  public SettableClock(String local, ZoneId zone) {
    this.zone = zone;
    set(local);
  }

  /** Sets a local time; of one that exists twice, the first. */
  public void set(String local) {
    now = LocalDateTime.parse(local).atZone(zone).toInstant();
  }

  /** Sets an instant. */
  public void set(Instant instant) {
    now = instant;
  }

  @Override
  public Instant instant() {
    return now;
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(ZoneId other) {
    throw new UnsupportedOperationException();
  }
}
