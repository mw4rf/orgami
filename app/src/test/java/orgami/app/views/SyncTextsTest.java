package orgami.app.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.store.GitIndexLock;

class SyncTextsTest {
  private static final Instant TIME = Instant.parse("2026-12-02T09:05:00Z");
  private static final LocalDate DAY = LocalDate.of(2026, 12, 2);

  private static SyncRecord ran(StepResult... steps) {
    return new SyncRecord(
        TIME,
        Map.of(),
        new SyncRecord.Ran(
            new SyncResult(List.of(steps), List.of(), 0, List.of(), 0, Optional.empty())));
  }

  private static SyncRecord failed(SyncFailure reason) {
    return ran(
        new StepResult.Failed(SyncStep.FETCH, reason, OptionalInt.of(1), List.of("fatal: x")));
  }

  /** A text that is missing throws; two failures with the same words would be of no help. */
  @Test
  void aVersionThatWasMarkedIsNotSaidToBeSynchronised() {
    SyncTexts texts = new SyncTexts(Messages.load(Messages.Language.ENGLISH));
    SyncRecord good = ran(new StepResult.Done(SyncStep.COMMIT, 1));
    SyncRecord bad = failed(SyncFailure.COMMIT_REFUSED);
    assertEquals(
        "Version marked",
        texts.outcome(new SyncRecord(TIME, Map.of(), good.end(), SyncRecord.Kind.MARKED)));
    assertEquals(
        "Version not marked: the commit was refused",
        texts.outcome(new SyncRecord(TIME, Map.of(), bad.end(), SyncRecord.Kind.MARKED)));
  }

  @ParameterizedTest
  @EnumSource
  void everyFailureSaysWhyAndWhatToDo(Language language) {
    SyncTexts texts = new SyncTexts(Messages.load(language));
    Set<String> reasons = new HashSet<>();
    for (SyncFailure reason : SyncFailure.values()) {
      assertTrue(reasons.add(texts.reason(failed(reason))), reason.name());
      assertFalse(texts.help(failed(reason)).isBlank(), reason.name());
      assertTrue(texts.outcome(failed(reason)).endsWith(texts.reason(reason)), reason.name());
    }
    for (SyncRecord.Reason reason : SyncRecord.Reason.values()) {
      SyncRecord record = new SyncRecord(TIME, Map.of(), new SyncRecord.NotStarted(reason));
      assertTrue(reasons.add(texts.reason(record)), reason.name());
      assertFalse(texts.help(record).isBlank(), reason.name());
      assertFalse(record.isGood());
    }
  }

  @ParameterizedTest
  @EnumSource
  void everyStepHasItsWords(Language language) {
    SyncTexts texts = new SyncTexts(Messages.load(language));
    for (SyncStep step : SyncStep.values()) {
      assertFalse(texts.step(step).isBlank());
      assertTrue(texts.result(new StepResult.Done(step, 3)).contains("3"));
      assertFalse(texts.result(new StepResult.NothingToDo(step)).isBlank());
      assertTrue(
          texts
              .status(new SyncState(Optional.of(step), List.of()), DAY, ZoneOffset.UTC)
              .contains(texts.step(step)));
    }
  }

  @ParameterizedTest
  @EnumSource
  void everyEndOfALeftLockHasItsWords(Language language) {
    SyncTexts texts = new SyncTexts(Messages.load(language));
    Set<String> words = new HashSet<>();
    for (GitIndexLock.Removal removal : GitIndexLock.Removal.values()) {
      assertTrue(words.add(texts.lock(removal)), removal.name());
      assertTrue(texts.lock(removal).contains("index.lock"), removal.name());
    }
  }

  @Test
  void theStatusHasTheTimeAndTheResultOfTheLastRun() {
    SyncTexts texts = new SyncTexts(Messages.load(Language.ENGLISH));
    SyncRecord good = ran(new StepResult.Done(SyncStep.FETCH, 1));
    SyncRecord same = ran(new StepResult.NothingToDo(SyncStep.FETCH));

    assertEquals("Not synchronised yet", texts.status(SyncState.NONE, DAY, ZoneOffset.UTC));
    assertEquals("Synchronised · 9:05", status(texts, good, DAY));
    assertEquals("Already synchronised · 9:05", status(texts, same, DAY));
    assertEquals("Synchronised · Yesterday 9:05", status(texts, good, DAY.plusDays(1)));
    assertEquals(
        "Not synchronised: git was not found · 9:05",
        status(texts, failed(SyncFailure.GIT_NOT_FOUND), DAY));
    assertEquals("1.3 s", texts.duration(Duration.ofMillis(1290)));
  }

  private static String status(SyncTexts texts, SyncRecord record, LocalDate today) {
    return texts.status(new SyncState(Optional.empty(), List.of(record)), today, ZoneOffset.UTC);
  }
}
