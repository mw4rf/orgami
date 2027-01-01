package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.beans.value.ObservableValue;
import orgami.app.command.Command;
import orgami.app.controls.CalendarCheckPane;
import orgami.app.i18n.Messages;
import orgami.app.platform.FolderChooser;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.engine.preferences.PreferencePath;

/**
 * What every part of the window needs.
 *
 * @param notice shows a sentence at the top of the window, for what has no field to stand at
 * @param reload builds the page again from the file
 * @param systemCalendar what is to say of the calendar of the system; empty for nothing
 * @param notifications what is to say of the notifications of the system; empty for nothing
 * @param place where the item in the menu bar is on this system
 * @param system the running one
 * @param palettes the names of the palettes that the user has, asked when they are offered
 * @param renameKeyword the command that gives a keyword another name in the files
 * @param setting finds what the catalogue knows of a place in the file
 * @param connection the check of the connection with the remote
 * @param calendarCheck the check of the other calendars
 * @param leaveForKeyword closes the window, then runs that command, which asks in the main window
 */
record Context(
    PreferenceStore store,
    Messages messages,
    FolderChooser chooser,
    Consumer<String> notice,
    Runnable reload,
    ObservableValue<String> systemCalendar,
    ObservableValue<String> notifications,
    Supplier<Place> place,
    OperatingSystem system,
    Supplier<List<String>> palettes,
    Command renameKeyword,
    Function<PreferencePath, Optional<Setting>> setting,
    ConnectionSection.Source connection,
    CalendarCheckPane.Source calendarCheck,
    Runnable leaveForKeyword) {
  Host host() {
    return new Host(place.get(), system);
  }
}
