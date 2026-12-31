package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.links.PlaceNames;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.model.TitleRuns;
import orgami.app.session.SessionState;
import orgami.engine.index.EntryInfo;

/** What the search page says of a result. Immutable. */
final class FoundWords {
  private final Messages messages;
  private final DateWords dates;
  private final List<Path> roots;
  private final PlaceNames names;

  /**
   * @param state that of the results
   */
  FoundWords(Messages messages, SessionState state) {
    this.messages = messages;
    this.dates = new DateWords(messages, state.today());
    this.roots = state.content().roots();
    this.names = PlaceNames.ofDays(state, messages);
  }

  /** Returns what a group is called at the left of its first line. */
  String group(FoundRow.Group group) {
    return switch (group) {
      case FoundRow.Day(LocalDate day) ->
          messages.text(
              "search.page.day",
              messages.text("calendar.day." + day.getDayOfWeek().getValue()),
              dates.date(day));
      case FoundRow.Undated _ -> messages.text("search.page.undated");
      case FoundRow.Notes _ -> messages.text("search.page.notes");
    };
  }

  String time(FoundRow row) {
    return row.time()
        .map(time -> dates.time(time, Optional.empty()))
        .orElse(row.day().isPresent() ? "—" : "");
  }

  String title(FoundRow row) {
    String title =
        row.entry()
            .map(TitleRuns::of)
            .map(TitleRuns::plain)
            .orElseGet(() -> names.name(row.file()));
    return title.isBlank() ? messages.text("list.untitled") : title;
  }

  String file(FoundRow row) {
    return FileNames.of(roots, row.file().file().path());
  }

  /** Returns all that a line says, the signs in words. */
  String spoken(FoundRow row) {
    return Stream.of(
            row.day().map(dates::full).or(() -> Optional.of(group(row.group()))),
            row.time().map(_ -> time(row)),
            row.sign() == FoundRow.Sign.DEADLINE
                ? Optional.of(messages.text("search.page.deadline"))
                : Optional.<String>empty(),
            row.entry().flatMap(EntryInfo::keyword),
            Optional.of(title(row)),
            Optional.of(file(row)))
        .flatMap(Optional::stream)
        .collect(Collectors.joining(", "));
  }
}
