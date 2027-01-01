package orgami.app.shell;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.css.PseudoClass;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.controls.AboutSheet;
import orgami.app.controls.BannerBar;
import orgami.app.controls.ClockIndicator;
import orgami.app.controls.CommandPalette;
import orgami.app.controls.MessagePane;
import orgami.app.controls.SheetPane;
import orgami.app.controls.ThreePanes;
import orgami.app.history.Received;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.CapturePlace;
import orgami.app.model.KeptPlaces;
import orgami.app.model.SidebarOrders;
import orgami.app.model.TagFilter;
import orgami.app.platform.AppIcon;
import orgami.app.platform.MenuKey;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemMenu;
import orgami.app.platform.SystemVersions;
import orgami.app.session.SessionProblem;
import orgami.app.theme.Theme;
import orgami.app.views.Pages;
import orgami.engine.preferences.CommandPalettePreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.StatusItem;
import orgami.engine.preferences.StripPreferences;

/**
 * The main window: menu bar, header, three panes and status bar (plan/UI.md §3). It starts empty
 * and complete, without a workspace; others then put their views in its panes. Used on the JavaFX
 * Application Thread.
 */
public final class MainWindow {
  /** How much of a wide window a page takes. */
  enum PageWidth {
    /** No more than what a line of text needs, if the layout says so. */
    TEXT,
    /** All of it: a grid. */
    WHOLE
  }

  private final Stage stage = new Stage();
  private final Scene scene;
  private final BorderPane root = new BorderPane();
  private final BorderPane middle = new BorderPane();
  private final ThreePanes panes;
  private final WindowHeader header;
  private final TopBar tabs;
  private final PageHead pageHead;

  /** What is above the panes. */
  private final WindowTop top;

  private final StatusBar status;
  private final BannerBar banners;
  private Function<UUID, List<Banner.Action>> toProblem = _ -> List.of();
  private final SheetPane sheets;
  private final Commands commands;
  private final Messages messages;
  private final StackPane overlay = new StackPane();
  private final CommandPalette palette;
  private final BooleanProperty viewsReady = new SimpleBooleanProperty();
  private Supplier<List<PaletteItem>> views = List::of;

  /** The window is a strip. */
  private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");

  /** On the root while the window has the tabs: the class of what journal.css says. */
  private static final String TABBED = "tabbed";

  private final ReadOnlyObjectWrapper<Arrangement> arrangement =
      new ReadOnlyObjectWrapper<>(this, "arrangement");
  private PageWidth width = PageWidth.TEXT;

  /** There are no files before there is a workspace. */
  private static final CommandPalette.Names NO_NAMES =
      new CommandPalette.Names() {
        @Override
        public void find(
            String typed, List<PaletteItem.Kind> wanted, Consumer<CommandPalette.Lines> found) {
          found.accept(CommandPalette.Lines.NONE);
        }

        @Override
        public void cancel() {}
      };

  private CommandPalette.Names names = NO_NAMES;
  private CommandPalette.Names onlyNames = NO_NAMES;

  private final ObjectProperty<Set<String>> sidebarGroups =
      new SimpleObjectProperty<>(this, "sidebarGroups");
  private final ObjectProperty<Optional<WindowState.Shown>> shown =
      new SimpleObjectProperty<>(this, "shown");
  private final ObjectProperty<SidebarOrders> sidebarOrders =
      new SimpleObjectProperty<>(this, "sidebarOrders", SidebarOrders.DEFAULT);
  private final ObjectProperty<TagFilter> tags =
      new SimpleObjectProperty<>(this, "tags", TagFilter.NONE);
  private final ObjectProperty<KeptPlaces> places =
      new SimpleObjectProperty<>(this, "places", KeptPlaces.NONE);
  private final ObjectProperty<List<CapturePlace>> captured =
      new SimpleObjectProperty<>(this, "captured", List.of());
  private final ObjectProperty<List<CapturePlace>> refiled =
      new SimpleObjectProperty<>(this, "refiled", List.of());
  private final ObjectProperty<Set<String>> journalParts =
      new SimpleObjectProperty<>(this, "journalParts", Set.of());
  private final ObjectProperty<Received> received =
      new SimpleObjectProperty<>(this, "received", Received.NONE);
  private final BooleanProperty textAge = new SimpleBooleanProperty(this, "textAge");
  private final ObjectProperty<Set<String>> journalUnder =
      new SimpleObjectProperty<>(this, "journalUnder", Set.of());
  private final BooleanProperty journalHours = new SimpleBooleanProperty(this, "journalHours");
  private final ObjectProperty<String> journalLevel =
      new SimpleObjectProperty<>(this, "journalLevel", "");
  private final BooleanProperty closedEntries = new SimpleBooleanProperty(this, "closedEntries");
  private final BooleanProperty systemEvents = new SimpleBooleanProperty(this, "systemEvents");
  private final BooleanProperty entriesColumn = new SimpleBooleanProperty(this, "entriesColumn");

  private final ObjectProperty<OptionalDouble> entriesWidth =
      new SimpleObjectProperty<>(this, "entriesWidth", OptionalDouble.empty());
  private final ObjectProperty<OptionalDouble> dayListWidth =
      new SimpleObjectProperty<>(this, "dayListWidth", OptionalDouble.empty());
  private final ObjectProperty<OptionalDouble> panelHeight =
      new SimpleObjectProperty<>(this, "panelHeight", OptionalDouble.empty());
  private final DoubleProperty hoursZoom = new SimpleDoubleProperty(this, "hoursZoom", 1);
  private final DoubleProperty linesZoom = new SimpleDoubleProperty(this, "linesZoom", 1);

  /** The last state in which size and place were those that the user gave to the window. */
  private WindowState normal;

  /** Whether size and place are on their way from one frame to another, and are of neither. */
  private boolean moving;

  /** Builds the window without showing it. */
  public MainWindow(
      StageStyle requestedStyle,
      SystemMenu systemMenu,
      InterfacePreferences preferences,
      Messages messages,
      Commands commands,
      WindowState state) {
    this.messages = messages;
    this.commands = commands;
    // JavaFX would downgrade an unsupported style silently and leave our header bar in place.
    StageStyle style =
        requestedStyle == StageStyle.EXTENDED
                && !Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW)
            ? StageStyle.DECORATED
            : requestedStyle;

    header = new WindowHeader(commands, messages);
    tabs = new TopBar(commands, messages);
    pageHead = new PageHead(commands, messages, header.titleProperty());
    panes =
        new ThreePanes(
            messages.text("window.sidebar-width"), messages.text("window.inspector-width"));
    panes.layoutProperty().set(state.panes());
    panes.setContent(middle);
    panes
        .drawerProperty()
        .addListener((_, _, open) -> {
          header.showDrawer(open);
          tabs.showDrawer(open);
        });
    sidebarGroups.set(state.sidebarGroups());
    shown.set(state.shown());
    captured.set(state.captured());
    refiled.set(state.refiled());
    journalParts.set(state.journal().parts());
    received.set(state.received());
    textAge.set(state.textAge());
    journalHours.set(state.journal().hours());
    journalUnder.set(state.journal().under());
    journalLevel.set(state.journal().level());
    closedEntries.set(state.closedEntries());
    systemEvents.set(state.systemEvents());
    sidebarOrders.set(state.sidebarOrders());
    entriesColumn.set(state.entriesColumn());
    tags.set(state.tags());
    entriesWidth.set(state.columns().entries());
    dayListWidth.set(state.columns().dayList());
    panelHeight.set(state.calendar().panel());
    hoursZoom.set(state.calendar().hours());
    linesZoom.set(state.calendar().lines());
    normal = state;
    status = new StatusBar(messages, commands);
    scene = new Scene(root, state.width(), state.height());
    // A window takes its new size after a moment, its width and its height one after the other.
    for (ReadOnlyDoubleProperty size : List.of(scene.widthProperty(), scene.heightProperty())) {
      size.addListener((_, _, _) -> Platform.runLater(() -> moving = false));
    }
    MenuKey.install(scene, OperatingSystem.current());
    top =
        new WindowTop(
            MenuBars.of(commands, messages, systemMenu, scene),
            header,
            messages,
            systemMenu,
            scene,
            style == StageStyle.EXTENDED,
            OperatingSystem.current());
    root.setTop(top);
    VBox.setVgrow(panes, Priority.ALWAYS);
    banners = new BannerBar(messages);
    VBox content = new VBox(banners, panes);
    sheets = new SheetPane(content);
    root.setCenter(sheets);
    root.setBottom(status);
    // Each part gives way by itself. Else one that does not would make all of them wider than the
    // window: a pane is never narrower than what is in it.
    for (Region pane : List.of(root, sheets, content)) {
      pane.setMinWidth(0);
    }
    palette =
        new CommandPalette(
            messages,
            overlay,
            new CommandPalette.Names() {
              @Override
              public void find(
                  String typed,
                  List<PaletteItem.Kind> wanted,
                  Consumer<CommandPalette.Lines> found) {
                if (viewsReady.get()) {
                  names.find(typed, wanted, found);
                } else {
                  found.accept(CommandPalette.Lines.NONE);
                }
              }

              @Override
              public void cancel() {
                names.cancel();
              }
            });
    addOverlay();
    Theme.apply(scene, preferences);
    arrange(preferences);
    root.addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          // From the header or the status bar; the panes have seen to their own keys.
          if (event.getCode() == KeyCode.ESCAPE
              && !sheets.openProperty().get()
              && panes.closeDrawer()) {
            event.consume();
          }
        });

    implementCommands();
    showNoWorkspace();

    stage.initStyle(style);
    stage.setTitle(messages.text("app.name"));
    AppIcon.install(stage, OperatingSystem.current());
    stage.setMinHeight(WindowState.MIN_HEIGHT);
    stage.setScene(scene);
    if (arrangement.get().frame() == Arrangement.Frame.WIDE) {
      state
          .position()
          .ifPresent(position -> {
            stage.setX(position.x());
            stage.setY(position.y());
          });
      stage.setFullScreen(state.fullScreen());
    }
    // The system may offer it on the window itself.
    stage
        .fullScreenProperty()
        .subscribe(full -> {
          if (full && arrangement.get().frame() == Arrangement.Frame.STRIP) {
            Platform.runLater(() -> stage.setFullScreen(false));
          }
        });
    // Escape closes popovers and leaves fields; only the command leaves the full screen.
    stage.setFullScreenExitKeyCombination(KeyCombination.NO_MATCH);
    stage.setFullScreenExitHint("");
    // Else the first control has the focus ring before a key is pressed.
    root.requestFocus();
  }

  public Stage stage() {
    return stage;
  }

  public Commands commands() {
    return commands;
  }

  /** Returns what to give to the next window to make it look like this one. */
  public WindowState state() {
    boolean usual =
        !moving && !stage.isFullScreen() && !stage.isMaximized() && !stage.isIconified();
    boolean placed = usual && Double.isFinite(stage.getX()) && Double.isFinite(stage.getY());
    boolean strip = arrangement.get().frame() == Arrangement.Frame.STRIP;
    normal =
        new WindowState(
            usual && !strip ? scene.getWidth() : normal.width(),
            usual && !strip ? scene.getHeight() : normal.height(),
            placed && !strip
                ? Optional.of(new WindowState.Position(stage.getX(), stage.getY()))
                : normal.position(),
            stage.isFullScreen(),
            panes.layoutProperty().get(),
            sidebarGroups.get(),
            shown.get(),
            captured.get(),
            closedEntries.get(),
            systemEvents.get(),
            sidebarOrders.get(),
            entriesColumn.get(),
            tags.get(),
            placed && strip
                ? Optional.of(
                    new StripFrame(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()))
                : normal.strip(),
            new ColumnWidths(entriesWidth.get(), dayListWidth.get()),
            new CalendarSizes(panelHeight.get(), hoursZoom.get(), linesZoom.get()),
            refiled.get(),
            new JournalChoices(
                journalParts.get(), journalLevel.get(), journalHours.get(), journalUnder.get()),
            received.get(),
            textAge.get());
    return normal;
  }

  /** Tells the state after each change, as long as the window is shown. */
  public void onStateChange(Consumer<WindowState> listener) {
    for (Observable value :
        List.of(
            scene.widthProperty(),
            scene.heightProperty(),
            stage.xProperty(),
            stage.yProperty(),
            stage.fullScreenProperty(),
            arrangement,
            panes.layoutProperty(),
            sidebarGroups,
            shown,
            captured,
            refiled,
            journalParts,
            received,
            textAge,
            journalHours,
            journalUnder,
            journalLevel,
            closedEntries,
            systemEvents,
            sidebarOrders,
            entriesColumn,
            tags,
            entriesWidth,
            dayListWidth,
            panelHeight,
            hoursZoom,
            linesZoom)) {
      value.addListener(_ -> {
        if (stage.isShowing()) {
          listener.accept(state());
        }
      });
    }
  }

  /** Follows a change of the preferences. The language and the shortcuts stay as they are. */
  public void follow(InterfacePreferences preferences) {
    Theme.apply(scene, preferences);
    arrange(preferences);
  }

  /** Follows a change of what the palette shows. */
  void follow(CommandPalettePreferences preferences) {
    palette.follow(
        preferences.rows(),
        preferences.show().stream()
            .map(group ->
                switch (group) {
                  case ACTIONS -> PaletteItem.Kind.ACTION;
                  case VIEWS -> PaletteItem.Kind.VIEW;
                  case FILES -> PaletteItem.Kind.FILE;
                  case ENTRIES -> PaletteItem.Kind.ENTRY;
                })
            .toList());
  }

  /** Moves what the window has to where the layout wants it; the page is not made again. */
  private void arrange(InterfacePreferences preferences) {
    Arrangement now = Arrangement.of(preferences);
    boolean tabbed = now.head() == Arrangement.Head.TABS;
    if (tabbed != root.getStyleClass().contains(TABBED)) {
      if (tabbed) {
        root.getStyleClass().add(TABBED);
      } else {
        root.getStyleClass().remove(TABBED);
      }
    }
    top.arrange(tabbed ? tabs : header, now.frame(), preferences.menu());
    header.arrange(now, preferences.headerViews());
    pageHead.offer(preferences.headerViews());
    tabs.showTabs(preferences.tabs().stream().map(Tab::of).toList());
    tabs.setSidebarOnRight(now.sidebarEdge() == Arrangement.Edge.RIGHT);
    showPageHead(now);
    status.setItems(preferences.statusItems());
    status.setPaged(tabbed);
    banners.setReadingTime(Duration.seconds(preferences.noticesSeconds()));
    panes.setSidebarOnRight(now.sidebarEdge() == Arrangement.Edge.RIGHT);
    boolean narrow = now.frame() == Arrangement.Frame.STRIP;
    root.pseudoClassStateChanged(NARROW, narrow);
    status.setNarrow(narrow);
    panes.setDrawerRest(now.drawerRest());
    panes.setDrawers(now.sides() == Arrangement.Sides.DRAWERS);
    showWidth(width, now);
    frame(now.frame(), preferences.strip());
    arrangement.set(now);
  }

  private void showPageHead(Arrangement now) {
    boolean shown = now.head() == Arrangement.Head.TABS && !header.titleProperty().get().isEmpty();
    if (shown != top.getChildren().contains(pageHead)) {
      if (shown) {
        top.getChildren().add(pageHead);
      } else {
        top.getChildren().remove(pageHead);
      }
    }
  }

  /** How the window is arranged; it changes once the header and the panes have followed. */
  ReadOnlyObjectProperty<Arrangement> arrangementProperty() {
    return arrangement.getReadOnlyProperty();
  }

  // --- Size and place ----------------------------------------------------------

  /** Gives the window the size and place of a kind of frame, if it has those of another one. */
  private void frame(Arrangement.Frame wanted, StripPreferences strip) {
    Arrangement before = arrangement.get();
    if (before == null || before.frame() != wanted) {
      if (before != null) {
        state();
      }
      switch (wanted) {
        case STRIP -> enterStrip(strip);
        case WIDE -> leaveStrip(before != null);
      }
    }
    boolean onTop = wanted == Arrangement.Frame.STRIP && strip.onTop();
    if (stage.isAlwaysOnTop() != onTop) {
      stage.setAlwaysOnTop(onTop);
    }
  }

  private void enterStrip(StripPreferences strip) {
    Optional<Rectangle2D> window =
        normal
            .position()
            .map(place -> new Rectangle2D(place.x(), place.y(), normal.width(), normal.height()));
    // Until the end: what the system says meanwhile is the size of no frame.
    moving = true;
    stage.setFullScreen(false);
    stage.setMaximized(false);
    StripFrame frame = StripFrame.on(screens(), strip.side(), normal.strip(), window);
    stage.setMinWidth(StripFrame.MIN_WIDTH);
    stage.setMaxWidth(StripFrame.MAX_WIDTH);
    stage.setX(frame.x());
    stage.setY(frame.y());
    stage.setWidth(frame.width());
    stage.setHeight(frame.height());
    moving = false;
  }

  /**
   * @param wasStrip whether the window has the frame of a strip, and not that of a new window
   */
  private void leaveStrip(boolean wasStrip) {
    // Before the limits change the size of the window, which its content follows later.
    double besideScene = stage.isShowing() ? stage.getWidth() - scene.getWidth() : 0;
    double aboveScene = stage.isShowing() ? stage.getHeight() - scene.getHeight() : 0;
    moving = wasStrip && stage.isShowing();
    stage.setMaxWidth(Double.MAX_VALUE);
    stage.setMinWidth(WindowState.MIN_WIDTH);
    if (!wasStrip) {
      return;
    }
    WindowState wide = normal.on(screens());
    stage.setMaximized(false);
    stage.setWidth(wide.width() + besideScene);
    stage.setHeight(wide.height() + aboveScene);
    wide.position()
        .ifPresentOrElse(
            place -> {
              stage.setX(place.x());
              stage.setY(place.y());
            },
            stage::centerOnScreen);
  }

  /** Returns what a window may cover on each screen, the main one first. */
  private static List<Rectangle2D> screens() {
    Screen main = Screen.getPrimary();
    return Stream.concat(
            Stream.of(main), Screen.getScreens().stream().filter(screen -> !screen.equals(main)))
        .map(Screen::getVisualBounds)
        .toList();
  }

  /** Says how wide the page in the middle pane is. */
  void showWidth(PageWidth value) {
    showWidth(value, arrangement.get());
  }

  private void showWidth(PageWidth value, Arrangement arranged) {
    width = value;
    panes.setMeasure(value == PageWidth.WHOLE ? Double.POSITIVE_INFINITY : arranged.measure());
  }

  /**
   * Closes the sidebar if it is over the page, once a place is chosen in it.
   *
   * @return whether it was
   */
  boolean closeSidebarDrawer() {
    return panes.drawerProperty().get() == ThreePanes.Side.SIDEBAR && panes.closeDrawer();
  }

  /** Sets what gives the keyboard to the page in the middle pane. */
  void setOnFocusContent(Runnable action) {
    panes.setOnFocusContent(action);
  }

  /** What the next window should show first; the middle pane keeps it up to date. */
  public ObjectProperty<Optional<WindowState.Shown>> shownProperty() {
    return shown;
  }

  /** Where the last new entries went, the latest first; the capture keeps it up to date. */
  ObjectProperty<List<CapturePlace>> capturedProperty() {
    return captured;
  }

  /** The headings that entries were moved under last, as the state of the window keeps them. */
  ObjectProperty<List<CapturePlace>> refiledProperty() {
    return refiled;
  }

  /** The parts of the day that are not as at first; the page of the Journal keeps it up to date. */
  ObjectProperty<Set<String>> journalPartsProperty() {
    return journalParts;
  }

  /** What other machines brought, as the state of the window keeps it. */
  ObjectProperty<Received> receivedProperty() {
    return received;
  }

  /** The lists under the note that are folded; the page of the Journal keeps it up to date. */
  ObjectProperty<Set<String>> journalUnderProperty() {
    return journalUnder;
  }

  /** Whether the Journal shows the part Schedule of its day as hours. */
  BooleanProperty journalHoursProperty() {
    return journalHours;
  }

  /** The level of the Journal that the user has chosen, by its word; empty for none. */
  ObjectProperty<String> journalLevelProperty() {
    return journalLevel;
  }

  /** The orders of the notes and of the files in the sidebar. */
  ObjectProperty<SidebarOrders> sidebarOrdersProperty() {
    return sidebarOrders;
  }

  /** The tags that the lists are filtered by, but for those of a search. */
  ObjectProperty<TagFilter> tagsProperty() {
    return tags;
  }

  /**
   * The files pinned and opened last. It is no part of {@link #state}: it has a file of its own.
   */
  ObjectProperty<KeptPlaces> placesProperty() {
    return places;
  }

  /** What a click on the number of remarks does. */
  public void setOnDiagnostics(Runnable action) {
    status.setOnDiagnostics(action);
  }

  /** Whether the user has the age of the lines beside the text of a note. */
  BooleanProperty textAgeProperty() {
    return textAge;
  }

  /** Whether the calendar shows the entries closed on its days. */
  BooleanProperty closedEntriesProperty() {
    return closedEntries;
  }

  /** Whether the user has the events and the reminders of other calendars in sight. */
  BooleanProperty systemEventsProperty() {
    return systemEvents;
  }

  /** Whether the user has a list of entries beside the calendar. */
  BooleanProperty entriesColumnProperty() {
    return entriesColumn;
  }

  /** The width that the user has given to that list, if any. */
  ObjectProperty<OptionalDouble> entriesWidthProperty() {
    return entriesWidth;
  }

  /** The width that the user has given to the list beside the note of a day, if any. */
  ObjectProperty<OptionalDouble> dayListWidthProperty() {
    return dayListWidth;
  }

  /** The height that the user has given to the part under the week and the day of the Agenda. */
  ObjectProperty<OptionalDouble> panelHeightProperty() {
    return panelHeight;
  }

  /** The zoom of the days side by side. */
  DoubleProperty hoursZoomProperty() {
    return hoursZoom;
  }

  /** The zoom of the week by lines. */
  DoubleProperty linesZoomProperty() {
    return linesZoom;
  }

  /** Has the buttons of the zoom in the line under the page, with how large it is; or not. */
  void showZoom(OptionalDouble zoom) {
    status.showZoom(zoom);
  }

  /** What a click on the notice about the preferences does. */
  public void setOnSettingsNotice(Runnable action) {
    status.setOnSettings(action);
  }

  /**
   * Shows a view in the middle pane.
   *
   * @param kind the command that shows this kind of view, marked in the header
   */
  public void showContent(String title, CommandId kind, Node content) {
    showTitle(title, kind);
    middle.setCenter(content);
  }

  /** Sets the line above the content, which hides itself when it has nothing to say. */
  void setAboveContent(Node line) {
    middle.setTop(line);
  }

  /** Changes the title of what the middle pane shows. */
  public void showTitle(String title, CommandId kind) {
    header.titleProperty().set(title);
    header.select(kind);
    pageHead.select(kind);
    pageHead.setShorter(List.of(), false);
    showPageHead(arrangement.get());
  }

  /**
   * Gives shorter forms of the title that is shown, for the row under the tabs, which takes the
   * longest one that it has room for. {@link #showTitle} forgets them.
   *
   * @param today whether the title is that of today alone, which is marked
   */
  void shortenTitle(List<String> shorter, boolean today) {
    pageHead.setShorter(shorter, today);
  }

  /**
   * Says of which tab the page is.
   *
   * @param tab none if the page is that of no tab
   */
  void showTab(Optional<Tab> tab) {
    tabs.select(tab);
  }

  /** Sets the file that the page shows, as the line under the page names it. */
  void showFile(Optional<Path> file) {
    status.showFile(file);
  }

  /** Says whether the text that is open is in its file. */
  void showText(TextState text) {
    status.showText(text);
  }

  /** The groups of the sidebar that are not as at first; the sidebar keeps it up to date. */
  public ObjectProperty<Set<String>> sidebarGroupsProperty() {
    return sidebarGroups;
  }

  public void showSidebar(Node sidebar) {
    panes.setSidebar(sidebar);
  }

  public void showInspector(Node inspector) {
    panes.setInspector(inspector);
  }

  /** Whether the inspector is in sight, beside the page or over it. The caller has to hold it. */
  BooleanBinding inspectorVisible() {
    return panes.inspectorVisible();
  }

  /** Sets what {@link #toProblem} returns. */
  void setProblemActions(Function<UUID, List<Banner.Action>> actions) {
    toProblem = actions;
  }

  /**
   * Returns the button for the banner that tells of a case at once: it leads to the page of the
   * problems. None if the case is not there.
   *
   * @param open as in {@link SessionProblem#open}
   */
  List<Banner.Action> toProblem(UUID open) {
    return toProblem.apply(open);
  }

  /** What the user must know, above the panes. */
  public BannerBar banners() {
    return banners;
  }

  /** What the user must answer, in front of the panes. */
  public SheetPane sheets() {
    return sheets;
  }

  /** Puts the clock that runs in the line under the panes. */
  public void showClock(ClockIndicator clock) {
    status.setClock(clock);
  }

  /** Adds the state of something else than the files to the line under the panes. */
  void addStatus(Node state) {
    status.add(state, Optional.empty());
  }

  /** Adds the state of what the user may leave out of the line under the panes. */
  void addStatus(Node state, StatusItem item) {
    status.add(state, Optional.of(item));
  }

  public void showStatus(WindowStatus value) {
    status.show(value);
  }

  /** Shows the window without workspace. */
  private void showNoWorkspace() {
    showContent("", null, new Pages(commands, messages).welcome());
    panes.setSidebar(new MessagePane(messages.text("empty.sidebar.title"), ""));
    panes.setInspector(new MessagePane(messages.text("empty.inspector.title"), ""));
    status.show(WindowStatus.START);
  }

  private void showAbout() {
    SystemVersions versions = SystemVersions.current();
    AboutSheet[] sheet = new AboutSheet[1];
    sheet[0] =
        new AboutSheet(
            messages.text("app.name"),
            List.of(
                versions.application().equals(SystemVersions.NOT_PACKAGED)
                    ? messages.text("about.not-packaged")
                    : messages.text("about.version", versions.application()),
                messages.text("about.java", versions.java(), versions.javafx()),
                messages.text("about.system", versions.system())),
            messages.text("sheet.close"),
            () -> sheets.close(sheet[0]));
    sheets.open(sheet[0]);
  }

  private void implementCommands() {
    commands.on(CommandId.CLOSE_WINDOW, stage::close);
    commands.on(CommandId.QUIT, Platform::exit);
    commands.on(
        CommandId.MINIMIZE,
        () -> stage.setIconified(true),
        stage.fullScreenProperty().not(),
        messages.text("palette.reason.full-screen"));
    commands.on(CommandId.FULL_SCREEN, () -> stage.setFullScreen(!stage.isFullScreen()));
    commands.refuseWhile(CommandId.FULL_SCREEN, isStrip(), messages.text("palette.reason.strip"));
    commands.on(CommandId.TOGGLE_SIDEBAR, panes::toggleSidebar);
    commands.on(CommandId.TOGGLE_INSPECTOR, panes::toggleInspector);
    // A sheet keeps the keyboard until it is answered.
    BooleanBinding noSheet = sheets.openProperty().not();
    String sheetFirst = messages.text("palette.reason.sheet");
    commands.on(CommandId.SEARCH, this::startSearch, noSheet, sheetFirst);
    commands.on(
        CommandId.GO_TO_VIEW,
        () -> palette.openByKey(views.get()),
        noSheet.and(viewsReady),
        messages.text("palette.reason.no-folder"));
    commands.on(
        CommandId.GO_TO_NAME,
        () -> palette.toggleNames(onlyNames),
        noSheet.and(viewsReady),
        messages.text("palette.reason.no-folder"));
    commands.on(CommandId.PALETTE, () -> palette.toggle(paletteItems()), noSheet, sheetFirst);
    commands.on(CommandId.ABOUT, this::showAbout, noSheet, sheetFirst);
  }

  /** Whether the window has the tabs of the journal. */
  BooleanBinding hasTabs() {
    return Bindings.createBooleanBinding(
        () -> arrangement.get().head() == Arrangement.Head.TABS, arrangement);
  }

  /** Whether the window is too narrow for what needs a wide one. */
  BooleanBinding isStrip() {
    return Bindings.createBooleanBinding(
        () -> arrangement.get().frame() == Arrangement.Frame.STRIP, arrangement);
  }

  // --- Search and palette ----------------------------------------------------

  /** Gives the keyboard to the search field of the header. */
  void startSearch() {
    header.startSearch();
  }

  /** The search field of the header, whose text is that of the page of the search. */
  TextField searchField() {
    return header.search();
  }

  CommandPalette palette() {
    return palette;
  }

  /** The button of the other calendars in the header in sight; empty where there is none. */
  Optional<Node> calendarsButton() {
    return Stream.<Node>of(header.calendars(), pageHead.calendars())
        .filter(button -> button.getScene() == scene && button.isVisible())
        .findFirst();
  }

  /** What is drawn above everything else, as large as the window; the pointer goes through it. */
  StackPane overlay() {
    return overlay;
  }

  private void addOverlay() {
    overlay.setPickOnBounds(false);
    // The border pane places its five parts and leaves this one alone.
    overlay.setManaged(false);
    root.getChildren().add(overlay);
    root.layoutBoundsProperty()
        .subscribe(bounds -> overlay.resizeRelocate(0, 0, bounds.getWidth(), bounds.getHeight()));
  }

  /**
   * Sets the views that the palette offers, with their keys, and what finds files and entries.
   *
   * @param onlyNames finds them for the palette that has nothing else
   * @param ready whether there are any
   */
  void setPlaces(
      Supplier<List<PaletteItem>> views,
      CommandPalette.Names names,
      CommandPalette.Names onlyNames,
      ObservableBooleanValue ready) {
    this.views = views;
    this.names = names;
    this.onlyNames = onlyNames;
    viewsReady.bind(ready);
  }

  /**
   * Everything that the menu bar has, the commands, then the actions of text fields; and last the
   * views.
   */
  List<PaletteItem> paletteItems() {
    List<PaletteItem> items = new ArrayList<>();
    commands.all().stream()
        .filter(command -> command.present().get())
        .forEach(command -> items.add(PaletteItem.of(command)));
    Optional<Node> field = Optional.ofNullable(scene.getFocusOwner()).filter(TextAction::apply);
    for (TextAction action : TextAction.values()) {
      items.add(
          new PaletteItem(
              PaletteItem.Kind.ACTION,
              messages.text(action.messageKey()),
              action.shortcut(),
              Optional.empty(),
              Optional.empty(),
              field.isPresent(),
              field.isPresent()
                  ? Optional.empty()
                  : Optional.of(messages.text("palette.reason.text-field")),
              () -> field.ifPresent(action::run)));
    }
    if (viewsReady.get()) {
      items.addAll(views.get());
    }
    return items;
  }
}
