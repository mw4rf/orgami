package orgami.app.journal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.MessagePane;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageView.Where;
import orgami.app.links.LinkedFrom;
import orgami.app.links.Mentioned;
import orgami.app.model.FileNames;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.theme.Icon;
import orgami.app.views.BacklinkSection;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.FileMove;
import orgami.engine.notes.Notes;

/**
 * The page of the tab Wiki (plan/UI.md §3): the notes as the sidebar has them, and the page of one
 * with what links to it and what mentions it. In a page without room for both, the page is under
 * the notes. It remembers which pages it has shown, for the commands that go back and forward.
 *
 * <p>It shows what {@link #show} gives it and writes nothing. Used on the JavaFX Application
 * Thread.
 */
public final class WikiPage extends Region implements PaneHost {
  private static final PseudoClass STACKED = PseudoClass.getPseudoClass("stacked");

  // In units of the size of the text.
  private static final double FOLD = 40;
  private static final double COLUMN_LEAST = 14;
  private static final double COLUMN_MOST = 24;
  private static final double COLUMN_SHARE = 0.3;

  /** The part of the height that the notes have when the page is under them. */
  private static final double STACKED_SHARE = 0.4;

  private final Messages messages;
  private final HBox tools = new HBox();
  private final Button create;
  private final WikiColumn column;
  private final Region line = new Region();
  private final PagePane pane;
  private final BacklinkSection mentions;

  /** For the size of the text. */
  private final Text unit = new Text(" ");

  private final WikiHistory history = new WikiHistory();
  private final ReadOnlyBooleanWrapper canGoBack = new ReadOnlyBooleanWrapper(this, "canGoBack");
  private final ReadOnlyBooleanWrapper canGoForward =
      new ReadOnlyBooleanWrapper(this, "canGoForward");
  private Predicate<Path> exists = _ -> false;

  /** Whether the page is to stay where it is although its file has another path. */
  private boolean staying;

  /** What was found last, which may be of another file than that of the page. */
  private Mentioned mentioned = Mentioned.NONE;

  /** What each of the messages in the place of the page is for. */
  private enum Offer {
    CHOOSE,
    CREATE
  }

  /**
   * @param open goes to a file, or an entry of it, that mentions the page
   * @param link makes a mention a link
   */
  public WikiPage(
      Background background,
      Messages messages,
      Commands commands,
      PagePane.Owner paneOwner,
      BiConsumer<Path, Optional<EntryInfo>> open,
      BiConsumer<Mentioned.Target, Mentioned.Row> link) {
    this.messages = messages;
    getStyleClass().add("wiki-page");
    create = textButton(commands.get(CommandId.NEW_NOTE));
    Region between = new Region();
    HBox.setHgrow(between, Priority.ALWAYS);
    tools
        .getChildren()
        .addAll(
            create,
            textButton(commands.get(CommandId.SHOW_LINK_MAP)),
            textButton(commands.get(CommandId.SHOW_CHANGES)),
            between,
            iconButton(commands.get(CommandId.GO_BACK), Icon.BACK),
            iconButton(commands.get(CommandId.GO_FORWARD), Icon.FORWARD));
    tools.getStyleClass().add("wiki-tools");
    column = new WikiColumn(messages);
    pane = new PagePane(background, messages, paneOwner);
    pane.setHome(
        new Where(messages.text("topbar.tab.show-wiki"), () -> column.focus(Optional.empty())));
    pane.setFolders(this::folders);
    mentions = new BacklinkSection(messages, open, link);
    pane.setBelow(mentions);
    pane.shownProperty().addListener((_, _, _) -> showMentions());
    line.getStyleClass().add("wiki-line");
    unit.setVisible(false);
    unit.setManaged(false);
    getChildren().addAll(tools, column, line, pane, unit);
  }

  private static Button textButton(Command command) {
    Button button = new Button();
    button.textProperty().bind(command.titleProperty());
    button.getStyleClass().add("wiki-tool");
    bind(button, command);
    return button;
  }

  private static Button iconButton(Command command, Icon icon) {
    Button button = new Button("", icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(USE_PREF_SIZE);
    button.getStyleClass().add("icon-button");
    button.setAccessibleText(command.title());
    bind(button, command);
    return button;
  }

  private static void bind(Button button, Command command) {
    button.setMinWidth(USE_PREF_SIZE);
    button.disableProperty().bind(command.disabled());
    button.visibleProperty().bind(command.present());
    button.managedProperty().bind(command.present());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(_ -> command.run());
  }

  /** Sets what goes where a line of the column leads. */
  public void setOnChoose(Consumer<SidebarItem.Key> action) {
    column.setOnChoose(action);
  }

  // --- What is shown ---------------------------------------------------------

  /** Shows the notes, as {@link SidebarModel#notes} has them. */
  public void showNotes(SidebarModel notes) {
    column.show(notes);
    if (pane.instead().filter(node -> node.getUserData() instanceof Offer).isPresent()) {
      offer();
    }
  }

  /**
   * Shows the page of a note in a state of the session, or that none is chosen.
   *
   * @param editor what is in the place of the page while a text is edited
   */
  public void show(Optional<Path> note, SessionState state, Optional<Node> editor) {
    exists = state.content().files()::containsKey;
    column.setPlace(place(state));
    if (note.isPresent() && !history.current().equals(note)) {
      leave();
      history.visit(note.get());
    }
    followHistory();
    if (editor.isPresent()) {
      pane.showEditor(editor.get(), state);
    } else if (note.isPresent()) {
      pane.show(new PageSubject.OfFile(note.get()), state);
      if (staying) {
        restore();
      }
      staying = false;
    } else {
      offer();
    }
  }

  /** The words that are there already stay. */
  private void offer() {
    Offer offer = column.hasNotes() ? Offer.CHOOSE : Offer.CREATE;
    if (pane.instead().filter(node -> node.getUserData() == offer).isPresent()) {
      return;
    }
    Node node =
        switch (offer) {
          case CHOOSE -> new MessagePane(messages.text("wiki.choose"), "");
          // The column says it, under the button that makes one.
          case CREATE -> new Region();
        };
    node.setUserData(offer);
    pane.showInstead(node);
  }

  /** Says where the notes of a workspace are. */
  private String place(SessionState state) {
    List<Path> roots = state.content().roots();
    List<String> names =
        Notes.folders(roots, state.preferences().notes()).stream()
            .map(folder -> {
              String name = FileNames.of(roots, folder);
              return name.isEmpty() ? name(folder) : name;
            })
            .toList();
    return switch (names.size()) {
      case 0 -> "";
      case 1 -> messages.text("wiki.place", names.getFirst());
      default -> messages.text("wiki.places", names.stream().collect(Collectors.joining(", ")));
    };
  }

  private static String name(Path path) {
    return path.getFileName() == null ? path.toString() : path.getFileName().toString();
  }

  /** The steps from the tab to a note are the lines that it is under in the column. */
  private List<Where> folders(Path note, WorkspaceContent content) {
    List<Where> steps = new ArrayList<>();
    for (Path folder = note.getParent();
        folder != null && folder.getNameCount() > 0;
        folder = folder.getParent()) {
      Path one = folder;
      if (content.roots().contains(one)) {
        break;
      }
      steps.addFirst(new Where(name(one), () -> column.focus(Optional.of(one))));
    }
    return steps;
  }

  /** Marks the lines of the page that is shown. */
  public void mark(Set<SidebarItem.Key> keys) {
    column.mark(keys, file());
  }

  /** Sets what mentions a file; it is shown on the page of that file. */
  public void showMentions(Mentioned found) {
    mentioned = found;
    showMentions();
  }

  private void showMentions() {
    Optional<Path> note = pane.shownProperty().get().map(PageSubject::file);
    boolean here =
        note.isPresent()
            && mentioned
                .of()
                .filter(target -> target.entry().isEmpty() && target.file().equals(note.get()))
                .isPresent();
    mentions.show(Optional.empty(), false, LinkedFrom.NONE, here ? mentioned : Mentioned.NONE);
  }

  // --- The pages that were shown ---------------------------------------------

  /** Remembers where the page is that is left, if it is the current one. */
  private void leave() {
    if (history.current().isPresent()
        && pane.shownProperty().get().map(PageSubject::file).equals(history.current())) {
      history.leave(pane.page().topOffset());
    }
  }

  private void followHistory() {
    canGoBack.set(history.canStep(-1, exists));
    canGoForward.set(history.canStep(1, exists));
  }

  public ReadOnlyBooleanProperty canGoBackProperty() {
    return canGoBack.getReadOnlyProperty();
  }

  public ReadOnlyBooleanProperty canGoForwardProperty() {
    return canGoForward.getReadOnlyProperty();
  }

  /**
   * Makes the page before or after the current one the current one, which {@link #show} is then to
   * be given, and {@link #restore} called. The text must have been left.
   */
  public Optional<Path> step(int direction) {
    leave();
    boolean found = history.step(direction, exists);
    followHistory();
    return found ? history.current() : Optional.empty();
  }

  /** Scrolls the page to where it was when it was left. */
  public void restore() {
    OptionalInt top = history.top();
    top.ifPresent(pane::reveal);
  }

  /** The page that is shown or was last, if it is still there. */
  public Optional<Path> last() {
    return history.current().filter(exists);
  }

  /** A file has another path. */
  public void moved(FileMove move) {
    if (history.current().filter(move::moves).isPresent()) {
      leave();
      staying = true;
    }
    history.moved(move);
  }

  // --- What is there ---------------------------------------------------------

  /** The lines of the notes. */
  public SidebarView lines() {
    return column.lines();
  }

  /** The field that finds notes by their names. */
  public TextField field() {
    return column.field();
  }

  /** What is said in the place of the lines while there are none. */
  public Label nothing() {
    return column.nothing();
  }

  /** What mentions the page without a link. */
  public BacklinkSection mentions() {
    return mentions;
  }

  @Override
  public Node node() {
    return this;
  }

  @Override
  public PagePane pane() {
    return pane;
  }

  @Override
  public List<EntryInfo> selectedEntries() {
    return List.of();
  }

  @Override
  public Node selectedNode() {
    return pane;
  }

  /** The notes, unless there is a page to read. */
  @Override
  public void focusContent() {
    if (pane.asked().isPresent()) {
      pane.focusPage();
    } else if (column.hasNotes()) {
      column.focus(Optional.empty());
    } else {
      create.requestFocus();
    }
  }

  @Override
  public boolean isReady() {
    return pane.isReady();
  }

  @Override
  public boolean hasFailed() {
    return pane.hasFailed();
  }

  /** The tags of the window are for lists of entries. */
  @Override
  public boolean isNarrowed() {
    return false;
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  protected void layoutChildren() {
    double width = getWidth();
    double top = Math.ceil(tools.prefHeight(width));
    tools.resizeRelocate(0, 0, width, top);
    double em = unit.getFont().getSize();
    double height = Math.max(0, getHeight() - top);
    boolean stacked = width < FOLD * em;
    pseudoClassStateChanged(STACKED, stacked);
    if (stacked) {
      double high = Math.round(height * STACKED_SHARE);
      column.resizeRelocate(0, top, width, high);
      line.resizeRelocate(0, top + high, width, 1);
      pane.resizeRelocate(0, top + high + 1, width, Math.max(0, height - high - 1));
    } else {
      double wide =
          Math.round(Math.clamp(width * COLUMN_SHARE, COLUMN_LEAST * em, COLUMN_MOST * em));
      column.resizeRelocate(0, top, wide, height);
      line.resizeRelocate(wide, top, 1, height);
      pane.resizeRelocate(wide + 1, top, width - wide - 1, height);
    }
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
    return 800;
  }

  @Override
  protected double computePrefHeight(double width) {
    return 600;
  }
}
