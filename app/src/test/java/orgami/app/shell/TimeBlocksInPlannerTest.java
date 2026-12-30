package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.util.List;
import java.util.Optional;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;

/** The same in the planner, where the column is there without being asked for. */
class TimeBlocksInPlannerTest extends TimeBlocksTest {
  @Override
  String layout() {
    return "[ui]\nlayout = \"planner\"\n";
  }

  /** From the grid, by the Tab key. */
  @Override
  void goToColumn() {
    awaitColumn();
    for (int i = 0; i < 6 && !fx(() -> column().isFocused()); i++) {
      HeadlessFx.type(KeyCode.TAB);
    }
  }

  @Override
  void makeRoom() {}

  @Override
  String images() {
    return "time-blocks-planner-";
  }

  @Override
  @Test
  void theColumnIsHiddenAtFirstAndListsWhatHasNoDate() {
    at =
        EntryWindow.of(
            files,
            Messages.load(Language.ENGLISH),
            "* TODO Walk\n* TODO Read\nSCHEDULED: <2024-03-01 Fri>\n* DONE Swim\n* Note\n",
            layout());
    assertRefused("In the days, the week and the month of the calendar only");
    for (CommandId view :
        List.of(
            CommandId.SHOW_DAY,
            CommandId.SHOW_THREE_DAYS,
            CommandId.SHOW_WEEK,
            CommandId.SHOW_MONTH)) {
      at.run(view);
      awaitCalendar();
      awaitColumn();
      assertTrue(fx(() -> at.workbench.column().node().isVisible()), view.action());
      assertRefused("Always shown in the Planner layout");
      assertEquals(List.of("Walk"), titles());
    }
    for (CommandId view : List.of(CommandId.SHOW_YEAR, CommandId.SHOW_LIST)) {
      at.run(view);
      awaitCalendar();
      assertFalse(fx(() -> at.workbench.column().node().isVisible()), view.action());
      assertRefused("In the days, the week and the month of the calendar only");
    }
    assertFalse(fx(() -> at.window.state().entriesColumn()));
  }

  private void assertRefused(String reason) {
    assertTrue(fx(() -> toggle().checked().get()));
    assertTrue(fx(() -> toggle().disabled().get()));
    assertEquals(Optional.of(reason), fx(() -> toggle().disabledReason()));
  }
}
