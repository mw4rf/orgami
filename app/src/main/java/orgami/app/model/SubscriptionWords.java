package orgami.app.model;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.engine.calendars.SubscriptionState.NeverRead;
import orgami.engine.calendars.SubscriptionState.NoCalendar;
import orgami.engine.calendars.SubscriptionState.NotReached;
import orgami.engine.calendars.SubscriptionState.Read;

/**
 * Says how the calendars that are published at an address stand, and which of them are in trouble,
 * at a moment that is given. It has the names of the calendars: for the screen only. Immutable.
 */
public final class SubscriptionWords {
  /** For how long an address may fail before the user is told, if its calendar was read. */
  static final Duration PATIENCE = Duration.ofDays(1);

  /** How many a notice names. */
  private static final int NAMED = 3;

  /**
   * What the user is told of all those in trouble.
   *
   * @param count how many they are, which a log may have
   * @param text the names of some of them, and why
   */
  public record Trouble(int count, String title, String text) {
    /** Without the names. */
    @Override
    public String toString() {
      return "Trouble[count=" + count + "]";
    }
  }

  private final Messages messages;
  private final ZoneId zone;
  private final Instant now;

  /**
   * @param zone that of the user
   */
  public SubscriptionWords(Messages messages, ZoneId zone, Instant now) {
    this.messages = messages;
    this.zone = zone;
    this.now = now;
  }

  // --- Those in trouble --------------------------------------------------------

  /**
   * Whether the user is to be told of it: its last answer was a failure, and it was never read or
   * its last success is more than {@link #PATIENCE} ago. One that is not asked often, or not yet,
   * has not failed, however old its calendar is.
   */
  public boolean isInTrouble(SubscribedCalendar one) {
    return isFailing(one)
        && lastSuccess(one).filter(at -> !at.isBefore(now.minus(PATIENCE))).isEmpty();
  }

  private static boolean isFailing(SubscribedCalendar one) {
    return switch (one.state()) {
      case NeverRead _, Read _ -> false;
      case NotReached _, NoCalendar _ -> true;
    };
  }

  private static Optional<Instant> lastSuccess(SubscribedCalendar one) {
    return switch (one.state()) {
      case NeverRead _ -> Optional.empty();
      case Read(Instant at, _) -> Optional.of(at);
      case NotReached failed -> failed.lastSuccess();
      case NoCalendar failed -> failed.lastSuccess();
    };
  }

  /** Returns one notice for all that are in trouble, or nothing if none is. */
  public Optional<Trouble> trouble(List<SubscribedCalendar> all) {
    List<SubscribedCalendar> some = all.stream().filter(this::isInTrouble).toList();
    if (some.isEmpty()) {
      return Optional.empty();
    }
    String names =
        some.stream().limit(NAMED).map(SubscribedCalendar::name).collect(Collectors.joining(", "));
    SubscribedCalendar first = some.getFirst();
    if (some.size() == 1
        && first.state() instanceof NotReached failed
        && failed.lastSuccess().isPresent()) {
      // What is shown is then a copy, and of when it is must be said.
      names += ", " + standing(first);
    }
    int others = some.size() - NAMED;
    if (others > 0) {
      names =
          messages.text(
              "calendar.found-in.list",
              names,
              messages.count("calendar.subscriptions.others", others));
    }
    List<String> reasons = some.stream().flatMap(one -> reason(one).stream()).distinct().toList();
    return Optional.of(
        new Trouble(
            some.size(),
            messages.count("calendar.subscriptions.unread", some.size()),
            messages.text(
                "calendar.subscriptions.reason",
                names,
                reasons.size() == 1
                    ? reasons.getFirst()
                    : messages.text("calendar.subscription.reason.several"))));
  }

  /**
   * Returns why the last answer was no calendar, as a part of a sentence without its full stop;
   * nothing if it has not failed.
   */
  public Optional<String> reason(SubscribedCalendar one) {
    return switch (one.state()) {
      case NeverRead _, Read _ -> Optional.empty();
      case NotReached(_, Fetch.Kind kind, OptionalInt statusClass, _) ->
          Optional.of(reason(messages, kind, statusClass));
      case NoCalendar _ ->
          Optional.of(reason(messages, Fetch.Kind.NOT_A_CALENDAR, OptionalInt.empty()));
    };
  }

  /** Returns why an address gave no calendar; fixed words, which name nothing. */
  static String reason(Messages messages, Fetch.Kind kind, OptionalInt statusClass) {
    String key = "calendar.subscription.reason.";
    if (kind != Fetch.Kind.REFUSED) {
      return messages.text(key + kind.name().toLowerCase(Locale.ROOT).replace('_', '-'));
    }
    return switch (statusClass.orElse(0)) {
      case 4 -> messages.text(key + "refused-request");
      case 5 -> messages.text(key + "refused-server");
      default -> messages.text(key + "refused-other", Integer.toString(statusClass.orElse(0)));
    };
  }

  // --- One of them -------------------------------------------------------------

  /**
   * Returns in a few words how one stands, such as {@code not reached since Tue 9:12}. What was
   * read is counted. Of the export of orgami it is a sentence, which says why nothing is shown.
   */
  public String standing(SubscribedCalendar one) {
    if (one.ownExport()) {
      return messages.text("calendar.subscription.own-export");
    }
    return switch (one.state()) {
      case NeverRead _ -> messages.text("calendar.subscription.never-read");
      case Read(Instant at, Counts counts) ->
          messages.text(
              isToday(at) ? "calendar.subscription.read.today" : "calendar.subscription.read",
              moment(at),
              events(counts.events()),
              reminders(counts.reminders()));
      // The first failure is that of this run only: since the last success, it was not reached.
      case NotReached failed ->
          messages.text(
              "calendar.subscription.not-reached",
              moment(failed.lastSuccess().orElse(failed.since())));
      case NoCalendar _ -> messages.text("calendar.subscription.no-calendar");
    };
  }

  /**
   * Returns {@link #standing} where there is room only for what is not as it should be; nothing of
   * one whose last answer was a calendar that is shown.
   */
  public Optional<String> unread(SubscribedCalendar one) {
    return one.state() instanceof Read && !one.ownExport()
        ? Optional.empty()
        : Optional.of(standing(one));
  }

  /** Returns in one sentence how many there are, and what they have. */
  public String summary(List<SubscribedCalendar> all) {
    List<Counts> counts =
        all.stream()
            .filter(one -> !one.ownExport())
            .flatMap(one -> one.calendar().stream())
            .map(Counts::of)
            .toList();
    return messages.text(
        "calendar.subscriptions.read",
        messages.count("calendar.subscriptions.calendars", all.size()),
        events(counts.stream().mapToInt(Counts::events).sum()),
        reminders(counts.stream().mapToInt(Counts::reminders).sum()));
  }

  private String events(int count) {
    return messages.count("calendar.files.events", count);
  }

  private String reminders(int count) {
    return messages.count("calendar.subscription.reminders", count);
  }

  private boolean isToday(Instant at) {
    return LocalDate.ofInstant(at, zone).equals(LocalDate.ofInstant(now, zone));
  }

  /**
   * Returns a time: alone if it is today, after the day of the week in the last days, or a date.
   */
  private String moment(Instant at) {
    LocalDateTime local = LocalDateTime.ofInstant(at, zone);
    LocalDate day = local.toLocalDate();
    LocalDate today = LocalDate.ofInstant(now, zone);
    String time = new ClockWords(messages, today).time(local);
    if (day.equals(today)) {
      return time;
    }
    long days = ChronoUnit.DAYS.between(day, today);
    String named =
        messages.dates().relative() && days > 0 && days < 7
            ? messages.text("calendar.day." + day.getDayOfWeek().getValue())
            : new DateWords(messages, today).date(day);
    return messages.text("date.with-time", named, time);
  }
}
