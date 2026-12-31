package orgami.app.journal;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.BiConsumer;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import orgami.app.links.LinkedFrom;
import orgami.engine.index.EntryInfo;

/** The name of an entry or of a file that has to do with a page, to go there. */
final class LinkRow extends Hyperlink {
  private final BiConsumer<Path, Optional<EntryInfo>> open;
  private LinkedFrom.Row row;

  LinkRow(BiConsumer<Path, Optional<EntryInfo>> open, LinkedFrom.Row row) {
    this.open = open;
    Region sign = new Region();
    sign.getStyleClass().add("page-link-sign");
    setGraphic(sign);
    getStyleClass().add("page-link");
    setMinWidth(0);
    setWrapText(true);
    setAccessibleRole(AccessibleRole.HYPERLINK);
    setTooltip(new Tooltip());
    setOnAction(_ -> follow());
    setOnKeyPressed(event -> {
      if (event.getCode() == KeyCode.ENTER) {
        event.consume();
        follow();
      }
    });
    show(row);
  }

  /** Has another place, which may be the same one in another state of the files. */
  void show(LinkedFrom.Row value) {
    row = value;
    setText(row.name());
    setAccessibleText(
        row.line().isEmpty()
            ? row.name() + ", " + row.place()
            : row.name() + ", " + row.place() + ", " + row.line());
    getTooltip().setText(row.line().isEmpty() ? row.place() : row.place() + "\n" + row.line());
  }

  private void follow() {
    setVisited(false);
    open.accept(row.file(), row.entry());
  }
}
