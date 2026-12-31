package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.PaletteItem;
import orgami.app.controls.ClockIndicator;
import orgami.app.controls.RequirementsSheet;
import orgami.app.controls.SyncIndicator;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.ListItem;
import orgami.app.session.SyncRecord;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.RecordingReminders;
import orgami.app.testing.SampleWords;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.ClockOut;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetStateWithProperties;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TodoPreferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;

/**
 * The demonstration of plan/M7.md from its first step to its last, on both samples. What the
 * scenario names is taken from the preferences of the sample: nothing here depends on one of them.
 */
@ExtendWith(HeadlessFx.class)
class PresenceScenarioTest {
  /**
   * The dates by which the scenario finds its entries.
   *
   * @param start when it begins
   * @param task the day of an open entry that is given the state that wants values
   * @param reminded the start of an entry with a reminder
   * @param due when that reminder is due
   */
  private record Dates(
      LocalDateTime start, LocalDate task, LocalDateTime reminded, LocalDateTime due) {
    static Dates of(Sample sample) {
      return switch (sample) {
        case FIRST ->
            new Dates(
                LocalDateTime.of(2027, 1, 11, 10, 0),
                LocalDate.of(2026, 12, 4),
                LocalDateTime.of(2027, 1, 12, 14, 0),
                LocalDateTime.of(2027, 1, 11, 14, 0));
        case SECOND ->
            new Dates(
                LocalDateTime.of(2024, 2, 17, 7, 0),
                LocalDate.of(2024, 2, 22),
                LocalDateTime.of(2024, 2, 17, 9, 0),
                LocalDateTime.of(2024, 2, 17, 8, 15));
      };
    }
  }

  private static final String SHARED = "#+title: Shared\n";
  private static final String SHARED_THERE = SHARED + "* Beans of the other clone\n";

  @TempDir private Path directory;
  private final RecordingReminders outside = new RecordingReminders();
  private SettableClock clock;
  private TestWorkspace files;
  private TestRepositories repositories;
  private EntryWindow at;

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support -------------------------------------------------------------------

  private void open(Sample sample, Dates dates) {
    clock = new SettableClock(dates.start().toString(), ZoneOffset.UTC);
    files = new TestWorkspace(directory);
    files.clock = clock;
    files.today = dates.start().toLocalDate();
    files.lastSeen = outside;
    repositories = new TestRepositories(directory, files.root(), SHARED);
    files.git =
        new GitSync(
            repositories.starter(),
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
    sample.copyTo(files);
    // The one thing that the first sample has not: its calendar is not exported.
    files.preferences(
        files
            .read(files.preferencesFile())
            .replaceFirst("\\[ical]\nenabled = false", "[ical]\nenabled = true")
            // The scenario is about the command; what runs by itself has tests of its own.
            .replace("[git]\n", "[git]\ncommit = \"manual\"\nsync = \"manual\"\n"));
    repositories.git(files.root(), "add", ".");
    repositories.git(files.root(), "commit", "--quiet", "-m", "sample");
    repositories.git(files.root(), "push", "--quiet");
    repositories.git(repositories.there, "pull", "--quiet");
    at = EntryWindow.opened(files, Messages.load(Messages.Language.ENGLISH));
    HeadlessFx.run(() -> at.session.remindersProperty().subscribe(outside::accept));
  }

  private Preferences preferences() {
    return fx(() -> at.session.stateProperty().get()).preferences();
  }

  private <T extends Node> T node(Class<T> type) {
    return fx(() ->
        EntryWindow.all(at.scene.getRoot())
            .filter(type::isInstance)
            .map(type::cast)
            .findFirst()
            .orElseThrow());
  }

  private String label(String styleClass) {
    return fx(() -> ((Labeled) at.scene.lookup(styleClass)).getText());
  }

  private Map<Path, String> orgFiles() {
    try (Stream<Path> all = Files.walk(files.root())) {
      Map<Path, String> texts = new TreeMap<>();
      all.filter(Files::isRegularFile)
          .filter(file -> file.toString().contains(".org"))
          .forEach(file -> texts.put(file, files.read(file)));
      return texts;
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private void awaitFile(Path file, String expected) {
    HeadlessFx.waitUntil("file", () -> files.read(file).equals(expected));
    awaitRead(file);
  }

  /** Waits until the window has a file as it is on disk. */
  private void awaitRead(Path file) {
    String text = files.read(file);
    HeadlessFx.waitUntil(
        "state",
        () ->
            at.session.stateProperty().get().content().outline(file).stream()
                .anyMatch(one -> one.file().document().text().equals(text)));
    HeadlessFx.awaitLayout(at.scene);
  }

  private SyncResult synchronise() {
    int before = fx(() -> at.session.syncProperty().get().records().size());
    at.run(CommandId.SYNC);
    HeadlessFx.waitUntil("end", () -> at.session.syncProperty().get().records().size() > before);
    HeadlessFx.awaitLayout(at.scene);
    SyncRecord record = fx(() -> at.session.syncProperty().get().records().getFirst());
    return assertInstanceOf(SyncRecord.Ran.class, record.end()).result();
  }

  // --- What the preferences say -----------------------------------------------------

  private record Sum(ViewPreferences view, int block, String property, String state) {}

  /** The view that adds up, by category, a property that some state requires. */
  private Sum sum() {
    for (ViewPreferences view : preferences().views()) {
      for (int i = 0; i < view.blocks().size(); i++) {
        ViewPreferences.Block block = view.blocks().get(i);
        if (block.sum().isPresent() && block.groupBy() == ViewPreferences.NamedGroup.CATEGORY) {
          String property = block.sum().get();
          for (var keyword : preferences().todo().keywords().entrySet()) {
            if (keyword.getValue().requires().contains(property)) {
              return new Sum(view, i, property, keyword.getKey());
            }
          }
        }
      }
    }
    throw new AssertionError("no such view");
  }

  private TypedProperty property(String key) {
    return preferences().properties().stream()
        .filter(one -> one.key().equals(key))
        .findFirst()
        .orElseThrow();
  }

  /** Reads a number, or a duration as its minutes. */
  private static BigDecimal number(String text) {
    String[] parts = text.split(":");
    return parts.length == 2
        ? new BigDecimal(parts[0]).multiply(BigDecimal.valueOf(60)).add(new BigDecimal(parts[1]))
        : new BigDecimal(text.replace(",", ""));
  }

  /** What the list shows for a category. */
  private BigDecimal shown(Sum sum, String category) {
    return fx(() ->
        at.list().listProperty().get().items().stream()
            .filter(ListItem.GroupTitle.class::isInstance)
            .map(ListItem.GroupTitle.class::cast)
            .filter(group -> group.block() == sum.block() && group.name().equals(category))
            .findFirst()
            .flatMap(ListItem.GroupTitle::total)
            .map(PresenceScenarioTest::number)
            .orElse(BigDecimal.ZERO));
  }

  private BigDecimal added(Sum sum, String category) {
    return Sample.entries(at.session)
        .filter(entry -> entry.keyword().equals(Optional.of(sum.state())))
        .filter(entry -> entry.category().equals(category))
        .flatMap(entry -> entry.property(sum.property()).stream())
        .map(value -> number(value.text()))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  // --- The scenario ------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theDemonstrationOfReportsTimeAndSharing(Sample sample) throws IOException {
    Dates dates = Dates.of(sample);
    open(sample, dates);
    final Map<Path, String> disk = orgFiles();
    final Preferences own = preferences();
    final Sum sum = sum();
    EntryInfo entry =
        Sample.only(
            at.session, one -> Sample.has(one, "SCHEDULED", dates.task()) && Sample.isOpen(one));
    final Path file = Sample.path(entry);
    final int index = Sample.index(entry);
    final String category = entry.category();

    // The report, before.
    Sample.openView(at, sum.view().name());
    BigDecimal before = shown(sum, category);
    assertEquals(0, before.compareTo(added(sum, category)));

    // The state asks for its values, and is written with them.
    Sample.openView(at, "All");
    Sample.select(at, entry);
    at.choose("State", sum.state());
    HeadlessFx.waitUntil(
        "sheet", () -> at.sheet().filter(RequirementsSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(at.scene);
    List<String> required = own.todo().keyword(sum.state()).requires();
    List<SetProperty> values = new ArrayList<>();
    for (String key : required) {
      TypedProperty property = property(key);
      String value =
          switch (property.type()) {
            case DECIMAL -> "1.25";
            case DURATION -> "1:15";
            case ENUM -> property.values().getFirst();
            default -> "Two words";
          };
      if (property.type() == TypedProperty.Type.ENUM) {
        at.choose(property.label(), value);
      } else {
        at.write(property.label(), value);
      }
      values.add(new SetProperty(PropertyHolder.ENTRY, key, value));
    }
    assertEquals(disk, orgFiles());
    at.press(at.button("Change State"));
    String done =
        after(new SetStateWithProperties(values, state(sum.state())), file, disk.get(file), index);
    awaitFile(file, done);

    // The time spent on it.
    clock.set(dates.start().plusMinutes(10).toString());
    Sample.select(at, again(file, index));
    at.run(CommandId.CLOCK_IN);
    String running = after(new ClockIn(new ClockIn.Answer.Unasked()), file, done, index);
    awaitFile(file, running);
    HeadlessFx.waitUntil("indicator", () -> node(ClockIndicator.class).isVisible());
    clock.set(dates.start().plusMinutes(55).toString());
    at.run(CommandId.CLOCK_OUT);
    String clocked = after(new ClockOut(new NoteInput.Unasked()), file, running, index);
    awaitFile(file, clocked);
    HeadlessFx.waitUntil("no indicator", () -> !node(ClockIndicator.class).isVisible());

    // The report, after: what was filled in has been added.
    Sample.openView(at, sum.view().name());
    String more = property(sum.property()).type() == TypedProperty.Type.DURATION ? "1:15" : "1.25";
    HeadlessFx.waitUntil(
        "total", () -> shown(sum, category).compareTo(before.add(number(more))) == 0);

    // Both clones have the work of each other.
    Path shared = files.root().resolve("a.org");
    repositories.pushFromThere("a.org", SHARED_THERE);
    assertTrue(synchronise().failure().isEmpty());
    assertTrue(node(SyncIndicator.class).text().startsWith("Synchronised · "));
    awaitFile(shared, SHARED_THERE);
    String name = WrittenPath.of(files.root().relativize(file));
    assertTrue((repositories.pushed(name) + "\n").equals(clocked), "pushed");
    // The merge of both follows the commit that was made here.
    List<String> committed =
        repositories
            .git(repositories.remote, "show", "--pretty=format:", "--name-only", "main^1")
            .lines()
            .toList();
    assertTrue(committed.contains(name));

    // Both sides change the same line.
    repositories.git(repositories.there, "pull", "--quiet");
    String line = clocked.lines().toList().get(again(file, index).line());
    repositories.pushFromThere(name, clocked.replace(line + "\n", line + " x\n"));
    String open = sequence(own, sum.state()).active().getFirst();
    Sample.openView(at, "All");
    Sample.select(at, again(file, index));
    at.choose("State", open);
    String reopened = after(state(open), file, clocked, index);
    awaitFile(file, reopened);
    repositories.git(files.root(), "commit", "--quiet", "-a", "-m", "by hand");
    SyncResult conflict = synchronise();
    assertEquals(SyncFailure.NEEDS_CHOICE, conflict.failure().orElseThrow().reason());
    assertEquals(1, conflict.conflictedFiles().size());
    assertTrue(conflict.conflictedFiles().contains(file));
    assertTrue(
        node(SyncIndicator.class)
            .text()
            .startsWith("Not synchronised: both sides changed the same notes"));
    assertTrue(
        fx(() ->
            at.window.banners().banners().stream()
                .anyMatch(banner ->
                    banner.tone() == Banner.Tone.REFUSAL
                        && banner.text().contains("Your files are as they were"))));
    // Nothing was touched.
    awaitFile(file, reopened);

    // The calendar, for other programs.
    Path calendar = files.home().resolve(own.ical().output().replaceFirst("^~/", ""));
    Files.createDirectories(calendar.getParent());
    at.run(CommandId.EXPORT_CALENDAR);
    HeadlessFx.waitUntil("exported", () -> !label(".calendar-status").isEmpty());
    String events = files.read(calendar);
    int count = events.split("BEGIN:VEVENT", -1).length - 1;
    assertTrue(count > 1);
    assertEquals(
        "Calendar exported: " + count + " events in " + calendar.getFileName(),
        label(".calendar-status"));
    String stamp = dates.reminded().toString().replaceAll("[-:]", "") + "00";
    assertTrue(events.contains("DTSTART") && events.contains(stamp), "the event of a date");

    // A reminder, when its time has come and not before.
    EntryInfo reminded =
        Sample.only(
            at.session,
            one ->
                Sample.has(one, "SCHEDULED", dates.reminded().toLocalDate())
                    && Sample.ownText(one).contains(" " + dates.reminded().toLocalTime() + "-"));
    String told = "due " + reminded.title();
    assertFalse(outside.calls().contains(told));
    clock.set(dates.due().toString());
    at.session.refresh();
    HeadlessFx.waitUntil("reminder", () -> outside.open() > 0);
    assertTrue(outside.calls().contains(told), "the reminder of the entry");
    HeadlessFx.waitUntil(
        "banner",
        () ->
            at.window.banners().banners().stream()
                .anyMatch(banner -> banner.tone() == Banner.Tone.REMINDER));

    // Nothing else was written.
    Map<Path, String> expected = new TreeMap<>(disk);
    expected.put(file, reopened);
    expected.put(shared, SHARED_THERE);
    assertTrue(expected.equals(orgFiles()), "the files at the end");

    nothingOfTheUserIsLeftWithoutTheirPreferences(own);
    assertTrue(expected.equals(orgFiles()), "the files after the change of the preferences");
  }

  private static SetState state(String word) {
    return new SetState(Optional.of(word), new NoteInput.Unasked(), Repetition.CONTINUE);
  }

  private static TodoPreferences.Sequence sequence(Preferences preferences, String word) {
    return preferences.todo().sequences().stream()
        .filter(one -> one.done().contains(word))
        .findFirst()
        .orElseThrow();
  }

  private String after(Operation operation, Path file, String text, int entry) {
    return Sample.after(operation, preferences(), file, text, entry, LocalDateTime.now(clock));
  }

  /** The entry as the window has it now. */
  private EntryInfo again(Path file, int index) {
    return Sample.entries(at.session)
        .filter(entry -> Sample.path(entry).equals(file))
        .skip(index)
        .findFirst()
        .orElseThrow();
  }

  private void nothingOfTheUserIsLeftWithoutTheirPreferences(Preferences own) throws IOException {
    // Not what orgami says itself, which has common words; that its own texts have no other word of
    // the samples is for GeneralityTest.
    Set<String> words = SampleWords.ofPreferences(own);
    words.removeAll(SampleWords.ofPreferences(Preferences.DEFAULTS));
    words.removeAll(
        SampleWords.in(
            Files.readString(
                Path.of(
                    "src", "main", "resources", "orgami", "app", "i18n", "messages_en.properties")),
            words));
    assertTrue(SampleWords.in(String.join("\n", offered()), words).size() > 5);

    // First on the same files, which have tags of their own to show.
    Set<String> tags = new TreeSet<>();
    Sample.entries(at.session).map(EntryInfo::tags).forEach(tags::addAll);
    String folder = "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n";
    files.preferences(folder);
    at.session.refresh();
    awaitNone(this::offered, words, tags);
    assertEquals(TodoPreferences.DEFAULTS, preferences().todo());

    // Then on a file of somebody else, everything that there is to read.
    Path other =
        files.write(
            directory.resolve("other/b.org"),
            ("* TODO Walk\nDEADLINE: <" + files.today + ">\n").getBytes(StandardCharsets.UTF_8));
    files.preferences(
        folder.replace(
            TestWorkspace.quoted(files.root()), TestWorkspace.quoted(other.getParent())));
    at.session.refresh();
    awaitRead(other);
    Sample.openView(at, "Today");
    HeadlessFx.waitUntil("list", () -> at.rows().size() == 1);
    at.select("Walk");
    assertEquals(List.of("TODO", "DONE", "No state"), at.choices("State"));
    awaitNone(this::everyText, words, Set.of());
    at.run(CommandId.CAPTURE);
    HeadlessFx.waitUntil("sheet", () -> at.window.sheets().openProperty().get());
    awaitNone(this::everyText, words, Set.of());
    HeadlessFx.type(KeyCode.ESCAPE);
  }

  /** Waits until no word is in some texts, but for those that may be. */
  private void awaitNone(Supplier<List<String>> texts, Set<String> words, Set<String> allowed) {
    HeadlessFx.waitUntil(
        "no word of the preferences is left",
        () -> {
          Set<String> found = SampleWords.in(String.join("\n", texts.get()), words);
          found.removeAll(allowed);
          return found.isEmpty();
        });
  }

  private List<String> offered() {
    return fx(() -> {
      List<String> all = new ArrayList<>();
      at.workbench.sidebar().rows().forEach(row -> all.add(row.label()));
      at.window.paletteItems().stream().map(PaletteItem::title).forEach(all::add);
      ((MenuBar) at.scene.lookup(".menu-bar"))
          .getMenus().stream()
              .flatMap(menu -> menu.getItems().stream())
              .map(MenuItem::getText)
              .filter(text -> text != null)
              .forEach(all::add);
      return all;
    });
  }

  private List<String> everyText() {
    return fx(() -> {
      List<String> all = new ArrayList<>(offered());
      EntryWindow.all(at.scene.getRoot())
          .filter(EntryWindow::isInSight)
          .forEach(node -> {
            if (node instanceof Labeled labeled && labeled.getText() != null) {
              all.add(labeled.getText());
            } else if (node instanceof TextInputControl input) {
              all.add(input.getText() + "\n" + input.getPromptText());
            }
            if (node.getAccessibleText() != null) {
              all.add(node.getAccessibleText());
            }
          });
      return all;
    });
  }
}
