package orgami.app.testing;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import orgami.app.platform.SystemNotifications;
import orgami.app.work.Background;

/**
 * The notifications of the system for tests: no test ever shows a real one. It writes down how it
 * was used, and refuses the JavaFX Application Thread.
 */
public final class FakeNotifications implements SystemNotifications {
  /** What {@link #open} answers; {@code NOT_ASKED} becomes {@link #afterAsking} when it may ask. */
  public volatile State state = State.ALLOWED;

  /** What the user answers to the question of the system. */
  public volatile State afterAsking = State.ALLOWED;

  /** Whether posting fails, with a message that has a text it should not have. */
  public volatile boolean broken;

  /** What opening waits for, as with a system that takes its time. */
  public volatile CountDownLatch gate = new CountDownLatch(0);

  /** Names of the methods called, in order; {@code ask} when the user would have been asked. */
  public final List<String> calls = new CopyOnWriteArrayList<>();

  /** Every notification that was shown. */
  public final List<Note> notes = new CopyOnWriteArrayList<>();

  /** Those that are still there. */
  public final List<Note> there = new CopyOnWriteArrayList<>();

  /** Told of each call before it is made: what is on disk then is what a death there leaves. */
  public volatile Consumer<String> before = _ -> {};

  private volatile Consumer<String> onClick = _ -> {};
  private volatile Runnable onChange = () -> {};

  /** Clicks on a notification, on a thread of its own as the system does, and waits for it. */
  public void click(Note note) {
    Thread clicking = Thread.ofPlatform().start(() -> onClick.accept(note.key()));
    try {
      clicking.join();
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Tells that something has changed. */
  public void change() {
    Thread.ofPlatform().start(onChange);
  }

  /** The titles of those that were shown. */
  public List<String> titles() {
    return new ArrayList<>(notes).stream().map(Note::title).toList();
  }

  private void called(String call) {
    Background.requireBackground();
    before.accept(call);
    calls.add(call);
  }

  @Override
  public State open(boolean mayAsk) {
    called("open");
    try {
      gate.await();
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
    if (state == State.NOT_ASKED && mayAsk) {
      calls.add("ask");
      state = afterAsking;
    }
    return state;
  }

  @Override
  public void post(Note note) {
    called("post");
    if (broken) {
      throw new IllegalStateException("cannot show " + note.title());
    }
    notes.add(note);
    there.add(note);
  }

  @Override
  public void remove(String key) {
    called("remove");
    there.removeIf(note -> note.key().equals(key));
  }

  @Override
  public void setOnClick(Consumer<String> action) {
    onClick = action;
  }

  @Override
  public void setOnChange(Runnable action) {
    onChange = action;
  }

  @Override
  public void close() {
    called("close");
    there.clear();
  }
}
