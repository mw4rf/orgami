package orgami.app.views;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.OutlineView;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.EntryMatches;
import orgami.app.model.Outline;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The page of a file: its outline, and above it why the file cannot be written if it cannot. It
 * keeps what is unfolded in each file as long as the application runs. Used on the JavaFX
 * Application Thread.
 */
public final class OutlinePage {
  private static final Log LOG = Log.of(OutlinePage.class);

  /** What an outline is made from; the same ones make the same outline. */
  private record Request(
      Path path, FileOutline file, Preferences preferences, LocalDate today, boolean bodies) {
    boolean isSame(Request other) {
      return other != null
          && file == other.file
          && preferences.equals(other.preferences)
          && today.equals(other.today)
          && bodies == other.bodies;
    }

    @Override
    public String toString() {
      return "Request[" + path + "]";
    }
  }

  /** A file that was shown, with what was unfolded in it. */
  private record Kept(Outline outline, BitSet unfolded) {}

  private record Made(Outline outline, int[] places, EntryMatches matches) {
    @Override
    public String toString() {
      return "Made[" + outline + "]";
    }
  }

  private final Messages messages;
  private final Pages pages;
  private final Background.Slot slot;
  private final OutlineView outline;
  private final Label banner = new Label();
  private final VBox page = new VBox(banner);
  private final Map<Path, Kept> kept = new HashMap<>();

  private boolean bodies;
  private Path path;
  private Request wanted;

  /** The places in the text to go to as soon as the outline is there. */
  private List<Integer> sought = List.of();

  /**
   * @param handler receives the intents that concern entries
   */
  public OutlinePage(
      Background background, Messages messages, Pages pages, RowIntent.Handler handler) {
    this.messages = messages;
    this.pages = pages;
    this.slot = background.slot();
    outline = new OutlineView(messages);
    outline.setHandler(handler);
    outline.setOnFold(
        unfolded -> kept.computeIfPresent(path, (_, known) -> new Kept(known.outline(), unfolded)));
    banner.getStyleClass().add("file-banner");
    banner.setWrapText(true);
    banner.setMaxWidth(Double.MAX_VALUE);
    banner.setMinHeight(Label.USE_PREF_SIZE);
    page.getStyleClass().add("outline-page");
    VBox.setVgrow(outline, Priority.ALWAYS);
    page.getChildren().add(outline);
  }

  public Node node() {
    return page;
  }

  public OutlineView outline() {
    return outline;
  }

  /** Returns the title of a file: the one that it gives itself, else its name. */
  public static String title(SessionState state, Path file) {
    return state
        .content()
        .outline(file)
        .flatMap(known -> known.file().settings().title())
        .orElse(file.getFileName().toString());
  }

  /**
   * Shows a file, or the same one after a change. The former outline stays until the new one is
   * ready; for the same file, so do its folding, its selection and its place.
   */
  public void show(SessionState state, FileSnapshot file) {
    boolean another = !file.path().equals(path);
    if (another) {
      path = file.path();
      outline.show(Outline.EMPTY, new BitSet(), EntryMatches.SAME_FILES);
      wanted = null;
      sought = List.of();
    }
    boolean readOnly = !file.readOnlyReasons().isEmpty();
    banner.setText(
        readOnly
            ? messages.text("file.read-only")
                + "\n"
                + file.readOnlyReasons().stream().map(pages::text).collect(Collectors.joining("\n"))
            : "");
    banner.setVisible(readOnly);
    banner.setManaged(readOnly);
    Optional<FileOutline> read = state.content().outline(path);
    // The banner says why there is none.
    outline.setVisible(read.isPresent());
    if (read.isEmpty()) {
      slot.cancel();
      wanted = null;
      return;
    }
    load(new Request(path, read.get(), state.preferences(), state.today(), bodies));
  }

  /** Selects the entry that has a place of the text of the file that is shown, once it is ready. */
  public void reveal(int offset) {
    reveal(List.of(offset));
  }

  /** Does so for several entries. */
  public void reveal(List<Integer> offsets) {
    sought = List.copyOf(offsets);
    Kept shown = kept.get(path);
    if (wanted != null
        && shown != null
        && shown.outline().file().filter(file -> file == wanted.file()).isPresent()
        && outline.list().statusProperty().get() == AgendaListView.Status.READY) {
      goToSought(shown.outline());
    }
  }

  private void goToSought(Outline shown) {
    if (!sought.isEmpty()) {
      List<EntryInfo> entries =
          sought.stream().flatMap(offset -> shown.entryAt(offset).stream()).toList();
      sought = List.of();
      if (entries.isEmpty()) {
        outline.clearSelection();
      } else {
        outline.reveal(entries);
      }
    }
  }

  public boolean showsBodies() {
    return bodies;
  }

  /** Shows or hides the first lines of the text of each entry, in every file. */
  public void toggleBodies() {
    bodies = !bodies;
    if (wanted != null) {
      load(new Request(wanted.path(), wanted.file(), wanted.preferences(), wanted.today(), bodies));
    }
  }

  private void load(Request request) {
    if (request.isSame(wanted)) {
      return;
    }
    wanted = request;
    Kept before = kept.get(request.path());
    AgendaListView list = outline.list();
    AgendaList shown = list.listProperty().get();
    list.statusProperty().set(AgendaListView.Status.LOADING);
    slot.submit(
        () -> {
          Outline next =
              Outline.of(
                  request.file(),
                  new ViewRows(request.preferences(), messages, request.today()),
                  messages,
                  request.bodies());
          return new Made(
              next,
              before == null ? new int[0] : next.placesOf(before.outline()),
              EntryMatches.between(shown, List.of(request.file())));
        },
        made -> {
          // The user may have folded something meanwhile.
          Kept now = kept.get(request.path());
          BitSet unfolded =
              now == null
                  ? made.outline().initial()
                  : made.outline().carried(now.unfolded(), made.places());
          kept.put(request.path(), new Kept(made.outline(), unfolded));
          outline.show(made.outline(), unfolded, made.matches());
          goToSought(made.outline());
        },
        failure -> {
          // Its message may hold content.
          LOG.error(
              "The outline of {0} could not be made: {1}",
              LogValue.hash(request.path()), LogValue.type(failure));
          wanted = null;
          list.statusProperty().set(AgendaListView.Status.FAILED);
        });
  }
}
