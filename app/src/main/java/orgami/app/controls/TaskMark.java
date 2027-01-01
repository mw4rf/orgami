package orgami.app.controls;

import java.util.Optional;
import javafx.scene.layout.StackPane;
import orgami.app.theme.Icon;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;

/**
 * How the state of a task is drawn, in the lines of a day and at the headings of a page: a ring for
 * a task that is planned at a time and a box for another one, with a check once it is done.
 */
public final class TaskMark {
  private TaskMark() {}

  /** Draws a mark in a state, in place of what it had. */
  public static void draw(StackPane mark, boolean round, boolean done) {
    mark.getStyleClass().removeAll("day-mark", "day-mark-box", "day-mark-round", "day-mark-done");
    mark.getStyleClass().addAll("day-mark", round ? "day-mark-round" : "day-mark-box");
    if (done) {
      mark.getStyleClass().add("day-mark-done");
      mark.getChildren().setAll(Icon.CHECK.node());
    } else {
      mark.getChildren().clear();
    }
  }

  /** Whether the mark of a task is a ring: whether its scheduled date has a time. */
  public static boolean isRound(Optional<PlanningLine> planning) {
    return planning
        .flatMap(line -> line.pair(PlanningKeyword.SCHEDULED))
        .flatMap(pair -> pair.timestamp())
        .filter(node -> hasTime(node.value()))
        .isPresent();
  }

  private static boolean hasTime(OrgTimestamp timestamp) {
    return switch (timestamp) {
      case DateStamp date -> date.start().isPresent();
      case DateRange range -> range.start().start().isPresent();
      default -> false;
    };
  }
}
