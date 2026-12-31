package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;

/**
 * Some days with their hours, whichever way the hours go: down in a {@link TimeGridView}, along
 * lines in a {@link WeekLineView}. The days, the gestures and what they ask for are the same, so an
 * owner can put the one in the place of the other. Each of them says what a method does with it.
 */
public sealed interface HoursView permits TimeGridView, WeekLineView {
  void show(TimeGridModel value, EntryMatches matches);

  ReadOnlyObjectProperty<TimeGridModel> modelProperty();

  ReadOnlyObjectProperty<GridCursor> selectionProperty();

  boolean select(Predicate<EntryRow> condition);

  void goTo(LocalDate day);

  /** Is on no day any more: that of the user is not among those that are shown. */
  void leave();

  /** How many times larger than usual the hours are, within the limits. */
  DoubleProperty zoomProperty();

  void zoomIn();

  void zoomOut();

  void resetZoom();

  void setHandler(RowIntent.Handler handler);

  void setDateChanges(CalendarChanges changes);

  void setOnCreate(Consumer<When> action);

  void bring(ComingEntries entries, double x, double y, boolean fine);

  Optional<TimeBlock> takeIn();

  void sendAway();

  void refuse(String why);
}
