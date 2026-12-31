package orgami.app.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import orgami.app.calendar.DayMarker;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.ChangedThatDay;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayLines.EntryLine;
import orgami.app.model.EntryMatches;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EventRow;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.views.DayView;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The home page of the journal layout (plan/UI.md §3, Journal): the week, the lines of the day, and
 * the page of the line that is selected or else of the note of the day. In a page without room for
 * both, the page is under the lines.
 *
 * <p>It shows what {@link #show} gives it and writes nothing. The day, and what may happen while a
 * text is edited, belong to its {@link Owner}. Used on the JavaFX Application Thread.
 */
public final class JournalPage extends Region implements PaneHost {
  private static final Log LOG = Log.of(JournalPage.class);
  private static final PseudoClass STACKED = PseudoClass.getPseudoClass("stacked");

  // In units of the size of the text.
  private static final double FOLD = 40;
  private static final double COLUMN_LEAST = 15;
  private static final double COLUMN_MOST = 26;
  private static final double COLUMN_SHARE = 0.34;

  /** The part of the height that the lines have when the page is under them. */
  private static final double STACKED_SHARE = 0.45;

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

    /** Puts the editor in the place of the page of an entry. */
    void edit(EntryInfo entry);

    void showMenu(EntryInfo entry, Node place);

    void showEvent(SystemEvent event, Node place);

    Note note(LocalDate day, SessionState state);

    void createNote(LocalDate day);

    /** Whether an entry marks the day it was closed too, as in the calendar. */
    boolean countsClosed();
  }

  /**
   * The line that is selected.
   *
   * @param nth which of the lines of the entry it is, as there may be several
   */
  private record Selected(EntryInfo entry, int nth) {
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

  private final Messages messages;
  private final Owner owner;
  private final Background.Slot slot;
  private final WeekRow week;
  private final DayMarker marker;
  private final DayColumn column;
  private final Region line = new Region();
  private final PagePane pane;
  private final DayNoteText note;

  /** What is under the note of the day; null if nothing is. */
  private ChangedThatDay changes;

  /** For the size of the text. */
  private final Text unit = new Text(" ");

  private EventSource events = EventSource.NONE;
  private Asked asked;
  private DayLines lines;
  private Optional<Selected> selected = Optional.empty();

  /** Whether the selected line is one of an earlier state, whatever is loaded. */
  private boolean stale;

  /** What is done if the lines that are awaited do not have the selected entry; else null. */
  private Runnable otherwise;

  /** What is done if it has, together with {@link #otherwise}. */
  private Runnable onSelected = () -> {};

  private boolean busy;
  private boolean failed;

  /** Whether the marks of a week could not be found. */
  private boolean unmarked;

  public JournalPage(
      Background background,
      Messages messages,
      Commands commands,
      Supplier<LocalDateTime> clock,
      PagePane.Owner paneOwner,
      Owner owner) {
    this.messages = messages;
    this.owner = owner;
    this.slot = background.slot();
    getStyleClass().add("journal-page");
    week =
        new WeekRow(
            messages,
            commands.get(CommandId.GO_BACK),
            commands.get(CommandId.GO_FORWARD),
            commands.get(CommandId.SHOW_SMALL_MONTH),
            commands.get(CommandId.GO_TODAY),
            owner::goTo);
    marker =
        new DayMarker(
            background,
            week::setMarks,
            failure -> {
              unmarked = true;
              LOG.error("The marks of a week could not be found: {0}", LogValue.type(failure));
            });
    column =
        new DayColumn(
            messages,
            clock,
            new DayColumn.Requests() {
              @Override
              public void select(OptionalInt wanted) {
                JournalPage.this.select(wanted);
              }

              @Override
              public void toggle(EntryLine line) {
                if (line.row().keyword().isPresent()) {
                  owner.leave(() -> owner.toggle(line.entry()));
                }
              }

              @Override
              public void edit(EntryLine line) {
                owner.edit(line.entry());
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
            });
    pane = new PagePane(background, messages, paneOwner);
    note = new DayNoteText(messages, pane, owner::createNote);
    pane.setHome(
        new PageView.Where(
            messages.text("topbar.tab.show-journal"), () -> select(OptionalInt.empty())));
    line.getStyleClass().add("journal-line");
    unit.setVisible(false);
    unit.setManaged(false);
    getChildren().addAll(week, column, line, pane, unit);
  }

  /** Sets where the events of the calendar of the system come from. */
  public void setEvents(EventSource value) {
    events = value;
  }

  /** Puts what was changed on the day under its note. */
  public void setChanges(ChangedThatDay value) {
    changes = value;
    pane.setBelowAll(value);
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
      otherwise = null;
      // Those of another day are not left there.
      lines = null;
      column.clear();
    }
    if (!wanted.equals(asked) || stale) {
      asked = wanted;
      stale = false;
      load();
    }
    editor.ifPresentOrElse(node -> pane.showEditor(node, state), this::showText);
    showChanges();
  }

  /** What was changed on the day is under its note, and not under the page of a line. */
  private void showChanges() {
    if (changes == null) {
      return;
    }
    if (selected.isEmpty()) {
      changes.show(asked.day(), asked.state());
    } else {
      changes.showNothing();
    }
  }

  @Override
  public void showEvents() {
    if (asked != null) {
      load();
    }
  }

  private void load() {
    Asked wanted = asked;
    List<SystemEvent> known = events.between(wanted.day(), wanted.day());
    busy = true;
    slot.submit(
        () ->
            DayLines.of(
                DayView.request(wanted.day(), wanted.filter(), wanted.state()),
                wanted.state().preferences().ui().journal(),
                known,
                messages),
        found -> show(found, wanted),
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("The lines of a day could not be made: {0}", LogValue.type(failure));
          show(DayLines.none(wanted.day()));
        });
  }

  /** The user may have selected another line since the lines were asked for. */
  private void show(DayLines found, Asked wanted) {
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
          selected = entry.map(now -> new Selected(now, before.nth()));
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

  private void show(DayLines found) {
    if (!found.equals(lines)) {
      lines = found;
      column.show(found);
    }
    markSelected();
    owner.selected();
    if (otherwise != null) {
      Runnable missing = otherwise;
      otherwise = null;
      boolean there = selected.map(this::indexOf).orElse(OptionalInt.empty()).isPresent();
      (there ? onSelected : missing).run();
    }
  }

  private void markSelected() {
    column.select(selected.map(this::indexOf).orElse(OptionalInt.empty()));
  }

  /** An entry that has left the day has no line, and its page stays. */
  private OptionalInt indexOf(Selected wanted) {
    int nth = 0;
    int last = -1;
    List<EntryLine> all = lines == null ? List.of() : lines.entries();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).entry() == wanted.entry()) {
        last = i;
        if (nth++ == wanted.nth()) {
          break;
        }
      }
    }
    return last < 0 ? OptionalInt.empty() : OptionalInt.of(last);
  }

  /** Shows the page of the selected line, or of the note of the day. */
  private void showText() {
    if (selected.isPresent()) {
      pane.show(new PageSubject.OfEntry(selected.get().entry()), asked.state());
      return;
    }
    note.show(
        asked.day(),
        owner.note(asked.day(), asked.state()),
        asked.state(),
        messages.text("journal.note.or-line"),
        messages.text("journal.no-line"));
  }

  /** Draws the line of now where the clock says, as the end of a minute does. */
  public void showNow() {
    column.tick();
  }

  // --- The selected line -----------------------------------------------------

  private void select(OptionalInt wanted) {
    Optional<Selected> value =
        wanted.isPresent() ? Optional.of(selectedAt(wanted.getAsInt())) : Optional.empty();
    if (value.equals(selected) && !pane.isEditor()) {
      return;
    }
    DayLines before = lines;
    owner.leave(() -> {
      selected = value;
      otherwise = null;
      // What was typed is saved now, and may have brought other lines.
      stale = lines != before;
      markSelected();
      owner.selected();
    });
  }

  private Selected selectedAt(int index) {
    List<EntryLine> all = lines.entries();
    EntryInfo entry = all.get(index).entry();
    int nth = (int) all.stream().limit(index).filter(one -> one.entry() == entry).count();
    return new Selected(entry, nth);
  }

  /**
   * Selects the first line of an entry of the state that is shown, once the lines of the day are
   * made. The text must have been left.
   *
   * @param there what is done once the line is selected
   * @param missing what is done if the day has no line of the entry, unless another line or another
   *     day was chosen before that was known
   */
  public void select(EntryInfo entry, Runnable there, Runnable missing) {
    selected = Optional.of(new Selected(entry, 0));
    onSelected = there;
    otherwise = missing;
    showText();
    showChanges();
    if (!busy) {
      show(lines);
    }
  }

  /** Selects no line: the page is that of the note of the day. The text must have been left. */
  public void selectNone() {
    selected = Optional.empty();
    otherwise = null;
    if (lines != null) {
      markSelected();
    }
  }

  /** The entry of the selected line. */
  public Optional<EntryInfo> entry() {
    return selected.map(Selected::entry);
  }

  @Override
  public List<EntryInfo> selectedEntries() {
    return entry().stream().toList();
  }

  @Override
  public Node selectedNode() {
    return column.selectedNode();
  }

  /** The lines of the day, once they are made. */
  public Optional<DayLines> lines() {
    return Optional.ofNullable(lines);
  }

  @Override
  public Node node() {
    return this;
  }

  @Override
  public PagePane pane() {
    return pane;
  }

  /** The days of the week, which have the keyboard as one. */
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
    focusLines();
  }

  /** Whether the lines and the page that were asked for are in sight. */
  @Override
  public boolean isReady() {
    return !busy && lines != null && marker.isReady() && pane.isReady();
  }

  @Override
  public boolean hasFailed() {
    return failed || unmarked || pane.hasFailed();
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
    if (stacked) {
      double high = Math.round(height * STACKED_SHARE);
      column.resizeRelocate(0, top, width, high);
      line.resizeRelocate(0, top + high, width, 1);
      pane.resizeRelocate(0, top + high + 1, width, Math.max(0, height - high - 1));
    } else {
      double wide =
          Math.round(Math.clamp(width * COLUMN_SHARE, COLUMN_LEAST * em, COLUMN_MOST * em));
      column.resizeRelocate(0, top, wide, height);
      line.resizeRelocate(wide, top, 1, height);
      pane.resizeRelocate(wide + 1, top, width - wide - 1, height);
    }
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
