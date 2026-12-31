package orgami.app.history;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.editor.LineMarks;
import orgami.app.i18n.Messages;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.settings.OrgFile;

/**
 * What happened to an entry, a line for each version that changed it, the newest first. The lines
 * come while the versions are read; {@link #close} ends that. It writes nothing. Used on the JavaFX
 * Application Thread.
 */
public final class EntryHistoryPane extends VBox {
  /** What the window does for it. */
  public interface Host {
    /** The state of the session that the window shows. */
    SessionState state();

    /** What the versions are read with; empty while no folder is open. */
    Optional<HistoryAccess> access();

    /** Shows the note at the version of a line. */
    void open(EntryLine line);
  }

  private final Background background;
  private final Messages messages;
  private final Clock clock;
  private final Host host;
  private final Label title = new Label();
  private final Button cross;
  private final VBox rows = new VBox();
  private final Label said = new Label();
  private final Button more;
  private final ScrollPane scroll = new ScrollPane();

  private Optional<EntryWalk> walk = Optional.empty();

  /** The lines that have a row, each with its own. */
  private final List<EntryLine> shown = new ArrayList<>();

  /** The row that gets the keyboard once it is there again; -1 for none. */
  private int awaited = -1;

  /**
   * @param leave takes the pane away, for its button and for Escape
   */
  public EntryHistoryPane(
      Background background, Messages messages, Clock clock, Host host, Runnable leave) {
    this.background = background;
    this.messages = messages;
    this.clock = clock;
    this.host = host;
    getStyleClass().add("entry-history");
    Label name = new Label(messages.text("history.entry.title"));
    name.getStyleClass().add("inspector-section");
    name.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(name, Priority.ALWAYS);
    cross = new Button(messages.text("history.entry.close"), Icon.CLOSE.node());
    cross.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    cross.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
    cross.getStyleClass().add("icon-button");
    cross.setAccessibleText(messages.text("history.entry.close"));
    cross.setTooltip(new Tooltip(messages.text("history.entry.close")));
    cross.setOnAction(_ -> leave.run());
    HBox head = new HBox(name, cross);
    head.getStyleClass().add("entry-history-head");
    title.getStyleClass().add("inspector-heading");
    said.getStyleClass().add("inspector-faint");
    for (Label label : List.of(title, said)) {
      label.setWrapText(true);
      label.setMinHeight(USE_PREF_SIZE);
    }
    rows.getStyleClass().add("backlink-rows");
    more = new Button(messages.text("history.entry.more"));
    more.getStyleClass().add("quiet-button");
    more.setOnAction(_ -> goOn());
    VBox content = new VBox(title, rows, said, more);
    content.getStyleClass().add("entry-history-lines");
    scroll.setContent(content);
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.getStyleClass().add("page-scroll");
    VBox.setVgrow(scroll, Priority.ALWAYS);
    getChildren().addAll(head, scroll);
    addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            leave.run();
          }
        });
    show(more, false);
  }

  /**
   * Tells the history of an entry from now on.
   *
   * @param today the note as it is now, which may not be saved
   * @param entry the place of the entry in {@code Document.allEntries} of it
   */
  public void show(OrgFile today, int entry, String name) {
    close();
    shown.clear();
    rows.getChildren().clear();
    awaited = -1;
    scroll.setVvalue(0);
    title.setText(name);
    start(today, entry, versionsAtOnce());
  }

  /** Reads the same again, as something may have happened. What there is stays until then. */
  public void again(OrgFile today, int entry, String name) {
    // As far back as the user has asked for.
    int limit = Math.max(versionsAtOnce(), walk.map(EntryWalk::limit).orElse(0));
    close();
    title.setText(name);
    start(today, entry, limit);
  }

  private int versionsAtOnce() {
    return host.state().preferences().history().entryVersions();
  }

  private void start(OrgFile today, int entry, int limit) {
    Optional<HistoryAccess> access = host.access();
    walk =
        access.map(git ->
            new EntryWalk(background, today, entry, host.state(), git, limit, () -> follow(false)));
    follow(true);
  }

  /** Says that there is no entry to tell of. */
  public void showNoEntry() {
    close();
    shown.clear();
    rows.getChildren().clear();
    title.setText("");
    say("history.entry.none");
  }

  /** Ends what reads for it. */
  public void close() {
    walk.ifPresent(EntryWalk::close);
    walk = Optional.empty();
  }

  /** Whether versions are being read, or git waits to read more. */
  boolean isReading() {
    return walk.filter(one -> !one.isClosed()).isPresent();
  }

  /** The lines, the newest first. */
  public List<EntryLine> lines() {
    return List.copyOf(shown);
  }

  /** The buttons of the lines, in their order. */
  List<Button> buttons() {
    return rows.getChildren().stream().map(Button.class::cast).toList();
  }

  @Override
  public void requestFocus() {
    if (rows.getChildren().isEmpty()) {
      awaited = 0;
      cross.requestFocus();
    } else {
      rows.getChildren().getFirst().requestFocus();
    }
  }

  private void goOn() {
    if (more.isFocused()) {
      awaited = shown.size();
      cross.requestFocus();
    }
    walk.ifPresent(one -> one.more(versionsAtOnce()));
  }

  /**
   * @param begins whether the walk has only started, so that the lines are those of the former one
   */
  private void follow(boolean begins) {
    EntryWalk now = walk.orElse(null);
    if (now == null) {
      say("history.entry.unreadable");
      return;
    }
    List<EntryLine> lines = now.lines();
    boolean ended = now.state() != EntryWalk.State.WALKING;
    if (!begins && (!lines.isEmpty() || ended)) {
      display(lines, ended);
    }
    show(more, now.state() == EntryWalk.State.MORE);
    say(
        switch (now.state()) {
          case WALKING -> "history.entry.reading";
          case MORE, COMPLETE -> "";
          case LOST -> "history.entry.lost";
          case FAILED, UNREADABLE -> "history.entry.unreadable";
          case NO_GIT -> "palette.reason.age-no-git";
          case NO_REPOSITORY -> "history.entry.no-repository";
        });
  }

  /**
   * @param all whether there will be no more: what was there of a former walk goes
   */
  private void display(List<EntryLine> lines, boolean all) {
    LocalDate today = host.state().today();
    for (int i = 0; i < lines.size(); i++) {
      EntryLine line = lines.get(i);
      if (i < shown.size() && shown.get(i).equals(line)) {
        continue;
      }
      Button row = row(line, today);
      if (i < shown.size()) {
        boolean focused = rows.getChildren().get(i).isFocused();
        shown.set(i, line);
        rows.getChildren().set(i, row);
        if (focused) {
          row.requestFocus();
        }
      } else {
        shown.add(line);
        rows.getChildren().add(row);
      }
      if (i == awaited) {
        // Only if the user has not gone elsewhere meanwhile.
        if (cross.isFocused()) {
          row.requestFocus();
        }
        awaited = -1;
      }
    }
    if (all && shown.size() > lines.size()) {
      shown.subList(lines.size(), shown.size()).clear();
      rows.getChildren().remove(lines.size(), rows.getChildren().size());
    }
  }

  private Button row(EntryLine line, LocalDate today) {
    VersionWords versions = new VersionWords(messages, today, clock.getZone());
    FactWords facts = new FactWords(messages, today);
    boolean now = line.version().id() instanceof VersionId.Now;
    Version version = line.version();
    List<LineMarks.Label> labels =
        line.events().stream().flatMap(what -> facts.labels(what).stream()).toList();
    Label what =
        new Label(labels.stream().map(LineMarks.Label::text).collect(Collectors.joining(", ")));
    what.getStyleClass().add("backlink-name");
    Label when =
        new Label(now ? messages.text("history.age.none.whole") : versions.shortly(version));
    when.getStyleClass().add("inspector-faint");
    String whole = now ? when.getText() : versions.whole(version);
    Button row = new Row(new VBox(what, when), () -> host.open(line));
    row.setTooltip(new Tooltip(whole));
    row.setAccessibleText(
        Stream.concat(labels.stream().map(LineMarks.Label::spoken), Stream.of(whole))
            .collect(Collectors.joining(", ")));
    return row;
  }

  private void say(String key) {
    said.setText(key.isEmpty() ? "" : messages.text(key));
    show(said, !key.isEmpty());
  }

  private static void show(Node node, boolean inSight) {
    node.setVisible(inSight);
    node.setManaged(inSight);
  }

  /** As high as its lines are once they are wrapped, which a button does not ask for. */
  private static final class Row extends Button {
    private final VBox lines;

    Row(VBox lines, Runnable action) {
      this.lines = lines;
      lines.getStyleClass().add("backlink-lines");
      for (Node line : lines.getChildren()) {
        Label label = (Label) line;
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(USE_PREF_SIZE);
      }
      setGraphic(lines);
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      getStyleClass().addAll("quiet-button", "backlink");
      setMaxWidth(Double.MAX_VALUE);
      setMinWidth(0);
      setOnAction(_ -> action.run());
      setOnKeyPressed(event -> {
        if (event.getCode() == KeyCode.ENTER) {
          event.consume();
          action.run();
        }
      });
    }

    @Override
    protected void layoutChildren() {
      lines.setMaxWidth(Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset()));
      super.layoutChildren();
    }

    @Override
    public Orientation getContentBias() {
      return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
      double inside = width < 0 ? -1 : width - snappedLeftInset() - snappedRightInset();
      return snappedTopInset() + lines.prefHeight(inside) + snappedBottomInset();
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }
  }
}
