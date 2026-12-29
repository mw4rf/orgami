package orgami.app.views;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** The agenda of one day as a list, until the calendar can show it. */
public final class DayView {
  private DayView() {}

  /** Asks for the agenda of a day as it is seen from today, with its reminders if it is today. */
  public static ListPage.Request request(LocalDate day, Filter filter, SessionState state) {
    ViewPreferences view =
        new ViewPreferences(
            "day " + day,
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "",
                    "",
                    Optional.of(NamedSpan.DAY),
                    NamedGroup.NONE,
                    List.of(),
                    List.of(),
                    Optional.empty())));
    return new ListPage.Request(
        view,
        filter,
        state.preferences(),
        state.content().listedFiles(),
        // The view asks for the lines of today: another day of the same agenda answers.
        (files, _, _, now) -> state.content().agenda().items(files, day, day, now),
        state.today());
  }

  /** Returns the days that have a line in the agenda. */
  public static Set<LocalDate> daysWithEntries(
      SessionState state, LocalDate first, LocalDate last) {
    Background.requireBackground();
    return state
        .content()
        .agenda()
        .items(state.content().listedFiles(), first, last, state.today())
        .stream()
        .flatMap(item -> item.day().stream())
        .collect(Collectors.toSet());
  }
}
