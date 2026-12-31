package orgami.app.history;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import orgami.app.editor.LineAges.Age;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.engine.git.LineAge;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;

/** Says how old a line is, in the few words that the margin has room for. Immutable. */
final class AgeWords {
  /** Days are told one by one for so long, then weeks. */
  private static final int DAYS = 14;

  /** Later than this it is the date. */
  private static final int WEEKS = 8;

  private final Messages messages;
  private final LocalDate today;
  private final ZoneId zone;
  private final DateWords dates;
  private final VersionWords versions;

  AgeWords(Messages messages, LocalDate today, ZoneId zone) {
    this.messages = messages;
    this.today = today;
    this.zone = zone;
    this.dates = new DateWords(messages, today);
    this.versions = new VersionWords(messages, today, zone);
  }

  /**
   * @param origin who made the commit; empty if that is not known
   */
  Age age(LineAge line, Optional<Version.Origin> origin) {
    Version version =
        new Version(
            new VersionId.Commit(line.commit(), ""),
            line.instant(),
            origin.orElseGet(Version.Origin.Now::new),
            Optional.empty(),
            Optional.empty());
    return new Age(
        line.commit(),
        shortly(line.instant()),
        origin.isPresent() ? versions.whole(version) : versions.exactly(version));
  }

  /** The age of what is in no commit. */
  Age none() {
    return new Age("", messages.text("history.age.none"), messages.text("history.age.none.whole"));
  }

  private String shortly(Instant instant) {
    LocalDate day = LocalDateTime.ofInstant(instant, zone).toLocalDate();
    long days = ChronoUnit.DAYS.between(day, today);
    // The clock of another machine may be ahead.
    if (!messages.dates().relative() || days < 0 || days >= 7 * WEEKS) {
      return dates.dayMonthAndYear(day);
    }
    if (days <= 1) {
      return messages.text(days == 0 ? "history.age.today" : "history.age.yesterday");
    }
    return days < DAYS
        ? messages.count("history.age.days", days)
        : messages.count("history.age.weeks", days / 7);
  }
}
