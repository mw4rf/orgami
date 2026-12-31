package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import orgami.app.model.AgendaList;
import orgami.engine.operations.When;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.CalendarGestures;
import orgami.engine.preferences.CalendarHours;
import orgami.engine.preferences.Preferences;

/**
 * What a time grid shows. Immutable, and made in the background by a {@link TimeGridRequest}.
 *
 * @param days consecutive ones; none before the first model is there
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param hours of the preferences, with how they look and what the mouse does there
 * @param today the day that is marked as such
 */
public record TimeGridModel(List<GridDay> days, AgendaList rows, Hours hours, LocalDate today) {
  /** A grid without a day. */
  public static final TimeGridModel EMPTY =
      new TimeGridModel(List.of(), AgendaList.EMPTY, new Hours(0, 24, 60), LocalDate.EPOCH);

  public TimeGridModel {
    days = List.copyOf(days);
  }

  /**
   * The hours of a day.
   *
   * @param start the first hour in sight when the grid opens
   * @param end the hour that ends the ordinary day; the grid has the others too, in another shade
   * @param defaultLength minutes given to a time without range
   * @param look how the hours are drawn
   * @param gestures what the mouse does
   */
  public record Hours(
      int start, int end, int defaultLength, CalendarHours look, CalendarGestures gestures) {
    /** Hours that look as the preferences have them by default. */
    public Hours(int start, int end, int defaultLength) {
      this(start, end, defaultLength, CalendarHours.DEFAULTS, CalendarGestures.DEFAULTS);
    }

    static Hours of(Preferences preferences) {
      AgendaPreferences agenda = preferences.agenda();
      return new Hours(
          agenda.dayStartHour(),
          agenda.dayEndHour(),
          agenda.defaultEventMinutes(),
          preferences.calendar().hours(),
          preferences.calendar().gestures());
    }

    /** Minutes between two places of what the pointer holds. */
    int step(boolean fine) {
      return fine ? gestures.fineStepMinutes() : gestures.dragStepMinutes();
    }

    /** Returns when an entry is that a double-click at a minute of a day starts. */
    When entryAt(LocalDate day, double minute) {
      Slot at = Slot.at(day, minute, step(false));
      return gestures.newEntryWithEnd()
          ? new Slot(at.start(), Optional.of(at.shownEnd(defaultLength))).when()
          : at.when();
    }
  }
}
