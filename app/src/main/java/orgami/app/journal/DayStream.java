package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import orgami.app.controls.PageMeasures;
import orgami.app.i18n.Messages;
import orgami.app.journal.PagePart.Kind;
import orgami.app.journal.PageRow.Heading;
import orgami.app.links.PlaceNames;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.journal.PeriodJournal;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.JournalPreferences.StreamOrder;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences.DailyMode;
import orgami.engine.preferences.Preferences;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The days of the journal one under another, each with its date, its count and its note to be read
 * (plan/UI.md §3, Journal, the level All): every day that has a note and today, or the days that
 * {@link #show} is given. The order is that of {@code ui.journal.stream_order}.
 *
 * <p>Only what is in sight has nodes, and only the notes near it are read, in the background. As
 * long as a note is not read a height guessed from its length stands for it. The place is that of
 * the first line in sight, as in {@link PageView}, and stays with it whatever the heights of the
 * days above turn out to be, and whatever changes in the files.
 *
 * <p>Boxes are checked and links followed here; the text is written on the page of its day, where a
 * click, Enter on a date and the pencil go. All of that is asked of the {@link Owner}: this reads
 * and draws only.
 *
 * <p>Keys: Up, Down, Page Up, Page Down, Home and End scroll. Tab walks the dates in sight, each
 * followed by the sections, the boxes and the links of its note, and leaves after the last one;
 * Control-Tab leaves at once. Used on the JavaFX Application Thread.
 */
public final class DayStream extends Region {
  private static final Log LOG = Log.of(DayStream.class);

  /** Under the last day. */
  private static final double END = 24;

  /** What an arrow scrolls by. */
  private static final double SCROLL = 48;

  /** Under any last day. */
  private static final double FAR = 1e9;

  /** Round the part that has the keyboard. */
  private static final double RING = 3;

  /** How far from what is in sight the notes are read, in heights of the view. */
  private static final double NEAR = 1.5;

  /** How many days further away a note that was read is forgotten. */
  private static final int KEPT = 20;

  /** Of a day that was never seen: its date, and what is around its note. */
  private static final double HEAD = 64;

  /** What the days ask of the window. */
  public interface Owner {
    /** Goes to the page of a day. */
    void open(LocalDate day);

    /**
     * Does what a part of the note of a day is for. To be written, it is shown on the page of its
     * day.
     */
    void request(LocalDate day, Path file, PageRequest request);

    /** Does nothing: for a page without days one under another. */
    Owner NONE =
        new Owner() {
          @Override
          public void open(LocalDate day) {}

          @Override
          public void request(LocalDate day, Path file, PageRequest request) {}
        };
  }

  /**
   * @param days nothing for every day that has a note, and today
   */
  private record Asked(SessionState state, Filter filter, Optional<List<LocalDate>> days) {
    @Override
    public String toString() {
      return "Asked[bounded=" + days.isPresent() + "]";
    }
  }

  /** Which days there are, in their order, with the notes of those that have one. */
  private record Found(List<LocalDate> days, SortedMap<LocalDate, DailyNote> notes) {
    @Override
    public String toString() {
      return "Found[days=" + days.size() + "]";
    }
  }

  /** A note that was read. */
  private record Read(PageContent page, String title, boolean writable) {
    @Override
    public String toString() {
      return "Read[" + page + "]";
    }
  }

  private final Background background;
  private final Messages messages;
  private final Supplier<LocalDateTime> clock;
  private final Owner owner;
  private final Background.Slot finding;
  private final Viewport viewport = new Viewport();
  private final ScrollBar bar = new ScrollBar();

  /** Has the size of the text of a page. */
  private final Text unit = new Text(" ");

  private final Region ring = new Region();

  /** In the place of the days if there are none. */
  private final Label none = new Label();

  private BiFunction<LocalDate, SessionState, List<EarlierTask>> earlier = (_, _) -> List.of();
  private Asked asked;

  /** What the days in sight are of: that of {@link #asked}, or the one before it. */
  private Asked found;

  private List<StreamDay> days = List.of();
  private final Set<StreamDay> drawn = new HashSet<>();

  /** What counts the days of a month, once this was asked for. */
  private final Map<YearMonth, Counting> months = new HashMap<>();

  /** The figures of the days, which stay until there are newer ones. */
  private final Map<LocalDate, Summary> figures = new HashMap<>();

  private double measuredWidth = -1;

  /** The first line in sight: its day, its place there, and how much of it is above. */
  private int anchor;

  private int anchorItem;
  private double offset;

  /** The day to go to once the days are found. */
  private Optional<LocalDate> wanted = Optional.empty();

  /** The day that was gone to, as long as the user has not scrolled. */
  private Optional<LocalDate> gone = Optional.empty();

  private final ReadOnlyObjectWrapper<Optional<LocalDate>> day =
      new ReadOnlyObjectWrapper<>(this, "day", Optional.empty());
  private final ReadOnlyObjectWrapper<List<LocalDate>> dates =
      new ReadOnlyObjectWrapper<>(this, "dates", List.of());

  /** The part that has the keyboard: its day, its line there, and its place in it. */
  private StreamDay current;

  private int currentItem;
  private int currentPart;
  private boolean byKeyboard;
  private boolean moving;
  private boolean busy;
  private boolean failed;

  /** Whether the notes near what is in sight were not asked for yet. */
  private boolean unsettled;

  /**
   * @param clock for the time of the clocks that run
   */
  public DayStream(
      Background background, Messages messages, Supplier<LocalDateTime> clock, Owner owner) {
    this.background = background;
    this.messages = messages;
    this.clock = clock;
    this.owner = owner;
    this.finding = background.slot();
    getStyleClass().add("day-stream");
    setFocusTraversable(true);
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleText(messages.text("journal.days"));
    setAccessibleHelp(messages.text("journal.days.help"));
    ring.getStyleClass().add("page-focus-ring");
    ring.setManaged(false);
    ring.setMouseTransparent(true);
    ring.setViewOrder(-1);
    unit.getStyleClass().add("page-unit");
    unit.setManaged(false);
    unit.setMouseTransparent(true);
    unit.layoutBoundsProperty().addListener((_, _, _) -> viewport.requestLayout());
    viewport.getChildren().addAll(unit, ring);
    none.getStyleClass().add("day-stream-none");
    none.setText(messages.text("journal.days.none"));
    none.setWrapText(true);
    none.setVisible(false);
    bar.setOrientation(Orientation.VERTICAL);
    bar.setFocusTraversable(false);
    getChildren().addAll(viewport, none, bar);
    bar.valueProperty()
        .addListener((_, _, value) -> {
          if (!moving) {
            scrollToHeight(value.doubleValue());
          }
        });
    viewport.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    viewport.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    viewport.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    focusedProperty()
        .subscribe((_, focused) -> {
          if (focused && !viewport.isPressed()) {
            byKeyboard = true;
            if (currentPart() == null || !isInSight(currentPart())) {
              goTo(next(null, 1));
            }
          }
          viewport.requestLayout();
        });
  }

  /** Sets what gives the tasks left in earlier notes, which count on today if it lists them. */
  public void setEarlier(BiFunction<LocalDate, SessionState, List<EarlierTask>> value) {
    earlier = value;
  }

  // --- What is shown ----------------------------------------------------------

  /** Shows every day that has a note, and today. */
  public void show(SessionState state, Filter filter) {
    show(new Asked(state, filter, Optional.empty()));
  }

  /**
   * Shows some days, whether they have a note or not, such as those of a week.
   *
   * @param only in any order: they are shown in that of the preferences
   */
  public void show(SessionState state, Filter filter, List<LocalDate> only) {
    show(new Asked(state, filter, Optional.of(List.copyOf(only))));
  }

  private void show(Asked now) {
    if (now.equals(asked)) {
      return;
    }
    asked = now;
    busy = true;
    finding.submit(
        () -> find(now),
        result -> {
          busy = false;
          failed = false;
          take(now, result);
        },
        failure -> {
          busy = false;
          failed = true;
          LOG.error("The days with a note could not be found: {0}", LogValue.type(failure));
        });
  }

  private static Found find(Asked asked) {
    WorkspaceContent content = asked.state().content();
    Preferences preferences = asked.state().preferences();
    SortedMap<LocalDate, DailyNote> notes =
        new NoteWriter(preferences, () -> "none").written(content.index(), content.roots());
    Set<LocalDate> all = new TreeSet<>(asked.days().orElseGet(() -> List.copyOf(notes.keySet())));
    boolean written = preferences.notes().daily().mode() != DailyMode.OFF;
    if (asked.days().isEmpty() && written && !content.roots().isEmpty()) {
      all.add(asked.state().today());
    }
    List<LocalDate> days = new ArrayList<>(all);
    if (preferences.ui().journal().streamOrder() == StreamOrder.NEWEST_FIRST) {
      Collections.reverse(days);
    }
    return new Found(List.copyOf(days), notes);
  }

  /** Takes other days, or the same ones in another state. What was read stays until it is again. */
  private void take(Asked now, Found result) {
    Map<LocalDate, StreamDay> before =
        days.stream().collect(Collectors.toMap(StreamDay::day, one -> one));
    boolean sameWords =
        found != null
            && found.state().preferences().equals(now.state().preferences())
            && found.state().today().equals(now.state().today());
    Optional<LocalDate> top = days.isEmpty() ? Optional.empty() : Optional.of(days.get(anchor).day);
    found = now;
    months.values().forEach(one -> one.slot.cancel());
    months.clear();
    List<StreamDay> all = new ArrayList<>();
    for (LocalDate one : result.days()) {
      StreamDay known = before.remove(one);
      StreamDay next = known == null ? new StreamDay(one) : known;
      next.follow(Optional.ofNullable(result.notes().get(one)), sameWords && known != null);
      all.add(next);
    }
    before.values().forEach(StreamDay::forget);
    days = all;
    if (current != null && !days.contains(current)) {
      current = null;
    }
    dates.set(result.days());
    none.setVisible(days.isEmpty());
    if (top.isPresent() && !days.isEmpty()) {
      int at = nearest(top.get());
      if (!days.get(at).day.equals(top.get())) {
        anchorItem = 0;
        offset = 0;
      }
      anchor = at;
      anchorItem = Math.min(anchorItem, days.get(at).items() - 1);
    } else {
      anchor = 0;
      anchorItem = 0;
      offset = 0;
    }
    Optional<LocalDate> target = wanted;
    wanted = Optional.empty();
    target.ifPresent(this::scrollTo);
    unsettled = true;
    viewport.requestLayout();
    notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  /** The place of a day, or else of the day that is the nearest to it. */
  private int nearest(LocalDate wanted) {
    return IntStream.range(0, days.size())
        .boxed()
        .min(
            Comparator.comparingLong(
                i -> Math.abs(ChronoUnit.DAYS.between(wanted, days.get(i).day))))
        .orElse(0);
  }

  /** The day that {@link #scrollTo} would bring to the top now. */
  Optional<LocalDate> nearestTo(LocalDate wantedDay) {
    return days.isEmpty() ? Optional.empty() : Optional.of(days.get(nearest(wantedDay)).day);
  }

  /** Brings a day to the top, or else the one with a note that is the nearest to it. */
  public void scrollTo(LocalDate wantedDay) {
    if (busy && days.isEmpty() || asked == null) {
      wanted = Optional.of(wantedDay);
      return;
    }
    if (busy) {
      // It may be among those that are looked for.
      wanted = Optional.of(wantedDay);
    }
    if (days.isEmpty()) {
      return;
    }
    anchor = nearest(wantedDay);
    anchorItem = 0;
    offset = 0;
    gone = Optional.of(days.get(anchor).day);
    current = days.get(anchor);
    currentItem = 0;
    currentPart = 0;
    unsettled = true;
    viewport.requestLayout();
  }

  /** The day at the top, or the one that was gone to while it is in sight. */
  public ReadOnlyObjectProperty<Optional<LocalDate>> dayProperty() {
    return day.getReadOnlyProperty();
  }

  /** The days that are shown, in their order. */
  public ReadOnlyObjectProperty<List<LocalDate>> datesProperty() {
    return dates.getReadOnlyProperty();
  }

  /** Whether the notes and the figures of the days in sight and near it are there. */
  public boolean isReady() {
    return asked != null
        && !busy
        && !unsettled
        && months.values().stream().noneMatch(one -> one.busy)
        && days.stream().noneMatch(one -> one.reading);
  }

  public boolean hasFailed() {
    return failed;
  }

  // --- The days ----------------------------------------------------------

  /** A day: its date, then the rows of its note or a line that stands for them. */
  private final class StreamDay {
    private final LocalDate day;
    private Optional<DailyNote> note = Optional.empty();

    /** The file that the note was read from, to know whether it is another one now. */
    private FileOutline source;

    /** What the rows are of; null as long as the note is not read. */
    private PageView view;

    private List<PageRow> rows;
    private String title = "";
    private boolean writable;

    /** Whether what was read is of an earlier state. */
    private boolean stale;

    private boolean reading;
    private boolean unread;
    private Background.Slot slot;
    private double[] heights = new double[0];

    /** The height of all when it was forgotten; 0 if it was never known. */
    private double kept;

    private final Map<Integer, Region> nodes = new HashMap<>();

    StreamDay(LocalDate day) {
      this.day = day;
    }

    LocalDate day() {
      return day;
    }

    /** Takes the note of a new state. */
    void follow(Optional<DailyNote> now, boolean sameWords) {
      Optional<FileOutline> file = now.flatMap(DayStream.this::outline);
      boolean same =
          sameWords && note.isPresent() == now.isPresent() && file.orElse(null) == source;
      boolean had = note.isPresent();
      note = now.filter(_ -> file.isPresent());
      if (note.isEmpty()) {
        if (had) {
          forget();
          kept = 0;
        }
        source = null;
      }
      if (!same) {
        stale = true;
        unread = false;
        redraw();
      }
      source = file.orElse(null);
    }

    int items() {
      return rows == null || rows.isEmpty() ? 2 : 1 + rows.size();
    }

    /** Whether a guessed height stands for the note. */
    boolean isGap(int item) {
      return item > 0 && rows == null && note.isPresent() && !unread;
    }

    Path file() {
      return switch (note.orElseThrow()) {
        case DailyNote.AtHeading(EntryInfo entry) -> entry.file().path();
        case DailyNote.InFile(Path path) -> path;
        case DailyNote.Missing(Path path, _, _) -> path;
        case DailyNote.Refused _ -> Path.of("");
      };
    }

    void read() {
      if (note.isEmpty() || reading || unread || rows != null && !stale) {
        return;
      }
      if (slot == null) {
        slot = background.slot();
      }
      reading = true;
      Asked now = found;
      DailyNote wanted = note.get();
      slot.submit(
          () -> DayStream.this.read(day, wanted, now.state()),
          this::take,
          failure -> {
            reading = false;
            stale = false;
            unread = true;
            LOG.error("The note of a day could not be read: {0}", LogValue.type(failure));
            forgetRows();
          });
    }

    private void take(Read read) {
      reading = false;
      stale = false;
      boolean inGap = days.get(anchor) == this && isGap(anchorItem);
      double under = inGap ? height(anchorItem) - offset : 0;
      if (view == null) {
        view = new PageView(messages);
        view.editedOnClickProperty().set(true);
        view.setOnRequest(this::requested);
      }
      writable = read.writable();
      title = read.title();
      view.boxesDisabledProperty().set(!read.writable());
      view.editOfferedProperty().set(read.writable());
      view.foldAtStart(read.page());
      view.setContent(read.page());
      showRows();
      if (inGap && anchor < days.size() - 1) {
        // What is in sight is under the note, and stays there.
        anchor++;
        anchorItem = 0;
        offset = -under;
      }
    }

    private void showRows() {
      rows = view.visibleRows().stream().skip(1).toList();
      if (days.get(anchor) == this) {
        anchorItem = Math.min(anchorItem, items() - 1);
      }
      if (current == this) {
        currentItem = Math.min(currentItem, items() - 1);
      }
      redraw();
    }

    private void requested(PageRequest request) {
      if (request instanceof PageRequest.Fold(Heading heading, _)) {
        PageRow first = days.get(anchor) == this && anchorItem > 0 ? row(anchorItem) : null;
        PageRow held = current == this && currentItem > 0 ? row(currentItem) : null;
        showRows();
        if (first != null) {
          anchorItem = 1 + atOrAbove(first);
        }
        if (held != null) {
          currentItem = 1 + atOrAbove(held);
          currentPart = rows.get(currentItem - 1) == held ? currentPart : 0;
        }
        return;
      }
      owner.request(day, file(), request);
    }

    private PageRow row(int item) {
      return rows != null && item <= rows.size() ? rows.get(item - 1) : null;
    }

    /** The row itself, or the section that hides it. */
    private int atOrAbove(PageRow wanted) {
      int last = 0;
      for (int i = 0; i < rows.size(); i++) {
        if (rows.get(i).start() <= wanted.start()) {
          last = i;
        }
      }
      return last;
    }

    /** Goes to the page of the day to write there, if it can be written. */
    void write() {
      if (note.isPresent() && writable) {
        owner.request(day, file(), new PageRequest.Write());
      } else {
        owner.open(day);
      }
    }

    // Nodes and heights

    void redraw() {
      viewport.getChildren().removeAll(nodes.values());
      nodes.clear();
      heights = new double[0];
      viewport.requestLayout();
    }

    void redrawHead() {
      viewport.getChildren().remove(nodes.remove(0));
      if (heights.length > 0) {
        heights[0] = 0;
      }
      viewport.requestLayout();
    }

    /** Forgets the note, which is far from what is in sight, but not what is folded in it. */
    void forget() {
      kept = height();
      if (slot != null) {
        slot.cancel();
      }
      reading = false;
      forgetRows();
    }

    private void forgetRows() {
      if (view != null) {
        if (view.hasFolds()) {
          view.setContent(null);
        } else {
          view = null;
        }
      }
      rows = null;
      redraw();
    }

    double height(int item) {
      if (heights.length != items()) {
        heights = new double[items()];
      }
      if (heights[item] > 0) {
        return heights[item];
      }
      if (item == 0) {
        return HEAD;
      }
      PageRow row = row(item);
      return row != null ? PageSkin.guess(row, measuredWidth) : isGap(item) ? gap() : HEAD / 2;
    }

    /** What the length of a note lets expect of its height. */
    private double gap() {
      if (kept > HEAD) {
        return kept - HEAD;
      }
      int length =
          switch (note.orElseThrow()) {
            case DailyNote.AtHeading(EntryInfo entry) -> entry.entry().span().length();
            default -> source.file().document().source().length();
          };
      return 24 + 26 * Math.ceil(length * 7 / Math.max(80, measuredWidth));
    }

    /** The height of all, as far as it is known. */
    double height() {
      if (rows == null && nodes.isEmpty() && kept > 0) {
        return kept;
      }
      double all = 0;
      for (int i = 0; i < items(); i++) {
        all += height(i);
      }
      return all;
    }

    /** Makes the node of a line, but for the room of a note that is not read. */
    double measure(int item, double width) {
      if (isGap(item)) {
        return height(item);
      }
      Region node = nodes.get(item);
      if (node == null) {
        node = node(item);
        nodes.put(item, node);
        drawn.add(this);
        viewport.getChildren().add(node);
        node.applyCss();
      }
      double high = Math.max(1, Math.ceil(node.prefHeight(width)));
      height(item);
      heights[item] = high;
      return high;
    }

    private Region node(int item) {
      if (item == 0) {
        return new DayHead(
            messages,
            found.state(),
            day,
            title,
            Optional.ofNullable(figures.get(day)),
            days.getFirst() == this,
            note.isPresent() && writable,
            () -> owner.open(day),
            this::write);
      }
      PageRow row = row(item);
      if (row != null) {
        return new PageRowNode(view, row);
      }
      Label line =
          new Label(
              messages.text(
                  unread
                      ? "notes.not-read"
                      : note.isEmpty() ? "journal.days.nothing" : "notes.day.empty"));
      line.getStyleClass().add("stream-line");
      line.setWrapText(true);
      line.setAccessibleRole(AccessibleRole.LIST_ITEM);
      line.setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) {
          event.consume();
          write();
        }
      });
      return line;
    }

    List<PagePart> parts(int item) {
      return switch (nodes.get(item)) {
        case DayHead head -> List.of(head.part());
        case PageRowNode row -> row.parts();
        case null, default -> List.of();
      };
    }
  }

  private Optional<FileOutline> outline(DailyNote note) {
    return switch (note) {
      case DailyNote.AtHeading(EntryInfo entry) ->
          found.state().content().outline(entry.file().path());
      case DailyNote.InFile(Path path) -> found.state().content().outline(path);
      case DailyNote.Missing _, DailyNote.Refused _ -> Optional.empty();
    };
  }

  /** Not on the JavaFX Application Thread. */
  private Read read(LocalDate day, DailyNote note, SessionState state) {
    Background.requireBackground();
    WorkspaceContent content = state.content();
    PageContent page =
        switch (note) {
          case DailyNote.AtHeading(EntryInfo entry) ->
              PageContent.of(
                  content.outline(entry.file().path()).orElseThrow(),
                  entry,
                  state.preferences(),
                  messages,
                  state.today());
          case DailyNote.InFile(Path path) ->
              PageContent.of(
                  content.outline(path).orElseThrow(),
                  PlaceNames.name(path, Optional.empty(), content),
                  state.preferences(),
                  messages,
                  state.today());
          case DailyNote.Missing _, DailyNote.Refused _ ->
              throw new IllegalArgumentException("no note");
        };
    Path file =
        switch (note) {
          case DailyNote.AtHeading(EntryInfo entry) -> entry.file().path();
          case DailyNote.InFile(Path path) -> path;
          default -> throw new IllegalArgumentException("no note");
        };
    String title = PageRuns.plain(page.title().runs());
    boolean writable =
        Optional.ofNullable(content.files().get(file))
            .map(FileSnapshot::readOnlyReasons)
            .filter(List::isEmpty)
            .isPresent();
    // The date is said above.
    boolean date = new DateWords(messages, state.today()).isOnlyDate(title, day);
    return new Read(page, date ? "" : title, writable);
  }

  // --- The figures -----------------------------------------------------------

  /** The figures of the days of a month, which are found together. */
  private final class Counting {
    private final Background.Slot slot = background.slot();
    private boolean busy = true;

    Counting(YearMonth month) {
      Asked now = DayStream.this.found;
      LocalDateTime time = clock.get();
      BiFunction<LocalDate, SessionState, List<EarlierTask>> left = earlier;
      slot.submit(
          () -> count(month, now, time, left),
          result -> {
            busy = false;
            days.stream()
                .filter(one -> YearMonth.from(one.day).equals(month))
                .forEach(one -> {
                  Summary value = result.get(one.day);
                  if (!Objects.equals(value, figures.put(one.day, value))) {
                    one.redrawHead();
                  }
                });
          },
          failure -> {
            busy = false;
            failed = true;
            LOG.error("The days of a month could not be counted: {0}", LogValue.type(failure));
          });
    }
  }

  private static Map<LocalDate, Summary> count(
      YearMonth month,
      Asked asked,
      LocalDateTime now,
      BiFunction<LocalDate, SessionState, List<EarlierTask>> earlier) {
    SessionState state = asked.state();
    WorkspaceContent content = state.content();
    Preferences preferences = state.preferences();
    if (content.roots().isEmpty()) {
      return Map.of();
    }
    PeriodJournal journal =
        PeriodJournal.of(
                new PeriodJournal.Request(
                    JournalPeriod.of(
                        NotePeriod.MONTH, month.atDay(1), preferences.agenda().weekStart()),
                    content.listedFiles(),
                    content.agenda(),
                    preferences,
                    content.index(),
                    content.roots(),
                    new NoteWriter(preferences, () -> "none"),
                    state.today(),
                    JournalDay.minute(now.toLocalTime()),
                    asked.filter().among(content.listedFiles(), preferences, state.today()),
                    () -> earlier.apply(state.today(), state)),
                () -> false)
            .orElseThrow();
    return journal.days().stream()
        .filter(PeriodJournal.DayCell::inPeriod)
        .collect(Collectors.toMap(PeriodJournal.DayCell::date, PeriodJournal.DayCell::summary));
  }

  /** Reads the notes near what is in sight, and forgets those far from it. */
  private void readNear(double height) {
    unsettled = false;
    double above = 0;
    int first = anchor;
    while (first > 0 && above < NEAR * height) {
      first--;
      above += days.get(first).height();
    }
    double below = 0;
    int last = anchor;
    while (last < days.size() - 1 && below < (1 + NEAR) * height) {
      below += days.get(last).height();
      last++;
    }
    // Those in sight come first.
    for (int i = anchor; i <= last; i++) {
      ask(days.get(i));
    }
    for (int i = anchor - 1; i >= first; i--) {
      ask(days.get(i));
    }
    for (int i = 0; i < days.size(); i++) {
      StreamDay one = days.get(i);
      if ((i < first - KEPT || i > last + KEPT) && (one.rows != null || one.reading)) {
        one.forget();
      }
    }
  }

  private void ask(StreamDay one) {
    one.read();
    months.computeIfAbsent(YearMonth.from(one.day), Counting::new);
  }

  // --- Places ----------------------------------------------------------------

  private void scrollBy(double delta) {
    if (delta != 0 && !days.isEmpty()) {
      gone = Optional.empty();
      offset += delta;
      viewport.requestLayout();
      layout();
    }
  }

  private void scrollToHeight(double value) {
    gone = Optional.empty();
    double y = 0;
    for (int i = 0; i < days.size(); i++) {
      double high = days.get(i).height();
      if (y + high > value || i == days.size() - 1) {
        anchor = i;
        anchorItem = 0;
        offset = Math.max(0, value - y);
        // As far as it is known without nodes.
        while (anchorItem < days.get(i).items() - 1 && offset >= days.get(i).height(anchorItem)) {
          offset -= days.get(i).height(anchorItem);
          anchorItem++;
        }
        break;
      }
      y += high;
    }
    viewport.requestLayout();
  }

  /** The width of the rows in a page of some width. */
  private double column(double width) {
    int most = found == null ? 0 : found.state().preferences().ui().page().textWidth();
    if (most == 0) {
      return width;
    }
    unit.applyCss();
    return PageMeasures.column(unit.getFont().getSize(), most, width);
  }

  /** What the lines are in. */
  private final class Viewport extends Pane {
    private final Rectangle clip = new Rectangle();

    Viewport() {
      getStyleClass().add("page-viewport");
      setClip(clip);
      setPickOnBounds(true);
    }

    @Override
    protected double computePrefWidth(double height) {
      return 0;
    }

    @Override
    protected double computePrefHeight(double width) {
      return 0;
    }

    @Override
    protected void layoutChildren() {
      double all = getWidth();
      double width = column(all);
      double height = getHeight();
      clip.setWidth(all);
      clip.setHeight(height);
      if (days.isEmpty() || width <= 0 || height <= 0) {
        bar.setVisible(false);
        ring.setVisible(false);
        if (days.isEmpty() && !busy) {
          unsettled = false;
          day.set(Optional.empty());
        }
        return;
      }
      if (width != measuredWidth) {
        measuredWidth = width;
        days.forEach(one -> one.heights = new double[0]);
      }
      gone.ifPresent(one -> {
        // The notes that are read meanwhile do not push it out of sight.
        anchor = nearest(one);
        anchorItem = 0;
        offset = 0;
      });
      settle(width);
      double end = place(width, height, false);
      if (end < height && (anchor > 0 || anchorItem > 0 || offset > 0)) {
        offset -= height - end;
        settle(width);
      }
      place(width, height, true);
      placeBar(height);
      placeRing();
      readNear(height);
      tellDay(height);
    }

    /** Makes the anchor the line that the top of the viewport is in. */
    private void settle(double width) {
      while (offset < 0 && (anchor > 0 || anchorItem > 0)) {
        if (anchorItem > 0) {
          anchorItem--;
        } else {
          anchor--;
          anchorItem = days.get(anchor).items() - 1;
        }
        offset += days.get(anchor).measure(anchorItem, width);
      }
      offset = Math.max(0, offset);
      while (offset > 0) {
        double high = days.get(anchor).measure(anchorItem, width);
        boolean last = anchor == days.size() - 1 && anchorItem == days.get(anchor).items() - 1;
        if (offset < high || last) {
          break;
        }
        offset -= high;
        if (anchorItem < days.get(anchor).items() - 1) {
          anchorItem++;
        } else {
          anchor++;
          anchorItem = 0;
        }
      }
      offset = Math.round(offset);
    }

    /** Lays out the lines from the anchor on; returns where the last one ends. */
    private double place(double width, double height, boolean last) {
      Set<Region> used = new HashSet<>();
      double side = Math.floor((getWidth() - width) / 2);
      double y = -offset;
      int i = anchor;
      int item = anchorItem;
      while (i < days.size() && y < height) {
        StreamDay one = days.get(i);
        double high = one.measure(item, width);
        Region node = one.nodes.get(item);
        if (node != null) {
          node.resizeRelocate(side, y, width, high);
          used.add(node);
        }
        y += high;
        if (++item == one.items()) {
          item = 0;
          i++;
        }
      }
      if (last) {
        for (StreamDay one : List.copyOf(drawn)) {
          one.nodes.values().removeIf(node -> !used.contains(node));
          if (one.nodes.isEmpty()) {
            drawn.remove(one);
          }
        }
        getChildren().removeIf(node -> node != unit && node != ring && !used.contains(node));
      }
      return i == days.size() ? y + END : Double.MAX_VALUE;
    }

    private void placeBar(double height) {
      double total = END;
      double before = offset;
      for (int i = 0; i < days.size(); i++) {
        double high = days.get(i).height();
        total += high;
        before += i < anchor ? high : 0;
      }
      for (int item = 0; item < anchorItem; item++) {
        before += days.get(anchor).height(item);
      }
      double most = Math.max(0, total - height);
      moving = true;
      bar.setVisible(most > 0.5);
      bar.setMax(most);
      bar.setVisibleAmount(total <= 0 ? 0 : most * height / total);
      bar.setBlockIncrement(height);
      bar.setUnitIncrement(SCROLL);
      bar.setValue(Math.min(most, before));
      moving = false;
    }

    private void placeRing() {
      PagePart one = currentPart();
      boolean visible = DayStream.this.isFocused() && byKeyboard && one != null;
      ring.setVisible(visible);
      if (visible) {
        current.nodes.get(currentItem).layout();
        Bounds bounds = bounds(one.ringed());
        ring.resizeRelocate(
            Math.floor(Math.max(0, bounds.getMinX() - RING)),
            Math.floor(Math.max(0, bounds.getMinY() - RING)),
            Math.ceil(bounds.getWidth() + 2 * RING),
            Math.ceil(bounds.getHeight() + 2 * RING));
      }
    }

    private void tellDay(double height) {
      Optional<LocalDate> there =
          gone.filter(one -> {
            Region head = days.get(nearest(one)).nodes.get(0);
            return head != null && head.getLayoutY() < height;
          });
      Optional<LocalDate> now = there.or(() -> Optional.of(days.get(anchor).day));
      if (!now.equals(day.get())) {
        day.set(now);
      }
    }
  }

  // --- The keyboard ----------------------------------------------------------

  /** A part of a line. */
  private record Stop(StreamDay day, int item, int part) {}

  private PagePart currentPart() {
    if (current == null || currentItem >= current.items()) {
      return null;
    }
    List<PagePart> parts = current.parts(currentItem);
    return currentPart < parts.size() ? parts.get(currentPart) : null;
  }

  private Bounds bounds(Node node) {
    return viewport.sceneToLocal(node.localToScene(node.getLayoutBounds()));
  }

  private boolean isInSight(PagePart part) {
    Bounds bounds = bounds(part.ringed());
    double height = viewport.getHeight();
    return bounds.getMinY() >= -1 && bounds.getMaxY() <= height + 1
        || bounds.getHeight() > height && bounds.getMaxY() > 0 && bounds.getMinY() < height;
  }

  private void goTo(Optional<Stop> stop) {
    stop.ifPresent(one -> {
      current = one.day();
      currentItem = one.item();
      currentPart = one.part();
      viewport.requestLayout();
      notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    });
  }

  /** The parts in sight, in the order of the page. */
  private List<Stop> stops() {
    layout();
    List<Stop> stops = new ArrayList<>();
    for (int i = anchor; i < days.size() && !days.get(i).nodes.isEmpty(); i++) {
      StreamDay one = days.get(i);
      for (int item : new TreeSet<>(one.nodes.keySet())) {
        List<PagePart> parts = one.parts(item);
        for (int part = 0; part < parts.size(); part++) {
          if (isInSight(parts.get(part))) {
            stops.add(new Stop(one, item, part));
          }
        }
      }
    }
    return stops;
  }

  /** The part in sight after or before another one; the first or the last one without it. */
  private Optional<Stop> next(Stop from, int direction) {
    List<Stop> stops = stops();
    int at = from == null ? -1 : stops.indexOf(from);
    int next = at >= 0 ? at + direction : direction > 0 ? 0 : stops.size() - 1;
    return next >= 0 && next < stops.size() ? Optional.of(stops.get(next)) : Optional.empty();
  }

  private void keyPressed(KeyEvent event) {
    if (days.isEmpty() || event.isAltDown() || event.isMetaDown()) {
      return;
    }
    if (event.getCode() == KeyCode.TAB) {
      int direction = event.isShiftDown() ? -1 : 1;
      byKeyboard = true;
      Optional<Stop> next =
          event.isControlDown()
              ? Optional.empty()
              : next(
                  current == null ? null : new Stop(current, currentItem, currentPart), direction);
      if (next.isPresent()) {
        goTo(next);
        event.consume();
      } else if (event.isControlDown()) {
        requestFocusTraversal(
            direction > 0 ? TraversalDirection.NEXT : TraversalDirection.PREVIOUS);
        event.consume();
      }
      return;
    }
    if (event.isShiftDown() || event.isControlDown()) {
      return;
    }
    byKeyboard = true;
    double page = Math.max(SCROLL, viewport.getHeight() - SCROLL);
    switch (event.getCode()) {
      case DOWN -> scrollBy(SCROLL);
      case UP -> scrollBy(-SCROLL);
      case PAGE_DOWN -> scrollBy(page);
      case PAGE_UP -> scrollBy(-page);
      case HOME -> scrollToHeight(0);
      case END -> scrollToHeight(FAR);
      case LEFT, RIGHT -> {
        if (current == null || !(current.row(currentItem) instanceof Heading heading)) {
          return;
        }
        current.view.setFolded(heading, event.getCode() == KeyCode.LEFT);
      }
      case SPACE -> {
        PagePart one = currentPart();
        if (one == null || one.kind() != Kind.BOX) {
          return;
        }
        one.act().run();
      }
      case ENTER -> {
        PagePart one = currentPart();
        if (one == null || one.kind() == Kind.BOX) {
          return;
        }
        one.act().run();
      }
      default -> {
        return;
      }
    }
    event.consume();
  }

  // --- The pointer -----------------------------------------------------------

  private Optional<Stop> rowOf(Object target) {
    for (Node node = target instanceof Node one ? one : null;
        node != null && node != viewport;
        node = node.getParent()) {
      for (StreamDay one : drawn) {
        for (Map.Entry<Integer, Region> item : one.nodes.entrySet()) {
          if (item.getValue() == node) {
            return Optional.of(new Stop(one, item.getKey(), 0));
          }
        }
      }
    }
    return Optional.empty();
  }

  private void pressed(MouseEvent event) {
    byKeyboard = false;
    requestFocus();
    Node picked = event.getPickResult().getIntersectedNode();
    if (event.getButton() == MouseButton.PRIMARY) {
      rowOf(picked)
          .ifPresent(at -> {
            OptionalInt part =
                at.day().nodes.get(at.item()) instanceof PageRowNode row
                    ? row.partOf(picked)
                    : at.item() == 0 ? OptionalInt.of(0) : OptionalInt.empty();
            part.ifPresent(which -> goTo(Optional.of(new Stop(at.day(), at.item(), which))));
          });
    }
    viewport.requestLayout();
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    Node picked = event.getPickResult().getIntersectedNode();
    if (!(rowOf(picked).map(at -> at.day().nodes.get(at.item())).orElse(null)
        instanceof PageRowNode node)) {
      return;
    }
    OptionalInt which = node.partOf(picked);
    Point2D point = node.sceneToLocal(event.getSceneX(), event.getSceneY());
    boolean onPart =
        which.isPresent()
            && (node.parts().get(which.getAsInt()).kind() != Kind.HEADING
                || node.isBeforeText(point.getX()));
    boolean plain =
        !(event.isShiftDown() || event.isControlDown() || event.isAltDown() || event.isMetaDown());
    if (onPart) {
      node.parts().get(which.getAsInt()).act().run();
    } else if (plain && event.getClickCount() == 1) {
      // Without the right to write, the row asks for nothing.
      node.edit(node.offsetAt(point.getX(), point.getY()));
    }
    event.consume();
  }

  private void scrolled(ScrollEvent event) {
    int before = anchor;
    int item = anchorItem;
    double by = offset;
    scrollBy(-event.getDeltaY());
    // At its end it leaves the wheel to what it is in.
    if (before != anchor || item != anchorItem || by != offset) {
      event.consume();
    }
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  protected void layoutChildren() {
    double thick = bar.prefWidth(-1);
    viewport.resizeRelocate(0, 0, getWidth(), getHeight());
    bar.resizeRelocate(getWidth() - thick, 0, thick, getHeight());
    double high = none.prefHeight(getWidth());
    none.resizeRelocate(0, 0, getWidth(), high);
    // What has the keyboard is looked for there at once.
    viewport.layout();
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
    return 600;
  }

  // --- Screen readers --------------------------------------------------------

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> days.size();
      case ITEM_AT_INDEX ->
          parameters[0] instanceof Integer index && index >= 0 && index < days.size()
              ? days.get(index).nodes.get(0)
              : null;
      case FOCUS_ITEM -> currentPart() == null ? null : currentPart().node();
      case VERTICAL_SCROLLBAR -> bar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }
}
