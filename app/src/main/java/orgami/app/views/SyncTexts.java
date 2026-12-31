package orgami.app.views;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockWords;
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

  /** Returns the line of the status bar. */
  public String status(SyncState state, LocalDate today, ZoneId zone) {
    return state
        .running()
        .map(step -> messages.text("sync.status.running", step(step)))
        .orElseGet(() ->
            state.records().isEmpty()
                ? messages.text("sync.status.never")
                : messages.text(
                    "sync.status.when",
                    outcome(state.records().getFirst()),
                    when(state.records().getFirst(), today, zone)));
  }

  /** Returns when a synchronisation was asked for: a time, after the day if it is not today. */
  public String when(SyncRecord record, LocalDate today, ZoneId zone) {
    LocalDateTime time = LocalDateTime.ofInstant(record.time(), zone);
    ClockWords words = new ClockWords(messages, today);
    return time.toLocalDate().equals(today) ? words.time(time) : words.when(time);
  }

  /** Returns how it ended, with the reason if it failed. */
  public String outcome(SyncRecord record) {
    return switch (record.end()) {
      case SyncRecord.NotStarted _ -> messages.text("sync.outcome.failed", reason(record));
      case SyncRecord.Ran(SyncResult result) ->
          switch (result.outcome()) {
            case SYNCHRONISED ->
                messages.text(
                    isWhole(result) ? "sync.outcome.synchronised" : "sync.outcome.in-part");
            case NOTHING_TO_DO ->
                messages.text(isWhole(result) ? "sync.outcome.nothing" : "sync.outcome.no-change");
            case FAILED -> messages.text("sync.outcome.failed", reason(record));
          };
    };
  }

  /** Whether nothing was left out: else orgami does not know that both sides are the same. */
  private static boolean isWhole(SyncResult result) {
    return Stream.of(SyncStep.PULL, SyncStep.PUSH)
        .allMatch(step -> result.steps().stream().anyMatch(done -> done.step() == step));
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
