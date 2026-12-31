package orgami.app.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;

/**
 * What is above the note of a day: its week, its month and its year, which lead to their notes, and
 * the menu of the note; then the names of the day; then what {@link #setProperties} gives.
 */
final class NoteHead extends VBox {
  /** What the periods are made of. */
  private record Shown(LocalDate day, NotePreferences notes, DayOfWeek weekStart) {}

  private final Messages messages;
  private final VBox lines = new VBox();
  private final FlowPane periods = new FlowPane();
  private final Label dates = new Label();
  private final MenuButton menu;
  private final MenuItem inWiki;
  private final MenuItem source;
  private final MenuItem carryOver;
  private BiConsumer<NotePeriod, LocalDate> onPeriod = (_, _) -> {};
  private Shown shown;
  private Optional<PageSubject> note = Optional.empty();
  private Node properties;

  NoteHead(Messages messages, Commands commands, JournalNote.Owner owner) {
    this.messages = messages;
    getStyleClass().add("journal-head");
    lines.getStyleClass().add("journal-head-lines");
    periods.getStyleClass().add("journal-periods");
    dates.getStyleClass().add("journal-dates");
    dates.setWrapText(true);
    dates.setMinHeight(Region.USE_PREF_SIZE);
    setDates("");
    menu = new MenuButton(messages.text("journal.menu"), Icon.MORE.node());
    menu.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    menu.getStyleClass().addAll("icon-button", "journal-note-menu");
    menu.setAccessibleText(messages.text("journal.menu"));
    menu.setTooltip(new Tooltip(messages.text("journal.menu")));
    menu.setMinSize(USE_PREF_SIZE, USE_PREF_SIZE);
    inWiki = item("journal.menu.wiki", owner::openInWiki);
    source = item("journal.menu.source", owner::showSource);
    Command command = commands.get(CommandId.CARRY_OVER_OPEN_TASKS);
    carryOver = item(command);
    carryOver.setOnAction(_ -> owner.carryOver());
    // The reason can change while the command stays disabled.
    command.disabled().subscribe(_ -> sayCarryOver(command));
    menu.setOnShowing(_ -> sayCarryOver(command));
    menu.getItems().addAll(inWiki, source, item(commands.get(CommandId.REVEAL_FILE)), carryOver);
    HBox first = new HBox(periods, menu);
    first.getStyleClass().add("journal-head-first");
    HBox.setHgrow(periods, Priority.ALWAYS);
    lines.getChildren().addAll(first, dates);
    getChildren().add(lines);
  }

  private MenuItem item(String key, Consumer<PageSubject> action) {
    MenuItem item = new MenuItem(messages.text(key));
    item.setMnemonicParsing(false);
    item.setDisable(true);
    item.setOnAction(_ -> note.ifPresent(action));
    return item;
  }

  /** The command is for the file of the page, which is that of the note while the head is there. */
  private static MenuItem item(Command command) {
    MenuItem item = new MenuItem(command.title());
    item.setMnemonicParsing(false);
    item.disableProperty().bind(command.disabled());
    item.setOnAction(_ -> command.run());
    return item;
  }

  /** Says under the name of the command why it does nothing, if so. */
  private void sayCarryOver(Command command) {
    carryOver.setText(
        command.title() + command.disabledReason().map(reason -> "\n" + reason).orElse(""));
  }

  void align(double side) {
    if (getPadding().getLeft() != side) {
      setPadding(new Insets(0, side, 0, side));
    }
  }

  void setOnPeriod(BiConsumer<NotePeriod, LocalDate> action) {
    onPeriod = action;
  }

  ObservableList<MenuItem> menuItems() {
    return menu.getItems();
  }

  void setDates(String names) {
    dates.setText(names);
    dates.setVisible(!names.isEmpty());
    dates.setManaged(!names.isEmpty());
  }

  void setProperties(Node node) {
    if (properties != null) {
      lines.getChildren().remove(properties);
    }
    properties = node;
    if (node != null) {
      lines.getChildren().add(node);
    }
  }

  void show(LocalDate day, JournalPage.Note of, SessionState state) {
    note =
        of instanceof JournalPage.Note.There(PageSubject subject)
            ? Optional.of(subject)
            : Optional.empty();
    inWiki.setDisable(note.isEmpty());
    source.setDisable(note.isEmpty());
    boolean any = !(of instanceof JournalPage.Note.None);
    menu.setVisible(any);
    carryOver.setVisible(day.equals(state.today()));
    Shown wanted =
        new Shown(day, state.preferences().notes(), state.preferences().agenda().weekStart());
    // The links that are there keep the keyboard.
    if (!wanted.equals(shown)) {
      shown = wanted;
      showPeriods();
    }
  }

  private void showPeriods() {
    int number =
        JournalPeriod.of(NotePeriod.WEEK, shown.day(), shown.weekStart()).isoWeek().number();
    Map<NotePeriod, String> titles = new EnumMap<>(NotePeriod.class);
    titles.put(NotePeriod.WEEK, messages.text("months.week", String.valueOf(number)));
    titles.put(NotePeriod.MONTH, new DateWords(messages, shown.day()).monthName(shown.day()));
    titles.put(NotePeriod.YEAR, String.valueOf(shown.day().getYear()));
    periods.getChildren().clear();
    titles.forEach((period, title) -> {
      if (!periods.getChildren().isEmpty()) {
        Label between = new Label("·");
        between.getStyleClass().add("journal-period-between");
        between.setAccessibleRole(AccessibleRole.NODE);
        periods.getChildren().add(between);
      }
      periods.getChildren().add(period(period, title));
    });
  }

  private Node period(NotePeriod period, String title) {
    String word = period.word();
    if (shown.notes().of(period).mode() == NotePreferences.PeriodMode.OFF) {
      Label off = new Label(title);
      off.getStyleClass().add("journal-period-off");
      String why = messages.text("journal.period.off." + word);
      off.setTooltip(new Tooltip(why));
      off.setAccessibleHelp(why);
      return off;
    }
    Hyperlink link = new Hyperlink(title);
    link.getStyleClass().add("journal-period");
    String what = messages.text("journal.period.open." + word);
    link.setTooltip(new Tooltip(what));
    link.setAccessibleHelp(what);
    LocalDate day = shown.day();
    link.setOnAction(_ -> {
      link.setVisited(false);
      onPeriod.accept(period, day);
    });
    return link;
  }
}
