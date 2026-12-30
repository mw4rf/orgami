package orgami.app.shell;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import orgami.app.controls.RowDrag;
import orgami.app.model.ListItem.EntryRow;

/**
 * Several places where the rows of a list can go. A row that one of them does not take is dragged
 * to the others. Used on the JavaFX Application Thread.
 */
final class RowDrags implements RowDrag {
  private final List<RowDrag> all;

  /** Those that take the row that is dragged. */
  private List<RowDrag> open = List.of();

  /**
   * @param all none of which is where another one is; the first one says why a row stays
   */
  RowDrags(List<RowDrag> all) {
    this.all = List.copyOf(all);
  }

  @Override
  public Optional<String> obstacle(EntryRow row) {
    return all.stream().flatMap(drag -> drag.obstacle(row).stream()).findFirst();
  }

  @Override
  public void refused(EntryRow row, String obstacle) {
    all.getFirst().refused(row, obstacle);
  }

  @Override
  public boolean grab(EntryRow row) {
    open = all.stream().filter(drag -> drag.obstacle(row).isEmpty()).toList();
    for (RowDrag drag : all) {
      if (!drag.grab(row)) {
        // Once is enough.
        break;
      }
    }
    return !open.isEmpty();
  }

  @Override
  public void move(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    each(drag -> drag.move(rows, sceneX, sceneY, fine));
  }

  @Override
  public void drop(List<EntryRow> rows) {
    each(drag -> drag.drop(rows));
  }

  @Override
  public void cancel() {
    all.forEach(RowDrag::cancel);
  }

  private void each(Consumer<RowDrag> action) {
    open.forEach(action);
  }
}
