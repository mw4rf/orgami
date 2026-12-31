package orgami.app.shell;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.RowDrag;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayHours;
import orgami.app.journal.JournalPage;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.theme.Icon;
import orgami.app.views.WriterChanges;
import orgami.app.write.SelectedEntry;
import orgami.engine.operations.When;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/**
 * Has the Journal show the part Schedule of its day as hours, where entries are moved, stretched
 * and made as in the calendar, and where the lines of the other parts can be dragged. Used on the
 * JavaFX Application Thread.
 */
final class JournalHours {
  /**
   * What the window keeps.
   *
   * @param on whether the hours are shown
   * @param zoom the one of the hours of the calendar
   */
  record Kept(BooleanProperty on, DoubleProperty zoom) {}

  private final JournalPage page;
  private final Messages messages;

  /**
   * @param inSight whether the Journal is
   * @param create is told of the date of a new entry that the user asks for at an empty place
   */
  JournalHours(
      JournalPage page,
      Messages messages,
      Commands commands,
      Kept kept,
      WriterChanges changes,
      ObservableBooleanValue inSight,
      Consumer<When> create) {
    this.page = page;
    this.messages = messages;
    DayHours hours = page.hours();
    hours.onProperty().bindBidirectional(kept.on());
    hours.grid().zoomProperty().bindBidirectional(kept.zoom());
    hours.setDateChanges(changes);
    hours.setOnCreate(create);
    commands.on(
        CommandId.TOGGLE_JOURNAL_HOURS,
        () -> kept.on().set(!kept.on().get()),
        Bindings.createBooleanBinding(
            () -> inSight.get() && page.hasSchedule(), inSight, page.dayProperty()),
        messages.text("palette.reason.no-schedule"));
    commands.checkedWhile(CommandId.TOGGLE_JOURNAL_HOURS, kept.on());
    page.setPartAction(
        NamedPart.SCHEDULE, toggle(commands.get(CommandId.TOGGLE_JOURNAL_HOURS), kept.on()));
  }

  private ToggleButton toggle(Command command, BooleanProperty on) {
    ToggleButton button = new ToggleButton(messages.text("journal.hours"), Icon.CLOCK.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(Region.USE_PREF_SIZE);
    button.getStyleClass().addAll("icon-button", "hours-toggle");
    button.setAccessibleText(messages.text("journal.hours"));
    button.setTooltip(new Tooltip(messages.text("journal.hours")));
    button.setOnAction(_ -> {
      // What is shown decides, not the click.
      button.setSelected(on.get());
      command.run();
    });
    on.subscribe(button::setSelected);
    return button;
  }

  /** Where the lines of the other parts are given a time. */
  RowDrag place(WriterChanges changes, EntryActions actions) {
    return new RowDrag() {
      @Override
      public Optional<String> obstacle(EntryRow row) {
        return TimeBlocks.obstacle(row, changes, messages);
      }

      @Override
      public void refused(EntryRow row, String obstacle) {
        actions.refuse(EntryDates.SET_DATE, new SelectedEntry(row.entry()), obstacle);
      }

      @Override
      public void move(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
        page.bringToHours(rows, sceneX, sceneY, fine);
      }

      @Override
      public void drop(List<EntryRow> rows) {
        page.hours()
            .takeIn()
            .ifPresent(block ->
                actions.drop(rows.stream().map(EntryRow::entry).distinct().toList(), block));
      }

      @Override
      public void cancel() {
        page.hours().sendAway();
      }
    };
  }
}
