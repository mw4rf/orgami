package orgami.app.controls;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.css.CssMetaData;
import javafx.css.PseudoClass;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.StyleablePropertyFactory;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Skin;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.model.Selection;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.ListPreferences;

/**
 * The list of a view: entries under the titles of their groups, of which the current one stays in
 * sight (plan/UI.md §4). It shows an {@link AgendaList}, remembers what is selected, and hands what
 * the user asks for to a {@link RowIntent.Handler}; it changes nothing by itself.
 *
 * <p>Keys: arrows, Page Up and Down, Home and End, or the arrows with Command, move the focus; with
 * Shift they extend the selection; Command-A selects everything; Enter opens; letters go to the
 * next title that starts with them.
 *
 * <p>A list that has no entry to select, such as one of the reminders of the system, is scrolled by
 * the same keys; Right and Left unfold and fold the group of reminders that can be.
 *
 * <p>With {@link #setRowDrag}, the selected rows can be dragged out of the list with the pointer;
 * Escape gives them up.
 *
 * <p>The heights of the lines come from the stylesheet: {@code -og-row-height}, {@code
 * -og-group-height}, {@code -og-block-height} and {@code -og-body-height}.
 */
public final class AgendaListView extends Control {
  private static final PseudoClass LEAD = PseudoClass.getPseudoClass("lead");

  private static final StyleablePropertyFactory<AgendaListView> FACTORY =
      new StyleablePropertyFactory<>(Control.getClassCssMetaData());

  /** Whether the list shown is the one asked for. */
  public enum Status {
    READY,
    /** Another list is on its way. The current one, if there is one, stays in sight. */
    LOADING,
    /** The list could not be made. */
    FAILED
  }

  private final Messages messages;
  private final ObjectProperty<AgendaList> list =
      new SimpleObjectProperty<>(this, "list", AgendaList.EMPTY);
  private final ObjectProperty<Status> status =
      new SimpleObjectProperty<>(this, "status", Status.READY);
  private final ReadOnlyObjectWrapper<Selection> selection =
      new ReadOnlyObjectWrapper<>(this, "selection", Selection.NONE);
  private final StyleableProperty<Number> rowHeight =
      FACTORY.createStyleableNumberProperty(
          this, "rowHeight", "-og-row-height", view -> view.rowHeight, 32);
  private final StyleableProperty<Number> groupHeight =
      FACTORY.createStyleableNumberProperty(
          this, "groupHeight", "-og-group-height", view -> view.groupHeight, 36);
  private final StyleableProperty<Number> blockHeight =
      FACTORY.createStyleableNumberProperty(
          this, "blockHeight", "-og-block-height", view -> view.blockHeight, 44);
  private final StyleableProperty<Number> bodyHeight =
      FACTORY.createStyleableNumberProperty(
          this, "bodyHeight", "-og-body-height", view -> view.bodyHeight, 22);
  private final ReadOnlyObjectWrapper<ListPreferences> preferences =
      new ReadOnlyObjectWrapper<>(this, "preferences", ListPreferences.DEFAULTS);
  private String emptyText;
  private Branches branches;
  private RowDrag rowDrag;
  private boolean sortable = true;
  private RowIntent.Handler handler = intent -> {};
  private EntryMatches matches = EntryMatches.SAME_FILES;
  private boolean moving;
  private Optional<Node> source = Optional.empty();
  private Optional<Selection.Leaving> leaving = Optional.empty();

  public AgendaListView(Messages messages) {
    this.messages = messages;
    this.emptyText = messages.text("list.empty.text");
    getStyleClass().add("agenda-list");
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleText(messages.text("list.name"));
    setFocusTraversable(true);
    ListFocusRing.on(
        this, Bindings.createBooleanBinding(() -> selection.get().lead() >= 0, selection));
    // Density and text size may change while the list is shown.
    for (StyleableProperty<Number> height :
        List.of(rowHeight, groupHeight, blockHeight, bodyHeight)) {
      ((ObservableValue<?>) height).addListener((_, _, _) -> requestLayout());
    }
    list.addListener((_, before, after) -> {
      moving = true;
      Selection moved = selection.get().movedTo(before, after, matches);
      if (leaving.isPresent()) {
        Selection.Leaving.Step step = leaving.get().follow(selection.get(), moved, after, matches);
        leaving = step.then();
        moved = step.selection();
      }
      selection.set(moved);
      moving = false;
    });
  }

  public ObjectProperty<AgendaList> listProperty() {
    return list;
  }

  /** Takes what the preferences say of the look of the rows and of a click on them. */
  public void follow(ListPreferences value) {
    preferences.set(value);
  }

  ReadOnlyObjectProperty<ListPreferences> preferencesProperty() {
    return preferences.getReadOnlyProperty();
  }

  /** Shows a list that is ready, made from the same files as the one it replaces. */
  public void show(AgendaList value) {
    show(value, EntryMatches.SAME_FILES);
  }

  /**
   * Shows a list that is ready. What was selected still is, the lines in sight stay where they are,
   * and those that look the same are not drawn again.
   *
   * @param matches says what the entries of the list shown so far are in the new one
   */
  public void show(AgendaList value, EntryMatches matches) {
    this.matches = matches;
    list.set(value);
    this.matches = EntryMatches.SAME_FILES;
    status.set(Status.READY);
  }

  /** How the entries of the list before correspond to those of the list being set. */
  EntryMatches matches() {
    return matches;
  }

  /** Whether the selection changes because the list does, and not because the user moves it. */
  boolean isSelectionMoving() {
    return moving;
  }

  public ObjectProperty<Status> statusProperty() {
    return status;
  }

  public ReadOnlyObjectProperty<Selection> selectionProperty() {
    return selection.getReadOnlyProperty();
  }

  Selection getSelection() {
    return selection.get();
  }

  void select(Selection value) {
    selection.set(value);
  }

  /** Returns the selected rows, from the top. */
  public List<EntryRow> selectedRows() {
    return selection.get().in(list.get());
  }

  /** Selects the first row that a condition accepts and brings it into view. */
  public boolean select(Predicate<EntryRow> condition) {
    AgendaList rows = list.get();
    for (int i = 0; i < rows.size(); i++) {
      if (rows.items().get(i) instanceof EntryRow row && condition.test(row)) {
        select(Selection.only(i));
        return true;
      }
    }
    return false;
  }

  /**
   * Announces that the selected entries are about to go away, with those they contain. When their
   * files are read again, the row that takes their place is selected, even if the entries are
   * elsewhere in the list. {@link #keepSelected} takes it back.
   */
  public void leaveSelected() {
    leaving = Selection.Leaving.of(selection.get(), list.get());
  }

  /** The selected entries do not go away after all. */
  public void keepSelected() {
    leaving = Optional.empty();
  }

  /** Selects the rows of some entries and brings the first one into view. */
  public boolean select(Collection<EntryInfo> entries) {
    Set<EntryInfo> wanted = Collections.newSetFromMap(new IdentityHashMap<>());
    wanted.addAll(entries);
    AgendaList rows = list.get();
    Selection found = Selection.NONE;
    // The last one to be selected is the one that comes into view.
    for (int i = rows.size() - 1; i >= 0; i--) {
      if (rows.items().get(i) instanceof EntryRow row && wanted.contains(row.entry())) {
        found = found.toggle(i);
      }
    }
    if (found.size() > 0) {
      select(found);
    }
    return found.size() > 0;
  }

  /** Hands the open tasks and the finished ones of the selection to the handler. */
  public void toggleSelectedDone() {
    List<EntryRow> tasks =
        selectedRows().stream().filter(row -> row.keyword().isPresent()).toList();
    if (!tasks.isEmpty()) {
      emit(new RowIntent.ToggleDone(tasks));
    }
  }

  public void setHandler(RowIntent.Handler handler) {
    this.handler = handler;
  }

  /** Changes what is said of an empty list. To be called before the list is shown. */
  public void setEmptyText(String text) {
    emptyText = text;
  }

  String emptyText() {
    return emptyText;
  }

  /**
   * Says whether the list can be given another order, by its menu. To be called before it is shown.
   */
  public void setSortable(boolean value) {
    sortable = value;
  }

  boolean isSortable() {
    return sortable;
  }

  /** Makes the rows those of a tree, whose order is that of the file. */
  void setBranches(Branches value) {
    branches = value;
  }

  /** Returns nothing for a list that is not a tree. */
  Optional<Branches> branches() {
    return Optional.ofNullable(branches);
  }

  /** Lets the user drag rows to something else, and has those that cannot be dragged say why. */
  public void setRowDrag(RowDrag value) {
    rowDrag = value;
    requestLayout();
  }

  Optional<RowDrag> rowDrag() {
    return Optional.ofNullable(rowDrag);
  }

  void emit(RowIntent intent) {
    handler.handle(intent);
  }

  /** Emits an intent that comes from a place in a row. */
  void emit(RowIntent intent, Node place) {
    source = Optional.of(place);
    try {
      handler.handle(intent);
    } finally {
      source = Optional.empty();
    }
  }

  /** While an intent is handled: the part of a row that it comes from, to show a menu there. */
  public Optional<Node> intentSource() {
    return source;
  }

  /** Returns the row that the keyboard is on, if it is in sight. */
  public Optional<Node> leadRow() {
    return lookupAll(".entry-row").stream()
        .filter(row -> row.isVisible() && row.getPseudoClassStates().contains(LEAD))
        .findFirst();
  }

  Messages messages() {
    return messages;
  }

  /** Changes with the stylesheet; whole pixels, so that lines stay sharp. */
  ListGeometry.Heights heights() {
    return new ListGeometry.Heights(
        Math.round(rowHeight.getValue().doubleValue()),
        Math.round(groupHeight.getValue().doubleValue()),
        Math.round(blockHeight.getValue().doubleValue()),
        Math.round(bodyHeight.getValue().doubleValue()));
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new AgendaListSkin(this);
  }

  @Override
  protected List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
    return FACTORY.getCssMetaData();
  }
}
