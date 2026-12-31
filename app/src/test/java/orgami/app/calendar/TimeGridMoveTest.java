package orgami.app.calendar;

import java.time.LocalDateTime;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.scene.control.Control;
import orgami.app.i18n.Messages;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;

/** Entries moved and resized in the time grid. */
class TimeGridMoveTest extends MoveScenarios {
  /** Makes the grid that the cases run on. */
  TimeGridView grid(Messages messages, Supplier<LocalDateTime> clock) {
    return new TimeGridView(messages, clock);
  }

  @Override
  Hours make(Messages messages, Supplier<LocalDateTime> clock) {
    TimeGridView view = grid(messages, clock);
    return new Hours() {
      @Override
      public Control control() {
        return view;
      }

      @Override
      public void setDateChanges(CalendarChanges changes) {
        view.setDateChanges(changes);
      }

      @Override
      public void show(TimeGridModel model, EntryMatches matches) {
        view.show(model, matches);
      }

      @Override
      public boolean select(Predicate<EntryRow> condition) {
        return view.select(condition);
      }

      @Override
      public GridCursor cursor() {
        return view.selectionProperty().get();
      }

      @Override
      public TimeGridModel model() {
        return view.modelProperty().get();
      }

      @Override
      public DateGestures gestures() {
        return view.gestures();
      }

      @Override
      public double hour() {
        return view.hourHeight();
      }

      @Override
      public boolean isTurned() {
        return false;
      }
    };
  }

  @Override
  String imageName() {
    return "time-grid";
  }
}
