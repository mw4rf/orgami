package orgami.app.journal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Subscription;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageView.Where;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.model.EntryMatches;
import orgami.app.note.OrgEditor;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.Backlinks;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The page of an entry or of a file with what links to it below, and the place of the note editor
 * when the text is edited (plan/UI.md §3). It is a part to be put in a page of the window.
 *
 * <p>Its owner calls {@link #show} with each state of the session: an entry is followed through the
 * changes of its file. The pane reads and draws; it writes nothing. Whatever the user asks for goes
 * to its {@link Owner}. Used on the JavaFX Application Thread.
 */
public final class PagePane extends Region {
  private static final Log LOG = Log.of(PagePane.class);

  /** The part of the height that the links have at most, unless the page leaves more. */
  private static final double LINKS_SHARE = 0.34;

  /** How many lines of its text the page keeps in sight before the links have that part. */
  private static final int LINES_FIRST = 8;

  /** What the pane asks of the page that it is in. */
  public interface Owner {
    /**
     * Does what a part of the page is for: checks a box, follows a link, or puts the editor in the
     * place of the page with {@link PagePane#showEditor}.
     */
    void request(PageRequest request);

    /** Goes to a file, or to an entry of it: where the page is. */
    void open(Path file, Optional<EntryInfo> entry);

    /** Goes to what links to the page or is linked from it: a day, a file, or an entry of it. */
    void openLinked(Path file, Optional<EntryInfo> entry);

    /** Returns what links to what in a state of the files; nothing as long as it is not known. */
    Optional<Backlinks> backlinks(WorkspaceContent content);
  }

  /** Lists the links in the place of the pane; null for a pane that lists them. */
  private Runnable linksElsewhere;

  /** What a page of a file is called; empty for the title of the file. */
  private String fileName = "";

  /** What has been read of a subject; nothing of one that is not in the files any more. */
  private record Read(PageSubject subject, PageContent page, List<Where> above, boolean writable) {
    @Override
    public String toString() {
      return "Read[" + page + "]";
    }
  }

  private final Messages messages;
  private final Owner owner;
  private final Background.Slot reading;
  private final Background.Slot listing;
  private final PageView page;
  private final Label title = new Label();
  private final VBox rows = new VBox();
  private final VBox links;

  /** Has the links as wide as the text of the page. */
  private final VBox beside;

  private final ScrollPane linked;

  /** What writes the page in its place; null for a pane whose page is only read. */
  private OrgEditor writer;

  /** The top of the page above the text that is written. */
  private PageHead head;

  /** Where the page is to stand again, now that it is not written any more. */
  private Optional<OrgEditor.Left> left = Optional.empty();

  /** In the place of the page: the editor, or why there is none; null for the page itself. */
  private Node instead;

  private boolean editor;
  private Optional<Where> home = Optional.empty();
  private Optional<PageSubject> asked = Optional.empty();
  private SessionState state;
  private LinkedFrom from = LinkedFrom.NONE;
  private final ReadOnlyObjectWrapper<Optional<PageSubject>> shown =
      new ReadOnlyObjectWrapper<>(this, "shown", Optional.empty());
  private boolean busy;
  private boolean failed;

  /** Whether the page gets the keyboard once it is read. */
  private boolean awaited;

  /** What the page goes to once it is read. */
  private OptionalInt toReveal = OptionalInt.empty();

  /** The folders that a file is in, which are before the title of its page. */
  private BiFunction<Path, WorkspaceContent, List<Where>> folders = (_, _) -> List.of();

  /** Whether the pane wants the height of what it shows. */
  private boolean ofContent;

  /** Something below the links; null if there is none. */
  private Node below;

  /** Something between the text and the links; null if there is none. */
  private Region after;

  /** Over what is after the text, while some of the text is hidden there. */
  private final Region edge = edge();

  /** The same at the top, under the head of the page. */
  private final Region topEdge = edge();

  /** Whether something is after the text in sight. */
  private boolean ends;

  /** That of the text in sight, read or written; null for none. */
  private ScrollBar textBar;

  /** What {@link #textBar} is in. */
  private Node scrolled;

  private Subscription following = Subscription.EMPTY;

  /** What the draft that is in sight or on its way is of; null without one. */
  private Object draft;

  /** Whether the page goes to its end once it is read. */
  private boolean toEnd;

  /** Whether that is there without a page too, as under the offer to create one. */
  private boolean belowAll;

  /** Whether the pane lists what links to its page. */
  private boolean linksListed = true;

  public PagePane(Background background, Messages messages, Owner owner) {
    this.messages = messages;
    this.owner = owner;
    this.reading = background.slot();
    this.listing = background.slot();
    this.page = new PageView(messages);
    page.setOnRequest(owner::request);
    getStyleClass().add("page-pane");
    title.setText(messages.text("page.links"));
    title.getStyleClass().add("page-links-title");
    rows.getStyleClass().add("page-links-rows");
    links = new VBox(title, rows);
    links.getStyleClass().add("page-links");
    beside = new VBox(links);
    beside.getStyleClass().add("page-links-beside");
    linked = new ScrollPane(beside);
    linked.setFitToWidth(true);
    linked.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    linked.setFocusTraversable(false);
    linked.getStyleClass().add("page-links-scroll");
    // It takes the keyboard whenever it is pressed, and has no use for it.
    linked
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            page.requestFocus();
          }
        });
    page.addEventHandler(KeyEvent.KEY_PRESSED, this::pressed);
    page.addEventHandler(KeyEvent.KEY_TYPED, this::typed);
    addEventHandler(
        MouseEvent.MOUSE_CLICKED,
        event -> {
          // The room under a draft is for its text too.
          if (isDraft() && event.getTarget() == this && event.getButton() == MouseButton.PRIMARY) {
            owner.request(new PageRequest.Write());
          }
        });
    getChildren().addAll(page, linked);
    showParts();
  }

  private static Region edge() {
    Region edge = new Region();
    edge.getStyleClass().add("page-edge");
    edge.setManaged(false);
    edge.setMouseTransparent(true);
    edge.setVisible(false);
    return edge;
  }

  /**
   * Has the page written in its place: a click in its text asks for the editor there, and the
   * editor looks like the page.
   *
   * @param commands those that the head of the page has buttons for
   */
  public void setWriter(OrgEditor value, Commands commands) {
    writer = value;
    head = new PageHead(page, new WritingBar(value, commands, messages));
    page.editedOnClickProperty().set(true);
  }

  /** Gives the editor the look and the top of the page, before it opens its text. */
  public void prepareWriter() {
    if (writer != null) {
      writer.setPage(head);
      writer.setMarksTasks(page.marksTasksProperty().get());
    }
  }

  /** Sets the first step of where the page is: the tab that has it. */
  public void setHome(Where value) {
    home = Optional.of(value);
  }

  /**
   * Sets what gives the steps between the tab and the title of a file. It is asked in the
   * background.
   */
  public void setFolders(BiFunction<Path, WorkspaceContent, List<Where>> value) {
    folders = value;
  }

  /** Puts something below the links to the page, which is there while it is visible. */
  public void setBelow(Node node) {
    below = node;
    links.getChildren().add(node);
    node.visibleProperty().addListener((_, _, _) -> showParts());
  }

  /**
   * Puts something under the last line of the text, read or written, which is there while it is
   * visible. It gets the margins of the page as its padding.
   */
  void setAfter(Region node) {
    after = node;
    node.visibleProperty().addListener((_, _, _) -> showParts());
    showParts();
  }

  /** Has the headings that have a state show the mark of a task, which marks them done, or not. */
  void setMarksTasks(boolean value) {
    page.marksTasksProperty().set(value);
  }

  /** Does the same for something that is also below what is in the place of the page. */
  void setBelowAll(Node node) {
    belowAll = true;
    setBelow(node);
  }

  /** Sets whether what links to the page is listed; something else may say it. */
  void setLinksListed(boolean value) {
    if (value != linksListed) {
      linksListed = value;
      if (!value || !busy) {
        showLinks();
      }
    }
  }

  /** Sets what a page of a file is called, where its title is said already. */
  void setFileName(String value) {
    fileName = value;
  }

  /**
   * Has the owner list the links, and not the pane.
   *
   * @param action is told when the page was read, when there is none any more, and when the links
   *     of the state are found
   */
  void listLinksElsewhere(Runnable action) {
    linksElsewhere = action;
  }

  /**
   * Has the pane want the height of what it shows, for an owner that has the height of its parts.
   */
  void setHeightOfContent() {
    ofContent = true;
    requestLayout();
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Shows the page of an entry or of a file as it is in a state of the session. The former page
   * stays until the new one is read; of the same subject, so do its place and its folds.
   */
  public void show(PageSubject subject, SessionState now) {
    boolean same = asked.equals(Optional.of(subject)) && isAsOf(now);
    if (instead != null) {
      left = isEditor() && writer != null ? writer.left() : Optional.empty();
      instead = null;
      editor = false;
      showParts();
    }
    if (same) {
      if (!busy) {
        standAgain(true);
      }
      return;
    }
    draft = null;
    if (!asked.equals(Optional.of(subject))) {
      toReveal = OptionalInt.empty();
    }
    asked = Optional.of(subject);
    read(subject, now);
  }

  /**
   * Shows a text that is not in the files yet as a page: pale, with a caret. Looking at it writes
   * nothing. A click, Enter or a character that is typed asks the owner to {@link
   * PageRequest.Write}.
   *
   * @param of the same for each state of the same draft
   * @param content makes the page, in the background; nothing if the text is there meanwhile
   */
  void showDraft(Object of, Supplier<Optional<PageContent>> content, SessionState now) {
    boolean same = of.equals(draft) && isAsOf(now);
    if (instead != null) {
      left = Optional.empty();
      instead = null;
      editor = false;
      showParts();
    }
    if (same) {
      return;
    }
    toReveal = OptionalInt.empty();
    asked = Optional.empty();
    draft = of;
    state = now;
    busy = true;
    listing.cancel();
    shown.set(Optional.empty());
    showLinks(LinkedFrom.NONE);
    tellOfLinks();
    reading.submit(
        content::get,
        found -> {
          busy = false;
          failed = false;
          if (found.isEmpty()) {
            clear();
            return;
          }
          page.whereProperty().set(home.stream().toList());
          page.boxesDisabledProperty().set(true);
          page.editOfferedProperty().set(true);
          page.textWidthProperty().set(now.preferences().ui().page().textWidth());
          page.draftProperty().set(true);
          page.setContent(found.get());
          showParts();
          takeKeyboard();
        },
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("A draft could not be made: {0}", LogValue.type(failure));
          clear();
        });
  }

  /** Whether what is in sight, or written in its place, is not in the files yet. */
  public boolean isDraft() {
    return draft != null;
  }

  /**
   * Does as {@link #showEditor(Node, SessionState)} for a text of which it is known where it is: a
   * draft that has been written is a page from then on.
   */
  void showEditor(PageSubject subject, Node node, SessionState now) {
    if (isDraft()) {
      draft = null;
      // The editor has the lines of the draft now; the title stays until the page is read.
      page.draftProperty().set(false);
      asked = Optional.of(subject);
      state = null;
    }
    showEditor(node, now);
  }

  /** A key that only begins a character is for the editor: the page cannot compose it. */
  private void pressed(KeyEvent event) {
    if (isDraft() && event.getCode().name().startsWith("DEAD_")) {
      owner.request(new PageRequest.Write());
    }
  }

  private void typed(KeyEvent event) {
    String text = event.getCharacter();
    // As in the editor: Control and Alt together write a character on some keyboards.
    boolean command = event.isMetaDown() || event.isControlDown() && !event.isAltDown();
    boolean printable = !text.isEmpty() && text.charAt(0) >= ' ' && text.charAt(0) != 0x7f;
    if (!isDraft() || writer == null || command || !printable) {
      return;
    }
    event.consume();
    owner.request(new PageRequest.Write());
    // A space alone is no text: it only opens the page.
    if (isEditor() && !text.isBlank()) {
      writer.type(event);
    }
  }

  private void takeKeyboard() {
    if (awaited && instead == null) {
      awaited = false;
      page.requestFocus();
    }
  }

  /** Scrolls the page to its end, at once or as soon as it is read. */
  void showEnd() {
    toEnd = busy;
    page.showEnd();
  }

  private void read(PageSubject subject, SessionState now) {
    state = now;
    busy = true;
    String name = fileName;
    reading.submit(
        () -> read(subject, now, name),
        read -> {
          busy = false;
          failed = false;
          if (read.isPresent()) {
            show(read.get());
          } else if (isEditor()) {
            // The text that is written keeps the top of its page; it is read again afterwards.
            state = null;
          } else {
            clear();
          }
        },
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("A page could not be read: {0}", LogValue.type(failure));
          clear();
        });
  }

  private void show(Read read) {
    PageContent before = page.contentProperty().get();
    boolean other = before == null || !before.isOfSamePage(read.page());
    // The former title must not lead to other places.
    page.whereProperty().set(read.above());
    page.boxesDisabledProperty().set(!read.writable());
    page.editOfferedProperty().set(read.writable());
    page.textWidthProperty().set(state.preferences().ui().page().textWidth());
    page.draftProperty().set(false);
    page.foldAtStart(read.page());
    page.setContent(read.page());
    shown.set(Optional.of(read.subject()));
    if (other) {
      showLinks(LinkedFrom.NONE);
      linked.setVvalue(0);
    }
    showParts();
    showLinks();
    if (instead == null) {
      standAgain(!other);
    }
    goToWanted();
    if (toEnd) {
      toEnd = false;
      page.showEnd();
    }
    takeKeyboard();
  }

  /**
   * Has the page that was asked for last start at a place in the text of its file, at once or as
   * soon as it is read.
   */
  public void reveal(int offset) {
    toReveal = OptionalInt.of(offset);
    goToWanted();
    requestLayout();
  }

  /**
   * Has the lines where they stood while they were written, and the same sections folded.
   *
   * @param samePage whether the page is still the one that was written
   */
  private void standAgain(boolean samePage) {
    Optional<OrgEditor.Left> place = left;
    left = Optional.empty();
    place
        .filter(_ -> samePage)
        .filter(one -> shown.get().filter(now -> now.file().equals(one.path())).isPresent())
        .ifPresent(one -> {
          page.setFoldedInFile(one.folded());
          page.showLineAt(one.caret(), one.y());
        });
  }

  /** The page needs to be read and to have been laid out; the layout asks for it again. */
  private void goToWanted() {
    if (toReveal.isEmpty()
        || busy
        || page.contentProperty().get() == null
        || page.getSkin() == null
        || page.getHeight() <= 0) {
      return;
    }
    int offset = toReveal.getAsInt();
    toReveal = OptionalInt.empty();
    page.reveal(offset);
  }

  private void clear() {
    page.draftProperty().set(false);
    toReveal = OptionalInt.empty();
    page.setContent(null);
    shown.set(Optional.empty());
    showLinks(LinkedFrom.NONE);
    tellOfLinks();
    showParts();
  }

  private Optional<Read> read(PageSubject subject, SessionState now, String name) {
    Optional<FileOutline> outline = now.content().outline(subject.file());
    if (outline.isEmpty()) {
      return Optional.empty();
    }
    FileOutline file = outline.get();
    boolean writable =
        Optional.ofNullable(now.content().files().get(subject.file()))
            .map(FileSnapshot::readOnlyReasons)
            .filter(List::isEmpty)
            .isPresent();
    List<Where> above = new ArrayList<>(home.stream().toList());
    return switch (subject) {
      case PageSubject.OfFile(Path path) -> {
        above.addAll(folders.apply(path, now.content()));
        yield Optional.of(
            new Read(
                subject,
                PageContent.of(
                    file,
                    name.isEmpty() ? PlaceNames.name(path, Optional.empty(), now.content()) : name,
                    now.preferences(),
                    messages,
                    now.today()),
                above,
                writable));
      }
      case PageSubject.OfEntry(EntryInfo entry) ->
          EntryMatches.between(List.of(entry), List.of(file))
              .now(entry)
              .flatMap(found -> of(file, found))
              .map(found -> {
                Optional<EntryInfo> parent =
                    file.entries().stream()
                        .filter(one ->
                            one != found && one.entry().span().contains(found.entry().span()))
                        .reduce((_, last) -> last);
                Path path = subject.file();
                above.add(
                    new Where(
                        PlaceNames.ofDays(now, messages).name(path, parent),
                        () -> owner.open(path, parent)));
                return new Read(
                    new PageSubject.OfEntry(found),
                    PageContent.of(file, found, now.preferences(), messages, now.today()),
                    above,
                    writable);
              });
    };
  }

  /** The note of a day in a date tree is read by itself: its entry is one of another outline. */
  private static Optional<EntryInfo> of(FileOutline file, EntryInfo entry) {
    return file.entries().stream().filter(one -> one.entry() == entry.entry()).findFirst();
  }

  /** Puts something in the place of the page, such as that there is none. */
  public void showInstead(Node node) {
    forget();
    put(node, false);
  }

  /**
   * Puts the note editor in the place of the page; {@link #show} brings the page back. The page is
   * read meanwhile, as its top and the links to it stay in sight.
   */
  public void showEditor(Node node, SessionState now) {
    prepareWriter();
    put(node, true);
    if (asked.isPresent() && !isAsOf(now)) {
      read(asked.get(), now);
    }
  }

  /** Whether the page would be the same if it was read in another state. */
  private boolean isAsOf(SessionState now) {
    return state != null
        && state.content() == now.content()
        && state.preferences().equals(now.preferences())
        && state.today().equals(now.today());
  }

  private void put(Node node, boolean isEditor) {
    instead = node;
    editor = isEditor;
    // It may have been in another part of the window meanwhile.
    showParts();
  }

  private void forget() {
    awaited = false;
    draft = null;
    toEnd = false;
    toReveal = OptionalInt.empty();
    reading.cancel();
    listing.cancel();
    busy = false;
    asked = Optional.empty();
    page.setContent(null);
    shown.set(Optional.empty());
    linked.setVvalue(0);
    showLinks(LinkedFrom.NONE);
    tellOfLinks();
  }

  private void tellOfLinks() {
    if (linksElsewhere != null) {
      linksElsewhere.run();
    }
  }

  private void showParts() {
    boolean there = instead == null;
    boolean isPage = there || isEditor() && writer != null;
    page.setVisible(there && page.contentProperty().get() != null);
    boolean any = !from.rows().isEmpty();
    title.setVisible(any);
    title.setManaged(any);
    rows.setVisible(any);
    rows.setManaged(any);
    linked.setVisible(
        isPage && page.contentProperty().get() != null && any
            || below != null
                && below.isVisible()
                && (belowAll && !there || isPage && page.contentProperty().get() != null));
    List<Node> all = new ArrayList<>(List.of(page, linked));
    if (after != null) {
      // The order in which the keyboard goes through them.
      all.add(1, after);
      if (!there) {
        all.add(1, instead);
      }
      all.add(edge);
      all.add(topEdge);
    } else if (!there) {
      all.add(instead);
    }
    if (!getChildren().equals(all)) {
      getChildren().setAll(all);
    }
    requestLayout();
  }

  // --- Links to here ---------------------------------------------------------

  /** Lists what links to the page. To be called again once the links of a state are found. */
  public void showLinks() {
    if (linksElsewhere != null) {
      linksElsewhere.run();
      return;
    }
    if (!linksListed) {
      listing.cancel();
      showLinks(LinkedFrom.NONE);
      return;
    }
    if (state == null || shown.get().isEmpty()) {
      return;
    }
    if (!state.preferences().ui().page().linksHere()) {
      listing.cancel();
      showLinks(LinkedFrom.NONE);
      return;
    }
    int limit = state.preferences().links().shown();
    WorkspaceContent content = state.content();
    PageSubject subject = shown.get().get();
    PlaceNames names = PlaceNames.ofDays(state, messages);
    owner
        .backlinks(content)
        .ifPresent(known ->
            listing.submit(
                () ->
                    LinkedFrom.of(
                        switch (subject) {
                          case PageSubject.OfEntry(EntryInfo entry) -> known.to(entry);
                          case PageSubject.OfFile(Path path) -> known.to(path);
                        },
                        content,
                        names,
                        limit),
                this::showLinks,
                failure ->
                    LOG.error("The links could not be listed: {0}", LogValue.type(failure))));
  }

  private void showLinks(LinkedFrom value) {
    // Nodes that stay keep the focus.
    if (!Objects.equals(value, from)) {
      from = value;
      rows.getChildren()
          .setAll(value.rows().stream().map(row -> new LinkRow(owner::openLinked, row)).toList());
      int others = value.total() - value.rows().size();
      if (others > 0) {
        Label more = new Label(messages.count("backlinks.more", others));
        more.getStyleClass().add("page-links-more");
        rows.getChildren().add(more);
      }
    }
    showParts();
  }

  // --- What is there ---------------------------------------------------------

  /** What was asked for last, whether it is in sight yet or not; nothing without a page. */
  public Optional<PageSubject> asked() {
    return asked;
  }

  /** What the page is of, as it was read last; nothing if there is no page. */
  public ReadOnlyObjectProperty<Optional<PageSubject>> shownProperty() {
    return shown.getReadOnlyProperty();
  }

  /** The page itself. */
  public PageView page() {
    return page;
  }

  /** What links to the page, from the top. */
  public List<Hyperlink> links() {
    return linked.isVisible()
        ? rows.getChildren().stream()
            .filter(Hyperlink.class::isInstance)
            .map(Hyperlink.class::cast)
            .toList()
        : List.of();
  }

  /** What is in the place of the page, if something is. */
  public Optional<Node> instead() {
    return Optional.ofNullable(instead);
  }

  /** Whether the note editor is in the place of the page. */
  public boolean isEditor() {
    return editor && instead != null;
  }

  /** Whether what was asked for is in sight. */
  public boolean isReady() {
    return !busy;
  }

  public boolean hasFailed() {
    return failed;
  }

  /** Gives the keyboard to the page, or to the first button of what is in its place. */
  public void focusPage() {
    awaited = instead == null && !page.isVisible();
    if (instead == null) {
      page.requestFocus();
      return;
    }
    instead.applyCss();
    Node button = instead.lookup(".button");
    (button == null ? instead : button).requestFocus();
  }

  /** Gives the keyboard to the text, read or written. */
  void focusText() {
    if (isEditor() && writer != null) {
      writer.requestFocus();
    } else {
      focusPage();
    }
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  protected void layoutChildren() {
    double left = snappedLeftInset();
    double top = snappedTopInset();
    double width = Math.max(0, getWidth() - left - snappedRightInset());
    double height = Math.max(0, getHeight() - top - snappedBottomInset());
    double added = isAfter() ? Math.ceil(after.prefHeight(width)) : 0;
    if (instead != null && !linked.isVisible() && added == 0) {
      instead.resizeRelocate(left, top, width, height);
      follow(left, top, width, height, false);
      return;
    }
    Node text = instead == null ? page : instead;
    double wanted = Math.ceil(text.prefHeight(width));
    align(width, 0);
    height = Math.max(0, height - added);
    double below = linked.isVisible() ? Math.ceil(beside.prefHeight(width)) : 0;
    double room = below == 0 ? 0 : Math.min(below, linksRoom(width, height, wanted));
    if (room < below) {
      // The scroll bar stands in the margin: what is beside it ends where the text over it does.
      align(width, barWidth());
    }
    double high = Math.min(wanted, height - room);
    text.resizeRelocate(left, top, width, high);
    if (added > 0) {
      after.resizeRelocate(left, top + high, width, added);
    }
    follow(left, top, width, high, added > 0);
    linked.resizeRelocate(left, top + high + added, width, room);
    if (instead == null) {
      goToWanted();
    }
  }

  /**
   * The height that the links have at most. They leave the page its first lines, as long as their
   * own first line is whole and in their part; what the page does not need is theirs. Lists that
   * are folded have the room for their heads.
   */
  private double linksRoom(double width, double height, double wanted) {
    double share = Math.floor(height * LINKS_SHARE);
    double free = height - wanted;
    if (instead != null && !isEditor() || free >= share) {
      return Math.max(share, free);
    }
    ToFirst toFirst = heightToFirst(beside, width);
    double first = Math.ceil(toFirst.height());
    if (!toFirst.found() && beside.lookup(".fold-head") != null) {
      // Lists that are all folded are as small as they can be.
      return Math.min(first, Math.floor(height / 2));
    }
    double page = Math.min(wanted, Math.ceil(this.page.heightWithLines(LINES_FIRST, width)));
    return Math.clamp(height - page, Math.min(first, share), share);
  }

  /** The height of a part down to its first line that leads somewhere, or the whole of it. */
  private record ToFirst(double height, boolean found) {}

  private static ToFirst heightToFirst(Node node, double width) {
    if (!(node instanceof VBox box)) {
      return new ToFirst(
          node.prefHeight(width), node instanceof ButtonBase && !(node instanceof FoldHead));
    }
    double inner = width - box.snappedLeftInset() - box.snappedRightInset();
    double height = box.snappedTopInset();
    boolean first = true;
    for (Node child : box.getChildren()) {
      if (!child.isManaged()) {
        continue;
      }
      ToFirst part = heightToFirst(child, inner);
      height += part.height() + (first ? 0 : box.getSpacing());
      first = false;
      if (part.found()) {
        return new ToFirst(height, true);
      }
    }
    return new ToFirst(height + box.snappedBottomInset(), false);
  }

  private double barWidth() {
    return bar(linked).map(bar -> bar.prefWidth(-1)).orElse(0.0);
  }

  private static Optional<ScrollBar> bar(Parent in) {
    return in.lookupAll(".scroll-bar").stream()
        .filter(ScrollBar.class::isInstance)
        .map(ScrollBar.class::cast)
        .filter(bar -> bar.getOrientation() == Orientation.VERTICAL)
        .findFirst();
  }

  /**
   * Has the edges of the text in sight show whether some of it is hidden there. Only a page that
   * can have something after its text has them.
   *
   * @param after whether something is after the text now
   */
  private void follow(double left, double top, double width, double height, boolean after) {
    ends = after;
    double side = page.sideOf(width) + PageSkin.TEXT_LEFT;
    double wide = Math.max(0, width - 2 * side);
    topEdge.resizeRelocate(left + side, top, wide, 1);
    edge.resizeRelocate(left + side, top + height - 1, wide, 1);
    boolean isText = instead == null || isEditor();
    follow(this.after == null || !isText ? null : instead == null ? page : instead);
  }

  private void follow(Node text) {
    if (scrolled != text || textBar == null && text != null) {
      scrolled = text;
      following.unsubscribe();
      textBar = text instanceof Parent parent ? bar(parent).orElse(null) : null;
      following =
          textBar == null
              ? Subscription.EMPTY
              : Subscription.combine(
                  textBar.visibleProperty().subscribe((_, _) -> showEdge()),
                  textBar.maxProperty().subscribe((_, _) -> showEdge()),
                  textBar.visibleAmountProperty().subscribe((_, _) -> showEdge()),
                  textBar.valueProperty().subscribe((_, _) -> showEdge()));
    }
    showEdge();
  }

  private void showEdge() {
    edge.setVisible(ends && hidden() > PageSkin.END);
    topEdge.setVisible(over() > 0.5);
  }

  /** The height of what is under the end of the text in sight, its last margin too. */
  private double hidden() {
    if (!isScrolling()) {
      return 0;
    }
    // The page that is read counts in pixels, the one that is written in parts of its height.
    return (1 - textBar.getValue() / textBar.getMax()) * most();
  }

  /** The height of what is over the top of the text in sight. */
  private double over() {
    return isScrolling() ? textBar.getValue() / textBar.getMax() * most() : 0;
  }

  private boolean isScrolling() {
    return textBar != null && textBar.isVisible() && textBar.getVisibleAmount() > 0;
  }

  /** How far the text can be scrolled. */
  private double most() {
    double all = textBar.getMax() * textBar.getHeight() / textBar.getVisibleAmount();
    return all - textBar.getHeight();
  }

  /**
   * Gives what is under the text the margins of the text.
   *
   * @param bar the width of what is in the right margin of the links already
   */
  private void align(double width, double bar) {
    double side = page.sideOf(width);
    Insets around = new Insets(0, side - bar, 0, side);
    if (!beside.getPadding().equals(around)) {
      beside.setPadding(around);
    }
    if (after != null && after.getPadding().getLeft() != side) {
      after.setPadding(new Insets(0, side, 0, side));
    }
  }

  private boolean isAfter() {
    return after != null && after.isVisible();
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double width) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return 480;
  }

  @Override
  protected double computePrefHeight(double width) {
    if (!ofContent) {
      return 480;
    }
    double insets = snappedLeftInset() + snappedRightInset();
    double room = width < 0 ? -1 : Math.max(0, width - insets);
    double height =
        instead != null
            ? instead.prefHeight(room) + (isEditor() && linked.isVisible() ? linksHeight(room) : 0)
            : (page.isVisible() ? page.prefHeight(room) : 0)
                + (linked.isVisible() ? linksHeight(room) : 0);
    return snappedTopInset() + Math.ceil(height) + snappedBottomInset();
  }

  private double linksHeight(double width) {
    return links.prefHeight(width < 0 ? -1 : width - 2 * page.sideOf(width));
  }

  @Override
  public Orientation getContentBias() {
    return ofContent ? Orientation.HORIZONTAL : null;
  }
}
