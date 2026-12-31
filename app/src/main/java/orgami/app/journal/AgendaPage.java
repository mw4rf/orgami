package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import javafx.beans.property.ObjectProperty;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.PanelBelow;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.DateMark;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.views.CalendarPage;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.PagePreferences.Fact;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The calendar with a panel under it, as the tab Agenda has it for the week and for the day
 * (plan/UI.md §3, Agenda). The panel is about the entry that is selected in the calendar, or else
 * about its day: the text as a page, what there is to do in it or else the lines of the day, and
 * the pages that it has to do with. While the text is edited, the editor has the whole panel.
 * Without the panel it is the page of the calendar as every layout has it.
 *
 * <p>It writes nothing: what the user asks for goes to its owners. Used on the JavaFX Application
 * Thread.
 */
public final class AgendaPage implements PaneHost {
  private static final Log LOG = Log.of(AgendaPage.class);

  /** The part of the height that the panel has until the user moves its edge. */
  private static final double PANEL_SHARE = 0.35;

  /** What the panel asks of the window, besides what its pane does. */
  public interface Owner extends DayGlance.Owner {
    JournalPage.Note note(LocalDate day, SessionState state);

    void createNote(LocalDate day);

    /** Checks a box of the page of the pane, or empties it. */
    void check(PageRow.BoxPlace box);

    /**
     * Goes to the Wiki, on the first note of some pages; to its list if none of them is a note.
     *
     * @param pages those of the panel, in its order
     */
    void openWiki(List<LinkedFrom.Row> pages);
  }

  private final Messages messages;
  private final Owner owner;
  private final PagePane.Owner paneOwner;
  private final CalendarPage calendar;
  private final WorkspaceLinks links;
  private final Background.Slot linking;
  private final VBox node;
  private final PanelBelow split;

  /** Whose note it is, over the page; the time of an entry is in the page. */
  private final Label when = new Label();

  private final PagePane pane;
  private final DayNoteText note;
  private final TaskList tasks;

  /** The lines of the day, in the place of the tasks while the panel is about a day. */
  private final DayGlance lines;

  private final LinkList pages;

  /** Goes to the Wiki on the pages of the list; there only with a page. */
  private final Button toWiki = new Button();

  private LinkedPages listed = LinkedPages.NONE;
  private final PartsRow panel;
  private SessionState state;
  private Filter filter = Filter.NONE;

  /** The time of the selected entry on its day; empty without one. */
  private String time = "";

  /** The day whose note the panel is about; nothing while it is about an entry. */
  private Optional<LocalDate> noteOf = Optional.empty();

  private boolean listing;
  private boolean failed;

  /**
   * @param above what is over the calendar in the other layouts
   * @param main the calendar, with what is beside it
   * @param clock says what is under way
   * @param journal says what a day is made of, and which of its parts are folded
   */
  public AgendaPage(
      Background background,
      Messages messages,
      Region above,
      Region main,
      CalendarPage calendar,
      WorkspaceLinks links,
      Supplier<LocalDateTime> clock,
      JournalPage journal,
      PagePane.Owner paneOwner,
      Owner owner) {
    this.messages = messages;
    this.owner = owner;
    this.paneOwner = paneOwner;
    this.calendar = calendar;
    this.links = links;
    this.linking = background.slot();
    pane = new PagePane(background, messages, paneOwner);
    pane.listLinksElsewhere(this::listLinks);
    note = new DayNoteText(messages, pane, owner::createNote);
    when.getStyleClass().add("agenda-when");
    when.setMinWidth(0);
    when.setMinHeight(Region.USE_PREF_SIZE);
    VBox text = new VBox(when, pane);
    VBox.setVgrow(pane, Priority.ALWAYS);
    Runnable toPage = pane::focusPage;
    tasks = new TaskList(messages, pane.page().boxesDisabledProperty(), this::check, toPage);
    Label ofDay = new Label(messages.text("agenda.panel.day"));
    ofDay.getStyleClass().add("part-title");
    lines = new DayGlance(background, messages, ofDay, clock, journal, true, owner, toPage);
    StackPane middle = new StackPane(tasks.node(), lines);
    tasks.node().setMinSize(0, 0);
    show(lines, false);
    Label title = new Label(messages.text("agenda.panel.pages"));
    title.getStyleClass().add("part-title");
    toWiki.setGraphic(Icon.OPEN.node());
    toWiki.getStyleClass().addAll("icon-button", "part-button");
    // Else it is that of a text, which it has not, and is not the same each time.
    toWiki.setMinHeight(Region.USE_PREF_SIZE);
    toWiki.setAccessibleText(messages.text("agenda.panel.wiki"));
    toWiki.setTooltip(new Tooltip(messages.text("agenda.panel.wiki")));
    toWiki.setOnAction(_ -> owner.openWiki(listed.all()));
    HBox head = new HBox(title, toWiki);
    head.getStyleClass().add("part-head");
    pages = new LinkList(messages, head, paneOwner::openLinked, toPage);
    pane.page()
        .contentProperty()
        .subscribe(page -> {
          tasks.show(page == null ? List.of() : PageTask.of(page));
          tellTime();
          tellTitle();
        });
    showPages(LinkedPages.NONE);
    panel = new PartsRow(List.of(text, middle, pages.node()), 0.48, 0.27, 0.25);
    panel.getStyleClass().add("agenda-panel");
    split = new PanelBelow(main, panel, messages.text("agenda.panel.height"), PANEL_SHARE);
    split.setPanelShown(false);
    node = new VBox(above, split);
    node.getStyleClass().add("calendar-with-note");
    VBox.setVgrow(split, Priority.ALWAYS);
  }

  /** The height that the user has given to the panel; empty until then. */
  public ObjectProperty<OptionalDouble> panelHeightProperty() {
    return split.chosenHeightProperty();
  }

  /** What the user moves to change the height of the panel. */
  public Node divider() {
    return split.divider();
  }

  // --- What is shown ---------------------------------------------------------

  /** Takes the panel away: the calendar has the whole page. */
  public void hidePanel() {
    linking.cancel();
    listing = false;
    lines.cancel();
    split.setPanelShown(false);
  }

  /**
   * Shows the panel for what is selected in the calendar.
   *
   * @param narrowed what the lines of a day are limited to
   * @param editor what is in the place of the panel while its text is edited
   */
  public void showPanel(Filter narrowed, SessionState now, Optional<Node> editor) {
    state = now;
    filter = narrowed;
    split.setPanelShown(true);
    editor.ifPresent(node -> pane.showEditor(node, now));
    panel.setAlone(editor.isPresent());
    if (editor.isEmpty()) {
      showSelected();
    } else {
      show(when, false);
    }
  }

  private static void show(Node node, boolean there) {
    node.setVisible(there);
    node.setManaged(there);
  }

  /** The user is on another entry or day of the calendar, or on the same one of a new state. */
  public void follow() {
    if (hasPane() && !pane.isEditor()) {
      showSelected();
    }
  }

  private void showSelected() {
    LocalDate day = calendar.date();
    String name = new DateWords(messages, state.today()).full(day);
    Optional<EntryInfo> entry = selectedEntries().stream().findFirst();
    noteOf = entry.isEmpty() ? Optional.of(day) : Optional.empty();
    show(lines, noteOf.isPresent());
    show(tasks.node(), noteOf.isEmpty());
    // The tasks of an entry are in the list beside it.
    pane.setMarksTasks(noteOf.isPresent());
    if (noteOf.isPresent()) {
      lines.show(day, filter, state, () -> {});
    } else {
      lines.cancel();
    }
    if (entry.isPresent()) {
      String at = calendar.selectedTime();
      time = at.isEmpty() ? name : messages.text("date.with-time", name, at);
      pane.show(new PageSubject.OfEntry(entry.get()), state);
      if (pane.isReady()) {
        tellTime();
        tellTitle();
      }
      return;
    }
    time = "";
    when.setText(messages.text("notes.day.of", name));
    note.show(
        day,
        owner.note(day, state),
        state,
        messages.text("agenda.panel.or-entry"),
        messages.text("agenda.panel.no-entry"));
    if (pane.isReady()) {
      tellTitle();
    }
  }

  /**
   * Says whose note it is, once: over the page, or in the place of a title that is only the date of
   * that day.
   */
  private void tellTitle() {
    PageContent page = pane.page().contentProperty().get();
    boolean onlyDate =
        page != null
            && noteOf
                .filter(day ->
                    new DateWords(messages, state.today())
                        .isOnlyDate(PageRuns.plain(page.title().runs()), day))
                .isPresent();
    pane.page().lineForTitleProperty().set(onlyDate ? when.getText() : "");
    show(when, noteOf.isPresent() && !onlyDate && !pane.isEditor());
  }

  /** Says the time of the entry in its page, unless a date of the entry says it there already. */
  private void tellTime() {
    PageContent page = pane.page().contentProperty().get();
    boolean said =
        page == null
            || page.title().entry().isEmpty()
            || time.isEmpty()
            || !page.shows(Fact.DATES)
            || page.title().facts().dates().stream()
                .map(DateMark::description)
                .anyMatch(text ->
                    text.startsWith(messages.text("date.scheduled", time))
                        || text.startsWith(messages.text("date.deadline", time)));
    pane.page()
        .whenProperty()
        .set(said ? "" : Character.toUpperCase(time.charAt(0)) + time.substring(1));
  }

  private void check(PageTask task) {
    switch (task) {
      case PageTask.OfBox box -> owner.check(box.box());
      case PageTask.OfEntry entry -> owner.toggle(entry.entry());
    }
  }

  @Override
  public void showEvents() {
    if (hasPane() && noteOf.isPresent()) {
      lines.showEvents();
    }
  }

  private void showPages(LinkedPages found) {
    listed = found;
    boolean some = !found.all().isEmpty();
    if (!some && toWiki.isFocused()) {
      pane.focusPage();
    }
    show(toWiki, some);
    pages.show(found);
  }

  private void listLinks() {
    Optional<PageSubject> of = pane.shownProperty().get();
    if (of.isEmpty() || state == null) {
      linking.cancel();
      listing = false;
      showPages(LinkedPages.NONE);
      return;
    }
    SessionState now = state;
    var backlinks = paneOwner.backlinks(now.content());
    PlaceNames names = PlaceNames.ofDays(now, messages);
    listing = true;
    links.ask(
        linking,
        now.content(),
        resolver ->
            LinkedPages.of(
                List.of(of.get()),
                now.content(),
                names,
                resolver,
                backlinks,
                now.preferences().links().shown()),
        found -> {
          listing = false;
          failed = false;
          showPages(found);
        },
        failure -> {
          listing = false;
          failed = true;
          LOG.error("The pages of an entry could not be listed: {0}", LogValue.type(failure));
        });
  }

  // --- What the window asks --------------------------------------------------

  @Override
  public Region node() {
    return node;
  }

  @Override
  public PagePane pane() {
    return pane;
  }

  @Override
  public boolean hasPane() {
    return split.isPanelShown();
  }

  /** Without the panel the page is that of no file. */
  @Override
  public Optional<Path> file() {
    return hasPane() ? PaneHost.super.file() : Optional.empty();
  }

  @Override
  public List<EntryInfo> selectedEntries() {
    return calendar.selectedRows().stream().map(EntryRow::entry).toList();
  }

  @Override
  public Node selectedNode() {
    return calendar.selectedNode();
  }

  @Override
  public void focusContent() {
    calendar.requestFocus();
  }

  @Override
  public boolean isReady() {
    return calendar.statusProperty().get() == CalendarPage.Status.READY
        && pane.isReady()
        && lines.isReady()
        && !listing;
  }

  @Override
  public boolean hasFailed() {
    return failed || lines.hasFailed() || pane.hasFailed();
  }

  /** The boxes and the tasks of the panel, to be checked. */
  Node tasks() {
    return tasks.node();
  }

  /** The day that the panel lists, once it is made; nothing while it is about an entry. */
  public Optional<JournalDay> lines() {
    return noteOf.flatMap(_ -> lines.day());
  }

  /** The pages of the panel. */
  Node pages() {
    return pages.node();
  }
}
