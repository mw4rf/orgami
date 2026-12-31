package orgami.app.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.stream.Stream;
import orgami.app.note.Passage;
import orgami.app.session.CalendarOutcome;
import orgami.app.session.Session;
import orgami.app.write.Change;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.store.BackupComparison;
import orgami.store.BackupList;
import orgami.store.Log;
import orgami.store.LogFile;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;

/**
 * A session in which all that is worth a line in the log happens, on a workspace whose words are
 * looked for afterwards: changes, an undo, refusals, of backups too, a conflict, a defect, a change
 * of another program, a synchronisation without git and an export that has no place to go. The log
 * goes to a file as in the application; what the console gets is kept too, at every level.
 */
public final class EventfulSession implements AutoCloseable {
  /** Of the marked workspace: in every name, title, tag, value and line of it. */
  public static final String MARKER = "zqx";

  private static final Path SECOND_SAMPLE = Path.of("..", "fixtures", "second-sample");

  private final TestWorkspace files;
  private final AtomicReference<WritePolicy> policy = new AtomicReference<>(WritePolicy.ALWAYS);
  private final List<String> console = new CopyOnWriteArrayList<>();
  private final Logger logger = Logger.getLogger("orgami");
  private final Level level = logger.getLevel();
  private final Handler handler =
      new Handler() {
        @Override
        public void publish(LogRecord entry) {
          console.add(new SimpleFormatter().format(entry));
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
      };
  private final LogFile log;
  private Session session;

  public EventfulSession(TestWorkspace files) {
    this.files = files;
    files.policy = _ -> (file, real) -> policy.get().mayWrite(file, real);
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
    logger.setLevel(Level.ALL);
    logger.addHandler(handler);
  }

  @Override
  public void close() {
    Log.sendTo(Optional.empty());
    log.close();
    logger.removeHandler(handler);
    logger.setLevel(level);
  }

  /** Writes a workspace in which every name of the user has {@link #MARKER}. */
  public EventfulSession withMarkedWorkspace() {
    files.write(
        "zqxfolder/zqxfile.org",
        """
        #+title: zqx file
        #+category: zqxcategory
        #+filetags: :zqxfiletag:
        zqx before the first entry
        * ZQXTODO [#A] zqx first                                          :zqxtag:
        SCHEDULED: <2026-12-02 Wed>
        :PROPERTIES:
        :Zqxproperty: zqx value
        :END:
        zqx body
        * ZQXTODO zqx second                                       :zqxunknown:
        DEADLINE: <2026-12-03 Thu>
        :LOGBOOK:
        zqx unclosed drawer
        * zqx third
        """);
    files.write("zqxfolder/zqxother.org", "* zqx elsewhere\nzqx body\n");
    files.preferences(
        """
        [workspace]
        roots = ["%s"]
        [[workspace.area]]
        name = "zqx area"
        paths = ["zqxfolder/**"]
        [[todo.sequence]]
        active = ["ZQXTODO"]
        done = ["ZQXDONE"]
        [todo]
        repeat_to_state = "ZQXTODO"
        [log]
        clock_into_drawer = "ZQXDRAWER"
        [tags]
        persistent = ["zqxtag"]
        [[property]]
        key = "Zqxproperty"
        label = "zqx label"
        type = "enum"
        values = ["zqx value", "zqx other"]
        [[view]]
        name = "zqx view"
          [[view.block]]
          title = "zqx block"
          query = "tag:zqxtag"
        [[reminder]]
        query = "tag:zqxabsent"
        before = ["1d"]
        [lists]
        default_sort = ["Zqxproperty"]
        [menu_bar]
        view = "zqx view"
        [calendar]
        plan_query = "tag:zqxtag"
        hidden_calendars = ["zqx calendar"]
        [ui.fonts]
        interface = "zqx interface"
        monospace = "zqx monospace"
        editor = "zqx editor"
        editor_scale = 1.15
        editor_line_spacing = 0.5
        [dates]
        past_days_counted = 9
        [clock]
        rounding_minutes = 5
        in_state = "ZQXTODO"
        out_state = "ZQXTODO"
        [refile]
        recent_count = 4
        [search]
        group_by = "property:Zqxproperty"
        [capture]
        default_template = "zqx template"
        default_keyword = "ZQXTODO"
        default_tags = ["zqxtag"]
        [[capture.template]]
        name = "zqx template"
        target = { file = "zqxfolder/zqxother.org", outline = ["zqx elsewhere"] }
        [git]
        enabled = true
        commit = "manual"
        sync = "manual"
        repository = "%s"
        commit_message = "zqx message"
        [ical]
        enabled = true
        output = "%s/zqxcalendar/zqx.ics"
        scheduled_prefix = "zqx to do: "
        deadline_prefix = "zqx due: "
        """
            .formatted(
                TestWorkspace.escaped(files.root()),
                TestWorkspace.escaped(files.root()),
                TestWorkspace.escaped(files.home())));
    return this;
  }

  /** Copies the second sample, with its preferences as they are. */
  public EventfulSession withSecondSample() {
    try (Stream<Path> tree = Files.walk(SECOND_SAMPLE.resolve("workspace"))) {
      for (Path file : tree.filter(Files::isRegularFile).toList()) {
        Path name = SECOND_SAMPLE.resolve("workspace").relativize(file);
        files.write(files.home().resolve("toolshed").resolve(name), Files.readAllBytes(file));
      }
      files.write(
          files.preferencesFile(), Files.readAllBytes(SECOND_SAMPLE.resolve("preferences.toml")));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return this;
  }

  public Session session() {
    return session;
  }

  /**
   * Opens the workspace and has everything happen to an entry.
   *
   * @param title that of an entry with a keyword, which does not repeat
   * @param done a keyword for it
   */
  public void run(String title, String done) {
    session = files.open();
    SelectedEntry entry = entry(title);
    expect(true, submit(Change.title(entry, title + " again")));
    expect(true, submit(Change.title(entry(title + " again"), title)));
    expect(true, submit(Change.tags(entry(title), List.of("zqxnew"))));
    expect(true, submit(Change.property(entry(title), "Zqxkey", "zqx value")));

    // Another program changes the entry, and the session has not seen it yet.
    SelectedEntry old = entry(title);
    Path file = old.path();
    String before = files.read(file);
    WriteRequest backup = lastBackup(file);
    files.edit(file, title, title + " zqxoutside");
    expect(false, submit(Change.title(old, "zqx never")));
    expect(false, ask(answer -> session.writer().restore(file, backup, answer)));
    TestWorkspace.await(session, state -> has(title + " zqxoutside"));
    files.write(file, before.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    session.refresh();
    TestWorkspace.await(session, state -> has(title));

    policy.set((_, _) ->
        new WritePolicy.Answer.Refuse(new WritePolicy.Reason("test.held", "held by zqxperson")));
    expect(false, submit(Change.title(entry(title), "zqx never")));
    WriteRequest held = lastBackup(file);
    expect(false, ask(answer -> session.writer().restore(file, held, answer)));
    // As the note editor does.
    Passage passage = Passage.section(entry(title));
    expect(
        false,
        ask(answer ->
            session
                .writer()
                .save(
                    passage.path(),
                    requests -> passage.request(requests, passage.text() + "zqx typed\n"),
                    answer)));
    policy.set((_, _) ->
        new WritePolicy.Answer.Warn(new WritePolicy.Reason("test.open", "opened by zqxperson")));
    expect(true, submit(Change.property(entry(title), "Zqxkey", "zqx other")));
    policy.set((written, _) -> {
      files.write(written, (files.read(written) + "* zqx conflict\n").getBytes());
      return new WritePolicy.Answer.Allow();
    });
    expect(false, submit(Change.title(entry(title), "zqx never")));
    policy.set(WritePolicy.ALWAYS);

    expect(
        false,
        submit(
            new Change(
                entry(title),
                _ -> {
                  throw new IllegalStateException("zqx " + title);
                })));
    expect(true, submit(Change.state(entry(title), Optional.of(done))));
    HeadlessFx.waitUntil("undo", () -> session.writer().undoableProperty().get().isPresent());
    session.writer().undo();
    HeadlessFx.waitUntil("undone", () -> session.writer().redoableProperty().get().isPresent());

    session.synchronise();
    HeadlessFx.waitUntil("sync", () -> !session.syncProperty().get().records().isEmpty());
    CalendarOutcome exported = ask(session::exportCalendar);
    if (exported instanceof CalendarOutcome.Exported) {
      throw new AssertionError("the export has found a place");
    }
  }

  /** Every line that the application has logged so far, in its file and on the console. */
  public String logged() {
    log.tail(1).join();
    try (Stream<Path> logs = Files.list(files.data().resolve("logs"))) {
      StringBuilder all = new StringBuilder(file());
      for (Path file : logs.toList()) {
        all.append(Files.readString(file));
      }
      return all.append(String.join("", console)).toString();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The last lines of the file. */
  public String file() {
    return String.join("\n", log.tail(1_000).join()) + "\n";
  }

  public LogFile log() {
    return log;
  }

  private static void expect(boolean good, Outcome outcome) {
    if (outcome.goesOn() != good) {
      throw new AssertionError("another outcome than expected");
    }
  }

  /** The request that restores the last backup of a file as it is now. */
  private WriteRequest lastBackup(Path file) {
    BackupList.Found found =
        (BackupList.Found)
            EventfulSession.<BackupList>ask(
                answer -> session.writer().backups(file, answer, blocked()));
    BackupComparison comparison =
        EventfulSession.<BackupComparison>ask(answer ->
            session.writer().compare(file, found.backups().getFirst(), answer, blocked()));
    return comparison.restore().orElseThrow();
  }

  private static Consumer<Outcome.Obstacle> blocked() {
    return why -> {
      throw new AssertionError(why);
    };
  }

  private Outcome submit(Change change) {
    return ask(done -> session.writer().submit(change, done));
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  /** To be asked on the JavaFX Application Thread. */
  private boolean has(String title) {
    return entries().anyMatch(entry -> entry.title().equals(title));
  }

  private Stream<EntryInfo> entries() {
    return session.stateProperty().get().content().listedFiles().stream()
        .flatMap(outline -> outline.entries().stream());
  }

  private SelectedEntry entry(String title) {
    TestWorkspace.await(session, _ -> has(title));
    return HeadlessFx.call(() ->
        entries()
            .filter(entry -> entry.title().equals(title))
            .map(SelectedEntry::new)
            .findFirst()
            .orElseThrow());
  }
}
