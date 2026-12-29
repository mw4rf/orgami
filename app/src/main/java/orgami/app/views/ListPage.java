package orgami.app.views;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import javafx.scene.Node;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewRows;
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
   * @param files gives the files that contribute to lists; called in the background, so it may read
   *     and parse them
   * @param today the day to which dates are relative
   */
  public record Request(
      ViewPreferences view,
      Preferences preferences,
      Supplier<? extends Collection<FileOutline>> files,
      AgendaSource agenda,
      LocalDate today) {}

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

  /** Shows a view. The former list stays until the new one is ready. */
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
    list.statusProperty().set(AgendaListView.Status.LOADING);
    slot.submit(
        () ->
            new ViewRows(wanted.preferences(), messages, wanted.today())
                .of(
                    new ViewEvaluator(wanted.preferences(), wanted.agenda())
                        .evaluate(view, List.copyOf(wanted.files().get()), wanted.today())),
        list::show,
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
