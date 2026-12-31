package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SkinBase;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/**
 * Draws a {@link YearView}. Each month keeps its 31 days, of which those it has not are hidden, so
 * another year moves nodes and changes no text on them. Where the window is too small for days that
 * can be read, the year scrolls.
 */
final class YearSkin extends SkinBase<YearView> {
  private static final double MIN_THUMB = 32;

  private final Messages messages;
  private final List<Month> months = new ArrayList<>();

  /** One for all the days, as only one is in sight at a time. */
  private final Tooltip tooltip = new Tooltip();

  /** All the months, moved up by what is scrolled. */
  private final Pane content = new Pane();

  private final Rectangle clip = new Rectangle();
  private final ScrollBar scrollBar = new ScrollBar();
  private YearModel model = YearModel.EMPTY;
  private YearGeometry geometry = YearGeometry.of(1, 1, 1, 1);

  /** The day marked as the cursor. */
  private Optional<YearDay> marked = Optional.empty();

  /** The nodes of a month. */
  private record Month(Label title, List<Label> names, List<YearDay> days) {}

  YearSkin(YearView view) {
    super(view);
    messages = view.messages();
    for (int i = 0; i < 12; i++) {
      months.add(month());
    }
    content.setManaged(false);
    content.setClip(clip);
    scrollBar.setOrientation(Orientation.VERTICAL);
    scrollBar.setFocusTraversable(false);
    scrollBar.setManaged(false);
    getChildren().setAll(content, scrollBar);

    registerChangeListener(view.modelProperty(), _ -> modelChanged());
    registerChangeListener(messages.datesProperty(), _ -> modelChanged());
    registerChangeListener(view.dayProperty(), _ -> dayChanged());
    registerChangeListener(scrollBar.valueProperty(), _ -> scroll());
    view.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    view.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    view.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    view.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    modelChanged();
  }

  private Month month() {
    Month month = new Month(label("year-month-title"), new ArrayList<>(), new ArrayList<>());
    for (int i = 0; i < 7; i++) {
      month.names().add(label("year-day-name"));
    }
    String role = messages.text("months.day.role");
    for (int i = 1; i <= 31; i++) {
      YearDay day = new YearDay(i, role);
      Tooltip.install(day, tooltip);
      day.addEventHandler(MouseEvent.MOUSE_ENTERED, _ -> tooltip.setText(day.getAccessibleText()));
      month.days().add(day);
    }
    content.getChildren().add(month.title());
    content.getChildren().addAll(month.names());
    content.getChildren().addAll(month.days());
    return month;
  }

  private static Label label(String styleClass) {
    Label label = new Label();
    label.getStyleClass().add(styleClass);
    label.setManaged(false);
    label.setMouseTransparent(true);
    return label;
  }

  // --- Drawing ---------------------------------------------------------------

  private void modelChanged() {
    model = getSkinnable().modelProperty().get();
    content.setVisible(!model.isEmpty());
    if (!model.isEmpty()) {
      DateWords words = new DateWords(messages, model.today());
      for (int i = 0; i < 12; i++) {
        show(months.get(i), YearMonth.of(model.year().getValue(), i + 1), words);
      }
    }
    markDay();
    getSkinnable().requestLayout();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  private void show(Month nodes, YearMonth month, DateWords words) {
    nodes.title().setText(words.month(month));
    for (int i = 0; i < 7; i++) {
      DayOfWeek day = model.weekStart().plus(i);
      nodes.names().get(i).setText(messages.text("day.initial." + day.getValue()));
    }
    for (int i = 0; i < 31; i++) {
      YearDay node = nodes.days().get(i);
      boolean exists = month.isValidDay(i + 1);
      node.setVisible(exists);
      if (exists) {
        LocalDate date = month.atDay(i + 1);
        node.show(date, model.density(date), name(date, words), model.today());
        node.setShaded(model.shaded().contains(date.getDayOfWeek()));
      }
    }
  }

  /** Returns what the tooltip and a screen reader say of a day. */
  private String name(LocalDate date, DateWords words) {
    int count = model.count(date);
    String title = words.title(date);
    for (String holiday : model.holidays(date)) {
      title =
          messages.text("calendar.day.name", title, messages.text("calendar.day.holiday", holiday));
    }
    return messages.text(
        "calendar.day.name",
        title,
        count == 0 ? messages.text("calendar.day.empty") : messages.count("count.entries", count));
  }

  @Override
  protected void layoutChildren(double x, double y, double width, double height) {
    double em = months.getFirst().title().getFont().getSize();
    double barWidth = scrollBar.prefWidth(-1);
    geometry = YearGeometry.of(width - barWidth, height, 1.25 * em, 2.6 * em);
    double overflow = Math.max(0, geometry.height() - height);
    scrollBar.setMax(overflow);
    scrollBar.setVisible(overflow > 0);
    scrollBar.setVisibleAmount(
        height <= 0
            ? 0
            : overflow * Math.max(height / geometry.height(), MIN_THUMB / Math.max(1, height)));
    scrollBar.setUnitIncrement(geometry.rowHeight());
    scrollBar.setBlockIncrement(Math.max(geometry.rowHeight(), height - geometry.rowHeight()));
    scrollBar.setValue(Math.clamp(scrollBar.getValue(), 0, overflow));
    scrollBar.resizeRelocate(x + width - barWidth, y, barWidth, height);
    clip.setWidth(width - barWidth);
    clip.setHeight(height);
    scroll();
    if (!model.isEmpty()) {
      for (int i = 0; i < 12; i++) {
        place(months.get(i), i);
      }
    }
  }

  private void place(Month nodes, int index) {
    double left = geometry.x(index);
    double top = geometry.y(index);
    double dayWidth = geometry.dayWidth();
    double row = geometry.rowHeight();
    nodes.title().resizeRelocate(left, top, 7 * dayWidth, row);
    for (int i = 0; i < 7; i++) {
      nodes.names().get(i).resizeRelocate(left + i * dayWidth, top + row, dayWidth, row);
    }
    int first = column(model.year().atMonth(index + 1).atDay(1));
    for (int i = 0; i < 31; i++) {
      int place = first + i;
      nodes
          .days()
          .get(i)
          .resizeRelocate(
              left + place % 7 * dayWidth, top + geometry.week(place / 7), dayWidth, row);
    }
  }

  /** Returns the place of a day in its week. */
  private int column(LocalDate day) {
    return Math.floorMod(day.getDayOfWeek().getValue() - model.weekStart().getValue(), 7);
  }

  private void scroll() {
    double scrolled = Math.round(scrollBar.getValue());
    content.relocate(0, -scrolled);
    clip.setY(scrolled);
  }

  // --- The cursor ------------------------------------------------------------

  private void dayChanged() {
    markDay();
    bringIntoView();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  private void markDay() {
    marked.ifPresent(day -> day.mark(false));
    marked = getSkinnable().dayProperty().get().filter(model::contains).map(this::node);
    marked.ifPresent(day -> day.mark(true));
  }

  private YearDay node(LocalDate day) {
    return months.get(day.getMonthValue() - 1).days().get(day.getDayOfMonth() - 1);
  }

  private void bringIntoView() {
    marked.ifPresent(day -> {
      double top = day.getLayoutY();
      double bottom = top + day.getHeight();
      if (top < scrollBar.getValue()) {
        scrollBar.setValue(top);
      } else if (bottom > scrollBar.getValue() + clip.getHeight()) {
        scrollBar.setValue(Math.min(scrollBar.getMax(), bottom - clip.getHeight()));
      }
    });
  }

  // --- Keyboard --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (!model.isEmpty() && !event.isAltDown() && goes(event)) {
      event.consume();
    }
  }

  /** Returns whether the key has an effect. */
  private boolean goes(KeyEvent event) {
    YearView view = getSkinnable();
    boolean ends = event.isShortcutDown();
    Optional<LocalDate> from = view.from();
    LocalDate next;
    switch (event.getCode()) {
      case HOME, END -> {
        boolean home = event.getCode() == KeyCode.HOME;
        LocalDate end = home ? model.year().atDay(1) : model.year().atDay(model.year().length());
        // A week that is partly in another year ends where this one does.
        next =
            ends
                ? end
                : from.map(day -> day.plusDays((home ? 0 : 6) - column(day)))
                    .map(day -> model.contains(day) ? day : end)
                    .orElse(null);
      }
      case LEFT, RIGHT, UP, DOWN, PAGE_UP, PAGE_DOWN -> {
        if (ends) {
          return false;
        }
        next =
            from.map(day ->
                    switch (event.getCode()) {
                      case LEFT -> day.minusDays(1);
                      case RIGHT -> day.plusDays(1);
                      case UP -> day.minusWeeks(1);
                      case DOWN -> day.plusWeeks(1);
                      case PAGE_UP -> day.minusYears(1);
                      default -> day.plusYears(1);
                    })
                .orElse(null);
      }
      case ENTER -> {
        Optional<LocalDate> day = view.dayProperty().get();
        if (ends || day.isEmpty()) {
          return false;
        }
        view.open(day.get());
        return true;
      }
      default -> {
        return false;
      }
    }
    view.moveTo(next == null ? firstDay() : next);
    return true;
  }

  /** The day at which the keyboard starts: today if it is in the year. */
  private LocalDate firstDay() {
    return model.contains(model.today()) ? model.today() : model.year().atDay(1);
  }

  // --- Pointer ---------------------------------------------------------------

  private void pressed(MouseEvent event) {
    getSkinnable().requestFocus();
    if (event.getButton() == MouseButton.PRIMARY && event.getTarget() instanceof YearDay day) {
      getSkinnable().moveTo(day.date());
    }
  }

  private void clicked(MouseEvent event) {
    // Once for a double click.
    if (event.getButton() == MouseButton.PRIMARY
        && event.isStillSincePress()
        && event.getClickCount() == 1
        && event.getTarget() instanceof YearDay day) {
      getSkinnable().open(day.date());
    }
  }

  private void scrolled(ScrollEvent event) {
    if (event.getDeltaY() != 0 && scrollBar.isVisible()) {
      scrollBar.setValue(
          Math.clamp(scrollBar.getValue() - event.getDeltaY(), 0, scrollBar.getMax()));
      event.consume();
    }
  }

  // --- Screen readers --------------------------------------------------------

  private Node nodeAt(int position) {
    return position >= 0 && position < model.counts().size()
        ? node(model.year().atDay(position + 1))
        : null;
  }

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> model.counts().size();
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? nodeAt(index) : null;
      case FOCUS_ITEM -> marked.orElse(null);
      case SELECTED_ITEMS -> FXCollections.observableArrayList(marked.stream().toList());
      case MULTIPLE_SELECTION -> false;
      case VERTICAL_SCROLLBAR -> scrollBar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  // --- Sizes -----------------------------------------------------------------

  /** The months adapt to any size; those of the children say nothing about the year. */
  @Override
  protected double computeMinWidth(double h, double t, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double w, double t, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double h, double t, double right, double bottom, double left) {
    return 700;
  }

  @Override
  protected double computePrefHeight(double w, double t, double right, double bottom, double left) {
    return 500;
  }
}
