package orgami.app.views.preferences;

import javafx.beans.value.ObservableValue;

/** Other calendars for the tests of the window, which have no source that runs. */
final class CalendarSourcesOf {
  private CalendarSourcesOf() {}

  /** Returns sources of which only what was read of the calendar files is known. */
  static CalendarSources files(ObservableValue<String> words) {
    CalendarSources none = CalendarSources.none();
    return new CalendarSources(
        none.lines(), none.toggle(), none.ask(), words, none.subscriptions(), none.words());
  }
}
