package orgami.app.controls;

import java.util.BitSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.scene.layout.StackPane;
import orgami.app.i18n.Messages;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.Outline;
import orgami.app.model.RowIntent;
import orgami.app.model.Selection;
import orgami.engine.index.EntryInfo;

/**
 * The hierarchy of one file, which folds and unfolds (plan/UI.md §4). Its rows are those of an
 * {@link AgendaListView}, with one node for each line in sight, and are selected as there.
 *
 * <p>Keys beyond those of the list: Left folds, or goes to the entry around; Right unfolds, or goes
 * to the first entry inside; with Alt they do so for everything in the entry, as {@code *} does to
 * unfold; {@code +} and {@code -} unfold and fold. A click on the arrow folds, with Alt everything.
 */
public final class OutlineView extends StackPane {
  private final AgendaListView list;
  private Outline outline = Outline.EMPTY;
  private BitSet unfolded = new BitSet();
  private Consumer<BitSet> onFold = _ -> {};

  public OutlineView(Messages messages) {
    list = new AgendaListView(messages);
    list.getStyleClass().add("outline");
    list.setAccessibleText(messages.text("outline.name"));
    list.setBranches(
        (row, open, subtree) -> fold(outline.with(unfolded, row.entry(), open, subtree)));
    getStyleClass().add("outline-view");
    setMinSize(0, 0);
    getChildren().add(list);
  }

  /** The rows in sight, for what they have in common with the lists. */
  public AgendaListView list() {
    return list;
  }

  /**
   * Shows an outline that is ready. What was selected still is, unless it is gone; if it is folded,
   * the entry around it is selected.
   *
   * @param unfolded as {@link Outline} describes it
   * @param matches says what the entries shown so far are in the new outline
   */
  public void show(Outline value, BitSet unfolded, EntryMatches matches) {
    BitSet open = (BitSet) unfolded.clone();
    outline = value;
    this.unfolded = open;
    list.show(value.shown(open), matches.then(entry -> value.inSight(open, entry)));
  }

  /** What is unfolded now; to be kept and given back. */
  public BitSet unfolded() {
    return (BitSet) unfolded.clone();
  }

  /** Receives what is unfolded after the user has changed it. */
  public void setOnFold(Consumer<BitSet> action) {
    onFold = action;
  }

  public void foldAll() {
    fold(new BitSet());
  }

  public void unfoldAll() {
    fold(outline.everything());
  }

  private void fold(BitSet value) {
    if (!value.equals(unfolded)) {
      show(outline, value, EntryMatches.SAME_FILES);
      onFold.accept(unfolded());
    }
  }

  /** The same kind of selection as that of a list; {@link #selectedRows} gives the entries. */
  public ReadOnlyObjectProperty<Selection> selectionProperty() {
    return list.selectionProperty();
  }

  /** Returns the selected rows, from the top. */
  public List<EntryRow> selectedRows() {
    return list.selectedRows();
  }

  /** Selects the first row in sight that a condition accepts. */
  public boolean select(Predicate<EntryRow> condition) {
    return list.select(condition);
  }

  /** Selects nothing. */
  public void clearSelection() {
    list.select(Selection.NONE);
  }

  /** Unfolds what is around an entry of the outline that is shown, and selects its row. */
  public boolean reveal(EntryInfo entry) {
    return reveal(List.of(entry));
  }

  /** Does so for several entries. */
  public boolean reveal(List<EntryInfo> entries) {
    BitSet open = unfolded;
    for (EntryInfo entry : entries) {
      open = outline.revealing(open, entry);
    }
    fold(open);
    return list.select(entries);
  }

  public void setHandler(RowIntent.Handler handler) {
    list.setHandler(handler);
  }
}
