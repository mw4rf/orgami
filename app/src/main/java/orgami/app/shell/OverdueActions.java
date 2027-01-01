package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.FileNames;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.WriteBanners;
import orgami.app.write.DateChanges;
import orgami.app.write.DateDraft;
import orgami.app.write.EachEntry;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.FileSnapshot;

/**
 * Moves the unfinished entries of past days to today (plan/DECISIONS.md, DEC-040): those with an
 * open state whose scheduled date is over. It is a change of the scheduled date of several entries
 * like any other, of entries that the user has not selected; so a sheet says first what it is for.
 */
final class OverdueActions {
  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final Supplier<Optional<AgendaListView>> rows;
  private final BooleanProperty any = new SimpleBooleanProperty(this, "any");

  private final BooleanBinding mayAsk;

  /** What {@link #any} was found in. */
  private WorkspaceContent content;

  private LocalDate today;

  /**
   * @param movable the entries that can be moved
   * @param staying how many others are in archives and in files that cannot be written
   */
  private record Overdue(List<EntryInfo> movable, int staying) {}

  /**
   * @param editing whether the note editor is open: its text may be that of one of the entries
   * @param rows the list or the outline in sight, if there is one
   */
  OverdueActions(
      MainWindow window,
      Session session,
      Messages messages,
      EntryActions actions,
      ObservableBooleanValue editing,
      Supplier<Optional<AgendaListView>> rows) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.actions = actions;
    this.rows = rows;
    this.mayAsk = actions.available().and(Bindings.not(editing));
    window
        .commands()
        .on(
            CommandId.MOVE_OVERDUE_TO_TODAY,
            this::ask,
            mayAsk.and(any),
            messages.text("palette.reason.no-overdue"));
    session.stateProperty().subscribe(this::look);
  }

  private void look(SessionState state) {
    if (state.content() != content || !state.today().equals(today)) {
      content = state.content();
      today = state.today();
      any.set(!find(state).movable().isEmpty());
    }
  }

  // --- Which entries ---------------------------------------------------------

  /** What lists and the agenda leave out is not looked at, except to say how much is archived. */
  private static Overdue find(SessionState state) {
    WorkspaceContent content = state.content();
    List<EntryInfo> movable = new ArrayList<>();
    int staying = 0;
    for (FileIndex file : content.index().files()) {
      Path path = file.outline().file().path();
      boolean writable = content.files().get(path).readOnlyReasons().isEmpty();
      if (content.listed().file(path).isEmpty() && !content.isArchive(path)) {
        continue;
      }
      List<EntryInfo> found =
          file.outline().entries().stream()
              .filter(entry -> !entry.hidden() && isOverdue(entry, state.today()))
              .toList();
      if (writable) {
        movable.addAll(found);
      } else {
        staying += found.size();
      }
    }
    return new Overdue(movable, staying);
  }

  /** Whether an entry has an open state and a scheduled date that is over; of a range, its end. */
  private static boolean isOverdue(EntryInfo entry, LocalDate today) {
    return entry.state().filter(EntryInfo.State.ACTIVE::equals).isPresent()
        && scheduled(entry)
            .map(value -> value instanceof DateRange range ? range.end() : value)
            .flatMap(DateChanges::stamp)
            .flatMap(stamp -> stamp.date().toLocalDate())
            .filter(day -> day.isBefore(today))
            .isPresent();
  }

  private static Optional<OrgTimestamp> scheduled(EntryInfo entry) {
    return DateChanges.planned(new SelectedEntry(entry), PlanningKeyword.SCHEDULED);
  }

  private static boolean repeats(EntryInfo entry) {
    return scheduled(entry)
        .flatMap(DateChanges::stamp)
        .flatMap(DateStamp::repeater)
        .filter(repeater -> repeater.interval().amount() > 0)
        .isPresent();
  }

  // --- The command -----------------------------------------------------------

  private void ask() {
    SessionState state = session.stateProperty().get();
    ask(find(state), state);
  }

  /** Does the same for some entries only, of any state of the files. */
  void ask(List<EntryInfo> among) {
    SessionState state = session.stateProperty().get();
    if (mayAsk.get()) {
      ask(find(among, state), state);
    }
  }

  /** Whether some of these entries can be moved, in a state of the files. */
  static boolean isAny(List<EntryInfo> among, SessionState state) {
    return !find(among, state).movable().isEmpty();
  }

  private static Overdue find(List<EntryInfo> among, SessionState state) {
    WorkspaceContent content = state.content();
    List<EntryInfo> movable = new ArrayList<>();
    int staying = 0;
    for (EntryInfo shown : among) {
      EntryInfo entry = SelectedEntry.now(shown, content);
      FileSnapshot file = content.files().get(entry.file().path());
      if (file == null || !isOverdue(entry, state.today()) || movable.contains(entry)) {
        continue;
      }
      if (file.readOnlyReasons().isEmpty()) {
        movable.add(entry);
      } else {
        staying++;
      }
    }
    return new Overdue(movable, staying);
  }

  private void ask(Overdue overdue, SessionState state) {
    List<EntryInfo> entries = overdue.movable();
    if (entries.isEmpty()) {
      return;
    }
    List<String> text = new ArrayList<>();
    text.add(
        messages.count("overdue.files", entries.stream().map(EntryInfo::file).distinct().count()));
    long repeating = entries.stream().filter(OverdueActions::repeats).count();
    if (repeating > 0) {
      text.add(messages.count("overdue.repeating", repeating));
    }
    if (overdue.staying() > 0) {
      text.add(messages.count("overdue.staying", overdue.staying()));
    }
    WriteBanners names =
        new WriteBanners(
            messages, file -> FileNames.of(state.content().roots(), file), (_, _) -> {});
    actions.<Boolean>open(
        yes -> {
          if (yes) {
            move(entries);
          }
        },
        answer ->
            new ConfirmSheet(
                messages.count("overdue.title", entries.size()),
                names.titles(entries.stream().map(SelectedEntry::new).toList(), "\n"),
                String.join("\n", text),
                messages.text("overdue.yes"),
                messages.text("note.cancel"),
                answer));
  }

  /** Moves the entries that the user was told of, if they are still to be moved. */
  private void move(List<EntryInfo> entries) {
    LocalDate day = session.stateProperty().get().today();
    // The selection stays with its entries when their files are read again.
    rows.get().ifPresent(list -> list.select(entries));
    DateDraft wish =
        new DateDraft(
            day,
            new DateDraft.Wanted.Own<>(),
            new DateDraft.Wanted.Own<>(),
            new DateDraft.Wanted.Own<>());
    actions.change(
        entries.stream().map(SelectedEntry::new).toList(),
        new EachEntry.Command(
            "set-planning-date",
            entry -> isOverdue(entry.info(), day) ? wish(entry, wish) : new EachEntry.Same()),
        () -> {});
  }

  /** Nobody has looked at the dates one by one: one that would lose something is left out. */
  private static EachEntry.Wish wish(SelectedEntry entry, DateDraft wish) {
    DateChanges.Plan plan = DateChanges.set(entry, PlanningKeyword.SCHEDULED, wish);
    if (plan instanceof DateChanges.Do(_, Optional<DateChanges.Remark> loss) && loss.isPresent()) {
      return new EachEntry.Impossible(
          loss.get() == DateChanges.Remark.RANGE_LOST ? "overdue.range" : "overdue.cookie");
    }
    return EachEntry.wish(plan);
  }
}
