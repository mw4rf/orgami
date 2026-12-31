package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.scene.Node;
import orgami.app.calendar.DayMarker;
import orgami.app.controls.MonthPopover;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Lets the user go to a day with the small month or by typing a date. Its month has the marks of
 * the days, which follow the files as long as it is open. Used on the JavaFX Application Thread.
 */
final class DayPicker {
  private static final Log LOG = Log.of(DayPicker.class);

  private final MainWindow window;
  private final Background background;
  private final Messages messages;
  private final Supplier<DayMarker.Source> source;
  private final Consumer<LocalDate> go;
  private Optional<Open> open = Optional.empty();

  private record Open(MonthPopover popover, DayMarker marker) {}

  /**
   * @param source what the marks follow now
   * @param go is asked to show a day, once the popover is closed
   */
  DayPicker(
      MainWindow window,
      Background background,
      Messages messages,
      Supplier<DayMarker.Source> source,
      Consumer<LocalDate> go) {
    this.window = window;
    this.background = background;
    this.messages = messages;
    this.source = source;
    this.go = go;
  }

  /**
   * Opens the small month on a day.
   *
   * @param beside where it is, else it is in the middle of the window
   * @param typing whether it has a field for a date, which then has the keyboard
   */
  void open(LocalDate shown, Optional<Node> beside, boolean typing) {
    open.ifPresent(one -> one.popover().close());
    SessionState now = source.get().state();
    MonthPopover popover =
        new MonthPopover(
            messages,
            window.overlay(),
            new MonthPopover.Days(
                now.today(),
                shown,
                now.preferences().agenda().weekStart(),
                now.preferences().calendar().shadedDays()),
            typing,
            go);
    DayMarker marker =
        new DayMarker(
            background,
            popover.month()::setMarks,
            failure ->
                LOG.error("The marks of a month could not be found: {0}", LogValue.type(failure)));
    popover.month().monthProperty().addListener((_, _, _) -> mark());
    popover.setOnClosed(() -> {
      marker.cancel();
      open = Optional.empty();
    });
    open = Optional.of(new Open(popover, marker));
    mark();
    popover.open(beside);
  }

  /** Marks the days again, as the files or the filter may be others. */
  void mark() {
    open.ifPresent(one -> {
      List<LocalDate> range = one.popover().month().range();
      one.marker().mark(range.getFirst(), range.getLast(), source.get());
    });
  }

  /** The small month that is open, once it has its marks. */
  Optional<MonthPopover> shown() {
    return open.filter(one -> one.marker().isReady()).map(Open::popover);
  }
}
