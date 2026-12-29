package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.Column;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.RowIntent;

/** The orders that a block of a list can be given. */
final class SortMenu {
  /** The criteria that every view knows (plan/CONFIG.md §7). */
  private static final List<String> CRITERIA =
      List.of("priority", "scheduled", "deadline", "closed", "title", "category", "keyword");

  private SortMenu() {}

  /** Returns the items of the menu for the block that a line belongs to. */
  static List<MenuItem> items(
      Messages messages, AgendaList list, int index, RowIntent.Handler handler) {
    int block = blockAt(list, index);
    List<MenuItem> items = new ArrayList<>();
    MenuItem heading = new MenuItem(messages.text("sort.menu"));
    heading.setDisable(true);
    items.add(heading);
    items.add(item(messages.text("sort.default"), block, "", handler));
    items.add(new SeparatorMenuItem());
    for (String criterion : CRITERIA) {
      items.add(item(messages.text("sort." + criterion), block, criterion, handler));
    }
    for (Column column : list.columnsAt(index)) {
      items.add(item(column.label(), block, column.key(), handler));
    }
    return items;
  }

  private static MenuItem item(
      String text, int block, String criterion, RowIntent.Handler handler) {
    MenuItem item = new MenuItem(text);
    // A name of the user may contain an underscore, which is not a mnemonic.
    item.setMnemonicParsing(false);
    item.setOnAction(event -> handler.handle(new RowIntent.Sort(block, criterion)));
    return item;
  }

  private static int blockAt(AgendaList list, int index) {
    for (int i = index; i >= 0; i--) {
      if (list.items().get(i) instanceof BlockTitle title) {
        return title.block();
      }
      if (list.items().get(i) instanceof GroupTitle title) {
        return title.block();
      }
    }
    return 0;
  }
}
