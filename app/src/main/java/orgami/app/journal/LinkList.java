package orgami.app.journal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import javafx.scene.Node;
import javafx.scene.control.Label;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.engine.index.EntryInfo;

/** The names of the pages that links lead to or come from, each of which leads there. */
final class LinkList {
  private final Messages messages;
  private final BiConsumer<Path, Optional<EntryInfo>> open;
  private final PartList node;

  /** Those in sight, which are used again so that the keyboard stays where it is. */
  private final List<LinkRow> links = new ArrayList<>();

  LinkList(
      Messages messages,
      Node title,
      BiConsumer<Path, Optional<EntryInfo>> open,
      Runnable elsewhere) {
    this.messages = messages;
    this.open = open;
    node = new PartList(title, elsewhere);
    node.getStyleClass().add("link-list");
  }

  PartList node() {
    return node;
  }

  /** Shows what the pages link to, then what links to them. */
  void show(LinkedPages pages) {
    List<LinkedFrom.Row> from = pages.from().rows();
    List<Node> rows = new ArrayList<>(links(pages.to(), from));
    if (!from.isEmpty()) {
      Label title = new Label(messages.text("page.links"));
      title.getStyleClass().add("part-subtitle");
      rows.add(pages.to().size(), title);
    }
    int others = pages.from().total() - from.size();
    if (others > 0) {
      rows.add(TaskList.remark(messages.count("backlinks.more", others)));
    }
    put(rows);
  }

  /** Shows all of them together, each once. */
  void showTogether(LinkedPages pages) {
    put(new ArrayList<>(links(pages.all(), List.of())));
  }

  private void put(List<Node> rows) {
    if (rows.isEmpty()) {
      rows.add(TaskList.remark(messages.text("agenda.panel.no-page")));
    }
    node.setRows(rows);
  }

  private List<LinkRow> links(List<LinkedFrom.Row> first, List<LinkedFrom.Row> then) {
    List<LinkedFrom.Row> all = new ArrayList<>(first);
    all.addAll(then);
    while (links.size() > all.size()) {
      links.removeLast();
    }
    for (int i = 0; i < all.size(); i++) {
      if (i < links.size()) {
        links.get(i).show(all.get(i));
      } else {
        links.add(new LinkRow(open, all.get(i)));
      }
    }
    return links;
  }
}
