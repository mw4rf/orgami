package orgami.app.platform;

import java.util.function.Consumer;

/** The notifications of the tray, beside the icon that is there (DEC-041). */
final class TrayNotifications implements SystemNotifications {
  private final TrayPresence tray;
  private volatile Consumer<String> onClick = _ -> {};
  private volatile boolean closed;

  TrayNotifications(TrayPresence tray) {
    this.tray = tray;
  }

  /** Nothing is called of the toolkit here: without the icon, it may not even be loaded. */
  @Override
  public State open(boolean mayAsk) {
    closed = false;
    return tray.hasIcon() ? State.ALLOWED : State.NO_ICON;
  }

  @Override
  public void post(Note note) {
    tray.tell(
        note.title(),
        note.body(),
        () -> {
          if (!closed) {
            onClick.accept(note.key());
          }
        });
  }

  /** The tray cannot take one away: it goes by itself. */
  @Override
  public void remove(String key) {}

  @Override
  public void setOnClick(Consumer<String> action) {
    onClick = action;
  }

  @Override
  public void setOnChange(Runnable action) {
    tray.setOnIcon(action);
  }

  @Override
  public void close() {
    closed = true;
  }
}
