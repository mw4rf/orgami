package orgami.app.views;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockWords;
import orgami.app.model.DateWords;
import orgami.app.model.TitleRun;
import orgami.app.model.TitleRuns;
import orgami.app.session.ReminderState.Due;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
import orgami.engine.reminders.ReminderId;
import orgami.engine.reminders.ReminderSchedule.BadRule;

/** The words for the reminders. Those with a title are for the window only, never for a log. */
public final class ReminderTexts {
  private final Messages messages;

  public ReminderTexts(Messages messages) {
    this.messages = messages;
  }

  /** Returns the title of the entry, without the syntax of Org. */
  public String title(Due due) {
    String title =
        TitleRuns.of(due.reminder().entry()).stream()
            .map(TitleRun::text)
            .collect(Collectors.joining());
    return title.isBlank() ? messages.text("list.untitled") : title;
  }

  /** Returns the date that is announced, such as {@code Deadline Tomorrow 14:00}. */
  public String date(Due due, LocalDate today) {
    ReminderId id = due.reminder().id();
    String key =
        switch (id.kind()) {
          case SCHEDULED -> "date.scheduled";
          case DEADLINE -> "date.deadline";
          case TIMESTAMP -> "date.timestamp";
        };
    return messages.text(
        key,
        id.wholeDay()
            ? new DateWords(messages, today).relative(id.occurrence().toLocalDate())
            : new ClockWords(messages, today).when(id.occurrence()));
  }

  /** Returns when the reminder fell due, and whether it was missed. */
  public String when(Due due, LocalDate today) {
    String time = new ClockWords(messages, today).when(due.came());
    return due.missed() ? messages.text("reminders.missed", time) : time;
  }

  /** Returns the rule that raised the reminder, by its query and its lead time. */
  public String rule(Due due) {
    ReminderId id = due.reminder().id();
    String lead =
        id.lead()
            .map(time ->
                messages.count(
                    "reminders.before." + time.unit().name().toLowerCase(Locale.ROOT),
                    time.amount()))
            .orElseGet(() ->
                messages.text(id.wholeDay() ? "reminders.on-the-day" : "reminders.at-the-time"));
    return messages.text("reminders.rule", due.rule().query(), lead);
  }

  /** Returns how long something waits, such as {@code 10 minutes}. */
  public String duration(LeadTime time) {
    return messages.count(
        "reminders.again." + time.unit().name().toLowerCase(Locale.ROOT), time.amount());
  }

  /** Returns what the banner says: the first reminder, and how many others there are. */
  public String summary(List<Due> due, LocalDate today) {
    Due first = due.getFirst();
    String text = messages.text("reminders.summary", title(first), date(first, today));
    return due.size() == 1
        ? text
        : text + "\n" + messages.count("reminders.others", due.size() - 1);
  }

  /** Returns why a rule gives no reminder. */
  public String problem(BadRule problem) {
    return messages.text(
        "reminders.bad-rule",
        messages.whole(problem.rule() + 1),
        messages.text(problem.error().kind().key()));
  }
}
