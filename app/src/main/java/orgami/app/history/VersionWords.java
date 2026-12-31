package orgami.app.history;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.views.WriteTexts;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.Version;
import orgami.orgcore.timestamp.ClockTime;

/** Says versions in the language of the interface, as seen from a day. Immutable. */
final class VersionWords {
  private static final String SEPARATOR = " · ";

  private final Messages messages;
  private final ZoneId zone;
  private final DateWords dates;

  VersionWords(Messages messages, LocalDate today, ZoneId zone) {
    this.messages = messages;
    this.zone = zone;
    this.dates = new DateWords(messages, today);
  }

  private LocalDateTime time(Version version) {
    return LocalDateTime.ofInstant(version.instant(), zone);
  }

  LocalDate day(Version version) {
    return time(version).toLocalDate();
  }

  /** The name of a day over its versions. */
  String day(LocalDate day) {
    return dates.date(day);
  }

  private String clock(Version version) {
    LocalDateTime time = time(version);
    return dates.time(new ClockTime(time.getHour(), time.getMinute()), Optional.empty());
  }

  /** The day, relative if it is a recent one, and the time. */
  String when(Version version) {
    return messages.text("history.when", dates.relative(day(version)), clock(version));
  }

  /** The day by its date, whatever day it is now, and the time. */
  String date(Version version) {
    return messages.text("history.when", dates.dayMonthAndYear(day(version)), clock(version));
  }

  /** The day with its name, and the time to the second. */
  String exactly(Version version) {
    LocalDateTime time = time(version);
    return messages.text(
        "history.when", dates.full(time.toLocalDate()), dates.exact(time.toLocalTime()));
  }

  /** Where it comes from. */
  String origin(Version version) {
    return switch (version.origin()) {
      case Version.Origin.ThisMachine _ -> messages.text("history.origin.this-machine");
      case Version.Origin.OtherAuthor(String name) ->
          name.isBlank() ? messages.text("history.origin.unnamed") : name;
      case Version.Origin.OrgamiWrite(String operation) ->
          messages.text("history.origin.orgami", WriteTexts.operation(operation, messages));
      case Version.Origin.ChangedElsewhere _ -> messages.text("history.origin.elsewhere");
      case Version.Origin.Now _ -> messages.text("history.now");
    };
  }

  /**
   * When it was made and where it comes from, for the line beside the versions. Its name has a
   * place of its own.
   */
  String shortly(Version version) {
    return when(version) + SEPARATOR + origin(version);
  }

  /** The same with its name and the full date and time, for a tooltip and a screen reader. */
  String whole(Version version) {
    return Stream.concat(version.name().stream(), Stream.of(exactly(version), origin(version)))
        .collect(Collectors.joining(SEPARATOR));
  }

  /** The words that somebody gave to it, as a quotation; empty if nobody did. */
  Optional<String> name(Version version) {
    return version.name().map(words -> messages.text("history.named", words));
  }

  /** That the note is as it was then, and cannot be changed. */
  String readOnly(Version version) {
    return messages.text("history.read-only", date(version));
  }

  /** What changed, in counts. */
  String changes(NoteChanges.Summary summary) {
    return changes(messages, summary);
  }

  /** What changed, in counts, wherever it is told. */
  static String changes(Messages messages, NoteChanges.Summary summary) {
    String counts =
        Stream.of(
                count(messages, "done", summary.tasksDone()),
                count(messages, "added", summary.entriesAdded()),
                count(messages, "removed", summary.entriesRemoved()),
                count(messages, "moved", summary.entriesMoved()),
                count(messages, "dates", summary.datesChanged()),
                count(messages, "passages", summary.passagesChanged()))
            .flatMap(List::stream)
            .collect(Collectors.joining(", "));
    return counts.isEmpty() ? messages.text("history.changes.small") : counts;
  }

  private static List<String> count(Messages messages, String what, int number) {
    return number == 0 ? List.of() : List.of(messages.count("history.changes." + what, number));
  }
}
