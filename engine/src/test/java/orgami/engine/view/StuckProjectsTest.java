package orgami.engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.TasksDump;
import orgami.engine.preferences.ViewPreferences;

/** The built-in view, against {@code org-agenda-list-stuck-projects} on the same files. */
class StuckProjectsTest {
  static List<TasksDump> dumps() {
    return TasksDump.all("stuck");
  }

  @ParameterizedTest
  @MethodSource("dumps")
  void theViewListsWhatOrgListsInTheSameOrder(TasksDump dump) {
    ViewPreferences view =
        Views.of(dump.preferences()).stream()
            .filter(one -> one.name().equals("Stuck Projects"))
            .findFirst()
            .orElseThrow();

    ViewResult.Block block =
        new ViewEvaluator(dump.preferences(), (files, first, last, today) -> List.of())
            .evaluate(view, List.of(FileOutline.of(dump.file())), LocalDate.of(2026, 12, 28))
            .blocks()
            .getFirst();

    if (dump.lines().getFirst().startsWith("fails: ")) {
      assertEquals(List.of(new ViewProblem.NoNextAction()), block.problems());
      assertEquals(List.of(), block.groups());
    } else {
      assertFalse(dump.lines().isEmpty());
      assertEquals(
          dump.lines(),
          block.groups().stream()
              .flatMap(group -> group.rows().stream())
              .map(row -> "entry: " + (row.entry().line() + 1))
              .toList());
    }
  }
}
