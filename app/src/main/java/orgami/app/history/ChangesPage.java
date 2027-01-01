package orgami.app.history;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ListFocusRing;
import orgami.app.controls.SpokenField;
import orgami.app.controls.WrappingCell;
import orgami.app.history.ChangesReader.Details;
import orgami.app.i18n.Messages;
import orgami.app.model.DateInput;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.history.ChangedNote;
import orgami.engine.history.VersionId;
import orgami.engine.index.FileOutline;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The notes that changed during a period, each with what changed in words. The notes are there
 * first; what changed in each comes one after the other, and the page can be used meanwhile. Used
 * on the JavaFX Application Thread; everything is read in the background, only while the page is
 * shown.
 *
 * <p>A note opens at the end of the period, compared with its start. One that was deleted has no
 * page to open: its last text is shown in the place of the list, and cannot be changed; from there
 * the sheet of the deleted notes makes it again.
 */
public final class ChangesPage extends VBox {
  private static final Log LOG = Log.of(ChangesPage.class);

  /** So many titles are told of the entries that were done, and so on. */
  private static final int TITLES = 5;

  /** What the window does for it. */
  public interface Host {
    /** The folder that is open; empty while none is. */
    Optional<ChangesFolder> folder();

    SessionState state();

    /** What a note that is there is called. */
    String name(Path note);

    /** Opens a note at a version, with its changes since another one. */
    void open(Path note, VersionId version, Against from);

    /** Opens a note as it is now, with its changes since a time marked. */
    void openNow(Path note, ChangeMarks.Since since);

    /** Makes an editor that changes no text, for the last text of a deleted note. */
    OrgEditor reader();

    /** Shows the notes that were deleted, with this one selected, to make it again. */
    void showDeleted(Path note);

    /** Says that a note could not be opened. */
    void refuse(String text);
  }

  /** A line of the list: a note, and what changed in it once that is known. */
  private static final class Row {
    final ChangedNote note;
    final ObjectProperty<Optional<Details>> details = new SimpleObjectProperty<>(Optional.empty());

    Row(ChangedNote note) {
      this.note = note;
    }
  }

  /** What the list is of. */
  private record Shown(
      ChangesFolder folder, ChangesPeriod period, Optional<Received.Range> exchange) {
    boolean isSameAs(Shown other) {
      return period.equals(other.period)
          && exchange.equals(other.exchange)
          && folder.showsSameAs(other.folder);
    }
  }

  private final Messages messages;
  private final ExchangeNews news;
  private final Host host;
  private final Background.Slot reading;
  private final Background.Slot opening;
  private final ChoiceButton choice;
  private final TextField date = new SpokenField();
  private final Label problem = new Label();
  private final Label count = new Label();
  private final Label line = new Label();
  private final ListView<Row> list = new ListView<>();
  private final VBox page = new VBox();
  private final Label deletedText = new Label();
  private final VBox deleted = new VBox();
  private final Button toDeleted = new Button();

  /** The deleted note in sight, if it can be made again. */
  private Optional<Path> again = Optional.empty();

  /** Made for the first deleted note that is looked at. */
  private OrgEditor reader;

  /** Null before the first one is chosen. */
  private ChangesPeriod period;

  /** Whether a date is typed that is not chosen yet. */
  private boolean typing;

  /** What the list is of, or is being made of; null before there is one. */
  private Shown shown;

  /** Whether the page is in the window. */
  private boolean active;

  /** Whether the list was read to its end. */
  private boolean complete;

  /** Tells what reads the list that nobody waits for it any more. */
  private AtomicBoolean cancelled = new AtomicBoolean();

  /** Whether the list gets the keyboard once it is there. */
  private boolean focusing;

  /** Whether something of the list is still to come. */
  private boolean busy;

  public ChangesPage(Messages messages, Background background, ExchangeNews news, Host host) {
    this.messages = messages;
    this.news = news;
    this.host = host;
    this.reading = background.slot();
    this.opening = background.slot();
    getStyleClass().add("changes-page");
    choice = new ChoiceButton(messages.text("changes.period"));
    choice.setMinWidth(Region.USE_PREF_SIZE);
    // Else it takes the whole line.
    choice.setMaxWidth(Region.USE_PREF_SIZE);
    date.getStyleClass().add("changes-date");
    date.setPromptText(messages.text("popover.date.prompt.day"));
    date.setAccessibleText(messages.text("changes.date"));
    date.setOnAction(_ -> readDate());
    date.addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            stopTyping();
            choice.requestFocus();
          }
        });
    date.textProperty().addListener((_, _, _) -> say(problem, ""));
    count.getStyleClass().add("changes-count");
    problem.getStyleClass().add("changes-problem");
    problem.setWrapText(true);
    line.getStyleClass().add("changes-line");
    line.setWrapText(true);
    Region between = new Region();
    HBox.setHgrow(between, Priority.ALWAYS);
    HBox head = new HBox(choice, date, between, count);
    head.getStyleClass().add("changes-head");
    list.getStyleClass().add("changes-list");
    list.setAccessibleText(messages.text("changes.title"));
    list.setCellFactory(_ -> new Cell());
    ListFocusRing.on(list);
    list.addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          Row row = list.getSelectionModel().getSelectedItem();
          if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)
              && !event.isShortcutDown()
              && row != null) {
            event.consume();
            open(row);
          }
        });
    VBox.setVgrow(list, Priority.ALWAYS);
    page.getChildren().addAll(head, problem, line, list);
    makeDeleted();
    StackPane both = new StackPane(page, deleted);
    both.setMinHeight(0);
    VBox.setVgrow(both, Priority.ALWAYS);
    getChildren().add(both);
    say(problem, "");
    say(line, "");
    showDate(false);
    showDeleted(false);
    news.unopenedProperty().addListener((_, _, _) -> list.refresh());
  }

  private void makeDeleted() {
    Button back = new Button(messages.text("changes.back"));
    back.setMinWidth(Region.USE_PREF_SIZE);
    back.setOnAction(_ -> backToList());
    deletedText.getStyleClass().add("changes-detail");
    deletedText.setWrapText(true);
    deletedText.setMinWidth(0);
    deletedText.setMinHeight(Region.USE_PREF_SIZE);
    HBox.setHgrow(deletedText, Priority.ALWAYS);
    toDeleted.setText(messages.text("command.show-deleted-notes"));
    toDeleted.getStyleClass().add("changes-to-deleted");
    toDeleted.setMinWidth(Region.USE_PREF_SIZE);
    toDeleted.setOnAction(_ -> again.ifPresent(host::showDeleted));
    HBox head = new HBox(back, deletedText, toDeleted);
    head.getStyleClass().add("changes-head");
    deleted.getStyleClass().add("changes-deleted");
    deleted.getChildren().add(head);
    deleted.addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            backToList();
          }
        });
  }

  // --- For the window ----------------------------------------------------------

  /** Shows a period from now on, instead of the one that the user has chosen. */
  public void setPeriod(ChangesPeriod wanted) {
    period = wanted;
    typing = false;
    showDeleted(false);
    if (active) {
      show();
    }
  }

  /** Shows the page in the present state; the list is read again if it may be another one. */
  public void show() {
    Optional<ChangesFolder> folder = host.folder();
    if (folder.isEmpty()) {
      leave();
      return;
    }
    boolean back = !active;
    active = true;
    if (period == null) {
      period =
          news.last().isPresent() ? new ChangesPeriod.SinceExchange() : new ChangesPeriod.Today();
    }
    showPeriod(folder.get());
    Shown wanted = new Shown(folder.get(), period, news.last());
    // What was left while it was read, or could not be, is read again.
    if (shown != null && shown.isSameAs(wanted) && (complete || !back)) {
      return;
    }
    boolean same =
        shown != null
            && shown.period().equals(wanted.period())
            && shown.exchange().equals(wanted.exchange());
    shown = wanted;
    read(wanted, same);
  }

  /**
   * Stops what is read for the page, which is not shown any more. The list stays for when the user
   * comes back.
   */
  public void leave() {
    cancelled.set(true);
    reading.cancel();
    opening.cancel();
    active = false;
    busy = false;
    showDeleted(false);
  }

  /** Whether it shows, or is to show, what came since the last exchange. */
  public boolean isSinceExchange() {
    return period instanceof ChangesPeriod.SinceExchange;
  }

  /** Whether everything is there. */
  public boolean isReady() {
    return active && !busy;
  }

  /** Gives the keyboard to the list, or to the choice of the period if there is none. */
  public void focus() {
    if (deleted.isVisible()) {
      reader.requestFocus();
    } else if (list.isVisible()) {
      if (list.getSelectionModel().isEmpty()) {
        list.getSelectionModel().select(0);
      }
      list.requestFocus();
    } else {
      choice.requestFocus();
      focusing = busy;
    }
  }

  // --- The period --------------------------------------------------------------

  private void showPeriod(ChangesFolder folder) {
    List<ChoiceButton.Choice> choices = new ArrayList<>();
    for (ChangesPeriod one :
        List.of(
            new ChangesPeriod.SinceExchange(),
            new ChangesPeriod.Today(),
            new ChangesPeriod.Yesterday(),
            new ChangesPeriod.SevenDays())) {
      choices.add(
          new ChoiceButton.Choice(
              name(one, folder.today()), !typing && one.equals(period), () -> choose(one)));
    }
    choices.add(
        new ChoiceButton.Choice(
            messages.text("changes.period.choose"),
            typing || period instanceof ChangesPeriod.Since,
            this::type));
    choice.show(
        typing ? messages.text("changes.period.choose") : name(period, folder.today()), choices);
    showDate(typing);
  }

  private String name(ChangesPeriod one, LocalDate today) {
    return switch (one) {
      case ChangesPeriod.SinceExchange _ -> messages.text("changes.period.exchange");
      case ChangesPeriod.Today _ -> messages.text("changes.period.today");
      case ChangesPeriod.Yesterday _ -> messages.text("changes.period.yesterday");
      case ChangesPeriod.SevenDays _ -> messages.text("changes.period.week");
      case ChangesPeriod.Since(LocalDate day) ->
          messages.text("changes.period.since", new DateWords(messages, today).date(day));
    };
  }

  private void choose(ChangesPeriod wanted) {
    setPeriod(wanted);
    focusing = false;
    choice.requestFocus();
  }

  private void type() {
    typing = true;
    host.folder().ifPresent(this::showPeriod);
    date.clear();
    date.requestFocus();
  }

  private void stopTyping() {
    typing = false;
    host.folder().ifPresent(this::showPeriod);
  }

  private void readDate() {
    LocalDate today = host.state().today();
    switch (new DateInput(messages, today, today).read(date.getText())) {
      case DateInput.Rejected(var why, var word) -> say(problem, messages.text(why.key(), word));
      case DateInput.Typed(var day, _) when day.isEmpty() ->
          say(problem, messages.text("changes.date.none"));
      case DateInput.Typed(var day, _) -> choose(new ChangesPeriod.Since(day.get()));
    }
  }

  private void showDate(boolean value) {
    date.setVisible(value);
    date.setManaged(value);
    if (!value) {
      say(problem, "");
    }
  }

  /** Shows a text in its place, or takes the place away. */
  private static void say(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  // --- The list ----------------------------------------------------------------

  /**
   * @param same whether the notes of the list are still those of this period, but for what has
   *     changed since
   */
  private void read(Shown wanted, boolean same) {
    cancelled.set(true);
    opening.cancel();
    AtomicBoolean mine = new AtomicBoolean();
    cancelled = mine;
    if (!same) {
      list.getItems().clear();
      showList(false);
      say(line, messages.text("changes.reading"));
      count.setText("");
    }
    busy = true;
    complete = false;
    ChangesReader reader = new ChangesReader(wanted.folder());
    reading.submit(
        () ->
            reader.read(
                wanted.period(),
                wanted.exchange(),
                mine::get,
                new ChangesReader.Listener() {
                  @Override
                  public void notes(List<ChangedNote> notes) {
                    deliver(mine, () -> showNotes(notes, wanted));
                  }

                  @Override
                  public void details(int index, Details details) {
                    deliver(
                        mine, () -> list.getItems().get(index).details.set(Optional.of(details)));
                  }
                }),
        nothing -> {
          busy = false;
          complete = nothing.isEmpty();
          nothing.ifPresent(this::showNothing);
        },
        failure -> {
          busy = false;
          tell(failure);
          showNothing(
              failure instanceof GitException git && git.kind() == GitException.Kind.GIT_NOT_FOUND
                  ? ChangesReader.Nothing.NO_GIT
                  : ChangesReader.Nothing.UNREADABLE);
        });
  }

  private static void deliver(AtomicBoolean cancelled, Runnable action) {
    Platform.runLater(() -> {
      if (!cancelled.get()) {
        action.run();
      }
    });
  }

  private void showNotes(List<ChangedNote> notes, Shown of) {
    Map<Path, Optional<Details>> before = new HashMap<>();
    list.getItems().forEach(row -> before.put(row.note.file(), row.details.get()));
    Row selected = list.getSelectionModel().getSelectedItem();
    boolean focused = list.isFocused();
    List<Row> rows = notes.stream().map(Row::new).toList();
    // What is known of a note stands until it is read again.
    rows.forEach(row -> row.details.set(before.getOrDefault(row.note.file(), Optional.empty())));
    list.getItems().setAll(rows);
    list.getSelectionModel().clearSelection();
    if (selected != null) {
      rows.stream()
          .filter(row -> row.note.file().equals(selected.note.file()))
          .findFirst()
          .ifPresent(list.getSelectionModel()::select);
    }
    if (rows.isEmpty()) {
      count.setText("");
      showList(false);
      say(line, messages.text(emptyKey(of.period())));
    } else {
      count.setText(messages.count("changes.notes", rows.size()));
      say(line, "");
      showList(true);
      if (focused && list.getSelectionModel().isEmpty()) {
        list.getSelectionModel().select(0);
      }
      if (focusing && choice.isFocused()) {
        focus();
      }
      focusing = false;
    }
  }

  private static String emptyKey(ChangesPeriod period) {
    return switch (period) {
      case ChangesPeriod.SinceExchange _ -> "changes.none.exchange";
      case ChangesPeriod.Today _ -> "changes.none.today";
      case ChangesPeriod.Yesterday _ -> "changes.none.yesterday";
      case ChangesPeriod.SevenDays _ -> "changes.none.week";
      case ChangesPeriod.Since _ -> "changes.none.since";
    };
  }

  private void showNothing(ChangesReader.Nothing why) {
    list.getItems().clear();
    count.setText("");
    showList(false);
    say(
        line,
        messages.text(
            switch (why) {
              case NO_GIT -> "changes.nothing.no-git";
              case NO_REPOSITORY -> "changes.nothing.no-repository";
              case UNREADABLE -> "changes.nothing.unreadable";
              case NO_EXCHANGE -> "changes.nothing.no-exchange";
            }));
  }

  private void showList(boolean value) {
    boolean had = list.isFocused();
    list.setVisible(value);
    list.setManaged(value);
    if (had && !value) {
      choice.requestFocus();
    }
  }

  private static void tell(Throwable failure) {
    // The message of another exception may hold a path.
    if (failure instanceof GitException git) {
      LOG.warning("The changes of a folder could not be read: {0}", LogValue.code(git.kind()));
    } else {
      LOG.error("The changes of a folder could not be read: {0}", LogValue.type(failure));
    }
  }

  // --- One note ----------------------------------------------------------------

  private void open(Row row) {
    if (!active) {
      return;
    }
    Shown of = shown;
    opening.submit(
        () -> new ChangesReader(of.folder()).target(row.note, of.period(), of.exchange()),
        target ->
            target.ifPresentOrElse(
                one -> go(one, of), () -> host.refuse(messages.text("changes.gone"))),
        failure -> {
          tell(failure);
          host.refuse(messages.text("changes.gone"));
        });
  }

  private void go(ChangesReader.Target target, Shown of) {
    switch (target) {
      case ChangesReader.Target.InNote(var file, VersionId.Now _, _) ->
          host.openNow(file, since(of.period(), of.folder().today()));
      case ChangesReader.Target.InNote(var file, var version, var from) ->
          host.open(file, version, new Against.Given(from));
      case ChangesReader.Target.Deleted(var last, var note) ->
          last.ifPresentOrElse(
              text -> showDeleted(text, note),
              () -> host.refuse(messages.text("history.not-text")));
    }
  }

  /** The start of a period that has not ended. */
  private static ChangeMarks.Since since(ChangesPeriod period, LocalDate today) {
    return switch (period) {
      case ChangesPeriod.SinceExchange _ -> new ChangeMarks.Since.LastExchange();
      case ChangesPeriod.Today _ -> new ChangeMarks.Since.Day(today);
      case ChangesPeriod.Yesterday _ -> new ChangeMarks.Since.Yesterday();
      case ChangesPeriod.SevenDays _ -> new ChangeMarks.Since.Day(today.minusDays(6));
      case ChangesPeriod.Since(LocalDate day) -> new ChangeMarks.Since.Day(day);
    };
  }

  private void showDeleted(FileOutline text, Optional<Path> note) {
    again = note;
    toDeleted.setVisible(note.isPresent());
    toDeleted.setManaged(note.isPresent());
    if (reader == null) {
      reader = host.reader();
      reader.setOnClose(this::backToList);
      reader.setSource();
      VBox.setVgrow(reader.node(), Priority.ALWAYS);
      deleted.getChildren().add(reader.node());
    }
    deletedText.setText(messages.text("changes.deleted.text"));
    reader.open(Passage.wholeFile(text), host.state());
    showDeleted(true);
    reader.requestFocus();
  }

  private void backToList() {
    showDeleted(false);
    focus();
  }

  private void showDeleted(boolean value) {
    deleted.setVisible(value);
    page.setVisible(!value);
    if (!value && reader != null) {
      // The text of a version is in memory only as long as it is looked at.
      reader.forget();
    }
  }

  private String name(Path file) {
    SessionState state = host.state();
    if (state.content().outline(file).isPresent()) {
      return host.name(file);
    }
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  /** A note with what changed in it, on as many lines as it needs. */
  private final class Cell extends WrappingCell<Row> {
    private final Node mark = new Region();
    private final Label name = new Label();
    private final Label kind = new Label();
    private final Label place = new Label();
    private final Label changes = new Label();
    private final Label done = new Label();
    private final Label added = new Label();
    private final Label moved = new Label();
    private final ChangeListener<Optional<Details>> onDetails = (_, _, _) -> showRow();

    /** The one that is listened to, or null. */
    private Row row;

    Cell() {
      this(new VBox());
    }

    private Cell(VBox content) {
      super(content);
      getStyleClass().add("changes-row");
      mark.getStyleClass().add("news-mark");
      name.getStyleClass().add("changes-name");
      name.setWrapText(true);
      name.setMinWidth(0);
      kind.getStyleClass().add("changes-kind");
      kind.setMinWidth(Region.USE_PREF_SIZE);
      HBox first = new HBox(mark, name, kind);
      first.getStyleClass().add("changes-first");
      place.getStyleClass().add("changes-place");
      changes.getStyleClass().add("changes-detail");
      content.getChildren().addAll(first, place, changes);
      for (Label titles : List.of(done, added, moved)) {
        titles.getStyleClass().add("changes-titles");
        content.getChildren().add(titles);
      }
      Stream.of(changes, done, added, moved).forEach(label -> label.setWrapText(true));
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && getItem() != null) {
          open(getItem());
        }
      });
    }

    @Override
    protected void updateItem(Row item, boolean empty) {
      super.updateItem(item, empty);
      Row now = empty ? null : item;
      if (row != now) {
        if (row != null) {
          row.details.removeListener(onDetails);
        }
        row = now;
        if (row != null) {
          row.details.addListener(onDetails);
        }
      }
      getGraphic().setVisible(row != null);
      showRow();
    }

    private void showRow() {
      if (row == null) {
        setAccessibleText(null);
        return;
      }
      ChangedNote note = row.note;
      List<Path> roots = host.state().content().roots();
      boolean isNew = news.unopenedProperty().get().contains(note.file());
      mark.setVisible(isNew);
      mark.setManaged(isNew);
      name.setText(name(note.file()));
      say(
          kind,
          switch (note.kind()) {
            case CHANGED -> "";
            case MADE -> messages.text("changes.kind.made");
            case RENAMED -> messages.text("changes.kind.renamed");
            case DELETED -> messages.text("changes.kind.deleted");
          });
      String where = FileNames.of(roots, note.file());
      place.setText(
          note.formerFile()
              .map(former -> messages.text("changes.former", where, FileNames.of(roots, former)))
              .orElse(where));
      Optional<Details> details = row.details.get();
      say(
          changes,
          details
              .map(known ->
                  known
                      .changes()
                      .map(summary -> VersionWords.changes(messages, summary))
                      .orElseGet(() -> messages.text("changes.unreadable")))
              .orElseGet(() -> messages.text("changes.row.reading")));
      titles(done, "changes.done", details.map(Details::done));
      titles(added, "changes.added", details.map(Details::added));
      titles(moved, "changes.moved", details.map(Details::moved));
      setAccessibleText(
          Stream.of(
                  name.getText(),
                  isNew ? messages.text("changes.mark") : "",
                  kind.getText(),
                  place.getText(),
                  changes.getText(),
                  done.getText(),
                  added.getText(),
                  moved.getText())
              .filter(text -> !text.isEmpty())
              .collect(Collectors.joining(", ")));
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
      requestLayout();
    }

    private void titles(Label label, String key, Optional<List<String>> all) {
      List<String> titles =
          all.orElse(List.of()).stream()
              .map(title -> title.isBlank() ? messages.text("note-editor.untitled") : title)
              .toList();
      String some = titles.stream().limit(TITLES).collect(Collectors.joining(" · "));
      say(
          label,
          titles.isEmpty()
              ? ""
              : messages.text(
                  key,
                  titles.size() > TITLES
                      ? some + " · " + messages.count("changes.more", titles.size() - TITLES)
                      : some));
    }
  }

  /** The editor that shows the last text of a deleted note; empty before one was looked at. */
  public Optional<OrgEditor> reader() {
    return Optional.ofNullable(reader);
  }

  /** The notes of the list, those that are scrolled away included. */
  public List<Path> files() {
    return list.getItems().stream().map(row -> row.note.file()).toList();
  }
}
