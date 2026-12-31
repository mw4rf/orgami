package orgami.app.views;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockWords;
import orgami.app.session.Standing;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.store.GitIndexLock;

/** Says what became of a synchronisation, and what the user can do about it. */
public final class SyncTexts {
  private final Messages messages;

  public SyncTexts(Messages messages) {
    this.messages = messages;
  }

  /**
   * Returns the line of the status bar: what runs, else where the versions stand, else what became
   * of the last synchronisation if nobody looks by itself.
   */
  public String status(SyncState state, LocalDate today, ZoneId zone) {
    if (state.running().isPresent()) {
      return messages.text("sync.status.running", step(state.running().get()));
    }
    Standing standing = state.standing();
    String key = "sync.standing." + kebab(standing.kind());
    return switch (standing.kind()) {
      case UNKNOWN ->
          state.records().isEmpty()
              ? messages.text("sync.status.never")
              : messages.text(
                  "sync.status.when",
                  outcome(state.records().getFirst()),
                  when(state.records().getFirst(), today, zone));
      case REFUSED -> messages.text("sync.outcome.failed", refusal(standing));
      case TO_RECEIVE -> messages.count(key, standing.toReceive());
      case TO_SEND -> messages.count(key, standing.toSend());
      case NO_NETWORK ->
          standing
              .lastExchange()
              .map(at -> messages.text(key + "-since", when(at, today, zone)))
              .orElseGet(() -> messages.text(key));
      case NEEDS_CHOICE, NOT_READY, HERE_ONLY, UP_TO_DATE -> messages.text(key);
    };
  }

  /** Returns all that there is to say of where the versions stand; empty if nobody looks. */
  public String whole(Standing standing, LocalDate today, ZoneId zone) {
    List<String> sentences = new ArrayList<>();
    switch (standing.kind()) {
      case UNKNOWN -> {}
      case REFUSED -> {
        sentences.add(messages.text("sync.whole.refused"));
        sentences.add(
            messages.text("sync.not-started.help." + kebab(standing.refused().orElseThrow())));
      }
      case NOT_READY -> {
        sentences.add(notReady(standing));
        sentences.add(help(standing.trouble().orElseThrow()));
      }
      case NEEDS_CHOICE, HERE_ONLY, NO_NETWORK, TO_RECEIVE, TO_SEND, UP_TO_DATE -> {
        sentences.add(messages.text("sync.whole." + kebab(standing.kind())));
        standing
            .trouble()
            .ifPresent(
                reason -> sentences.add(messages.text("sync.notice.push", reason(reason)) + "."));
      }
    }
    if (standing.kind() != Standing.Kind.UNKNOWN) {
      if (standing.changed() > 0) {
        sentences.add(messages.count("sync.whole.changed", standing.changed()));
      }
      standing
          .lastExchange()
          .ifPresent(at ->
              sentences.add(messages.text("sync.whole.last-exchange", when(at, today, zone))));
    }
    return String.join(" ", sentences);
  }

  private String notReady(Standing standing) {
    return messages.text("sync.notice.not-ready", reason(standing.trouble().orElseThrow())) + ".";
  }

  private String refusal(Standing standing) {
    return messages.text("sync.not-started." + kebab(standing.refused().orElseThrow()));
  }

  /** Returns what the user can do about a failure. */
  public String help(SyncFailure failure) {
    return messages.text("sync.help." + kebab(failure));
  }

  /** Returns when it was asked for, or began: a time, after the day if it is not today. */
  public String when(SyncRecord record, LocalDate today, ZoneId zone) {
    return when(record.time(), today, zone);
  }

  private String when(Instant at, LocalDate today, ZoneId zone) {
    LocalDateTime time = LocalDateTime.ofInstant(at, zone);
    ClockWords words = new ClockWords(messages, today);
    return time.toLocalDate().equals(today) ? words.time(time) : words.when(time);
  }

  /** Returns when git looked last and found nothing to do. */
  public String look(Instant at, LocalDate today, ZoneId zone) {
    return messages.text("sync.log.last-look", when(at, today, zone));
  }

  /** Returns the line of the log for one that ran by itself: when, and what each step did. */
  public String line(SyncRecord record, LocalDate today, ZoneId zone) {
    String what =
        switch (record.end()) {
          case SyncRecord.NotStarted _ -> outcome(record);
          case SyncRecord.Ran(SyncResult result) ->
              result.steps().stream()
                  .filter(
                      step -> step.step() != SyncStep.STATUS || step instanceof StepResult.Failed)
                  .map(step -> messages.text("sync.log.step", step(step.step()), result(step)))
                  .collect(Collectors.joining(" · "));
        };
    return messages.text("sync.log.by-itself", when(record, today, zone), what);
  }

  /** Returns how it ended, with the reason if it failed. */
  public String outcome(SyncRecord record) {
    if (record.kind() == SyncRecord.Kind.MARKED) {
      return record.isGood()
          ? messages.text("mark.outcome.done")
          : messages.text("mark.outcome.failed", reason(record));
    }
    if (record.isGood() && record.kind() == SyncRecord.Kind.ASKED_WITHOUT_REMOTE) {
      return messages.text(
          record.end() instanceof SyncRecord.Ran(SyncResult result)
                  && result.outcome() == SyncResult.Outcome.SYNCHRONISED
              ? "sync.outcome.here-only"
              : "sync.outcome.here-only-nothing");
    }
    return switch (record.end()) {
      case SyncRecord.NotStarted _ -> messages.text("sync.outcome.failed", reason(record));
      case SyncRecord.Ran(SyncResult result) ->
          switch (result.outcome()) {
            case SYNCHRONISED ->
                messages.text(
                    result.inPart() ? "sync.outcome.in-part" : "sync.outcome.synchronised");
            case NOTHING_TO_DO ->
                messages.text(result.inPart() ? "sync.outcome.no-change" : "sync.outcome.nothing");
            case FAILED -> messages.text("sync.outcome.failed", reason(record));
          };
    };
  }

  /** Returns why it failed, in a few words; empty if it did not. */
  public String reason(SyncRecord record) {
    return failure(record, "sync.failure.", "sync.not-started.");
  }

  /** Returns what the user can do about a failure; empty if there is none. */
  public String help(SyncRecord record) {
    return failure(record, "sync.help.", "sync.not-started.help.");
  }

  private String failure(SyncRecord record, String ofGit, String ofOrgami) {
    return switch (record.end()) {
      case SyncRecord.NotStarted(SyncRecord.Reason reason) ->
          messages.text(ofOrgami + kebab(reason));
      case SyncRecord.Ran(SyncResult result) ->
          result.failure().map(failed -> messages.text(ofGit + kebab(failed.reason()))).orElse("");
    };
  }

  public String reason(SyncFailure failure) {
    return messages.text("sync.failure." + kebab(failure));
  }

  /** Returns the name that git gives to a step, more or less. */
  public String step(SyncStep step) {
    return messages.text("sync.step." + kebab(step));
  }

  /** Returns what a step did. */
  public String result(StepResult step) {
    return switch (step) {
      case StepResult.Done(SyncStep name, int count) ->
          messages.count("sync.count." + kebab(name), count);
      case StepResult.NothingToDo _ -> messages.text("sync.step.nothing");
      case StepResult.Failed failed ->
          failed.exitCode().isPresent()
              ? messages.text(
                  "sync.step.failed-with", reason(failed.reason()), failed.exitCode().getAsInt())
              : reason(failed.reason());
    };
  }

  /** Returns what became of the lock that a git left which orgami ended. */
  public String lock(GitIndexLock.Removal removal) {
    return messages.text("sync.log.lock." + kebab(removal));
  }

  public String duration(Duration duration) {
    return messages.text(
        "sync.seconds",
        messages.decimal(String.format(Locale.ROOT, "%.1f", duration.toMillis() / 1000.0)));
  }

  private static String kebab(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
