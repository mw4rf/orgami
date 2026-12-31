package orgami.app.journal;

import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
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
import orgami.app.controls.ShorterLabel;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayLines.EntryLine;
import orgami.app.journal.DayLines.EventLine;
import orgami.app.links.PlaceNames;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.DateWords;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EventRow;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.views.DayView;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.JournalPreferences;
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
  private final Supplier<LocalDateTime> clock;
  private final Background.Slot reading;
  private final Background.Slot linking;
  private final PartList lines;
  private final PagePane pane;
  private final DayNoteText note;
  private final LinkList pages;
  private final PartsRow node;

  /** The lines that have a state of now, with what they show. */
  private final Map<BandLine, Timed> timed = new LinkedHashMap<>();

  private record Timed(EntryLine line, DayMark mark) {}

  /** Whether the end of a minute is waited for. */
  private boolean waiting;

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

  /**
   * @param clock says what is under way
   */
  public DayBand(
      LocalDate day,
      Background background,
      Messages messages,
      WorkspaceLinks links,
      Supplier<LocalDateTime> clock,
      PagePane.Owner paneOwner,
      Owner owner) {
    this.day = day;
    this.messages = messages;
    this.owner = owner;
    this.paneOwner = paneOwner;
    this.links = links;
    this.clock = clock;
    this.reading = background.slot();
    this.linking = background.slot();
    pane = new PagePane(background, messages, paneOwner);
    pane.setFileName(messages.text("agenda.band.note"));
    pane.listLinksElsewhere(this::listLinks);
    pane.setHeightOfContent();
    note = new DayNoteText(messages, pane, owner::createNote);
    Runnable toPage = pane::focusPage;
    DateWords words = new DateWords(messages, day);
    lines =
        new PartList(
            title(
                Stream.of(words.dayName(day), words.shortDayName(day))
                    .map(name -> messages.text("agenda.band.day", name, day.getDayOfMonth()))
                    .toList()),
            toPage);
    lines.getStyleClass().add("band-lines");
    Button cross = new Button(messages.text("agenda.band.close"), Icon.CLOSE.node());
    cross.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    cross.setMinHeight(Region.USE_PREF_SIZE);
    cross.getStyleClass().addAll("icon-button", "band-close");
    cross.setAccessibleText(messages.text("agenda.band.close"));
    cross.setTooltip(new Tooltip(messages.text("agenda.band.close")));
    cross.setOnAction(_ -> owner.close());
    Label title =
        title(List.of(messages.text("agenda.band.pages"), messages.text("agenda.panel.pages")));
    title.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(title, Priority.ALWAYS);
    HBox head = new HBox(title, cross);
    head.getStyleClass().add("band-head");
    pages = new LinkList(messages, head, paneOwner::openLinked, toPage);
    node = new PartsRow(List.of(lines, pane, pages.node()), 0.34, 0.38, 0.28);
    node.getStyleClass().add("day-band");
  }

  private static Label title(List<String> forms) {
    ShorterLabel title = new ShorterLabel("part-title");
    title.setForms(forms);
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
        () ->
            DayLines.of(
                DayView.request(day, narrowed, now), JournalPreferences.DEFAULTS, known, messages),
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
    timed.clear();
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
    tick();
    listLinks();
  }

  /** Marks the lines that are under way now, and again at each minute while the band is there. */
  private void tick() {
    LocalDateTime time = clock.get();
    int minute = DayLines.minute(time.toLocalTime());
    boolean today = day.equals(time.toLocalDate());
    timed.forEach((row, shown) -> {
      boolean now = today && shown.line().isUnderWay(minute);
      shown.mark().underWay(now);
      row.say(now ? messages.text("journal.under-way") : "");
    });
    if (!waiting && !timed.isEmpty()) {
      waiting = true;
      DayColumn.waitForNextMinute(
          new WeakReference<>(this),
          time,
          band -> {
            band.waiting = false;
            if (band.node.getScene() != null) {
              band.tick();
            }
          });
    }
  }

  private Button row(EntryLine line) {
    DayMark mark = new DayMark(line);
    BandLine row =
        new BandLine(
            line.time(), mark, line.row().plainTitle(), line.row().description(), line.deadline());
    if (line.start().isPresent()) {
      timed.put(row, new Timed(line, mark));
    }
    row.pseudoClassStateChanged(DONE, line.row().done());
    row.setOnAction(_ -> owner.goTo(line.entry(), day));
    return row;
  }

  private Button row(EventLine line) {
    // An event has no mark in the Journal either.
    Region room = new Region();
    room.getStyleClass().add("day-mark");
    EventRow event = line.row();
    Button row =
        new BandLine(event.time(), room, event.title(), event.description(), Optional.empty());
    row.getStyleClass().add("band-event");
    row.setOnAction(_ -> owner.showEvent(event.event(), row));
    return row;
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
    PlaceNames names = PlaceNames.ofDays(now, messages);
    listing = true;
    links.ask(
        linking,
        now.content(),
        resolver ->
            LinkedPages.of(
                of, now.content(), names, resolver, backlinks, now.preferences().links().shown()),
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
