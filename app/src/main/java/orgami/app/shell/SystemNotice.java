package orgami.app.shell;

import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.platform.SystemCalendar.State;

/** Says whether the events, or the reminders, of the system can be had, and what can be done. */
final class SystemNotice implements SourceNotice {
  private final MainWindow window;
  private final Messages messages;
  private final Banner.Subject.Kind kind;
  private final String prefix;
  private final ObservableBooleanValue others;
  private final ReadOnlyStringWrapper words = new ReadOnlyStringWrapper(this, "words", "");

  private State told = State.OFF;
  private Runnable ask = () -> {};

  /**
   * @param prefix that of its words
   * @param others whether the user has other calendars that need no system: then it is no news that
   *     this system has none
   */
  SystemNotice(
      MainWindow window,
      Messages messages,
      Banner.Subject.Kind kind,
      String prefix,
      ObservableBooleanValue others) {
    this.window = window;
    this.messages = messages;
    this.kind = kind;
    this.prefix = prefix;
    this.others = others;
    others.addListener((_, _, _) -> {
      if (told == State.NOT_AVAILABLE) {
        show();
      }
    });
  }

  @Override
  public void tell(State state, Runnable ask) {
    if (state == told) {
      return;
    }
    told = state;
    this.ask = ask;
    show();
  }

  @Override
  public ReadOnlyStringProperty words() {
    return words.getReadOnlyProperty();
  }

  private void show() {
    window.banners().clear(kind);
    if (told == State.OFF || told == State.NOT_AVAILABLE && others.get()) {
      words.set("");
      return;
    }
    if (told == State.ALLOWED) {
      words.set(messages.text(prefix + ".allowed"));
      return;
    }
    String title = messages.text(key() + ".title");
    String text = messages.text(key() + ".text");
    words.set(title + ". " + text);
    window
        .banners()
        .show(new Banner(Banner.Tone.WARNING, Banner.Subject.of(kind), title, text, actions()));
  }

  private List<Banner.Action> actions() {
    return switch (told) {
      case NOT_ASKED -> List.of(new Banner.Action(messages.text("calendar.system.ask"), ask));
      case ENDED_THE_APPLICATION ->
          List.of(new Banner.Action(messages.text("presence.try-again"), ask));
      default -> List.of();
    };
  }

  private String key() {
    return prefix
        + switch (told) {
          case NOT_ASKED -> ".not-asked";
          case REFUSED -> ".refused";
          case NOT_AVAILABLE -> ".not-available";
          case FAILED -> ".failed";
          case ENDED_THE_APPLICATION -> ".ended";
          case OFF, ALLOWED -> throw new IllegalStateException(told.name());
        };
  }
}
