package orgami.app.history;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.engine.git.GitException;
import orgami.engine.history.PastSearch;
import orgami.orgcore.timestamp.ClockTime;
import orgami.store.Log;
import orgami.store.LogValue;

/** Says what was found in the past of the folder, as seen from a day. Immutable. */
final class PastWords {
  private static final Log LOG = Log.of(PastWords.class);

  private final Messages messages;
  private final ZoneId zone;
  private final DateWords dates;

  PastWords(Messages messages, LocalDate today, ZoneId zone) {
    this.messages = messages;
    this.zone = zone;
    this.dates = new DateWords(messages, today);
  }

  /** The day by its date. */
  String date(Instant instant) {
    return dates.dayMonthAndYear(LocalDateTime.ofInstant(instant, zone).toLocalDate());
  }

  /** The day by its date, and the time. */
  String when(Instant instant) {
    LocalDateTime time = LocalDateTime.ofInstant(instant, zone);
    return messages.text(
        "history.when",
        date(instant),
        dates.time(new ClockTime(time.getHour(), time.getMinute()), Optional.empty()));
  }

  /** What became of the words, in one word. */
  String turn(PastSearch.Turn turn) {
    return messages.text(
        switch (turn) {
          case ADDED -> "past.turn.added";
          case REMOVED -> "past.turn.removed";
        });
  }

  static String key(FolderPast.Nothing why) {
    return switch (why) {
      case NO_GIT -> "past.none.no-git";
      case NO_REPOSITORY -> "past.none.no-repository";
      case UNREADABLE -> "past.none.unreadable";
    };
  }

  /** The message of an exception may hold a path or a text of a file. */
  static void tell(Throwable failure) {
    if (failure instanceof GitException git) {
      LOG.warning("The past of the folder could not be read: {0}", LogValue.code(git.kind()));
    } else {
      LOG.error("The past of the folder could not be read: {0}", LogValue.type(failure));
    }
  }
}
