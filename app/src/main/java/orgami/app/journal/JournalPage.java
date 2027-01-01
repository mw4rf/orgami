package orgami.app.journal;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import orgami.app.calendar.DayMarker;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.RowDrag;
import orgami.app.history.ChangedThatDay;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.model.DayReminders;
import orgami.app.model.EntryMatches;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.journal.PeriodJournal;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.preferences.NotePeriod;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The home page of the journal layout (plan/UI.md §3, Journal, as the journal of a day): the row of
 * the week, the column of the day and its note. The note stays while lines are selected; the page
 * of an entry takes its place when it is opened, until {@link #showNote}. In a page without room
 * for both, the note is under the column.
 *
 * <p>It shows what {@link #show} gives it and writes nothing. The day, and what may happen while a
 * text is edited, belong to its {@link Owner}. Used on the JavaFX Application Thread.
 */
public final class JournalPage extends Region implements PaneHost {
  private static final Log LOG = Log.of(JournalPage.class);
  private static final PseudoClass STACKED = PseudoClass.getPseudoClass("stacked");

  // In units of the size of the text.
  private static final double FOLD = 40;
  private static final double COLUMN_LEAST = 18;
  private static final double COLUMN_MOST = 26;
  private static final double COLUMN_SHARE = 0.34;

  /** The part of the height that the lines have when the page is under them. */
  private static final double STACKED_SHARE = 0.4;

  /** The part of the height that the note of a period has at most over the days. */
  private static final double NOTE_SHARE = 0.55;

  /** What there is of the note of a day. */
  public sealed interface Note {
    record There(PageSubject subject) implements Note {}

    /** It can be created. */
    record Missing() implements Note {}

    record Refused(String reason) implements Note {}

    /** The preferences want no notes for days. */
    record None() implements Note {}
  }

  /** What the page asks of the window. */
  public interface Owner {
    /** Goes to a day, once the text that is edited may be left. */
    void goTo(LocalDate day);

    /**
     * Runs something once the text that is edited may be left, and shows the page again. If the
     * user keeps the text, nothing happens.
     */
    void leave(Runnable then);

    /** Another line is selected, or the same one is another entry of a new state. */
    void selected();

    /** Marks a task done, or opens it again. */
    void toggle(EntryInfo entry);

    void showMenu(EntryInfo entry, Node place);

    void showEvent(SystemEvent event, Node place);

    /** Shows what there is to know of a reminder of the system, as of an event. */
    default void showReminder(SystemReminder reminder, Node place) {}

    Note note(LocalDate day, SessionState state);

    /** Whether an entry marks the day it was closed too, as in the calendar. */
    boolean countsClosed();

    /** The user has chosen another level, which is shown by {@link #setLevel}. */
    default void choose(JournalLevel level) {}

    /** What the days one under another ask. */
    default DayStream.Owner days() {
      return DayStream.Owner.NONE;
    }

    /** What the weeks, the months and the years ask. */
    default Periods periods() {
      return Periods.NONE;
    }

    /** Goes where something under the note leads, once the text that is edited may be left. */
    void open(UnderNote.Target target);
  }

  /** What a week, a month or a year asks of the window. */
  public interface Periods {
    /** Says what there is of the note of the period that a day is in; the week is that of ISO. */
    Note note(NotePeriod kind, LocalDate day, SessionState state);

    /**
     * Makes the page that this note would be, off the JavaFX Application Thread; nothing if there
     * is one meanwhile.
     */
    Optional<PageContent> draft(NotePeriod kind, LocalDate day, SessionState state);

    /** Goes to a day at another level, once the text that is edited may be left. */
    void open(JournalLevel level, LocalDate day);

    /** Leads to the setting that turns the notes of a kind of period on. */
    void showSetting(NotePeriod kind);

    /** Does nothing: for a page without periods. */
    Periods NONE =
        new Periods() {
          @Override
          public Note note(NotePeriod kind, LocalDate day, SessionState state) {
            return new Note.None();
          }

          @Override
          public Optional<PageContent> draft(NotePeriod kind, LocalDate day, SessionState state) {
            return Optional.empty();
          }

          @Override
          public void open(JournalLevel level, LocalDate day) {}

          @Override
          public void showSetting(NotePeriod kind) {}
        };
  }

  /**
   * The line that is selected.
   *
   * @param part where it stands; nothing for an entry that was not chosen among the lines
   * @param nth which of the lines of the entry in the part it is, as there may be several
   */
  private record Selected(EntryInfo entry, Optional<Part> part, int nth) {
    @Override
    public String toString() {
      return "Selected[" + nth + "]";
    }
  }

  /** What the lines are made of. */
  private record Asked(LocalDate day, Filter filter, SessionState state) {
    @Override
    public String toString() {
      return "Asked[" + day + "]";
    }
  }

  private final JournalHistory history = new JournalHistory();
  private final ReadOnlyBooleanWrapper canGoBack = new ReadOnlyBooleanWrapper(this, "canGoBack");
  private final ReadOnlyBooleanWrapper canGoForward =
      new ReadOnlyBooleanWrapper(this, "canGoForward");
  private final Messages messages;
  private final Owner owner;
  private final Background.Slot slot;
  private final WeekRow week;
  private final DayMarker marker;
  private final DayColumn column;
  private final DayHours hours;
  private final ReadOnlyBooleanWrapper hasSchedule =
      new ReadOnlyBooleanWrapper(this, "hasSchedule");
  private final PartFolds folds;
  private final Region line = new Region();
  private final PagePane pane;

  /** What is linked to the day, and the same day of earlier years. */
  private final UnderNotePane under;

  /** All that is under the note of the day: the lists of the links, then what changed that day. */
  private final VBox underAll = new VBox();

  /** Above the page of an entry: goes back to the note. */
  private final StackPane backRow = new StackPane();

  /** What is above the note. */
  private final StackPane noteHead = new StackPane();

  /** Null until {@link #setJournalNote}. */
  private JournalNote note;

  private final Supplier<LocalDateTime> clock;

  /** What is under the note of the day; null if nothing is. */
  private ChangedThatDay changes;

  /** For the size of the text. */
  private final Text unit = new Text(" ");

  private EventSource events = EventSource.NONE;
  private Asked asked;
  private final ReadOnlyObjectWrapper<Optional<JournalDay>> shown =
      new ReadOnlyObjectWrapper<>(this, "day", Optional.empty());

  /** What gives the tasks left in the notes before a day. */
  private BiFunction<LocalDate, SessionState, List<EarlierTask>> earlier = (_, _) -> List.of();

  private Optional<Selected> selected = Optional.empty();

  /** Whether the page of the selected entry is in the place of the note. */
  private boolean opened;

  /** Whether the selected line is open in its place, with what is under it. */
  private boolean unfolded;

  /** Whether the lines had the keyboard last, and not the text beside them. */
  private boolean inLines;

  /** In the place of the column and the note; null for a day. */
  private Node level;

  /** Whether the selected line is one of an earlier state, whatever is loaded. */
  private boolean stale;

  /** What is done if the lines that are awaited do not have the selected entry; else null. */
  private Runnable otherwise;

  /** What is done if it has, together with {@link #otherwise}. */
  private Runnable onSelected = () -> {};

  /** The level All: the days one under another. */
  private final DayStream days;

  /** The levels Week, Month and Year. */
  private final PeriodLevel periods;

  /** Their cells in the row; null before one is shown. */
  private PeriodCells periodCells;

  private JournalLevel chosen = JournalLevel.DAY;

  /** Whether the days one under another were shown before, and have their place. */
  private boolean placed;

  /** The months of these days. */
  private MonthCells months;

  /** The date of the place that {@link #step} has gone to, until it is shown. */
  private Optional<LocalDate> returning = Optional.empty();

  private LocalDate today = LocalDate.EPOCH;

  private boolean busy;
  private boolean failed;

  /** Whether the marks of a week could not be found. */
  private boolean unmarked;

  /**
   * @param folds the parts of the day that the user has folded or unfolded, as {@link
   *     #foldsProperty} had them
   */
  public JournalPage(
      Background background,
      Messages messages,
      Commands commands,
      Supplier<LocalDateTime> clock,
      Set<String> folds,
      PagePane.Owner paneOwner,
      Owner owner) {
    this.messages = messages;
    this.owner = owner;
    this.clock = clock;
    this.slot = background.slot();
    getStyleClass().add("journal-page");
    week =
        new WeekRow(
            messages,
            commands.get(CommandId.GO_BACK),
            commands.get(CommandId.GO_FORWARD),
            commands.get(CommandId.SHOW_SMALL_MONTH),
            commands.get(CommandId.GO_TODAY),
            owner::goTo,
            owner::choose);
    marker =
        new DayMarker(
            background,
            week::setMarks,
            failure -> {
              unmarked = true;
              LOG.error("The marks of a week could not be found: {0}", LogValue.type(failure));
            });
    hours = new DayHours(background, messages, clock, new HoursOwner());
    this.folds = new PartFolds(folds);
    column =
        new DayColumn(
            messages,
            clock,
            this.folds,
            hours,
            new DayColumn.Requests() {
              @Override
              public void select(int wanted) {
                JournalPage.this.select(wanted);
              }

              @Override
              public void unfold(int wanted, boolean open) {
                JournalPage.this.unfold(wanted, open);
              }

              @Override
              public void open(EntryLine line) {
                openEntry(line.entry());
              }

              @Override
              public boolean back() {
                return goBack();
              }

              @Override
              public void leaveLines() {
                if (!opened) {
                  dropSelected();
                }
              }

              @Override
              public void toggle(EntryLine line) {
                if (line.row().keyword().isPresent()) {
                  owner.leave(() -> owner.toggle(line.entry()));
                }
              }

              @Override
              public void menu(EntryLine line, Node place) {
                // The commands of the menu are for what is selected.
                if (selected.filter(one -> one.entry() == line.entry()).isPresent()) {
                  owner.showMenu(line.entry(), place);
                }
              }

              @Override
              public void show(EventRow event, Node place) {
                owner.showEvent(event.event(), place);
              }

              @Override
              public void show(ReminderRow reminder, Node place) {
                owner.showReminder(reminder.reminder(), place);
              }
            });
    pane = new PagePane(background, messages, paneOwner);
    under = new UnderNotePane(background, messages, paneOwner::backlinks, owner::open);
    putUnder(under);
    pane.setBelowAll(underAll);
    pane.setHome(new PageView.Where(messages.text("topbar.tab.show-journal"), this::showNote));
    line.getStyleClass().add("journal-line");
    unit.setVisible(false);
    unit.setManaged(false);
    Button back = new Button(messages.text("journal.back"), Icon.BACK.node());
    back.getStyleClass().addAll("quiet-button", "journal-back");
    back.setOnAction(_ -> showNote());
    backRow.getStyleClass().add("journal-back-row");
    backRow.getChildren().add(back);
    noteHead.getStyleClass().add("journal-note-head");
    pane.addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE && opened && !pane.isEditor()) {
            event.consume();
            showNote();
          }
        });
    column
        .list()
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            inLines = true;
          }
        });
    pane.focusWithinProperty()
        .subscribe(focused -> {
          if (focused) {
            inLines = false;
          }
        });
    hours
        .grid()
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            inLines = true;
          }
        });
    hours.onProperty().subscribe(this::showHours);
    shown.subscribe(this::findSchedule);
    days = new DayStream(background, messages, clock, owner.days());
    months = new MonthCells(messages, List.of());
    days.datesProperty()
        .addListener((_, _, now) -> {
          months = new MonthCells(messages, now);
          showMonths();
        });
    days.dayProperty()
        .addListener((_, _, now) -> {
          // To scroll is no step: the place of these days goes with them.
          if (chosen == JournalLevel.ALL) {
            now.ifPresent(history::follow);
          }
          showMonths();
        });
    pane.setHeightOfContent();
    periods =
        new PeriodLevel(
            background,
            messages,
            clock,
            pane,
            owner.days(),
            new Periods() {
              @Override
              public Note note(NotePeriod kind, LocalDate day, SessionState state) {
                return owner.periods().note(kind, day, state);
              }

              @Override
              public Optional<PageContent> draft(
                  NotePeriod kind, LocalDate day, SessionState state) {
                return owner.periods().draft(kind, day, state);
              }

              @Override
              public void open(JournalLevel to, LocalDate day) {
                // One comes back to the row that one has left by.
                history.follow(day);
                owner.periods().open(to, day);
              }

              @Override
              public void showSetting(NotePeriod kind) {
                owner.periods().showSetting(kind);
              }
            },
            this::showParts);
    getChildren()
        .addAll(
            week, column, periods.column(), line, backRow, noteHead, pane, periods.days(), unit);
    showParts();
  }

  /** Sets where the events and the reminders of the system come from. */
  public void setEvents(EventSource value) {
    events = value;
  }

  // --- What the parts of the page are given ----------------------------------

  /**
   * Puts an action at the right of the head of a part of the day, which stays there whatever the
   * lines are; null for none. A part without lines is not shown, and neither is its action.
   */
  public void setPartAction(Part part, Node action) {
    column.setAction(part, action);
  }

  /**
   * Sets what is under the line that is open, over the whole width of the column. It is asked when
   * a line is opened and when the lines are made again, for that line; see {@link #showUnderLine}.
   */
  public void setUnderLine(Function<EntryLine, Optional<Node>> value) {
    column.setUnderLine(value);
  }

  /** Asks again for what is under the line that is open. */
  public void showUnderLine() {
    column.showUnderLine();
  }

  /** Sets what shows the note of the day, with its head and what is under it. */
  void setJournalNote(JournalNote value) {
    note = value;
    setNoteHead(value.head());
  }

  /** Has a line, or something that is under it, in sight. */
  public void reveal(Node node) {
    column.reveal(node);
  }

  /** Leaves what is under the open line for the line, as the Tab key would. */
  public void returnToLine() {
    column.focusLines();
  }

  /** Closes the line that is open, and keeps it selected. */
  public void closeLine() {
    unfolded = false;
    markSelected();
  }

  /** Leaves what is under the open line for the next line; false if there is none. */
  public boolean goToNextLine() {
    return column.goToNextLine();
  }

  /**
   * Sets where the lines of the day can be dragged to, whatever their part. A target implements
   * {@link RowDrag}; several are one with {@code RowDrags}.
   *
   * @param stays why a line is not dragged anywhere, in words for the user, whatever the places say
   */
  public void setRowDrag(RowDrag places, Function<EntryLine, Optional<String>> stays) {
    column.setRowDrag(places, stays);
  }

  /** The day of the row of the week at a place of the scene. */
  public Optional<LocalDate> weekDayAt(double sceneX, double sceneY) {
    return chosen == JournalLevel.DAY ? week.dayAt(sceneX, sceneY) : Optional.empty();
  }

  /** Marks the day of the row of the week that something would be dropped on; nothing for none. */
  public void markWeekDay(Optional<LocalDate> day) {
    week.setTarget(day);
  }

  /**
   * Puts something above the note of the day. It is not there while the page of an entry is, nor
   * while it is invisible.
   */
  public void setNoteHead(Node node) {
    noteHead.getChildren().setAll(node);
    node.visibleProperty().subscribe(_ -> showParts());
  }

  /**
   * Sets what gives the open tasks left in the notes before a day. It is asked in the background,
   * and only if the day lists them. The days that the Agenda lists have the same tasks: this is the
   * one place to set.
   */
  public void setEarlier(BiFunction<LocalDate, SessionState, List<EarlierTask>> value) {
    earlier = value;
    days.setEarlier(value);
    periods.setEarlier(value);
    showEvents();
  }

  /**
   * Puts another level of the journal under the row of the week, in the place of the column and the
   * note of a day; nothing for the day.
   */
  public void showLevel(Optional<Node> node) {
    if (level != null) {
      getChildren().remove(level);
    }
    level = node.orElse(null);
    if (level != null) {
      getChildren().add(level);
    }
    showParts();
  }

  /** The day that is in sight, once it is made; nothing while another one is awaited. */
  public ReadOnlyObjectProperty<Optional<JournalDay>> dayProperty() {
    return shown.getReadOnlyProperty();
  }

  public Optional<JournalDay> day() {
    return shown.get();
  }

  /** The parts of the day that the user has folded, or unfolded if they are folded at first. */
  public ReadOnlyObjectProperty<Set<String>> foldsProperty() {
    return folds.toggledProperty();
  }

  /** The same for the other lists of a day, which fold together with this one. */
  PartFolds folds() {
    return folds;
  }

  /**
   * Sets how much of the journal is shown, from the next {@link #show} on. The text that is written
   * must have been left. The days one under another keep their place meanwhile.
   */
  public void setLevel(JournalLevel wanted) {
    if (wanted != chosen) {
      chosen = wanted;
      periods.leave();
      if (wanted.period().isPresent()) {
        // The pane is for the note of the period.
        selectNone();
        under.hide();
      }
      findSchedule();
      week.showLevel(wanted);
      showLevel(wanted == JournalLevel.ALL ? Optional.of(days) : Optional.empty());
    }
  }

  public JournalLevel level() {
    return chosen;
  }

  /** The days one under another, which are in sight at the level All only. */
  public DayStream stream() {
    return days;
  }

  /** Goes to a day among those one under another, which is a place of its own to come back to. */
  public void scrollTo(LocalDate day) {
    visit(chosen, days.nearestTo(day).orElse(day));
    days.scrollTo(day);
  }

  /** Goes to the days of another month, before or after the one in sight. */
  public void stepMonths(int count) {
    days.dayProperty().get().ifPresent(day -> scrollTo(months.step(day, count)));
  }

  /**
   * @param back the day of the place that one comes back to. The days are there already if they
   *     were not scrolled since, and then nothing moves.
   */
  private void showDays(
      LocalDate day, Optional<LocalDate> back, Filter filter, SessionState state) {
    today = state.today();
    Optional<LocalDate> there = days.dayProperty().get();
    if (!placed || back.isPresent() && !back.equals(there)) {
      placed = true;
      days.scrollTo(back.orElse(day));
    }
    // Another state of the files is no place.
    if (history.current().filter(place -> place.level() == chosen).isEmpty()) {
      visit(chosen, there.orElse(day));
    }
    days.show(state, filter);
    showMonths();
  }

  private void showMonths() {
    if (chosen == JournalLevel.ALL) {
      week.show(months, days.dayProperty().get().orElse(today), today);
    }
  }

  /**
   * The week, the month or the year that is in sight, once it is made; nothing at another level.
   */
  public Optional<PeriodJournal> period() {
    return chosen.period().flatMap(_ -> periods.journalProperty().get());
  }

  private void showPeriod(LocalDate day, Filter filter, SessionState state, Optional<Node> editor) {
    NotePeriod kind = chosen.period().orElseThrow();
    DayOfWeek weekStart = state.preferences().agenda().weekStart();
    JournalPeriod period = JournalPeriod.of(kind, day, weekStart);
    if (history
        .current()
        .filter(place -> place.level() == chosen && period.contains(place.date()))
        .isPresent()) {
      // Another day of the same period is no other place.
      history.follow(day);
    } else {
      visit(chosen, day);
    }
    if (periodCells == null || !periodCells.isOf(kind, weekStart)) {
      periodCells = new PeriodCells(messages, kind, weekStart);
    }
    week.show(periodCells, day, state.today());
    periods.show(period, day, filter, state, owner.countsClosed());
    // What adds an entry is for the note of a day.
    note.hide();
    periods.showNote(editor);
    pane.setLinksListed(true);
  }

  private void showParts() {
    boolean isDay = level == null && chosen == JournalLevel.DAY;
    boolean isPeriod = level == null && chosen.period().isPresent();
    column.setVisible(isDay);
    periods.column().setVisible(isPeriod);
    periods.days().setVisible(isPeriod && periods.hasDays());
    line.setVisible(isDay || isPeriod);
    pane.setVisible(isDay || isPeriod);
    backRow.setVisible(isDay && opened);
    noteHead.setVisible(
        isDay && !opened && noteHead.getChildren().stream().anyMatch(Node::isVisible));
    requestLayout();
  }

  /** Adds a part under the note of the day, below those that are there. */
  private void putUnder(Node part) {
    underAll.getChildren().add(part);
    part.visibleProperty().addListener((_, _, _) -> showUnderAll());
    showUnderAll();
  }

  /** The place under the note is there while one of its parts is. */
  private void showUnderAll() {
    boolean any = underAll.getChildren().stream().anyMatch(Node::isVisible);
    underAll.setVisible(any);
    underAll.setManaged(any);
  }

  /** Puts what was changed on the day under its note. */
  public void setChanges(ChangedThatDay value) {
    changes = value;
    putUnder(value);
    // Nothing is read for a day that is not in sight.
    sceneProperty()
        .addListener((_, _, scene) -> {
          if (scene == null) {
            changes.showNothing();
          }
        });
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Shows a day in a state of the session. The line that was selected stays selected on the same
   * day.
   *
   * @param editor what is in the place of the page while a text is edited
   */
  public void show(LocalDate day, Filter filter, SessionState state, Optional<Node> editor) {
    Optional<LocalDate> back = returning;
    returning = Optional.empty();
    switch (chosen) {
      case DAY -> showDay(day, filter, state, editor);
      case WEEK, MONTH, YEAR -> showPeriod(day, filter, state, editor);
      case ALL -> showDays(day, back, filter, state);
    }
  }

  private void showDay(LocalDate day, Filter filter, SessionState state, Optional<Node> editor) {
    visit(chosen, day);
    Asked wanted = new Asked(day, filter, state);
    boolean otherDay = asked == null || !asked.day().equals(day);
    week.show(day, state.today(), state.preferences().agenda().weekStart());
    marker.mark(
        week.range().getFirst(),
        week.range().getLast(),
        new DayMarker.Source(state, filter, owner.countsClosed(), DayMarker.ALL));
    column.showDay(day, state.today(), filter.names(messages));
    column.setShowsNow(state.preferences().calendar().hours().showNow());
    if (otherDay) {
      selected = Optional.empty();
      opened = false;
      unfolded = false;
      otherwise = null;
      // Those of another day are not left there.
      shown.set(Optional.empty());
      column.clear();
    }
    if (!wanted.equals(asked) || stale) {
      asked = wanted;
      stale = false;
      load();
    }
    if (editor.isEmpty()) {
      showText();
    } else if (opened) {
      pane.showEditor(editor.get(), state);
    } else {
      note.show(day, owner.note(day, state), state, editor.get());
    }
    showUnder();
    showChanges();
  }

  // --- The places that were shown ----------------------------------------------

  /**
   * Remembers what is shown now, however one came to it. After {@link #step} it is the current
   * place already.
   */
  private void visit(JournalLevel level, LocalDate date) {
    history.visit(new JournalHistory.JournalPlace(level, date));
    followHistory();
  }

  private void followHistory() {
    canGoBack.set(history.canStep(-1));
    canGoForward.set(history.canStep(1));
  }

  public ReadOnlyBooleanProperty canGoBackProperty() {
    return canGoBack.getReadOnlyProperty();
  }

  public ReadOnlyBooleanProperty canGoForwardProperty() {
    return canGoForward.getReadOnlyProperty();
  }

  /**
   * Makes the place before or after the current one the current one. Its level is then to be set,
   * and its date to be given to {@link #show}. The text must have been left.
   */
  public Optional<JournalHistory.JournalPlace> step(int direction) {
    Optional<JournalHistory.JournalPlace> found = history.step(direction);
    returning = found.map(JournalHistory.JournalPlace::date);
    followHistory();
    return found;
  }

  // --- Under the note ----------------------------------------------------------

  /** The page of an entry has what links to the entry under it. */
  private void showUnder() {
    if (opened) {
      under.hide();
    } else {
      under.show(asked.day(), asked.state());
    }
    pane.setLinksListed(opened);
  }

  @Override
  public void showLinks() {
    pane.showLinks();
    under.showLinks();
  }

  /** What is under the note of the day. */
  public UnderNotePane under() {
    return under;
  }

  /** What was changed on the day is under its note, and not under the page of an entry. */
  private void showChanges() {
    if (changes == null) {
      return;
    }
    if (opened) {
      changes.showNothing();
    } else {
      changes.show(asked.day(), asked.state());
    }
  }

  @Override
  public void showEvents() {
    if (asked != null && chosen == JournalLevel.DAY) {
      load();
    }
  }

  /** The holidays are among the names of the day. */
  private List<SystemEvent> eventsOf(LocalDate day) {
    return events.between(day, day).stream().filter(event -> !event.holiday()).toList();
  }

  private List<SystemReminder> remindersOf(LocalDate day, SessionState state) {
    return DayReminders.of(
        events,
        day,
        state.today(),
        DayReminders.Rule.of(state.preferences().calendar().reminders()));
  }

  /** What a day is made from now, wherever it is listed. */
  JournalDay.Request request(LocalDate day, Filter filter, SessionState state) {
    List<SystemEvent> known = eventsOf(day);
    BiFunction<LocalDate, SessionState, List<EarlierTask>> left = earlier;
    return new JournalDay.Request(
        day,
        filter,
        state,
        clock.get(),
        () -> left.apply(day, state),
        known,
        remindersOf(day, state));
  }

  private void load() {
    Asked wanted = asked;
    busy = true;
    hours.cancel();
    JournalDay.Request request = request(wanted.day(), wanted.filter(), wanted.state());
    slot.submit(
        () -> JournalDay.of(request, messages),
        found ->
            hours.prepare(
                found,
                wanted.state(),
                request.events(),
                request.reminders(),
                () -> show(found, wanted)),
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("The lines of a day could not be made: {0}", LogValue.type(failure));
          shown.set(Optional.empty());
          column.clear();
          Runnable missing = otherwise;
          otherwise = null;
          if (missing != null) {
            missing.run();
          }
        });
  }

  /** The user may have selected another line since the lines were asked for. */
  private void show(JournalDay found, Asked wanted) {
    failed = false;
    if (selected.isEmpty()) {
      busy = false;
      show(found);
      return;
    }
    Selected before = selected.get();
    slot.submit(
        () ->
            EntryMatches.between(
                    List.of(before.entry()),
                    wanted.state().content().outline(before.entry().file().path()).stream()
                        .toList())
                .now(before.entry()),
        entry -> {
          if (!selected.equals(Optional.of(before))) {
            show(found, wanted);
            return;
          }
          busy = false;
          selected = entry.map(now -> new Selected(now, before.part(), before.nth()));
          opened = opened && selected.isPresent();
          showParts();
          show(found);
          if (!pane.isEditor()) {
            showText();
          }
        },
        failure -> {
          busy = false;
          LOG.error("A line could not be followed: {0}", LogValue.type(failure));
          show(found);
        });
  }

  private void show(JournalDay found) {
    boolean others = hours.put();
    if (others || !Optional.of(found).equals(shown.get())) {
      column.show(found, asked.state().preferences());
      shown.set(Optional.of(found));
    }
    boolean there = false;
    if (otherwise != null) {
      OptionalInt first = first(selected.map(Selected::entry), _ -> true);
      // Whoever asks for the line wants to see it.
      first.ifPresent(column::unfold);
      there = first.isPresent();
    }
    // An entry that has left the day takes with it what was under its line.
    unfolded = unfolded && selected.filter(one -> indexOf(one).isPresent()).isPresent();
    markSelected();
    owner.selected();
    if (otherwise != null) {
      Runnable missing = otherwise;
      otherwise = null;
      (there ? onSelected : missing).run();
    }
  }

  private void markSelected() {
    column.select(selected.map(this::indexOf).orElse(OptionalInt.empty()), unfolded);
    hours.select();
  }

  private List<EntryLine> entries() {
    return shown.get().map(JournalDay::entries).orElse(List.of());
  }

  /**
   * Returns the line of what is selected: the same one, else the first one in sight. An entry that
   * has left the day has none, and stays selected.
   */
  private OptionalInt indexOf(Selected wanted) {
    List<EntryLine> all = entries();
    int nth = 0;
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).entry() == wanted.entry()
          && wanted.part().equals(Optional.of(all.get(i).part()))
          && nth++ == wanted.nth()
          && column.isInSight(i)) {
        return OptionalInt.of(i);
      }
    }
    return first(Optional.of(wanted.entry()), column::isInSight);
  }

  private OptionalInt first(Optional<EntryInfo> entry, IntPredicate which) {
    List<EntryLine> all = entries();
    return IntStream.range(0, all.size())
        .filter(i -> entry.filter(one -> one == all.get(i).entry()).isPresent())
        .filter(which)
        .findFirst();
  }

  /** Shows the note of the day, or the page of the entry that is open in its place. */
  private void showText() {
    showParts();
    if (opened) {
      note.hide();
      pane.show(new PageSubject.OfEntry(selected.orElseThrow().entry()), asked.state());
      showUnder();
      return;
    }
    note.show(asked.day(), owner.note(asked.day(), asked.state()), asked.state());
    showUnder();
  }

  /** Draws the line of now where the clock says, as the end of a minute does. */
  public void showNow() {
    column.tick();
  }

  // --- The selected line -----------------------------------------------------

  private void select(int index) {
    Optional<Selected> value = Optional.of(selectedAt(index));
    if (value.equals(selected) && !pane.isEditor()) {
      markSelected();
      return;
    }
    leave(() -> {
      unfolded = unfolded && value.equals(selected);
      selected = value;
    });
  }

  /** Selects a line and opens it in its place, or closes it. */
  private void unfold(int index, boolean open) {
    Optional<Selected> value = Optional.of(selectedAt(index));
    if (value.equals(selected) && !pane.isEditor()) {
      unfolded = open;
      markSelected();
      return;
    }
    leave(() -> {
      selected = value;
      unfolded = open;
    });
  }

  /** Whether the selected line is open in its place. */
  public boolean isLineOpen() {
    return unfolded;
  }

  /** Changes what is selected or open, once the text may be left. */
  private void leave(Runnable change) {
    Optional<JournalDay> before = shown.get();
    owner.leave(() -> {
      change.run();
      otherwise = null;
      // What was typed is saved now, and may have brought other lines.
      stale = !shown.get().equals(before);
      markSelected();
      owner.selected();
    });
  }

  private Selected selectedAt(int index) {
    List<EntryLine> all = entries();
    EntryLine wanted = all.get(index);
    int nth =
        (int)
            all.stream()
                .limit(index)
                .filter(one -> one.entry() == wanted.entry() && one.part().equals(wanted.part()))
                .count();
    return new Selected(wanted.entry(), Optional.of(wanted.part()), nth);
  }

  /** The text that is written beside the lines is not left for this. */
  private void dropSelected() {
    selected = Optional.empty();
    unfolded = false;
    otherwise = null;
    markSelected();
    owner.selected();
  }

  /**
   * Shows the page of an entry in the place of the note, with the keyboard in it, once the text may
   * be left. Its line is selected if the day has one; the line of another entry then shows the page
   * of that one, until {@link #showNote}.
   *
   * @param entry one of the state that is shown
   */
  public void openEntry(EntryInfo entry) {
    leave(() -> {
      if (selected.filter(one -> one.entry() == entry).isEmpty()) {
        selected = Optional.of(new Selected(entry, Optional.empty(), 0));
        unfolded = false;
      }
      opened = true;
      showText();
      pane.focusPage();
    });
  }

  /**
   * Opens the page of the selected line, if the keyboard was in the lines last: a command that is
   * for the page is then for this one. The text must have been left.
   */
  public void openSelected() {
    if (selected.isPresent() && inLines && !opened) {
      opened = true;
      showText();
    }
  }

  /**
   * Shows the note of the day again after {@link #openEntry}, once the text may be left, and gives
   * the keyboard to the line that was open.
   */
  public void showNote() {
    if (opened) {
      leave(() -> {
        opened = false;
        if (selected.filter(one -> indexOf(one).isPresent()).isEmpty()) {
          selected = Optional.empty();
        }
        focusLines();
      });
    } else if (pane.isEditor()) {
      leave(() -> {});
    }
  }

  /** Whether the page of an entry is in the place of the note. */
  public boolean isEntryOpen() {
    return opened;
  }

  /** Closes the open line, else goes back from the page of an entry, else from the line. */
  private boolean goBack() {
    if (unfolded) {
      unfolded = false;
      markSelected();
      return true;
    }
    if (opened) {
      showNote();
      return true;
    }
    if (selected.isEmpty()) {
      return false;
    }
    leave(() -> selected = Optional.empty());
    return true;
  }

  /**
   * Selects the first line of an entry of the state that is shown, once the lines of the day are
   * made, and shows the page of the entry at once. The text must have been left.
   *
   * @param there what is done once the line is selected
   * @param missing what is done if the day has no line of the entry, unless another line or another
   *     day was chosen before that was known
   */
  public void select(EntryInfo entry, Runnable there, Runnable missing) {
    selected = Optional.of(new Selected(entry, Optional.empty(), 0));
    unfolded = false;
    opened = true;
    onSelected = there;
    otherwise = missing;
    showText();
    showChanges();
    if (!busy) {
      shown.get().ifPresent(this::show);
    }
  }

  /**
   * Selects no line, and has the note of the day in its place the next time that the page is shown.
   * The text must have been left.
   */
  public void selectNone() {
    selected = Optional.empty();
    unfolded = false;
    opened = false;
    otherwise = null;
    markSelected();
  }

  /** The entry of the selected line. */
  public Optional<EntryInfo> entry() {
    return selected.map(Selected::entry);
  }

  @Override
  public List<EntryInfo> selectedEntries() {
    return chosen == JournalLevel.DAY ? entry().stream().toList() : List.of();
  }

  @Override
  public Node selectedNode() {
    return column.selectedNode();
  }

  @Override
  public Node node() {
    return this;
  }

  @Override
  public PagePane pane() {
    return pane;
  }

  @Override
  public boolean hasPane() {
    return chosen != JournalLevel.ALL;
  }

  /** The days one under another are of many files. */
  @Override
  public Optional<Path> file() {
    return hasPane() ? PaneHost.super.file() : Optional.empty();
  }

  /** The cells of the row, such as the days of the week, which have the keyboard as one. */
  public Node days() {
    return week.days();
  }

  /** The button of the small month, which is opened beside it. */
  public Node monthButton() {
    return week.monthButton();
  }

  /** Gives the keyboard to the lines of the day. */
  public void focusLines() {
    column.list().requestFocus();
  }

  @Override
  public void focusContent() {
    if (chosen == JournalLevel.ALL) {
      days.requestFocus();
      return;
    }
    if (chosen.period().isPresent()) {
      periods.column().focusRows();
      return;
    }
    focusLines();
  }

  /** Whether the keyboard is in a part of the page that is in sight at this level. */
  public boolean isFocusInSight() {
    Node node = getScene() == null ? null : getScene().getFocusOwner();
    while (node != null && node != this && node.isVisible()) {
      node = node.getParent();
    }
    return node == this;
  }

  /** Whether the lines and the page that were asked for are in sight. */
  @Override
  public boolean isReady() {
    if (chosen == JournalLevel.ALL) {
      return days.isReady();
    }
    if (chosen.period().isPresent()) {
      return periods.isReady() && pane.isReady();
    }
    return !busy
        && hours.isReady()
        && (shown.get().isPresent() || failed)
        && marker.isReady()
        && pane.isReady()
        && (note == null || note.isReady());
  }

  @Override
  public boolean hasFailed() {
    return failed
        || hours.hasFailed()
        || unmarked
        || pane.hasFailed()
        || days.hasFailed()
        || under.hasFailed()
        || periods.hasFailed()
        || note != null && note.hasFailed();
  }

  // --- The hours of the day ----------------------------------------------------

  /** The hours that Schedule is shown as, if the user wants them. */
  public DayHours hours() {
    return hours;
  }

  /**
   * Shows where lines would be in the hours if the user let go of them now, for {@link
   * DayHours#takeIn}.
   *
   * @param fine whether to take the finer steps
   */
  public void bringToHours(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    column.bringToHours(rows, sceneX, sceneY, fine);
  }

  /**
   * Whether a day alone is shown that has a place for Schedule, which the preferences may leave
   * out: only there are hours.
   */
  public ReadOnlyBooleanProperty hasScheduleProperty() {
    return hasSchedule.getReadOnlyProperty();
  }

  private void findSchedule() {
    hasSchedule.set(
        chosen == JournalLevel.DAY
            && shown.get().stream()
                .flatMap(day -> day.journal().partsWith(NamedPart.SCHEDULE).stream())
                .anyMatch(part -> part.part() == NamedPart.SCHEDULE));
  }

  /** The hours have come in the place of the lines, or the lines in theirs. */
  private void showHours() {
    if (busy) {
      load();
    } else if (asked != null && shown.get().isPresent()) {
      JournalDay day = shown.get().get();
      hours.cancel();
      hours.prepare(
          day,
          asked.state(),
          eventsOf(asked.day()),
          remindersOf(asked.day(), asked.state()),
          () -> {
            // The hours have no room under an entry.
            unfolded = false;
            hours.put();
            column.show(day, asked.state().preferences());
            markSelected();
          });
    }
  }

  private final class HoursOwner implements DayHours.Owner {
    @Override
    public Optional<EntryLine> selected() {
      return selected.stream()
          .flatMap(one -> indexOf(one).stream().boxed())
          .map(index -> entries().get(index))
          .filter(line -> line.part() == NamedPart.SCHEDULE && hours.has(line))
          .findFirst();
    }

    @Override
    public void select(EntryLine line) {
      int index = entries().indexOf(line);
      if (index >= 0) {
        JournalPage.this.select(index);
      }
    }

    @Override
    public void leave() {
      if (!opened) {
        dropSelected();
      }
    }

    @Override
    public void open(EntryInfo entry) {
      openEntry(entry);
    }

    @Override
    public void showMenu(EntryInfo entry, Node place) {
      owner.showMenu(entry, place);
    }

    @Override
    public void showEvent(SystemEvent event, Node place) {
      owner.showEvent(event, place);
    }

    @Override
    public void showReminder(SystemReminder reminder, Node place) {
      owner.showReminder(reminder, place);
    }
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  protected void layoutChildren() {
    double width = getWidth();
    double top = Math.ceil(week.prefHeight(width));
    week.resizeRelocate(0, 0, width, top);
    double em = unit.getFont().getSize();
    double height = Math.max(0, getHeight() - top);
    boolean stacked = width < FOLD * em;
    pseudoClassStateChanged(STACKED, stacked);
    column.setStacked(stacked);
    periods.column().setStacked(stacked);
    Region left = chosen.period().isPresent() ? periods.column() : column;
    if (level != null) {
      level.resizeRelocate(0, top, width, height);
    }
    if (stacked) {
      double high = Math.round(height * STACKED_SHARE);
      left.resizeRelocate(0, top, width, high);
      line.resizeRelocate(0, top + high, width, 1);
      layoutNote(0, top + high + 1, width, Math.max(0, height - high - 1));
    } else {
      double wide =
          Math.round(Math.clamp(width * COLUMN_SHARE, COLUMN_LEAST * em, COLUMN_MOST * em));
      left.resizeRelocate(0, top, wide, height);
      line.resizeRelocate(wide, top, 1, height);
      layoutNote(wide + 1, top, width - wide - 1, height);
    }
  }

  /** The way back or the head of the note, then the page. */
  private void layoutNote(double x, double y, double width, double height) {
    double at = y;
    if (opened) {
      double high = Math.ceil(backRow.prefHeight(width));
      backRow.resizeRelocate(x, y, width, high);
      at += high;
    }
    if (noteHead.isVisible()) {
      if (note != null) {
        note.alignHead(pane.page().sideOf(width));
      }
      double high = Math.ceil(noteHead.prefHeight(width));
      noteHead.resizeRelocate(x, at, width, high);
      at += high;
    }
    double room = Math.max(0, y + height - at);
    double note = room;
    if (periods.days().isVisible()) {
      // The days take what a note leaves, and no less than their share; a message is whole.
      boolean isMessage = pane.instead().isPresent() && !pane.isEditor();
      note =
          Math.min(
              Math.ceil(pane.prefHeight(width)), isMessage ? room : Math.round(room * NOTE_SHARE));
      periods.align(width);
      periods.days().resizeRelocate(x, at + note, width, room - note);
    }
    pane.resizeRelocate(x, at, width, note);
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double width) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return 800;
  }

  @Override
  protected double computePrefHeight(double width) {
    return 600;
  }
}
