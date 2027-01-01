package orgami.app.shell;

import javafx.beans.value.ObservableValue;
import orgami.app.platform.SystemCalendar.State;

/**
 * What the user is told of one source of {@link OtherCalendars}: a notice above the panes, and some
 * words for the preferences. Used on the JavaFX Application Thread, but for {@link #gather}.
 */
interface SourceNotice {
  /**
   * Gets what is to be said beside the state. Called on the thread of the source each time that it
   * was opened.
   *
   * @return takes it over on the JavaFX Application Thread, just before {@link #tell}
   */
  default Runnable gather() {
    return () -> {};
  }

  /**
   * Says what has become of the source. It may be the same as before, which is not said again.
   *
   * @param state {@link State#OFF} when the source was turned off
   * @param ask asks for the access, or tries again, if the state is still one that needs it
   */
  void tell(State state, Runnable ask);

  /** What the preferences say of it; empty for nothing. */
  ObservableValue<String> words();
}
