package orgami.app.shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.app.calendar.Period;
import orgami.app.controls.PaneLayout;
import orgami.app.history.Received;
import orgami.app.model.CapturePlace;
import orgami.app.model.SidebarOrder;
import orgami.app.model.SidebarOrders;
import orgami.app.model.TagFilter;
import orgami.app.session.Environment;
import orgami.app.shell.WindowState.Position;
import orgami.app.shell.WindowState.Shown;
import orgami.app.shell.WindowState.ShownCalendar;
import orgami.app.shell.WindowState.ShownFile;
import orgami.app.shell.WindowState.ShownNote;
import orgami.app.shell.WindowState.ShownView;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.store.ApplicationFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The file {@code state.toml} of the application directory, where the window is found again at the
 * next start (plan/ARCHITECTURE.md §9), and the instant up to which reminders were shown. Losing it
 * loses nothing: a value that makes no sense is replaced by the default one, a damaged file by a
 * new one. Keys of other versions are kept.
 *
 * <p>Changes are written when they have stopped for a moment, on a thread of its own, and at the
 * latest by {@link #close}.
 */
final class StateFile implements AutoCloseable {
  private static final Log LOG = Log.of(StateFile.class);
  private static final Duration CALM = Duration.ofSeconds(1);

  private static final PreferencePath WIDTH = PreferencePath.of("window", "width");
  private static final PreferencePath HEIGHT = PreferencePath.of("window", "height");
  private static final PreferencePath X = PreferencePath.of("window", "x");
  private static final PreferencePath Y = PreferencePath.of("window", "y");
  private static final PreferencePath FULL_SCREEN = PreferencePath.of("window", "full_screen");
  private static final PreferencePath STRIP_X = PreferencePath.of("strip", "x");
  private static final PreferencePath STRIP_Y = PreferencePath.of("strip", "y");
  private static final PreferencePath STRIP_WIDTH = PreferencePath.of("strip", "width");
  private static final PreferencePath STRIP_HEIGHT = PreferencePath.of("strip", "height");
  private static final PreferencePath SIDEBAR = PreferencePath.of("sidebar", "shown");
  private static final PreferencePath SIDEBAR_WIDTH = PreferencePath.of("sidebar", "width");
  private static final PreferencePath GROUPS = PreferencePath.of("sidebar", "groups");
  private static final PreferencePath NOTES_ORDER = PreferencePath.of("sidebar", "notes_order");
  private static final PreferencePath FILES_ORDER = PreferencePath.of("sidebar", "files_order");
  private static final PreferencePath TAGS = PreferencePath.of("sidebar", "tags");
  private static final PreferencePath WITHOUT_TAGS = PreferencePath.of("sidebar", "without_tags");
  private static final PreferencePath TAGS_MATCH = PreferencePath.of("sidebar", "tags_match");

  /** One of the tags is enough; the other word is "all". */
  private static final String ANY = "any";

  private static final PreferencePath INSPECTOR = PreferencePath.of("inspector", "shown");
  private static final PreferencePath INSPECTOR_WIDTH = PreferencePath.of("inspector", "width");
  private static final PreferencePath COLUMN_WIDTH = PreferencePath.of("entries_column", "width");
  private static final PreferencePath DAY_LIST_WIDTH = PreferencePath.of("day_list", "width");
  private static final PreferencePath PANEL_HEIGHT = PreferencePath.of("agenda_panel", "height");
  private static final PreferencePath HOURS_ZOOM = PreferencePath.of("calendar", "hours_zoom");
  private static final PreferencePath LINES_ZOOM = PreferencePath.of("calendar", "lines_zoom");
  private static final PreferencePath VIEW = PreferencePath.of("last", "view");
  private static final PreferencePath FILE = PreferencePath.of("last", "file");
  private static final PreferencePath CALENDAR = PreferencePath.of("last", "calendar");

  /** In the place of the kind of calendar: the page of the note of a day. */
  private static final String NOTE = "note";

  private static final PreferencePath CLOSED = PreferencePath.of("last", "closed_entries");
  private static final PreferencePath TEXT_AGE = PreferencePath.of("last", "text_age");
  private static final PreferencePath EVENTS = PreferencePath.of("last", "system_events");
  private static final PreferencePath COLUMN = PreferencePath.of("last", "entries_column");
  private static final PreferencePath DATE = PreferencePath.of("last", "date");
  private static final PreferencePath CALENDAR_SEEN = PreferencePath.of("last", "seen");
  private static final PreferencePath CAPTURED = PreferencePath.of("capture", "recent");

  private static final PreferencePath REFILED = PreferencePath.of("refile", "recent");

  private static final PreferencePath JOURNAL_PARTS = PreferencePath.of("journal", "parts");
  // Identifiers of commits, and nothing else about what they have
  private static final PreferencePath EXCHANGE = PreferencePath.of("changes", "last_exchange");
  private static final PreferencePath UNOPENED = PreferencePath.of("changes", "unopened");
  private static final PreferencePath JOURNAL_HOURS = PreferencePath.of("journal", "hours");
  private static final PreferencePath JOURNAL_UNDER = PreferencePath.of("journal", "under");
  private static final PreferencePath JOURNAL_LEVEL = PreferencePath.of("journal", "level");

  private static final PreferencePath SEEN = PreferencePath.of("reminders", "seen");
  private static final PreferencePath WAITING = PreferencePath.of("reminders", "waiting");

  /** A key that goes from one computer to another, and what its value must be. */
  private record Carried(PreferencePath path, Predicate<Object> fits) {}

  private static final List<Carried> CARRIED =
      List.of(
          new Carried(WIDTH, StateFile::isNumber),
          new Carried(HEIGHT, StateFile::isNumber),
          new Carried(FULL_SCREEN, Boolean.class::isInstance),
          new Carried(STRIP_WIDTH, StateFile::isNumber),
          new Carried(STRIP_HEIGHT, StateFile::isNumber),
          new Carried(SIDEBAR, Boolean.class::isInstance),
          new Carried(SIDEBAR_WIDTH, StateFile::isNumber),
          new Carried(GROUPS, StateFile::isTexts),
          new Carried(NOTES_ORDER, String.class::isInstance),
          new Carried(FILES_ORDER, String.class::isInstance),
          new Carried(INSPECTOR, Boolean.class::isInstance),
          new Carried(INSPECTOR_WIDTH, StateFile::isNumber),
          new Carried(COLUMN_WIDTH, StateFile::isNumber),
          new Carried(DAY_LIST_WIDTH, StateFile::isNumber),
          new Carried(PANEL_HEIGHT, StateFile::isNumber),
          new Carried(HOURS_ZOOM, StateFile::isNumber),
          new Carried(LINES_ZOOM, StateFile::isNumber),
          new Carried(CLOSED, Boolean.class::isInstance),
          new Carried(TEXT_AGE, Boolean.class::isInstance),
          new Carried(EVENTS, Boolean.class::isInstance),
          new Carried(COLUMN, Boolean.class::isInstance),
          new Carried(JOURNAL_PARTS, StateFile::isTexts),
          new Carried(JOURNAL_HOURS, Boolean.class::isInstance),
          new Carried(JOURNAL_UNDER, StateFile::isTexts),
          new Carried(JOURNAL_LEVEL, String.class::isInstance));

  /**
   * The keys that a settings file carries (plan/CONFIG.md §20): how the user has arranged the
   * window. Every key of this file is either here or in {@link #NOT_CARRIED}.
   */
  static final List<PreferencePath> ARRANGEMENT = CARRIED.stream().map(Carried::path).toList();

  /** The same keys as they are written in TOML, such as {@code window.width}. */
  static final List<String> ARRANGEMENT_KEYS =
      ARRANGEMENT.stream().map(PreferencePath::toString).toList();

  /** The keys that stay on their computer: a place on its screens, or what was done there last. */
  static final List<PreferencePath> NOT_CARRIED =
      List.of(
          X,
          Y,
          STRIP_X,
          STRIP_Y,
          TAGS,
          WITHOUT_TAGS,
          TAGS_MATCH,
          VIEW,
          FILE,
          CALENDAR,
          DATE,
          CALENDAR_SEEN,
          CAPTURED,
          REFILED,
          EXCHANGE,
          UNOPENED,
          SEEN,
          WAITING);

  private final ApplicationFile file;
  private final Duration calm;
  private final ScheduledExecutorService thread =
      Executors.newSingleThreadScheduledExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-state").unstarted(work));

  // Guarded by this.
  private WindowState wanted;
  private WindowState written;

  /** As it is written; empty for none, null as long as nothing was said about it. */
  private String wantedSeen;

  private String writtenSeen;

  /** Null as long as nothing was said about them. */
  private List<String> wantedWaiting;

  private List<String> writtenWaiting;

  /** What an import has set, which goes before what the window wants. */
  private Map<PreferencePath, Object> kept = Map.of();

  private Map<PreferencePath, Object> writtenKept = Map.of();
  private long changes;

  StateFile(Path dataDirectory) {
    this(dataDirectory, CALM);
  }

  StateFile(Path dataDirectory, Duration calm) {
    this.file = new ApplicationFile(dataDirectory.resolve("state.toml"));
    this.calm = calm;
  }

  // --- Reading ---------------------------------------------------------------

  /** Returns what the file holds, and the default for whatever it does not. */
  WindowState read() {
    StateDocument document;
    try {
      document = document(file.read());
    } catch (IOException e) {
      LOG.warning("The state of the window was not read: {0}", LogValue.type(e));
      return WindowState.DEFAULT;
    }
    WindowState defaults = WindowState.DEFAULT;
    PaneLayout panes = defaults.panes();
    Optional<Double> x = number(document, X);
    Optional<Double> y = number(document, Y);
    Optional<Shown> shownFile = text(document, FILE).flatMap(StateFile::path).map(ShownFile::new);
    return new WindowState(
        number(document, WIDTH).orElse(defaults.width()),
        number(document, HEIGHT).orElse(defaults.height()),
        x.isPresent() && y.isPresent()
            ? Optional.of(new Position(x.get(), y.get()))
            : Optional.empty(),
        flag(document, FULL_SCREEN).orElse(defaults.fullScreen()),
        new PaneLayout(
            flag(document, SIDEBAR).orElse(panes.sidebarShown()),
            number(document, SIDEBAR_WIDTH).orElse(panes.sidebarWidth()),
            flag(document, INSPECTOR).orElse(panes.inspectorShown()),
            number(document, INSPECTOR_WIDTH).orElse(panes.inspectorWidth())),
        Set.copyOf(texts(document, GROUPS)),
        calendar(document).or(() -> shownFile).or(() -> text(document, VIEW).map(ShownView::new)),
        places(document, CAPTURED),
        flag(document, CLOSED).orElse(defaults.closedEntries()),
        flag(document, EVENTS).orElse(defaults.systemEvents()),
        new SidebarOrders(
            order(document, NOTES_ORDER).orElse(defaults.sidebarOrders().notes()),
            order(document, FILES_ORDER).orElse(defaults.sidebarOrders().files())),
        flag(document, COLUMN).orElse(defaults.entriesColumn()),
        // Without the word, as in a file that has the tags alone, an entry has them all.
        new TagFilter(
            text(document, TAGS_MATCH).filter(ANY::equals).isPresent(),
            texts(document, TAGS),
            texts(document, WITHOUT_TAGS)),
        strip(document),
        new ColumnWidths(size(document, COLUMN_WIDTH), size(document, DAY_LIST_WIDTH)),
        new CalendarSizes(
            size(document, PANEL_HEIGHT),
            size(document, HOURS_ZOOM).orElse(defaults.calendar().hours()),
            size(document, LINES_ZOOM).orElse(defaults.calendar().lines())),
        places(document, REFILED),
        new JournalChoices(
            Set.copyOf(texts(document, JOURNAL_PARTS)),
            text(document, JOURNAL_LEVEL).orElse(""),
            flag(document, JOURNAL_HOURS).orElse(false),
            Set.copyOf(texts(document, JOURNAL_UNDER))),
        new Received(
            text(document, EXCHANGE).flatMap(Received.Range::read),
            texts(document, UNOPENED).stream()
                .flatMap(text -> Received.Range.read(text).stream())
                .toList()),
        flag(document, TEXT_AGE).orElse(defaults.textAge()));
  }

  /**
   * Returns the values of {@link #ARRANGEMENT} that the file holds, in that order, each a {@code
   * String}, a {@code Long}, a {@code Double}, a {@code Boolean} or a list of texts, as it is
   * written. A key that is absent or makes no sense is left out. What waits to be written is not
   * seen.
   */
  Map<PreferencePath, Object> arrangement() {
    try {
      StateDocument document = document(file.read());
      Map<PreferencePath, Object> values = new LinkedHashMap<>();
      for (Carried key : CARRIED) {
        document
            .value(key.path())
            .filter(key.fits())
            .ifPresent(value -> values.put(key.path(), value));
      }
      return Collections.unmodifiableMap(values);
    } catch (IOException e) {
      LOG.warning("The arrangement of the window was not read: {0}", LogValue.type(e));
      return Map.of();
    }
  }

  private static boolean isNumber(Object value) {
    return value instanceof Long || value instanceof Double number && Double.isFinite(number);
  }

  private static boolean isTexts(Object value) {
    return value instanceof List<?> list && list.stream().allMatch(String.class::isInstance);
  }

  private static List<CapturePlace> places(StateDocument document, PreferencePath path) {
    return texts(document, path).stream().flatMap(text -> capturePlace(text).stream()).toList();
  }

  /** The size that the user has given to a part, which keeps to its limits by itself. */
  private static OptionalDouble size(StateDocument document, PreferencePath path) {
    return number(document, path)
        .filter(width -> width > 0)
        .map(OptionalDouble::of)
        .orElse(OptionalDouble.empty());
  }

  /** A strip without a place has none of the rest either: it goes where a first one goes. */
  private static Optional<StripFrame> strip(StateDocument document) {
    Optional<Double> x = number(document, STRIP_X);
    Optional<Double> y = number(document, STRIP_Y);
    Optional<Double> width = number(document, STRIP_WIDTH);
    Optional<Double> height = number(document, STRIP_HEIGHT);
    return x.isPresent() && y.isPresent() && width.isPresent() && height.isPresent()
        ? Optional.of(new StripFrame(x.get(), y.get(), width.get(), height.get()))
        : Optional.empty();
  }

  /**
   * Returns the place of the instant up to which reminders were shown, and of those that wait.
   * Which ones the others were is not kept.
   */
  Environment.LastSeen lastSeen() {
    return new Environment.LastSeen() {
      @Override
      public Optional<Instant> read() {
        synchronized (StateFile.this) {
          if (wantedSeen != null) {
            return instant(wantedSeen);
          }
        }
        try {
          return text(document(file.read()), SEEN).flatMap(StateFile::instant);
        } catch (IOException e) {
          LOG.warning("The state of the reminders was not read: {0}", LogValue.type(e));
          return Optional.empty();
        }
      }

      @Override
      public void save(Optional<Instant> seen) {
        saveSeen(seen.map(Instant::toString).orElse(""));
      }

      @Override
      public List<Environment.Waiting> waiting() {
        synchronized (StateFile.this) {
          if (wantedWaiting != null) {
            return waiting(wantedWaiting);
          }
        }
        try {
          return waiting(texts(document(file.read()), WAITING));
        } catch (IOException e) {
          LOG.warning("The reminders that wait were not read: {0}", LogValue.type(e));
          return List.of();
        }
      }

      @Override
      public void saveWaiting(List<Environment.Waiting> waiting) {
        StateFile.this.saveWaiting(
            waiting.stream()
                .map(one -> one.reminder() + " " + one.due() + " " + one.until())
                .toList());
      }

      private static List<Environment.Waiting> waiting(List<String> texts) {
        return texts.stream().flatMap(text -> StateFile.waiting(text).stream()).toList();
      }
    };
  }

  private static Optional<Environment.Waiting> waiting(String text) {
    String[] parts = text.split(" ", -1);
    if (parts.length != 3) {
      return Optional.empty();
    }
    return instant(parts[1])
        .flatMap(
            due -> instant(parts[2]).map(until -> new Environment.Waiting(parts[0], due, until)));
  }

  private static Optional<Instant> instant(String text) {
    try {
      return Optional.of(Instant.parse(text));
    } catch (DateTimeParseException e) {
      return Optional.empty();
    }
  }

  private static Optional<Shown> calendar(StateDocument document) {
    LocalDate seen = date(document, CALENDAR_SEEN).orElse(LocalDate.MIN);
    LocalDate date = date(document, DATE).orElse(seen);
    Optional<String> word = text(document, CALENDAR);
    return word.filter(NOTE::equals).isPresent()
        ? Optional.of(new ShownNote(date, seen))
        : word.flatMap(Period.Kind::of).map(kind -> new ShownCalendar(kind, date, seen));
  }

  private static Optional<LocalDate> date(StateDocument document, PreferencePath path) {
    try {
      return text(document, path).map(LocalDate::parse);
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  private static StateDocument document(Optional<byte[]> content) {
    return content
        .flatMap(bytes -> StateDocument.parse(new String(bytes, StandardCharsets.UTF_8)))
        .orElse(StateDocument.EMPTY);
  }

  private static Optional<Double> number(StateDocument document, PreferencePath path) {
    return document
        .value(path)
        .filter(Number.class::isInstance)
        .map(value -> ((Number) value).doubleValue())
        .filter(Double::isFinite);
  }

  private static Optional<Boolean> flag(StateDocument document, PreferencePath path) {
    return document.value(path).filter(Boolean.class::isInstance).map(Boolean.class::cast);
  }

  private static Optional<String> text(StateDocument document, PreferencePath path) {
    return document
        .value(path)
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .filter(text -> !text.isEmpty());
  }

  private static Optional<SidebarOrder> order(StateDocument document, PreferencePath path) {
    return text(document, path).flatMap(SidebarOrder::of);
  }

  private static List<String> texts(StateDocument document, PreferencePath path) {
    return document.value(path).filter(List.class::isInstance).stream()
        .flatMap(value -> ((List<?>) value).stream())
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .distinct()
        .toList();
  }

  /** A place is one text, the path and the titles on a line each: none of them has several. */
  private static Optional<CapturePlace> capturePlace(String text) {
    List<String> lines = List.of(text.split("\n", -1));
    return path(lines.getFirst())
        .map(file -> new CapturePlace(file, lines.subList(1, lines.size())));
  }

  private static String text(CapturePlace place) {
    return String.join(
        "\n", Stream.concat(Stream.of(place.file().toString()), place.titles().stream()).toList());
  }

  private static Optional<Path> path(String text) {
    try {
      return Optional.of(Path.of(text)).filter(Path::isAbsolute);
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  // --- Writing ---------------------------------------------------------------

  /** Takes note of a state, to be written soon. */
  synchronized void save(WindowState state) {
    if (thread.isShutdown() || state.equals(wanted)) {
      return;
    }
    wanted = state;
    writeSoon();
  }

  /**
   * Takes note of an exchange that no window was told of, because it ended after the last one. It
   * is written at once if this file was closed before.
   */
  synchronized void saveReceived(String headBefore, String headAfter) {
    WindowState state = wanted == null ? read() : wanted;
    Optional<Received.Range> range = Received.Range.of(headBefore, headAfter);
    if (range.isEmpty() || range.equals(state.received().last())) {
      return;
    }
    wanted = state.with(state.received().with(range.get()));
    if (thread.isShutdown()) {
      write();
    } else {
      writeSoon();
    }
  }

  /**
   * Gives keys the values of an import, for the next start: from now on each write of the file
   * holds them, whatever the window wants for these keys. All other keys are written as before. The
   * file is written at once, with what else waits. A second call takes the place of the first: a
   * key that it does not name is the window's again.
   *
   * @param imported values as {@link #arrangement} gives them
   * @throws IllegalArgumentException if a key is not in {@link #ARRANGEMENT} or a value is not of
   *     its type; then nothing has changed. The message holds neither.
   */
  synchronized void keep(Map<PreferencePath, Object> imported) {
    Map<PreferencePath, Object> values = new LinkedHashMap<>();
    for (Carried key : CARRIED) {
      if (imported.containsKey(key.path())) {
        Object value = imported.get(key.path());
        if (!key.fits().test(value)) {
          throw new IllegalArgumentException("a value of the arrangement is of the wrong type");
        }
        values.put(key.path(), value instanceof List<?> list ? List.copyOf(list) : value);
      }
    }
    if (values.size() != imported.size()) {
      throw new IllegalArgumentException("not a key of the arrangement");
    }
    kept = values;
    if (thread.isShutdown()) {
      write();
    } else {
      thread.execute(this::write);
    }
  }

  private synchronized void saveSeen(String seen) {
    if (seen.equals(wantedSeen)) {
      return;
    }
    wantedSeen = seen;
    writeReminders();
  }

  private synchronized void saveWaiting(List<String> waiting) {
    if (!waiting.equals(wantedWaiting)) {
      wantedWaiting = waiting;
      writeReminders();
    }
  }

  private void writeReminders() {
    if (thread.isShutdown()) {
      // The session may end after this file, and has nothing to say after that.
      write();
    } else {
      writeSoon();
    }
  }

  private void writeSoon() {
    long change = ++changes;
    thread.schedule(
        () -> {
          synchronized (this) {
            if (change == changes) {
              write();
            }
          }
        },
        calm.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  /** Writes what is not written yet, before it returns. */
  @Override
  public synchronized void close() {
    thread.shutdown();
    write();
  }

  private synchronized void write() {
    if (Objects.equals(wanted, written)
        && Objects.equals(wantedSeen, writtenSeen)
        && Objects.equals(wantedWaiting, writtenWaiting)
        && kept.equals(writtenKept)) {
      return;
    }
    try {
      Optional<byte[]> before = file.read();
      String text = text(document(before));
      byte[] content = text.getBytes(StandardCharsets.UTF_8);
      if (before.isEmpty() || !Arrays.equals(content, before.get())) {
        file.write(content, before);
      }
      written = wanted;
      writtenSeen = wantedSeen;
      writtenWaiting = wantedWaiting;
      writtenKept = kept;
    } catch (IOException e) {
      LOG.warning("The state of the window was not written: {0}", LogValue.type(e));
    }
  }

  private String text(StateDocument before) {
    try {
      return changed(before).text();
    } catch (IllegalArgumentException e) {
      // A key has the place of a table.
      return changed(StateDocument.EMPTY).text();
    }
  }

  private StateDocument changed(StateDocument before) {
    StateDocument after = wanted == null ? before : with(before, wanted);
    for (Map.Entry<PreferencePath, Object> one : kept.entrySet()) {
      after = set(after, one.getKey(), one.getValue());
    }
    if (wantedSeen != null && (!wantedSeen.isEmpty() || after.value(SEEN).isPresent())) {
      after = set(after, SEEN, wantedSeen);
    }
    return wantedWaiting == null || wantedWaiting.isEmpty() && after.value(WAITING).isEmpty()
        ? after
        : set(after, WAITING, wantedWaiting);
  }

  private static StateDocument with(StateDocument before, WindowState state) {
    PaneLayout panes = state.panes();
    StateDocument after = set(before, WIDTH, state.width());
    after = set(after, HEIGHT, state.height());
    if (state.position().isPresent()) {
      after = set(after, X, state.position().get().x());
      after = set(after, Y, state.position().get().y());
    }
    after = set(after, FULL_SCREEN, state.fullScreen());
    if (state.strip().isPresent()) {
      StripFrame strip = state.strip().get();
      after = set(after, STRIP_X, strip.x());
      after = set(after, STRIP_Y, strip.y());
      after = set(after, STRIP_WIDTH, strip.width());
      after = set(after, STRIP_HEIGHT, strip.height());
    }
    after = set(after, SIDEBAR, panes.sidebarShown());
    after = set(after, SIDEBAR_WIDTH, panes.sidebarWidth());
    after = set(after, GROUPS, state.sidebarGroups().stream().sorted().toList());
    after = set(after, INSPECTOR, panes.inspectorShown());
    after = set(after, INSPECTOR_WIDTH, panes.inspectorWidth());
    if (state.columns().entries().isPresent()) {
      after = set(after, COLUMN_WIDTH, state.columns().entries().getAsDouble());
    }
    if (state.columns().dayList().isPresent()) {
      after = set(after, DAY_LIST_WIDTH, state.columns().dayList().getAsDouble());
    }
    CalendarSizes calendar = state.calendar();
    if (calendar.panel().isPresent()) {
      after = set(after, PANEL_HEIGHT, calendar.panel().getAsDouble());
    }
    after = withZoom(after, HOURS_ZOOM, calendar.hours());
    after = withZoom(after, LINES_ZOOM, calendar.lines());
    if (state.shown().isPresent()) {
      Shown shown = state.shown().get();
      after = set(after, VIEW, shown instanceof ShownView(String name) ? name : "");
      after = set(after, FILE, shown instanceof ShownFile(Path path) ? path.toString() : "");
      switch (shown) {
        case ShownCalendar(Period.Kind kind, LocalDate date, LocalDate seen) ->
            after = calendar(after, kind.word(), date, seen);
        case ShownNote(LocalDate date, LocalDate seen) -> after = calendar(after, NOTE, date, seen);
        case ShownView _, ShownFile _ -> after = set(after, CALENDAR, "");
      }
    }
    if (state.closedEntries() || after.value(CLOSED).isPresent()) {
      after = set(after, CLOSED, state.closedEntries());
    }
    if (state.textAge() || after.value(TEXT_AGE).isPresent()) {
      after = set(after, TEXT_AGE, state.textAge());
    }
    if (!state.systemEvents() || after.value(EVENTS).isPresent()) {
      after = set(after, EVENTS, state.systemEvents());
    }
    after = withOrder(after, NOTES_ORDER, state.sidebarOrders().notes());
    after = withOrder(after, FILES_ORDER, state.sidebarOrders().files());
    after = withTexts(after, TAGS, state.tags().tags());
    after = withTexts(after, WITHOUT_TAGS, state.tags().without());
    if (state.entriesColumn() || after.value(COLUMN).isPresent()) {
      after = set(after, COLUMN, state.entriesColumn());
    }
    if (state.tags().any() || after.value(TAGS_MATCH).isPresent()) {
      after = set(after, TAGS_MATCH, state.tags().any() ? ANY : "all");
    }
    after = withPlaces(after, CAPTURED, state.captured());
    after = withPlaces(after, REFILED, state.refiled());
    if (!state.journal().level().isEmpty()) {
      after = set(after, JOURNAL_LEVEL, state.journal().level());
    }
    if (state.journal().hours() || after.value(JOURNAL_HOURS).isPresent()) {
      after = set(after, JOURNAL_HOURS, state.journal().hours());
    }
    after = withTexts(after, JOURNAL_UNDER, state.journal().under().stream().sorted().toList());
    return withReceived(
        withTexts(after, JOURNAL_PARTS, state.journal().parts().stream().sorted().toList()),
        state.received());
  }

  private static StateDocument withReceived(StateDocument document, Received received) {
    StateDocument after = document;
    if (received.last().isPresent()) {
      after = set(after, EXCHANGE, received.last().get().text());
    }
    return received.unopened().isEmpty() && after.value(UNOPENED).isEmpty()
        ? after
        : set(after, UNOPENED, received.unopened().stream().map(Received.Range::text).toList());
  }

  private static StateDocument withPlaces(
      StateDocument document, PreferencePath path, List<CapturePlace> places) {
    return places.isEmpty() && document.value(path).isEmpty()
        ? document
        : set(document, path, places.stream().map(StateFile::text).toList());
  }

  private static StateDocument calendar(
      StateDocument document, String word, LocalDate date, LocalDate seen) {
    StateDocument after = set(document, CALENDAR, word);
    return set(set(after, DATE, date.toString()), CALENDAR_SEEN, seen.toString());
  }

  private static StateDocument withZoom(StateDocument document, PreferencePath path, double zoom) {
    return zoom == 1 && document.value(path).isEmpty() ? document : set(document, path, zoom);
  }

  private static StateDocument withTexts(
      StateDocument document, PreferencePath path, List<String> texts) {
    return texts.isEmpty() && document.value(path).isEmpty()
        ? document
        : set(document, path, texts);
  }

  private static StateDocument withOrder(
      StateDocument document, PreferencePath path, SidebarOrder order) {
    return order == SidebarOrder.TITLE && document.value(path).isEmpty()
        ? document
        : set(document, path, order.word());
  }

  private static StateDocument set(StateDocument document, PreferencePath path, Object value) {
    return document.value(path).filter(value::equals).isPresent()
        ? document
        : document.with(path, value);
  }
}
