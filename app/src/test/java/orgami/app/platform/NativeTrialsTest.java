package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.platform.NativeTrials.Verdict;
import orgami.app.testing.Systems;

/** A trial that is not closed stands for a process that ended without a word. */
class NativeTrialsTest {
  private static final NativePart PART = NativePart.MENU_BAR_ITEM;

  @TempDir private Path directory;

  private void permit(String permissions) throws IOException {
    Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString(permissions));
  }

  private NativeTrials trials(String version) {
    return new NativeTrials(directory, version);
  }

  private Path file() {
    return directory.resolve("trial-menu-bar-item.toml");
  }

  private static Verdict begin(NativeTrials trials, NativePart part, boolean again) {
    CompletableFuture<Verdict> verdict = new CompletableFuture<>();
    trials.begin(part, again, verdict::complete);
    return verdict.orTimeout(1, TimeUnit.MINUTES).join();
  }

  private Verdict begin() {
    return begin(trials("1.0.0"), PART, false);
  }

  @Test
  void aTrialThatDoesNotEndIsRememberedForItsPartAndItsVersion() throws IOException {
    assertEquals(Verdict.TRY, begin());
    assertEquals(
        "[trial]\npart = \"menu-bar-item\"\nversion = \"1.0.0\"\n", Files.readString(file()));

    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
    assertEquals(
        Verdict.TRY, begin(trials("1.0.0"), NativePart.CAPTURE_SHORTCUT, false), "another part");
    assertEquals(Verdict.TRY, begin(trials("1.0.0"), NativePart.SYSTEM_REMINDERS, false));
    assertEquals(
        Verdict.TRY,
        begin(trials("1.0.0"), NativePart.SYSTEM_CALENDAR, false),
        "the events are another part than the reminders");
    assertTrue(Files.exists(directory.resolve("trial-system-reminders.toml")));
    assertEquals(Verdict.TRY, begin(trials("1.0.1"), PART, false));
    // Once: it is the record of the new version now.
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin(trials("1.0.1"), PART, false));
    assertEquals(Verdict.TRY, begin(trials("1.0.1"), PART, true));
  }

  @Test
  void aTrialThatEndsOrAnEndInOrderLeavesNothing() {
    NativeTrials trials = trials("1.0.0");
    begin(trials, PART, false);
    trials.end(PART);
    assertEquals(Verdict.TRY, begin(trials, PART, false));
    trials.close();
    NativeTrials next = trials("1.0.0");
    assertEquals(Verdict.TRY, begin(next, PART, false));
    // The process may still be asked for something.
    next.close();
    next.begin(
        PART,
        false,
        _ -> {
          throw new AssertionError();
        });
    next.end(PART);
    assertEquals(Verdict.TRY, begin());
  }

  @Test
  void theEndOfAPartThatWasRefusedKeepsTheRecord() {
    begin();
    NativeTrials next = trials("1.0.0");
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin(next, PART, false));
    next.end(PART);
    next.close();
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
  }

  /** Whoever stops a process that hangs must not find it hanging again. */
  @Test
  void aCallThatDoesNotComeBackKeepsTheRecord() throws InterruptedException {
    NativeTrials trials = trials("1.0.0");
    begin(trials, PART, false);
    CountDownLatch called = new CountDownLatch(1);
    CountDownLatch back = new CountDownLatch(1);
    Thread.ofPlatform()
        .daemon()
        .start(() ->
            trials.call(
                PART,
                () -> {
                  called.countDown();
                  try {
                    back.await();
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  }
                }));
    assertTrue(called.await(1, TimeUnit.MINUTES));
    trials.close();
    back.countDown();
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
  }

  @Test
  void aCallThatFailsHasComeBack() {
    NativeTrials trials = trials("1.0.0");
    begin(trials, PART, false);
    assertThrows(
        IllegalStateException.class,
        () ->
            trials.call(
                PART,
                () -> {
                  throw new IllegalStateException();
                }));
    trials.close();
    assertEquals(Verdict.TRY, begin());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "[trial", "[trial]\n", "[trial]\nversion = 1\n", "other = 1\n"})
  void whatCannotBeUnderstoodIsARecord(String content) throws IOException {
    Files.writeString(file(), content);
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
    assertEquals(Verdict.TRY, begin(trials("1.0.0"), PART, true));
  }

  @Test
  void whatCannotBeReadIsARecordToo() throws IOException {
    Files.createDirectory(file());
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
    assertEquals(Verdict.NOT_RECORDED, begin(trials("1.0.0"), PART, true));
  }

  @Test
  void withoutARecordThereIsNoTrial() throws IOException {
    Systems.needPosix("no effect of the attribute \"read-only\" on what a directory takes");
    permit("r-x------");
    try {
      assertEquals(Verdict.NOT_RECORDED, begin());
      assertTrue(Files.notExists(file()));
    } finally {
      permit("rwx------");
    }
  }

  @Test
  void aRecordThatCannotBeTakenBackStays() throws IOException {
    Systems.needPosix("no effect of the attribute \"read-only\" on what a directory takes");
    NativeTrials trials = trials("1.0.0");
    begin(trials, PART, false);
    permit("r-x------");
    try {
      trials.end(PART);
      trials.close();
    } finally {
      permit("rwx------");
    }
    assertEquals(Verdict.ENDED_THE_APPLICATION, begin());
  }
}
