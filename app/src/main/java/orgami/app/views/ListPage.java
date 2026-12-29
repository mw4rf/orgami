package orgami.app.views;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;

/**
 * A view of the preferences shown as a list. It evaluates the view in the background and gives the
 * result to an {@link AgendaListView}. Another order is another evaluation, by the engine. Used on
 * the JavaFX Application Thread.
 */
public final class ListPage {
  private static final Logger LOG = System.getLogger(ListPage.class.getName());

  /**
   * What to show.
   *
   * @param filter narrows every block of the view
   * @param files those that contribute to lists, in the order of the workspace
   * @param today the day to which dates are relative
   */
  public record Request(
      ViewPreferences view,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today) {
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
  private record Shown(AgendaList list, EntryMatches matches) {}

  private final AgendaListView list;
  private final Messages messages;
  private final Background.Slot slot;
  private Request request;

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
      if (intent instanceof RowIntent.Sort(int block, String criterion)) {
        sort(block, criterion);
      } else {
        handler.handle(intent);
      }
    });
  }

  public Node node() {
    return list;
  }

  public AgendaListView list() {
    return list;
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
    list.statusProperty().set(AgendaListView.Status.LOADING);
  }

  /** Returns the view shown, in the order that the user has given it. */
  ViewPreferences arranged() {
    return ordered(request.view(), order);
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
    ViewPreferences view = ordered(wanted.view(), order);
    AgendaList before = list.listProperty().get();
    list.statusProperty().set(AgendaListView.Status.LOADING);
    slot.submit(
        () -> {
          AgendaList rows =
              new ViewRows(wanted.preferences(), messages, wanted.today())
                  .of(
                      new ViewEvaluator(wanted.preferences(), wanted.agenda())
                          .evaluate(
                              wanted.filter().in(view, wanted.preferences()),
                              wanted.files(),
                              wanted.today()));
          return new Shown(rows, EntryMatches.between(before, wanted.files()));
        },
        shown -> list.show(shown.list(), shown.matches()),
        failure -> {
          // The message of an exception may contain a text of a file.
          LOG.log(Level.ERROR, "A view could not be evaluated: {0}", failure.getClass().getName());
          list.statusProperty().set(AgendaListView.Status.FAILED);
        });
  }

  /** The criterion comes first; those of the view decide between equal rows. */
  private static ViewPreferences ordered(ViewPreferences view, List<String> order) {
    List<ViewPreferences.Block> blocks = new ArrayList<>();
    for (int i = 0; i < view.blocks().size(); i++) {
      ViewPreferences.Block block = view.blocks().get(i);
      String criterion = order.get(i);
      if (!criterion.isEmpty()) {
        List<String> sort = new ArrayList<>(List.of(criterion));
        sort.addAll(block.sort());
        block =
            new ViewPreferences.Block(
                block.title(),
                block.query(),
                block.agenda(),
                block.groupBy(),
                sort,
                block.columns(),
                block.sum());
      }
      blocks.add(block);
    }
    return new ViewPreferences(view.name(), view.key(), blocks);
  }
}
