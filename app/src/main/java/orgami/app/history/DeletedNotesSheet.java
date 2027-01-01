package orgami.app.history;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.beans.value.ObservableValue;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import orgami.app.controls.ListFocusRing;
import orgami.app.controls.MessagePane;
import orgami.app.editor.org.LinkText;
import orgami.app.i18n.Messages;
import orgami.app.note.LinkCommands;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Outcome;
import orgami.engine.git.TextContent;
import orgami.engine.history.PastSearch;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.VersionRequests;
import orgami.store.WriteCoordinator;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * The notes that were deleted, each as it last was, and a button that makes one again. It stays
 * open, with the reason and what to do, when a note is not made. Escape closes it. Used on the
 * JavaFX Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>A file is made only by {@link Host#restore}, which is the write gate; no other file is
 *       touched, and a name that is taken is left as it is.
 *   <li>The texts are in memory only, in an editor that changes none.
 *   <li>Nothing is read any more once the sheet or its window is gone.
 * </ul>
 */
public final class DeletedNotesSheet extends VBox {
  /** What the window does for it. */
  public interface Host {
    /** The state of the session. */
    SessionState state();

    /** What the window calls a file or a folder. */
    String name(Path file);

    /** Sends a request through the write gate; the answer is on the JavaFX Application Thread. */
    void restore(Path file, WriteRequest request, Consumer<Outcome> done);
  }

  /**
   * A note that was made again.
   *
   * @param outcome may have a warning
   */
  public record Restored(Path file, Outcome outcome) {
    /** Without the name of the file. */
    @Override
    public String toString() {
      return "Restored[]";
    }
  }

  /**
   * A line of the list.
   *
   * @param deleted when, in words; empty if it is not known
   * @param about what is shown of the note, in words
   * @param sight what is selected in the text
   */
  private record Line(
      Path file,
      Optional<String> deleted,
      FolderPast.Place place,
      String about,
      Optional<Span> sight) {
    /** Without the name of the file. */
    @Override
    public String toString() {
      return "Line[" + place + "]";
    }
  }

  /** A version, as it is shown. */
  private record Shown(FolderPast.Read read, Optional<Passage> passage) {}

  /** Under this width a line of a note would have room for a few characters only. */
  private static final double SIDE_BY_SIDE = 480;

  private static final double ONE_NOTE = 60;
  private static final double STACKED_LIST = 130;

  private final Messages messages;
  private final WriteBanners banners;
  private final Host host;
  private final Consumer<Optional<Restored>> close;
  private final FolderPast past;
  private final PastWords words;
  private final Background.Slot listing;
  private final Background.Slot reading;
  private final Optional<Line> wanted;

  /** The note that is selected first; empty for the last one that was deleted. */
  private final Optional<Path> first;

  private final ListView<Line> list = new ListView<>();
  private final OrgEditor reader;
  private final StackPane text = new StackPane();
  private final Label about = new Label();
  private final Label reason = new Label();
  private final Button restore;

  /** The content of the line that is selected; empty while it is read, and if it has none. */
  private Optional<byte[]> content = Optional.empty();

  private boolean restoring;

  /**
   * @param background reads what git knows
   * @param home what {@code ~} stands for in the path of an image
   * @param found a note that is no longer there, to be shown first, at the version that a search
   *     found in it if one did; empty for the last note that was deleted
   * @param close receives what was made, or nothing if the user closes the sheet
   */
  public DeletedNotesSheet(
      PastFolder folder,
      Background background,
      Path home,
      Messages messages,
      WriteBanners banners,
      Clock clock,
      Host host,
      Optional<PastTarget.Gone> found,
      Consumer<Optional<Restored>> close) {
    this.messages = messages;
    this.banners = banners;
    this.host = host;
    this.close = close;
    this.past = new FolderPast(folder);
    LocalDate today = host.state().today();
    this.words = new PastWords(messages, today, clock.getZone());
    this.listing = background.slot();
    this.reading = background.slot();
    this.wanted = found.flatMap(PastTarget.Gone::hit).map(this::line);
    this.first = found.map(PastTarget.Gone::file);
    this.reader = OrgEditor.reader(messages);
    reader.setImages(background, home);
    reader.setLinks(new NoLinks());
    reader.setSource();
    reader.setFitting(true);
    reader.setOnSave(() -> reader.tell(messages.text("deleted.read-only")));
    reader.setOnClose(this::closed);

    getStyleClass().addAll("sheet", "wide-sheet", "deleted-notes");
    Label heading = label(messages.text("deleted.title"), "sheet-title");
    Label explanation = label(messages.text("deleted.text"), "sheet-text");
    about.getStyleClass().add("deleted-about");
    reason.getStyleClass().add("refusal-text");
    for (Label one : List.of(about, reason)) {
      one.setWrapText(true);
      one.setMinHeight(USE_PREF_SIZE);
    }
    list.getStyleClass().add("backup-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("deleted.name"));
    list.setCellFactory(_ -> new Cell());
    list.setMinWidth(0);
    text.setMinSize(0, 0);
    text.getStyleClass().add("deleted-note");
    VBox.setVgrow(text, Priority.ALWAYS);
    VBox note = new VBox(about, text);
    note.getStyleClass().add("deleted-shown");
    note.setMinSize(0, 0);
    GridPane.setHgrow(note, Priority.ALWAYS);
    GridPane.setVgrow(note, Priority.ALWAYS);
    GridPane both = new GridPane();
    both.add(list, 0, 0);
    both.add(note, 1, 0);
    both.getStyleClass().add("backup-panes");
    both.setMinHeight(0);
    both.widthProperty()
        .map(width -> width.doubleValue() > 0 && width.doubleValue() < SIDE_BY_SIDE)
        .subscribe(stacked -> {
          GridPane.setConstraints(note, stacked ? 0 : 1, stacked ? 1 : 0);
          GridPane.setHgrow(list, stacked ? Priority.ALWAYS : null);
          GridPane.setVgrow(list, stacked ? Priority.NEVER : Priority.ALWAYS);
          list.setMinHeight(stacked ? ONE_NOTE : 0);
          list.setMaxHeight(stacked ? STACKED_LIST : Double.MAX_VALUE);
          list.setPrefHeight(stacked ? STACKED_LIST : USE_COMPUTED_SIZE);
        });
    VBox.setVgrow(both, Priority.ALWAYS);

    restore = new Button(messages.text("deleted.restore"));
    restore.getStyleClass().add("primary-button");
    restore.setOnAction(_ -> restore());
    Button done = new Button(messages.text("sheet.close"));
    done.setOnAction(_ -> closed());
    FlowPane actions = new FlowPane(restore, done);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, explanation, both, reason, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            closed();
          }
        });
    set(reason, "");
    set(about, "");
    list.getSelectionModel().selectedItemProperty().subscribe(line -> read(line));
    endWithTheWindow();
    load();
  }

  private static Label label(String text, String style) {
    Label label = new Label(text);
    label.getStyleClass().add(style);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  /** Whoever closes the sheet, nothing goes on reading for it. */
  private void endWithTheWindow() {
    ObservableValue<Boolean> inSight =
        sceneProperty()
            .flatMap(Scene::windowProperty)
            .flatMap(Window::showingProperty)
            .orElse(false);
    inSight.addListener((_, _, now) -> {
      if (!now) {
        listing.cancel();
        reading.cancel();
        past.close();
      }
    });
  }

  @Override
  public void requestFocus() {
    list.requestFocus();
  }

  /** The editor of the texts, for tests. */
  OrgEditor reader() {
    return reader;
  }

  /** While a note is being made, what becomes of it is not known: the sheet waits for it. */
  private void closed() {
    if (!restoring) {
      close.accept(Optional.empty());
    }
  }

  // --- The list -----------------------------------------------------------------

  private Line line(FolderPast.Deleted deleted) {
    String when = words.when(deleted.note().commit().instant());
    return new Line(
        deleted.note().file(),
        Optional.of(when),
        deleted.last(),
        messages.text("deleted.shown.last"),
        Optional.empty());
  }

  private Line line(FolderPast.Hit hit) {
    PastSearch.Found found = hit.found();
    String when = words.when(found.commit().instant());
    return new Line(
        found.file(),
        Optional.empty(),
        hit.place(),
        messages.text(
            switch (found.turn()) {
              case ADDED -> "deleted.shown.on";
              case REMOVED -> "deleted.shown.before";
            },
            when),
        Optional.of(hit.span()));
  }

  private void load() {
    if (wanted.isEmpty()) {
      say(messages.text("deleted.loading"));
    }
    listing.submit(
        () -> {
          Optional<FolderPast.Nothing> nothing = past.open();
          return nothing.isPresent()
              ? new Loaded(nothing, List.of())
              : new Loaded(nothing, past.deleted());
        },
        this::loaded,
        failure -> {
          PastWords.tell(failure);
          say(messages.text("past.failed"));
        });
  }

  private record Loaded(Optional<FolderPast.Nothing> nothing, List<FolderPast.Deleted> notes) {}

  private void loaded(Loaded found) {
    if (found.nothing().isPresent()) {
      say(messages.text(PastWords.key(found.nothing().get())));
      return;
    }
    List<Line> lines =
        found.notes().stream().map(this::line).collect(Collectors.toCollection(ArrayList::new));
    int selected = 0;
    if (first.isPresent()) {
      int at = 0;
      while (at < lines.size() && !lines.get(at).file().equals(first.get())) {
        at++;
      }
      if (at < lines.size()) {
        selected = at;
        if (wanted.isPresent()) {
          // The same note, but as the search has found it.
          Line hit = wanted.get();
          lines.set(
              at,
              new Line(hit.file(), lines.get(at).deleted(), hit.place(), hit.about(), hit.sight()));
        }
      } else {
        wanted.ifPresent(lines::addFirst);
      }
    }
    if (lines.isEmpty()) {
      say(messages.text("deleted.none"));
      return;
    }
    list.getItems().setAll(lines);
    list.getSelectionModel().select(selected);
    list.scrollTo(selected);
  }

  // --- The note -----------------------------------------------------------------

  /** Shows a text in the place of a note. */
  private void say(String said) {
    text.getChildren().setAll(new MessagePane(said, ""));
    reader.forget();
    set(about, "");
    allow(Optional.empty());
  }

  private void read(Line line) {
    reading.cancel();
    allow(Optional.empty());
    if (!restoring) {
      set(reason, "");
    }
    if (line == null) {
      return;
    }
    SettingsReader settings = new SettingsReader(host.state().preferences());
    reading.submit(
        () -> {
          FolderPast.Read read = past.read(line.place());
          return new Shown(
              read,
              read.text() instanceof TextContent.Found(SourceText source)
                  ? Optional.of(
                      Passage.wholeFile(FileOutline.of(settings.read(line.file(), source))))
                  : Optional.empty());
        },
        shown -> show(line, shown),
        failure -> {
          PastWords.tell(failure);
          say(messages.text("past.not-opened"));
        });
  }

  private void show(Line line, Shown shown) {
    if (shown.passage().isEmpty()) {
      say(
          messages.text(
              switch (shown.read().text()) {
                case TextContent.NotText _ -> "history.not-text";
                case TextContent.TooLarge _ -> "history.too-large";
                case TextContent.Absent _, TextContent.Found _ -> "history.absent";
              }));
      return;
    }
    text.getChildren().setAll(reader.node());
    reader.open(shown.passage().get(), host.state());
    int length = shown.passage().get().text().length();
    line.sight()
        .ifPresent(span ->
            reader.select(new Span(Math.min(span.start(), length), Math.min(span.end(), length))));
    String identifier =
        PassagePlace.holder(
                host.state(), PassagePlace.identifiers(shown.passage().get().text()), line.file())
            .map(other -> "\n" + messages.text("restore.identifier-elsewhere", host.name(other)))
            .orElse("");
    set(about, line.about() + identifier);
    allow(shown.read().bytes());
  }

  private void allow(Optional<byte[]> value) {
    content = value;
    restore.setDisable(value.isEmpty() || restoring);
  }

  // --- To make it again ---------------------------------------------------------

  private void restore() {
    Line line = list.getSelectionModel().getSelectedItem();
    if (restoring || line == null || content.isEmpty()) {
      return;
    }
    restoring = true;
    restore.setDisable(true);
    set(reason, "");
    host.restore(
        line.file(),
        VersionRequests.deletedFile(line.file(), content.get()),
        outcome -> restored(line, outcome));
  }

  private void restored(Line line, Outcome outcome) {
    restoring = false;
    if (outcome instanceof Outcome.Finished && !outcome.isRefusal()) {
      close.accept(Optional.of(new Restored(line.file(), outcome)));
      return;
    }
    restore.setDisable(content.isEmpty());
    set(reason, why(line.file(), outcome));
    list.requestFocus();
  }

  /** Says why a note was not made, and what to do about it. */
  private String why(Path file, Outcome outcome) {
    List<Refusal> refusals =
        switch (outcome) {
          case Outcome.Rehearsed(_, _, Preview.Refused(List<Refusal> reasons)) -> reasons;
          case Outcome.Finished(_, _, WriteResult.Refused(List<Refusal> reasons), _) -> reasons;
          default -> List.of();
        };
    if (!refusals.isEmpty()) {
      return refusals.stream()
          .map(refusal -> why(file, refusal))
          .distinct()
          .collect(Collectors.joining("\n"));
    }
    if (outcome instanceof Outcome.Rehearsed(_, _, Preview.Change change)) {
      return String.join(
          "\n",
          messages.text("write.dry-run.title"),
          messages.text("deleted.rehearsed", host.name(file)),
          banners.lines(file, change),
          banners.judgement(change));
    }
    return banners.reason(outcome);
  }

  private String why(Path file, Refusal refusal) {
    return switch (refusal) {
      case Refusal.Plain.FILE_EXISTS -> messages.text("deleted.refused.taken", host.name(file));
      case Refusal.Plain.DIRECTORY_NOT_FOUND ->
          messages.text("deleted.refused.folder", host.name(file.getParent()));
      case Refusal.ByOperation(String key) when key.equals(WriteCoordinator.NO_FINAL_NEWLINE) ->
          messages.text("deleted.refused.no-newline");
      case Refusal.ByOperation(String key)
          when key.equals(WriteCoordinator.RestoreRefusals.VERSION_EMPTY) ->
          messages.text("deleted.refused.empty");
      default -> banners.text(refusal);
    };
  }

  private static void set(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  /** A link leads nowhere from here: the window behind the sheet stays as it is. */
  private final class NoLinks implements LinkCommands {
    @Override
    public void follow(Passage passage, String typed, LinkText link, Consumer<String> tell) {
      tell.accept(messages.text("deleted.links"));
    }

    @Override
    public void goTo(LocalDate day) {
      reader.tell(messages.text("deleted.links"));
    }

    @Override
    public void ask(Passage passage, BooleanSupplier unsaved, String selected, Place place) {
      place.leave("");
    }
  }

  private final class Cell extends ListCell<Line> {
    private final Label name = new Label();
    private final Label when = new Label();

    Cell() {
      getStyleClass().add("backup");
      name.getStyleClass().add("backup-time");
      when.getStyleClass().add("backup-detail");
      setPrefWidth(0);
      setGraphic(new VBox(name, when));
    }

    @Override
    protected void updateItem(Line line, boolean empty) {
      super.updateItem(line, empty);
      boolean filled = !empty && line != null;
      getGraphic().setVisible(filled);
      if (!filled) {
        setAccessibleText(null);
        return;
      }
      name.setText(host.name(line.file()));
      when.setText(
          line.deleted()
              .map(date -> messages.text("deleted.when", date))
              .orElseGet(() -> messages.text("deleted.when.unknown")));
      setAccessibleText(name.getText() + ", " + when.getText());
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
