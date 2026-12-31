package orgami.app.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import orgami.app.controls.ShorterLabel;
import orgami.app.i18n.Messages;
import orgami.app.links.PlaceNames;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * A day of the month that is opened in place (plan/UI.md §3, Agenda): its lines, its note, and the
 * pages that they have to do with. It is made for one day, and shown once {@link #show} has said
 * that it is ready. Used on the JavaFX Application Thread.
 */
public final class DayBand {
  private static final Log LOG = Log.of(DayBand.class);

  /** What the band asks of the window, besides what its pane does. */
  public interface Owner extends DayGlance.Owner {
    /** Closes the day. */
    void close();

    JournalPage.Note note(LocalDate day, SessionState state);

    void createNote(LocalDate day);
  }

  private final LocalDate day;
  private final Messages messages;
  private final Owner owner;
  private final PagePane.Owner paneOwner;
  private final WorkspaceLinks links;
  private final Background.Slot linking;
  private final DayGlance lines;
  private final PagePane pane;
  private final DayNoteText note;
  private final LinkList pages;
  private final PartsRow node;

  private SessionState state;

  private boolean listing;
  private boolean failed;
  private Runnable onReady = () -> {};

  /**
   * @param clock says what is under way
   * @param journal says what the day is made of
   */
  public DayBand(
      LocalDate day,
      Background background,
      Messages messages,
      WorkspaceLinks links,
      Supplier<LocalDateTime> clock,
      JournalPage journal,
      PagePane.Owner paneOwner,
      Owner owner) {
    this.day = day;
    this.messages = messages;
    this.owner = owner;
    this.paneOwner = paneOwner;
    this.links = links;
    this.linking = background.slot();
    pane = new PagePane(background, messages, paneOwner);
    pane.setFileName(messages.text("agenda.band.note"));
    pane.listLinksElsewhere(this::listLinks);
    pane.setHeightOfContent();
    note = new DayNoteText(messages, pane, owner::createNote);
    Runnable toPage = pane::focusPage;
    DateWords words = new DateWords(messages, day);
    lines =
        new DayGlance(
            background,
            messages,
            title(
                Stream.of(words.dayName(day), words.shortDayName(day))
                    .map(name -> messages.text("agenda.band.day", name, day.getDayOfMonth()))
                    .toList()),
            clock,
            journal,
            false,
            owner,
            toPage);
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
    state = now;
    note.show(day, owner.note(day, now), now, "", messages.text("agenda.band.no-note"));
    lines.show(day, narrowed, now, this::listLinks);
  }

  /** The events of the calendar of the system have changed. */
  public void showEvents() {
    lines.showEvents();
  }

  /** To be called again once the links of a state are found. */
  public void listLinks() {
    if (state == null || !lines.isReady() || !pane.isReady()) {
      return;
    }
    SessionState now = state;
    List<PageSubject> of = new ArrayList<>();
    pane.shownProperty().get().ifPresent(of::add);
    lines.day().stream()
        .flatMap(made -> made.entries().stream())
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
    lines.cancel();
    linking.cancel();
    onReady = () -> {};
  }

  public boolean isReady() {
    return lines.isReady() && !listing && pane.isReady();
  }

  public boolean hasFailed() {
    return failed || lines.hasFailed() || pane.hasFailed();
  }

  /** The day that the lines are of, once it is made. */
  public Optional<JournalDay> lines() {
    return lines.day();
  }
}
