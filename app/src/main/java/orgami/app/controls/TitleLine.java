package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.BodyLine;
import orgami.app.model.ListItem.Column;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.FileText;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.Notice;
import orgami.app.model.ListItem.ReminderTitle;
import orgami.app.model.ListItem.TotalRow;

/** The node of a line that is not an entry: title of a block or of a group, total, notice. */
final class TitleLine extends ListLine {
  private static final List<String> KINDS =
      List.of("block-title", "group-title", "total-row", "list-notice", "list-problem");
  private static final PseudoClass STICKY = PseudoClass.getPseudoClass("sticky");
  private static final PseudoClass NUMBER = PseudoClass.getPseudoClass("number");
  private static final double COUNT_GAP = 10;

  /** Where the name of a list of reminders starts: as the titles in it that have no date. */
  private static final double LIST_NAME_X =
      ReminderLine.MARK_X + ReminderMark.SIZE + ReminderLine.GAP;

  /** The name of a column, which sorts by it when it is clicked. */
  static final class ColumnLabel extends Label {
    private int block;
    private String key = "";

    ColumnLabel() {
      getStyleClass().add("column-label");
    }

    int block() {
      return block;
    }

    String key() {
      return key;
    }
  }

  /** The period of a block, which opens the menu of the others when it is clicked. */
  static final class PeriodLabel extends Label {
    private BlockTitle title;

    PeriodLabel() {
      getStyleClass().add("period-label");
      setVisible(false);
    }

    BlockTitle title() {
      return title;
    }

    private void show(ListItem item) {
      title = item instanceof BlockTitle block && block.period().isPresent() ? block : null;
      // The mark says that there is a menu, as on a button that has one.
      setText(title == null ? "" : title.period().get().text() + " \u25be");
      setVisible(title != null);
    }
  }

  private final Label name = new Label();
  private final PeriodLabel period = new PeriodLabel();
  private final Label detail = new Label();
  private final Label value = new Label();
  private final List<ColumnLabel> columns = new ArrayList<>();

  /** The colour of a list of reminders; null before there is one. */
  private Region color;

  /** The arrow of a group of reminders that folds; null before there is one. */
  private Disclosure arrow;

  private ListItem item;
  private RowLayout layout;
  private int columnCount;

  /** The column that the total of this line adds up. */
  private OptionalInt added = OptionalInt.empty();

  TitleLine() {
    super("title-line");
    name.getStyleClass().add("line-name");
    detail.getStyleClass().add("line-detail");
    value.getStyleClass().add("line-value");
    getChildren().addAll(name, detail, value, period);
  }

  ListItem item() {
    return item;
  }

  /** Follows the width of the list; no text changes. */
  void place(RowLayout layout) {
    if (!layout.equals(this.layout)) {
      this.layout = layout;
      requestLayout();
    }
  }

  /**
   * @param labels the columns whose names this line shows
   * @param sticky whether it stays at the top while its rows pass under it
   */
  void show(ListItem item, RowLayout layout, List<Column> labels, boolean sticky) {
    this.item = item;
    this.layout = layout;
    period.show(item);
    showSigns(item);
    pseudoClassStateChanged(STICKY, sticky);
    int block = 0;
    added =
        switch (item) {
          case GroupTitle title -> title.column();
          case TotalRow total -> total.column();
          default -> OptionalInt.empty();
        };
    switch (item) {
      case BlockTitle title -> {
        block = title.block();
        show("block-title", title.title(), "", "");
        title
            .period()
            .ifPresent(mark -> setAccessibleText((title.title() + " " + mark.text()).strip()));
      }
      case GroupTitle title -> {
        block = title.block();
        show("group-title", title.name(), title.count(), title.total().orElse(""));
      }
      case ReminderTitle title -> {
        show("group-title", title.name(), title.count(), "");
        setAccessibleText(title.description());
      }
      case TotalRow total -> show("total-row", total.label(), total.notice(), total.value());
      case Notice notice ->
          show(
              notice.kind() == Notice.Kind.PROBLEM ? "list-problem" : "list-notice",
              notice.text(),
              "",
              "");
      case FileText text -> show("group-title", text.title(), "", "");
      case EntryRow _, EventRow _, ListItem.ReminderRow _, BodyLine _ ->
          throw new IllegalArgumentException("this line has another node");
    }
    columnCount = labels.size();
    while (columns.size() < columnCount) {
      ColumnLabel label = new ColumnLabel();
      columns.add(label);
      getChildren().add(label);
    }
    for (int i = 0; i < columnCount; i++) {
      ColumnLabel label = columns.get(i);
      label.block = block;
      label.key = labels.get(i).key();
      label.setText(labels.get(i).label());
      label.pseudoClassStateChanged(NUMBER, labels.get(i).number());
    }
    requestLayout();
  }

  /** Most lists have none of these signs: they are made for the first title that has one. */
  private void showSigns(ListItem item) {
    boolean colored = item instanceof ReminderTitle list && list.tint().isPresent();
    if (colored && color == null) {
      color = new Region();
      color.getStyleClass().add("list-color");
      color.setMouseTransparent(true);
      getChildren().add(color);
    }
    if (color != null) {
      color.setVisible(colored);
      if (item instanceof ReminderTitle list) {
        list.tint().ifPresent(tint -> tint.apply(color));
      }
    }
    boolean folds = item instanceof ReminderTitle group && group.fold() != ReminderTitle.Fold.NONE;
    if (folds && arrow == null) {
      arrow = new Disclosure();
      getChildren().add(arrow);
    }
    if (arrow != null) {
      arrow.setVisible(folds);
      if (item instanceof ReminderTitle group) {
        arrow.show(group.fold() == ReminderTitle.Fold.OPEN, group.description());
      }
    }
  }

  private void show(String kind, String nameText, String detailText, String valueText) {
    if (!getStyleClass().contains(kind)) {
      getStyleClass().removeAll(KINDS);
      getStyleClass().add(kind);
    }
    name.setText(nameText);
    detail.setText(detailText);
    value.setText(valueText);
    setAccessibleText(String.join(" ", nameText, detailText, valueText).strip());
  }

  @Override
  protected void layoutChildren() {
    if (layout == null) {
      // The title that stays exists before the first list does.
      return;
    }
    double height = getHeight();
    double left = RowLayout.PADDING;
    double right = layout.width() - RowLayout.PADDING;
    boolean withColumns = columnCount > 0 && !layout.cells().isEmpty();
    for (int i = 0; i < columns.size(); i++) {
      boolean shown = i < columnCount && i < layout.cells().size();
      columns.get(i).setVisible(shown);
      if (shown) {
        columns.get(i).resizeRelocate(layout.cells().get(i), 0, layout.cellWidths().get(i), height);
      }
    }
    // Under the names of the columns there is no room for the total at the right end.
    if (withColumns) {
      right = layout.cells().getFirst() - RowLayout.GAP;
    } else if (added.isPresent() && added.getAsInt() < layout.cells().size()) {
      // Under the values that it adds up, which end on the right of their column.
      int column = added.getAsInt();
      right = layout.cells().get(column) + layout.cellWidths().get(column);
    }
    if (item instanceof ReminderTitle) {
      left = LIST_NAME_X;
      double middle = ReminderLine.MARK_X + ReminderMark.SIZE / 2;
      if (color != null) {
        double size = ReminderMark.SIZE;
        color.resizeRelocate(ReminderLine.MARK_X, Math.round((height - size) / 2), size, size);
      }
      if (arrow != null) {
        double size = RowLayout.DISCLOSURE_WIDTH;
        arrow.resizeRelocate(middle - size / 2, 0, size, height);
      }
    }
    double valueWidth = value.getText().isEmpty() ? 0 : Math.ceil(value.prefWidth(-1));
    // A line has one of them at most.
    Label beside = period.isVisible() ? period : detail;
    double detailWidth = beside.getText().isEmpty() ? 0 : Math.ceil(beside.prefWidth(-1));
    value.setVisible(valueWidth > 0);
    value.resizeRelocate(right - valueWidth, 0, valueWidth, height);
    double end = valueWidth > 0 ? right - valueWidth - COUNT_GAP : right;
    double nameWidth =
        Math.min(
            Math.ceil(name.prefWidth(-1)),
            end - left - (detailWidth > 0 ? detailWidth + COUNT_GAP : 0));
    name.resizeRelocate(left, 0, Math.max(0, nameWidth), height);
    detail.setVisible(beside == detail && detailWidth > 0);
    double at = name.getText().isEmpty() ? left : left + Math.max(0, nameWidth) + COUNT_GAP;
    beside.resizeRelocate(at, 0, Math.max(0, Math.min(detailWidth, end - at)), height);
  }
}
