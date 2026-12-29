package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.PeriodMark;
import orgami.app.model.RowIntent;

/** The periods that a block of a list can be given. */
final class PeriodMenu {
  private PeriodMenu() {}

  /** Returns the items for a block; none if it has no period. */
  static List<MenuItem> items(
      Messages messages, Optional<BlockTitle> title, RowIntent.Handler handler) {
    if (title.flatMap(BlockTitle::period).isEmpty()) {
      return List.of();
    }
    int block = title.get().block();
    String shown = title.get().period().get().dates();
    MenuItem heading = new MenuItem(messages.text("period.menu"));
    heading.setDisable(true);
    List<Choice> choices = new ArrayList<>();
    choices.add(
        new Choice(
            messages.text("period.default"),
            false,
            () -> handler.handle(new RowIntent.ChangePeriod(block, ""))));
    for (String preset : PeriodMark.PRESETS) {
      choices.add(
          new Choice(
              PeriodMark.name(preset, messages),
              preset.equals(shown),
              () -> handler.handle(new RowIntent.ChangePeriod(block, preset))));
    }
    MenuItem days = new MenuItem(messages.text("period.choose"));
    days.setOnAction(_ -> handler.handle(new RowIntent.ChooseDays(block)));
    List<MenuItem> items = new ArrayList<>(List.of(heading));
    items.addAll(ChoiceButton.items(choices));
    items.add(new SeparatorMenuItem());
    items.add(days);
    return items;
  }
}
