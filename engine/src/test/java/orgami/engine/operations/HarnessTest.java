package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.SampleOperations.Fault;
import orgami.engine.preferences.Preferences;
import orgami.store.GateFailure.Reason;

/** The harness lets a right operation through and stops each kind of wrong one. */
class HarnessTest {
  private static final String FILE = "* a\nbody\n* b\nend";

  private static Harness.Result run(Operation operation) {
    return Harness.run(
        operation,
        Harness.file(Preferences.DEFAULTS, FILE),
        0,
        Preferences.DEFAULTS,
        LocalDateTime.of(2024, 2, 29, 14, 5));
  }

  private static List<Reason> stopped(Fault fault) {
    return assertInstanceOf(Harness.Result.Stopped.class, run(new SampleOperations.Wrong(fault)))
        .failures()
        .stream()
        .map(failure -> failure.reason())
        .distinct()
        .toList();
  }

  @Test
  void rightOperationsAreWritten() {
    assertEquals("* a\ntext\nbody\n* b\nend\n", written(new SampleOperations.Wrong(Fault.NONE)));
    assertEquals("* za\nbody\n* b\nend\n", written(new SampleOperations.Tick()));
    assertEquals(
        "* a\nDEADLINE: <2024-02-29 Thu>\nbody\n* b\nend\n", written(new SampleOperations.Date()));
  }

  private static String written(Operation operation) {
    return assertInstanceOf(Harness.Result.Written.class, run(operation)).after().text();
  }

  @Test
  void editOutsideItsRegionIsStopped() {
    assertTrue(stopped(Fault.ELSEWHERE).contains(Reason.EDIT_OUTSIDE_REGIONS));
  }

  @Test
  void wrongDeltaIsStopped() {
    assertEquals(List.of(Reason.HEADLINE_DIFFERS), stopped(Fault.DELTA));
  }

  @Test
  void forgottenFinalNewlineIsStopped() {
    assertEquals(List.of(Reason.FINAL_NEWLINE), stopped(Fault.FINAL_NEWLINE));
  }
}
