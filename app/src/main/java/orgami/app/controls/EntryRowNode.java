package orgami.app.controls;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.DateMark;
import orgami.app.model.ListItem.Branch;
import orgami.app.model.ListItem.CellText;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.TagMark;
import orgami.engine.preferences.ListPreferences.DoneStyle;

/** The node of an entry. It shows one row after another while the list scrolls. */
final class EntryRowNode extends ListLine {
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
  private static final PseudoClass BLOCKED = PseudoClass.getPseudoClass("blocked");
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass LEAD = PseudoClass.getPseudoClass("lead");
  private static final PseudoClass HIGHEST = PseudoClass.getPseudoClass("highest");
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
  private static final PseudoClass LINK = PseudoClass.getPseudoClass("link");
  private static final PseudoClass NUMBER = PseudoClass.getPseudoClass("number");
  private static final PseudoClass CONTEXT = PseudoClass.getPseudoClass("context");
  private static final PseudoClass HEADING = PseudoClass.getPseudoClass("heading");
  private static final double TAG_GAP = 4;
  private static final double WIDEST_TOOLTIP = 480;

  /** Part of the room of a title that its tags may take when both do not fit. */
  private static final double TAG_SHARE = 0.4;

  private final Messages messages;

  /** Only rows of a hierarchy have one. */
  private Disclosure disclosure;

  private final StateMark state = new StateMark();
  private final KeywordBadge keyword = new KeywordBadge();
  private final Label priority = new Label();
  private final InlineTitle title = new InlineTitle();
  private final List<TagPill> tags = new ArrayList<>();
  private final TagPill moreTags = new TagPill();
  private final Label category = new Label();

  /** Only rows of habits have one. */
  private HabitGraphNode habit;

  private final List<CellLabel> cells = new ArrayList<>();

  /** Where the dates share one place, the first of these that the row has is shown. */
  private static final List<DateMark.Kind> DATES =
      List.of(
          DateMark.Kind.DEADLINE,
          DateMark.Kind.SCHEDULED,
          DateMark.Kind.OTHER,
          DateMark.Kind.CLOSED);

  private final Map<DateMark.Kind, DateLabel> dates = new EnumMap<>(DateMark.Kind.class);

  /** Why the row cannot be dragged. Only a list whose rows can be dragged says it. */
  private Tooltip obstacle;

  private EntryRow row;
  private DoneStyle doneStyle;
  private RowLayout layout;
  private int index;
  private boolean selected;

  /** The value of a property. Its tooltip has what the column may be too narrow for. */
  private static final class CellLabel extends Label {
    private final Tooltip whole = new Tooltip();

    CellLabel() {
      getStyleClass().add("row-cell");
      whole.setWrapText(true);
      whole.setMaxWidth(WIDEST_TOOLTIP);
    }

    void show(Optional<CellText> value) {
      setText(value.map(CellText::text).orElse(""));
      String full = value.map(CellText::full).orElse("");
      whole.setText(full);
      setTooltip(full.isEmpty() ? null : whole);
      pseudoClassStateChanged(INVALID, value.filter(CellText::invalid).isPresent());
      pseudoClassStateChanged(NUMBER, value.filter(CellText::number).isPresent());
      pseudoClassStateChanged(LINK, value.filter(CellText::link).isPresent());
    }
  }

  EntryRowNode(Messages messages) {
    super("entry-row");
    this.messages = messages;
    priority.getStyleClass().add("priority-mark");
    category.getStyleClass().add("row-category");
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    look(DoneStyle.DIM);
    getChildren().addAll(state, keyword, priority, title, moreTags, category);
    for (DateMark.Kind kind : DateMark.Kind.values()) {
      DateLabel label = new DateLabel(kind);
      dates.put(kind, label);
      getChildren().add(label);
    }
  }

  EntryRow row() {
    return row;
  }

  /** Chooses how the title looks when the task is finished. */
  void look(DoneStyle style) {
    if (doneStyle != style) {
      if (doneStyle != null) {
        getStyleClass().remove("done-" + doneStyle.word());
      }
      doneStyle = style;
      getStyleClass().add("done-" + style.word());
    }
  }

  /** Takes another place, or another row that looks the same: no text changes. */
  void place(int index, EntryRow row, RowLayout layout) {
    this.index = index;
    this.row = row;
    if (!layout.equals(this.layout)) {
      this.layout = layout;
      requestLayout();
    }
  }

  void show(int index, EntryRow row, RowLayout layout) {
    this.index = index;
    this.row = row;
    this.layout = layout;
    boolean done = row.done();
    pseudoClassStateChanged(DONE, done);
    pseudoClassStateChanged(BLOCKED, row.blocked());

    row.branch().ifPresent(this::show);
    state.setVisible(row.keyword().isPresent());
    state.show(done, messages.text(done ? "row.done.unmark" : "row.done.mark"));
    keyword.setVisible(row.keyword().isPresent());
    row.keyword()
        .ifPresent(mark -> {
          keyword.show(mark);
          keyword.setAccessibleText(messages.text("row.change-state", mark.word()));
        });
    priority.setVisible(row.priority().isPresent());
    row.priority()
        .ifPresent(mark -> {
          priority.setText(mark.text());
          priority.pseudoClassStateChanged(HIGHEST, mark.highest());
        });
    title.show(row.title());
    for (int i = tags.size(); i < row.tags().size(); i++) {
      TagPill pill = new TagPill();
      tags.add(pill);
      getChildren().add(pill);
    }
    for (int i = 0; i < row.tags().size(); i++) {
      TagMark tag = row.tags().get(i);
      tags.get(i).show(tag);
    }
    category.setText(row.category().orElse(""));
    if (habit == null && row.habit().isPresent()) {
      habit = new HabitGraphNode();
      getChildren().add(habit);
    }
    row.habit().ifPresent(mark -> habit.show(mark));
    for (int i = cells.size(); i < row.cells().size(); i++) {
      CellLabel cell = new CellLabel();
      cells.add(cell);
      getChildren().add(cell);
    }
    for (int i = 0; i < cells.size(); i++) {
      cells
          .get(i)
          .show(i < row.cells().size() ? Optional.of(row.cells().get(i)) : Optional.empty());
    }
    row.dates().forEach(mark -> dates.get(mark.kind()).show(mark));
    setAccessibleText(described());
    requestLayout();
  }

  /** Says, or no longer says, why the row stays where it is. */
  void explain(Optional<String> reason) {
    if (obstacle != null) {
      Tooltip.uninstall(this, obstacle);
      obstacle = null;
    }
    reason.ifPresent(text -> {
      obstacle = new Tooltip(text);
      obstacle.setWrapText(true);
      obstacle.setMaxWidth(WIDEST_TOOLTIP);
      Tooltip.install(this, obstacle);
    });
    setAccessibleText(described());
  }

  /** What a screen reader says of the row: the entry, that it has to wait, why it stays. */
  private String described() {
    String text =
        row.blocked() ? row.description() + ", " + messages.text("row.blocked") : row.description();
    return obstacle == null ? text : text + ". " + obstacle.getText();
  }

  private void show(Branch branch) {
    if (disclosure == null) {
      disclosure = new Disclosure();
      getChildren().add(disclosure);
    }
    boolean parent = branch.state() != Branch.State.LEAF;
    boolean open = branch.state() == Branch.State.OPEN;
    disclosure.setVisible(parent);
    disclosure.show(open, messages.text(open ? "outline.fold" : "outline.unfold"));
    // What gives the file its structure, and is no task.
    pseudoClassStateChanged(HEADING, parent && row.keyword().isEmpty());
    pseudoClassStateChanged(CONTEXT, branch.context());
  }

  void mark(boolean selected, boolean lead) {
    if (this.selected != selected) {
      this.selected = selected;
      pseudoClassStateChanged(SELECTED, selected);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }
    pseudoClassStateChanged(LEAD, lead);
  }

  @Override
  protected void layoutChildren() {
    double height = getHeight();
    double titleX = layout.titleX();
    if (row.branch().isPresent()) {
      titleX = placeBranch(row.branch().get(), height);
    } else {
      centre(state, RowLayout.PADDING, RowLayout.STATE_WIDTH, height);
      centre(keyword, layout.keywordX(), keyword.prefWidth(-1), height);
      centre(priority, layout.priorityX(), layout.priorityWidth(), height);
    }
    placeTitleAndTags(titleX, height);
    if (habit != null) {
      habit.setVisible(row.habit().isPresent() && layout.habitWidth() > 0);
      centre(habit, layout.habitX(), layout.habitWidth(), height);
    }
    place(category, layout.categoryX(), layout.categoryWidth(), height);
    for (int i = 0; i < cells.size(); i++) {
      boolean room = i < layout.cells().size();
      place(
          cells.get(i),
          room ? layout.cells().get(i) : 0,
          room ? layout.cellWidths().get(i) : 0,
          height);
    }
    boolean free = true;
    for (DateMark.Kind kind : DATES) {
      double x = layout.dateX(kind);
      boolean shown = free && x >= 0 && row.date(kind).isPresent();
      DateLabel date = dates.get(kind);
      date.setVisible(shown);
      if (shown) {
        date.resizeRelocate(x, 0, layout.dateWidth(), height);
        free = !layout.sharedDates();
      }
    }
  }

  /**
   * Places what is before the title one after the other: under a margin, columns would leave holes
   * where an entry has no keyword.
   *
   * @return where the title starts
   */
  private double placeBranch(Branch branch, double height) {
    double x = layout.disclosureX(branch.depth());
    disclosure.resizeRelocate(x, 0, RowLayout.DISCLOSURE_WIDTH, height);
    x += RowLayout.DISCLOSURE_WIDTH + RowLayout.TREE_GAP;
    if (row.keyword().isPresent()) {
      centre(state, x, RowLayout.STATE_WIDTH, height);
      x += RowLayout.STATE_WIDTH + RowLayout.TREE_GAP;
      double width = Math.ceil(keyword.prefWidth(-1));
      centre(keyword, x, width, height);
      x += width + RowLayout.GAP;
    }
    if (row.priority().isPresent()) {
      centre(priority, x, layout.priorityWidth(), height);
      x += layout.priorityWidth() + RowLayout.GAP;
    }
    return x;
  }

  private void placeTitleAndTags(double titleX, double height) {
    double room = Math.max(0, titleEnd() - titleX);
    double titleWidth = title.prefWidth(-1);
    double tagRoom = Math.max(room * TAG_SHARE, room - titleWidth - RowLayout.GAP);
    int count = row.tags().size();
    int shown = count;
    double left = placeTags(shown, tagRoom, height);
    while (left < 0) {
      left = placeTags(--shown, tagRoom, height);
    }
    moreTags.setVisible(shown < count);
    for (int i = 0; i < tags.size(); i++) {
      tags.get(i).setVisible(i < shown);
    }
    double titleEnd = count > 0 ? left - RowLayout.GAP : titleEnd();
    title.resizeRelocate(titleX, 0, Math.max(0, titleEnd - titleX), height);
  }

  private double titleEnd() {
    return layout.titleEnd(row.habit().isPresent());
  }

  /**
   * Places the first tags against the end of the title, then how many others there are.
   *
   * @return where they start, or -1 if they take more than their room; without any tag they always
   *     fit
   */
  private double placeTags(int shown, double room, double height) {
    double x = titleEnd();
    if (shown < row.tags().size()) {
      moreTags.showRest(messages.text("list.more-tags", row.tags().size() - shown));
      moreTags.applyCss();
      double width = Math.ceil(moreTags.prefWidth(-1));
      x -= width;
      centre(moreTags, x, width, height);
      x -= TAG_GAP;
    }
    for (int i = shown - 1; i >= 0; i--) {
      double width = Math.ceil(tags.get(i).prefWidth(-1));
      x -= width;
      centre(tags.get(i), x, width, height);
      x -= TAG_GAP;
    }
    double left = x + TAG_GAP;
    return shown == 0 || titleEnd() - left <= room ? left : -1;
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case INDEX -> index;
      case SELECTED -> selected;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  /** Gives a node its own height, in the middle of the row. */
  static void centre(Node node, double x, double width, double height) {
    double own = Math.min(node.prefHeight(-1), height);
    node.resizeRelocate(x, Math.round((height - own) / 2), width, own);
  }

  private static void place(Region node, double x, double width, double height) {
    node.setVisible(width > 0);
    if (width > 0) {
      node.resizeRelocate(x, 0, width, height);
    }
  }
}
