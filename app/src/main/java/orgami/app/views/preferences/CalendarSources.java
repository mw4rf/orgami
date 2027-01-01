package orgami.app.views.preferences;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.CalendarLines;
import orgami.app.model.CalendarLines.Group;
import orgami.app.model.CalendarLines.Id;
import orgami.app.model.SubscriptionWords;
import orgami.engine.calendars.SubscribedCalendar;

/**
 * What the page Other calendars needs of the sources while the application runs. The boxes are
 * those of the panel Calendars: what is clicked here is seen there, and the other way round.
 *
 * @param lines the sources that are on, how they stand, and their calendars with their boxes
 * @param toggle shows a calendar that is hidden, or hides one that is shown, and writes it
 * @param ask has the system ask for the access to a source, if it never did, or tries it again
 * @param files what was read of the calendar files; empty for nothing
 * @param subscriptions how each calendar by address stands, in the order of the file
 * @param words says that, as it is now
 */
public record CalendarSources(
    ObservableValue<CalendarLines> lines,
    Consumer<Id> toggle,
    Consumer<Group> ask,
    ObservableValue<String> files,
    ObservableValue<List<SubscribedCalendar>> subscriptions,
    Supplier<SubscriptionWords> words) {
  public CalendarSources {
    Objects.requireNonNull(lines);
    Objects.requireNonNull(toggle);
    Objects.requireNonNull(ask);
    Objects.requireNonNull(files);
    Objects.requireNonNull(subscriptions);
    Objects.requireNonNull(words);
  }

  /**
   * Returns sources of which nothing is known: for a window without calendars. Each window has its
   * own, as one for all would keep every window that listens to it.
   */
  public static CalendarSources none() {
    return new CalendarSources(
        new ReadOnlyObjectWrapper<>(CalendarLines.NONE),
        _ -> {},
        _ -> {},
        new ReadOnlyStringWrapper(""),
        new ReadOnlyObjectWrapper<>(List.of()),
        () ->
            new SubscriptionWords(
                Messages.load(Language.ENGLISH), ZoneId.systemDefault(), Instant.EPOCH));
  }
}
