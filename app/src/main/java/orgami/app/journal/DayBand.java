package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayLines.EntryLine;
import orgami.app.journal.DayLines.EventLine;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.views.DayView;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * A day of the month that is opened in place (plan/UI.md §3, Agenda): its lines, its note, and the
 * pages that they have to do with. It is made for one day, and shown once {@link #show} has said
 * that it is ready. Used on the JavaFX Application Thread.
 */
public final class DayBand {
  private static final Log LOG = Log.of(DayBand.class);
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");

  /** What the band asks of the window, besides what its pane does. */
  public interface Owner {
    /** Closes the day. */
    void close();

    /** Goes to the Journal on the day, with the line of an entry selected. */
    void goTo(EntryInfo entry, LocalDate day);

    void showEvent(SystemEvent event, Node place);

    JournalPage.Note note(LocalDate day, SessionState state);

    void createNote(LocalDate day);
  }

  private final LocalDate day;
  private final Messages messages;
  private final Owner owner;
  private final PagePane.Owner paneOwner;
  private final WorkspaceLinks links;
  private final Background.Slot reading;
  private final Background.Slot linking;
  private final PartList lines;
  private final PagePane pane;
  private final DayNoteText note;
  private final LinkList pages;
  private final PartsRow node;
  private EventSource events = EventSource.NONE;
  private SessionState state;
  private Filter filter = Filter.NONE;
  private DayLines found;

  /** The state that the lines were asked for or made of. */
  private SessionState asked;

  private boolean busy;
  private boolean listing;
  private boolean failed;
  private Runnable onReady = () -> {};

  public DayBand(
      LocalDate day,
      Background background,
      Messages messages,
      WorkspaceLinks links,
      PagePane.Owner paneOwner,
      Owner owner) {
    this.day = day;
    this.messages = messages;
    this.owner = owner;
    this.paneOwner = paneOwner;
    this.links = links;
    this.reading = background.slot();
    this.linking = background.slot();
    pane = new PagePane(background, messages, paneOwner);
    pane.setFileName(messages.text("agenda.band.note"));
    pane.listLinksElsewhere(this::listLinks);
    pane.setHeightOfContent();
    note = new DayNoteText(messages, pane, owner::createNote);
    Runnable toPage = pane::focusPage;
    String name = messages.text("day." + day.getDayOfWeek().getValue());
    lines =
        new PartList(
            title(
                messages.text(
                    "agenda.band.day",
                    Character.toUpperCase(name.charAt(0)) + name.substring(1),
                    day.getDayOfMonth())),
            toPage);
    lines.getStyleClass().add("band-lines");
    Button cross = new Button(messages.text("agenda.band.close"), Icon.CLOSE.node());
    cross.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    cross.getStyleClass().addAll("icon-button", "band-close");
    cross.setAccessibleText(messages.text("agenda.band.close"));
    cross.setTooltip(new Tooltip(messages.text("agenda.band.close")));
    cross.setOnAction(_ -> owner.close());
    Label title = title(messages.text("agenda.band.pages"));
    title.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(title, Priority.ALWAYS);
    HBox head = new HBox(title, cross);
    head.getStyleClass().add("band-head");
    pages = new LinkList(messages, head, paneOwner::open, toPage);
    node = new PartsRow(List.of(lines, pane, pages.node()), 0.34, 0.38, 0.28);
    node.getStyleClass().add("day-band");
  }

  private static Label title(String text) {
    Label title = new Label(text);
    title.getStyleClass().add("part-title");
    title.setMinWidth(0);
    return title;
  }

  /** Sets where the events of the calendar of the system come from. */
  public void setEvents(EventSource value) {
    events = value;
  }

  /** The day that is open. */
  public LocalDate day() {
    return day;
  }

  /** What is in the band. */
  public Region node() {
    return node;
  }

  /** The note of the day. */
  public PagePane pane() {
    return pane;
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Shows the day in a state of the session.
   *
   * @param ready is run each time that all of it is there
   */
  public void show(Filter narrowed, SessionState now, Runnable ready) {
    onReady = ready;
    boolean same = asked == now && filter.equals(narrowed);
    state = now;
    filter = narrowed;
    note.show(day, owner.note(day, now), now, "", messages.text("agenda.band.no-note"));
    if (!same) {
      load();
    }
  }

  /** The events of the calendar of the system have changed. */
  public void showEvents() {
    if (state != null) {
      load();
    }
  }

  private void load() {
    SessionState now = state;
    Filter narrowed = filter;
    List<SystemEvent> known = events.between(day, day);
    asked = now;
    busy = true;
    reading.submit(
        () -> DayLines.of(DayView.request(day, narrowed, now), known, messages),
        lines -> {
          failed = false;
          show(lines);
        },
        failure -> {
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("A day could not be opened: {0}", LogValue.type(failure));
          show(DayLines.none(day));
        });
  }

  private void show(DayLines value) {
    busy = false;
    found = value;
    List<Node> rows = new ArrayList<>();
    for (DayLines.Line line : value.timed()) {
      rows.add(
          switch (line) {
            case EntryLine entry -> row(entry);
            case EventLine event -> row(event);
          });
    }
    value.others().forEach(line -> rows.add(row(line)));
    if (rows.isEmpty()) {
      rows.add(TaskList.remark(messages.text("journal.nothing")));
    }
    lines.setRows(rows);
    listLinks();
  }

  private Button row(EntryLine line) {
    Button row = row(line.time(), line.row().plainTitle(), line.row().description());
    row.pseudoClassStateChanged(DONE, line.row().done());
    row.setOnAction(_ -> owner.goTo(line.entry(), day));
    return row;
  }

  private Button row(EventLine line) {
    Button row = row(line.row().time(), line.row().title(), line.row().description());
    row.getStyleClass().add("band-event");
    row.setOnAction(_ -> owner.showEvent(line.row().event(), row));
    return row;
  }

  private Button row(String time, String title, String description) {
    Label at = new Time(time);
    at.getStyleClass().add(time.isEmpty() ? "band-no-time" : "band-time");
    at.setMinWidth(Region.USE_PREF_SIZE);
    Button row = new Button(title, at);
    row.getStyleClass().add("band-line");
    row.setMinWidth(0);
    row.setWrapText(true);
    row.setMaxWidth(Double.MAX_VALUE);
    row.setMnemonicParsing(false);
    row.setAccessibleText(
        Stream.of(time, description)
            .filter(text -> !text.isEmpty())
            .distinct()
            .reduce((one, other) -> one + ", " + other)
            .orElse(""));
    return row;
  }

  /** The time of a line, or the room for one: the titles start at the same place. */
  private static final class Time extends Label {
    /** What most times take with the margins of the label, in sizes of its text. */
    private static final double WIDTH = 3.9;

    Time(String text) {
      super(text);
    }

    @Override
    protected double computePrefWidth(double height) {
      return Math.max(super.computePrefWidth(height), Math.ceil(WIDTH * getFont().getSize()));
    }
  }

  /** To be called again once the links of a state are found. */
  public void listLinks() {
    if (state == null || busy || found == null || !pane.isReady()) {
      return;
    }
    SessionState now = state;
    List<PageSubject> of = new ArrayList<>();
    pane.shownProperty().get().ifPresent(of::add);
    found.entries().stream()
        .<PageSubject>map(line -> new PageSubject.OfEntry(line.entry()))
        .forEach(of::add);
    var backlinks = paneOwner.backlinks(now.content());
    listing = true;
    links.ask(
        linking,
        now.content(),
        resolver -> LinkedPages.of(of, now.content(), resolver, backlinks),
        all -> {
          listing = false;
          pages.showTogether(all);
          onReady.run();
        },
        failure -> {
          listing = false;
          failed = true;
          LOG.error("The pages of a day could not be listed: {0}", LogValue.type(failure));
          onReady.run();
        });
  }

  /** Drops what is on its way. */
  public void cancel() {
    reading.cancel();
    linking.cancel();
    onReady = () -> {};
  }

  public boolean isReady() {
    return !busy && !listing && pane.isReady();
  }

  public boolean hasFailed() {
    return failed || pane.hasFailed();
  }

  /** The lines of the day, from the top. */
  List<Button> lines() {
    return lines.stops().stream().map(Button.class::cast).toList();
  }
}
