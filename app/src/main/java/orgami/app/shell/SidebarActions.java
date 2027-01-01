package orgami.app.shell;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.links.PlaceNames;
import orgami.app.model.CalendarLines;
import orgami.app.model.KeptPlaces;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel;
import orgami.app.model.SidebarOrder;
import orgami.app.model.SidebarOrders;
import orgami.app.session.FilesOnDisk;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.links.FileMove;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.SidebarPreferences.Group;

/**
 * Makes what the sidebar shows, and makes it again when the files or the preferences change. It
 * also has the menus of its lines, the pinned files and those opened last. Used on the JavaFX
 * Application Thread.
 */
final class SidebarActions {
  /**
   * What was made of a state, with what was found on the disk for it.
   *
   * @param notes what has the notes, which the sidebar may leave out
   */
  private record Made(
      SessionState state, FilesOnDisk disk, SidebarModel model, SidebarModel notes) {}

  private final Messages messages;
  private final SidebarView sidebar;
  private final ObjectProperty<SidebarOrders> orders;
  private final ObjectProperty<KeptPlaces> places;
  private final Function<WorkspaceContent, PlaceNames> names;
  private final Consumer<SidebarModel> onShown;
  private final Consumer<Throwable> onFailure;
  private final Background.Slot counting;
  private final Background.Slot looking;
  private SessionState state;
  private CalendarLines calendars = CalendarLines.NONE;

  /** The notes in another part of the window than the sidebar, and what shows them there. */
  private Optional<SidebarView> noteLines = Optional.empty();

  private Consumer<SidebarModel> showNotes = _ -> {};

  /** The files of the state; the commands depend on it. */
  private final ReadOnlyObjectWrapper<Optional<WorkspaceContent>> content =
      new ReadOnlyObjectWrapper<>(Optional.empty());

  /** What the sidebar was made with; null before that. */
  private Made made;

  /**
   * @param names what the notes of a state are called
   * @param onShown called each time that the sidebar shows something else
   */
  SidebarActions(
      MainWindow window,
      Background background,
      Messages messages,
      SidebarView sidebar,
      Function<WorkspaceContent, PlaceNames> names,
      Consumer<SidebarModel> onShown,
      Consumer<Throwable> onFailure) {
    this.messages = messages;
    this.sidebar = sidebar;
    this.names = names;
    this.orders = window.sidebarOrdersProperty();
    this.places = window.placesProperty();
    this.onShown = onShown;
    this.onFailure = onFailure;
    this.counting = background.slot();
    this.looking = background.slot();
    sidebar.setMenu(this::menu);
    orders.addListener((_, _, _) -> {
      if (state != null) {
        count();
      }
    });
    places.addListener((_, _, _) -> {
      if (made != null) {
        show();
      }
    });
  }

  /**
   * Has the notes shown there too, by the same lines with the same menus. The same groups are open
   * in both.
   *
   * @param show gets the notes as {@link SidebarModel#notes} has them
   */
  void setNotes(SidebarView lines, Consumer<SidebarModel> show) {
    noteLines = Optional.of(lines);
    showNotes = show;
    lines.setMenu(this::menu);
    sidebar.toggledProperty().subscribe(lines::setToggled);
    lines.toggledProperty().addListener((_, _, now) -> sidebar.setToggled(now));
  }

  // --- What is shown ---------------------------------------------------------

  /** Returns the times of the files that the orders need. */
  private static Set<FilesOnDisk.Time> times(SidebarOrders orders, SessionState state) {
    Set<Group> groups = EnumSet.of(Group.NOTES);
    groups.addAll(state.preferences().ui().sidebar().groups());
    return orders.times(List.copyOf(groups));
  }

  /**
   * Makes the sidebar of a state whose files are read.
   *
   * @param opening whether the files were not open before
   */
  void follow(SessionState state, boolean opening) {
    this.state = state;
    content.set(Optional.of(state.content()));
    if (opening) {
      forgetLostFiles(state.content());
    }
    count();
  }

  /** Makes it again, as the notes are called otherwise now. */
  void namesChanged() {
    if (state != null) {
      count();
    }
  }

  /** The other calendars are others, or are shown or hidden now. */
  void setCalendars(CalendarLines value) {
    calendars = value;
    if (made != null) {
      show();
    }
  }

  /** Makes nothing more until there are files again. */
  void cancel() {
    state = null;
    made = null;
    content.set(Optional.empty());
    counting.cancel();
    looking.cancel();
  }

  /** Looks for what the workspace does not tell, such as a new folder without files. */
  void lookAgain() {
    if (made == null) {
      return;
    }
    SessionState seen = state;
    SidebarOrders wanted = orders.get();
    looking.submit(
        () -> FilesOnDisk.look(seen, times(wanted, seen)),
        found -> {
          if (made != null && !found.equals(made.disk())) {
            count();
          }
        },
        onFailure);
  }

  private void count() {
    SessionState counted = state;
    SidebarOrders wanted = orders.get();
    PlaceNames named = names.apply(counted.content());
    counting.submit(
        () -> {
          FilesOnDisk found = FilesOnDisk.look(counted, times(wanted, counted));
          SidebarModel model = SidebarModel.of(counted, found, wanted, named::name, messages);
          boolean hasNotes = counted.preferences().ui().sidebar().groups().contains(Group.NOTES);
          return new Made(
              counted,
              found,
              model,
              hasNotes
                  ? model
                  : SidebarModel.ofNotes(counted, found, wanted, named::name, messages));
        },
        value -> {
          made = value;
          show();
        },
        onFailure);
  }

  private void show() {
    sidebar.setCalendars(calendars);
    SidebarModel model =
        made.model()
            .with(
                places.get(),
                calendars,
                made.state(),
                names.apply(made.state().content())::name,
                messages);
    sidebar.show(model);
    showNotes.accept(made.notes().notes(places.get(), recentCount(made.state()), messages));
    onShown.accept(model);
  }

  private static int recentCount(SessionState state) {
    return state.preferences().ui().sidebar().recentCount();
  }

  // --- Pinned files and files opened last ------------------------------------

  /**
   * A file that is not there now may be back in a moment, as when another program writes it. It is
   * forgotten at the next opening only, and only if its folder is there and could be read.
   */
  private void forgetLostFiles(WorkspaceContent content) {
    places.set(
        places
            .get()
            .without(file ->
                !content.files().containsKey(file)
                    && content.root(file).isPresent()
                    && content.problems().stream()
                        .noneMatch(problem -> file.startsWith(problem.path()))));
  }

  /** Takes note of a file that is opened. */
  void opened(Path file, Opening opening) {
    if (isThere(file)) {
      change(kept -> kept.opened(new Place(file, opening), recentCount(state)));
    }
  }

  /** Follows a file or a folder that has another path now. */
  void moved(Path from, Path to) {
    sidebar.moved(new FileMove(from, to)::follow);
    noteLines.ifPresent(lines -> lines.moved(new FileMove(from, to)::follow));
    change(kept -> kept.moved(from, to));
  }

  private void change(UnaryOperator<KeptPlaces> change) {
    places.set(change.apply(places.get()));
  }

  private boolean isThere(Path file) {
    return content.get().filter(files -> files.files().containsKey(file)).isPresent();
  }

  /** Returns the pinned files in sight: others may be of another workspace. */
  private List<Path> pinned() {
    return places.get().pinned().stream().map(Place::file).filter(this::isThere).toList();
  }

  /** A note is opened in the editor, whatever it is shown in when it is pinned. */
  private Opening opening(Path file) {
    return Notes.folders(state.content().roots(), state.preferences().notes()).stream()
            .anyMatch(file::startsWith)
        ? Opening.EDITOR
        : Opening.OUTLINE;
  }

  private void pin(Path file) {
    change(kept -> kept.pin(new Place(file, opening(file))));
  }

  private void unpin(Path file) {
    change(kept -> kept.unpin(file));
  }

  private boolean canMove(Path file, int by) {
    List<Path> pinned = pinned();
    int from = pinned.indexOf(file);
    return from >= 0 && from + by >= 0 && from + by < pinned.size();
  }

  /** Moves a file by one line, over those that are out of sight. */
  private void move(Path file, int by) {
    if (!canMove(file, by)) {
      return;
    }
    List<Path> pinned = pinned();
    int before = pinned.indexOf(file) + (by < 0 ? by : by + 1);
    change(kept ->
        kept.movePinned(
            file, before < pinned.size() ? Optional.of(pinned.get(before)) : Optional.empty()));
  }

  /**
   * Returns what puts a pinned file beside another one that is in sight, over those that are not;
   * nothing if it is there already.
   *
   * @param after whether it goes after the other one
   */
  Optional<Runnable> reorder(Path file, Path other, boolean after) {
    List<Path> pinned = pinned();
    int from = pinned.indexOf(file);
    int at = pinned.indexOf(other);
    int before = after ? at + 1 : at;
    if (from < 0 || at < 0 || before == from || before == from + 1) {
      return Optional.empty();
    }
    return Optional.of(() ->
        change(kept ->
            kept.movePinned(
                file,
                before < pinned.size() ? Optional.of(pinned.get(before)) : Optional.empty())));
  }

  /** Returns the folder of the notes, if there is one and only one. */
  Optional<Path> notesFolder() {
    List<Path> folders =
        state == null
            ? List.of()
            : Notes.folders(state.content().roots(), state.preferences().notes());
    return folders.size() == 1 ? Optional.of(folders.getFirst()) : Optional.empty();
  }

  /**
   * Gives the commands what they do.
   *
   * @param file the one that they are about: that which is shown, or of the selected entries
   */
  void implement(Commands commands, ObservableValue<Optional<Path>> file) {
    String notPinned = messages.text("palette.reason.not-pinned");
    Supplier<Path> wanted = () -> file.getValue().orElseThrow();
    commands.on(
        CommandId.PIN,
        () -> pin(wanted.get()),
        when(file, path -> !places.get().isPinned(path)),
        messages.text("palette.reason.pinned"));
    commands.on(
        CommandId.UNPIN,
        () -> unpin(wanted.get()),
        when(file, path -> places.get().isPinned(path)),
        notPinned);
    commands.on(
        CommandId.MOVE_PIN_UP,
        () -> move(wanted.get(), -1),
        when(file, path -> canMove(path, -1)),
        messages.text("palette.reason.pin-first"));
    commands.on(
        CommandId.MOVE_PIN_DOWN,
        () -> move(wanted.get(), 1),
        when(file, path -> canMove(path, 1)),
        messages.text("palette.reason.pin-last"));
  }

  private BooleanBinding when(ObservableValue<Optional<Path>> file, Predicate<Path> condition) {
    return Bindings.createBooleanBinding(
        () -> file.getValue().filter(this::isThere).filter(condition).isPresent(),
        file,
        places,
        content);
  }

  // --- Menus -----------------------------------------------------------------

  private Function<SidebarItem.Key, List<MenuItem>> more = _ -> List.of();
  private Supplier<Optional<ContextMenu>> tagChoice = Optional::empty;
  private Supplier<Optional<ContextMenu>> calendarMenu = Optional::empty;

  private Optional<ContextMenu> menu(SidebarItem.Key key) {
    if (state == null) {
      return Optional.empty();
    }
    return switch (key) {
      case Section section when section == Section.NOTES ->
          Optional.of(orders(orders.get().notes(), order -> orders.get().withNotes(order)));
      case Section section when section == Section.FILES ->
          Optional.of(orders(orders.get().files(), order -> orders.get().withFiles(order)));
      case Section section when section == Section.TAGS -> tagChoice.get();
      case Section section when section == Section.CALENDARS -> calendarMenu.get();
      case SidebarItem.Note(Path file) -> Optional.of(menu(key, file));
      case SidebarItem.OrgFile(Path file, _) -> Optional.of(menu(key, file));
      case SidebarItem.Pinned(Place place) -> Optional.of(menu(key, place.file()));
      case SidebarItem.Recent(Place place) -> Optional.of(menu(key, place.file()));
      default -> {
        List<MenuItem> items = more.apply(key);
        yield items.isEmpty()
            ? Optional.empty()
            : Optional.of(new ContextMenu(items.toArray(MenuItem[]::new)));
      }
    };
  }

  /** Sets what makes the menu of the title of the tags. */
  void setTagChoice(Supplier<ContextMenu> menu) {
    tagChoice = () -> Optional.of(menu.get());
  }

  /** Sets what makes the menu of the title of the other calendars. */
  void setCalendarMenu(Supplier<ContextMenu> menu) {
    calendarMenu = () -> Optional.of(menu.get());
  }

  /** Sets what gives the menu of a line, or adds to it if it has one here; no items, no menu. */
  void setMoreMenus(Function<SidebarItem.Key, List<MenuItem>> items) {
    more = items;
  }

  private ContextMenu orders(SidebarOrder current, Function<SidebarOrder, SidebarOrders> with) {
    return ChoiceButton.menu(
        Stream.of(SidebarOrder.values())
            .map(order ->
                new Choice(
                    messages.text("sidebar.order." + order.word()),
                    order == current,
                    () -> orders.set(with.apply(order))))
            .toList());
  }

  private ContextMenu menu(SidebarItem.Key key, Path file) {
    ContextMenu menu =
        places.get().isPinned(file)
            ? new ContextMenu(
                item(CommandId.UNPIN, () -> unpin(file), true),
                item(CommandId.MOVE_PIN_UP, () -> move(file, -1), canMove(file, -1)),
                item(CommandId.MOVE_PIN_DOWN, () -> move(file, 1), canMove(file, 1)))
            : new ContextMenu(item(CommandId.PIN, () -> pin(file), true));
    List<MenuItem> added = more.apply(key);
    if (!added.isEmpty()) {
      menu.getItems().add(new SeparatorMenuItem());
      menu.getItems().addAll(added);
    }
    return menu;
  }

  private MenuItem item(CommandId command, Runnable action, boolean available) {
    MenuItem item = new MenuItem(messages.text(command.messageKey()));
    item.setMnemonicParsing(false);
    item.setDisable(!available);
    item.setOnAction(_ -> action.run());
    return item;
  }
}
