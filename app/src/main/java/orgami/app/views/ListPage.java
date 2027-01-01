package orgami.app.views;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.BlockReport;
import orgami.app.model.DayReminders;
import orgami.app.model.EntryMatches;
import orgami.app.model.EventRows;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.PeriodMark;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewRows;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.ListPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.query.DateTest;
import orgami.engine.query.Days;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewPeriod;
import orgami.engine.view.ViewResult;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * A view of the preferences shown as a list. It evaluates the view in the background and gives the
 * result to an {@link AgendaListView}. Another order is another evaluation, by the engine. Used on
 * the JavaFX Application Thread.
 */
public final class ListPage {
  private static final Log LOG = Log.of(ListPage.class);

  /**
   * What to show.
   *
   * @param filter narrows every block of the view
   * @param files those that contribute to lists, in the order of the workspace
   * @param today the day to which dates are relative
   * @param day the one from which the blocks count their days, for the events of the system
   */
  public record Request(
      ViewPreferences view,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today,
      LocalDate day) {
    /** A request whose blocks count their days from today. */
    public Request(
        ViewPreferences view,
        Filter filter,
        Preferences preferences,
        List<FileOutline> files,
        AgendaSource agenda,
        LocalDate today) {
      this(view, filter, preferences, files, agenda, today, today);
    }

    /** Asks for a view of what a session has open. */
    public static Request of(ViewPreferences view, Filter filter, SessionState state) {
      return new Request(
          view,
          filter,
          state.preferences(),
          state.content().listedFiles(),
          state.content().agenda(),
          state.today());
    }
  }

  /** A list with what it takes to go to it from the one shown so far. */
  private record Shown(AgendaList list, EntryMatches matches, List<BlockReport> reports) {}

  private final AgendaListView list;
  private final Messages messages;
  private final Background.Slot slot;
  private final ReadOnlyObjectWrapper<List<BlockReport>> reports =
      new ReadOnlyObjectWrapper<>(this, "reports", List.of());
  private BiConsumer<Integer, PeriodMark> onChooseDays = (_, _) -> {};
  private EventSource events = EventSource.NONE;
  private Request request;

  /** For each view, the dates chosen for its blocks in place of its own, until orgami ends. */
  private final Map<ViewPreferences, Map<Integer, String>> periods = new HashMap<>();

  /** The criterion chosen for each block, empty for the order of the view. */
  private List<String> order = List.of();

  /**
   * @param handler receives the intents that concern entries
   */
  public ListPage(Background background, Messages messages, RowIntent.Handler handler) {
    this.messages = messages;
    this.slot = background.slot();
    this.list = new AgendaListView(messages);
    list.setHandler(intent -> {
      switch (intent) {
        case RowIntent.Sort(int block, String criterion) -> sort(block, criterion);
        case RowIntent.ChangePeriod(int block, String dates) -> changePeriod(block, dates);
        case RowIntent.ChooseDays(int block) ->
            title(block)
                .flatMap(BlockTitle::period)
                .ifPresent(period -> onChooseDays.accept(block, period));
        default -> handler.handle(intent);
      }
    });
  }

  public Node node() {
    return list;
  }

  public AgendaListView list() {
    return list;
  }

  /** The totals of the list in sight, one report for each block that adds something up. */
  public ReadOnlyObjectProperty<List<BlockReport>> reportsProperty() {
    return reports.getReadOnlyProperty();
  }

  /** Returns the report of the block that the keyboard is in, else the first one. */
  public Optional<BlockReport> report() {
    int lead = list.selectionProperty().get().lead();
    int block = list.listProperty().get().blockAt(lead).map(BlockTitle::block).orElse(0);
    List<BlockReport> all = reports.get();
    return all.stream()
        .filter(report -> report.block() == block)
        .findFirst()
        .or(() -> all.stream().findFirst());
  }

  /** Sets what asks for the days of a block, given its number and its present period. */
  public void setOnChooseDays(BiConsumer<Integer, PeriodMark> value) {
    onChooseDays = value;
  }

  /** Sets where the events and the reminders of the system come from. */
  public void setEvents(EventSource value) {
    events = value;
  }

  /**
   * The events or the reminders have changed: shows them if the view has the agenda of some days.
   */
  public void showEvents() {
    if (request != null && EventRows.concerns(request.view())) {
      load();
    }
  }

  private Optional<BlockTitle> title(int block) {
    return list.listProperty().get().items().stream()
        .filter(BlockTitle.class::isInstance)
        .map(BlockTitle.class::cast)
        .filter(title -> title.block() == block)
        .findFirst();
  }

  /**
   * Shows a block for other days, for as long as orgami runs.
   *
   * @param dates as a query writes them; empty for those of the view
   */
  public void changePeriod(int block, String dates) {
    Map<Integer, String> chosen = periods.computeIfAbsent(request.view(), _ -> new HashMap<>());
    if (dates.isEmpty()) {
      chosen.remove(block);
    } else {
      chosen.put(block, dates);
    }
    load();
  }

  /**
   * Shows a view, or the same one after a change of the files. The former list stays until the new
   * one is ready; for the same view, so do its order, its selection and its place.
   */
  public void show(Request wanted) {
    if (request == null || !request.view().equals(wanted.view())) {
      order = wanted.view().blocks().stream().map(_ -> "").toList();
      if (request != null) {
        // The rows of another view would be taken for those of this one.
        list.listProperty().set(AgendaList.EMPTY);
        reports.set(List.of());
      }
    }
    request = wanted;
    load();
  }

  /**
   * Shows what a changed query of the same page finds. The rows stay until the new ones are ready,
   * and the entries that are still there stay selected.
   *
   * @param wanted its view has as many blocks as the one shown so far
   */
  void refine(Request wanted) {
    if (request == null) {
      show(wanted);
      return;
    }
    request = wanted;
    load();
  }

  /** Drops the list that is on its way. The one in sight stays. */
  void cancel() {
    slot.cancel();
  }

  /** Forgets what was shown. */
  void clear() {
    slot.cancel();
    request = null;
    list.listProperty().set(AgendaList.EMPTY);
    reports.set(List.of());
    list.statusProperty().set(AgendaListView.Status.LOADING);
  }

  /** Returns the view shown, in the order that the user has given it. */
  ViewPreferences arranged() {
    return ordered(request.view(), order, request.preferences().lists());
  }

  /** Orders a block; the criterion that it has already is reversed. */
  private void sort(int block, String criterion) {
    List<String> changed = new ArrayList<>(order);
    changed.set(
        block,
        criterion.equals(changed.get(block)) && !criterion.isEmpty() ? "-" + criterion : criterion);
    order = List.copyOf(changed);
    load();
  }

  private void load() {
    Request wanted = request;
    ViewPreferences view = ordered(inPeriods(wanted.view()), order, wanted.preferences().lists());
    list.follow(wanted.preferences().lists());
    AgendaList before = list.listProperty().get();
    EventRows eventRows =
        new EventRows(view, wanted.preferences().agenda(), wanted.day(), messages, wanted.today());
    CalendarPreferences calendar = wanted.preferences().calendar();
    Optional<Days> days = eventRows.days().filter(_ -> calendar.eventsInLists());
    List<SystemEvent> shownEvents =
        days.map(some -> events.between(some.first(), some.last())).orElse(List.of());
    DayReminders.Known shownReminders =
        days.map(some ->
                DayReminders.Known.of(
                    events,
                    some.first(),
                    some.last(),
                    wanted.today(),
                    DayReminders.Rule.of(calendar.reminders())))
            .orElse(DayReminders.Known.NONE);
    list.statusProperty().set(AgendaListView.Status.LOADING);
    slot.submit(
        () -> {
          ViewResult result =
              new ViewEvaluator(wanted.preferences(), wanted.agenda())
                  .evaluate(
                      wanted.filter().in(view, wanted.preferences()),
                      wanted.files(),
                      wanted.today());
          AgendaList entries =
              new ViewRows(wanted.preferences(), messages, wanted.today()).of(result);
          return new Shown(
              eventRows.in(entries, shownEvents, shownReminders),
              EntryMatches.between(before, wanted.files()),
              BlockReport.of(result, wanted.preferences(), messages));
        },
        shown -> {
          reports.set(shown.reports());
          list.show(shown.list(), shown.matches());
        },
        failure -> {
          // The message of an exception may contain a text of a file.
          LOG.error("A view could not be evaluated: {0}", LogValue.type(failure));
          reports.set(List.of());
          list.statusProperty().set(AgendaListView.Status.FAILED);
        });
  }

  /** The dates that the user has chosen, each for the date of the entries that the view names. */
  private ViewPreferences inPeriods(ViewPreferences view) {
    Map<Integer, String> chosen = periods.getOrDefault(view, Map.of());
    if (chosen.isEmpty()) {
      return view;
    }
    List<ViewPreferences.Block> blocks = new ArrayList<>(view.blocks());
    chosen.forEach((number, dates) -> {
      ViewPreferences.Block block = blocks.get(number);
      block
          .period()
          .flatMap(ViewPeriod::parse)
          .flatMap(period -> DateTest.parse(dates).map(period::with))
          .ifPresent(period -> blocks.set(number, block.withPeriod(period.print())));
    });
    return new ViewPreferences(view.name(), view.key(), blocks);
  }

  /** The criterion comes first; those of the view decide between equal rows. */
  private static ViewPreferences ordered(
      ViewPreferences view, List<String> order, ListPreferences lists) {
    List<ViewPreferences.Block> blocks = new ArrayList<>();
    for (int i = 0; i < view.blocks().size(); i++) {
      ViewPreferences.Block block = view.blocks().get(i);
      String criterion = order.get(i);
      if (!criterion.isEmpty()) {
        List<String> sort = new ArrayList<>(List.of(criterion));
        sort.addAll(lists.sortOf(block));
        block = block.withSort(sort);
      }
      blocks.add(block);
    }
    return new ViewPreferences(view.name(), view.key(), blocks);
  }
}
