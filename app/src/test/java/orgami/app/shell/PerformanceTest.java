package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.WorkspaceContent;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Measures;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;

/**
 * The three measures of plan/ARCHITECTURE.md §8 in the window, on the generated workspace that
 * {@code ./og package measure} opens as well: 200 files of 1,000 lines. What is asserted is how
 * much work is done, which no other program on the machine changes; the durations are in {@code
 * app/build/measures}.
 */
@ExtendWith(HeadlessFx.class)
class PerformanceTest {
  private static final int FILES = 200;
  private static final int LINES = 1_000;
  private static final int RUNS = 5;

  @TempDir private Path directory;
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.withDemo();
    // No identifier for what is changed, which would be a second change of the file.
    files.preferences(
        files
                .read(files.preferencesFile())
                .replaceFirst("\nensure = \"file\"", "\nensure = \"created\"")
            + EntryWindow.ALL);
    try (Stream<Path> all = Files.list(Path.of(System.getProperty("orgami.bench.workspace")))) {
      Files.delete(files.demo());
      for (Path file : all.toList()) {
        files.write("agenda/" + file.getFileName(), Files.readString(file));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @AfterEach
  void close() {
    files.close();
  }

  private static double millisSince(long start) {
    return (System.nanoTime() - start) / 1e6;
  }

  private static WorkspaceContent content(Session session) {
    return fx(() -> session.stateProperty().get()).content();
  }

  // --- Loading -------------------------------------------------------------------

  /** Every file is parsed once, and its entries are in sight with the first state that is ready. */
  @Test
  void aWorkspaceIsReadOnce() {
    List<Double> times = new ArrayList<>();
    int entries = 0;
    for (int run = 0; run < RUNS; run++) {
      Session session = files.session(Optional.empty());
      List<SessionState> ready = new ArrayList<>();
      double[] first = new double[1];
      long start = System.nanoTime();
      HeadlessFx.run(() ->
          session
              .stateProperty()
              .addListener((_, _, state) -> {
                if (state.phase() instanceof Ready) {
                  first[0] = ready.isEmpty() ? millisSince(start) : first[0];
                  ready.add(state);
                }
              }));
      session.start();
      TestWorkspace.await(session, state -> state.phase() instanceof Ready);
      times.add(first[0]);
      WorkspaceContent content = fx(() -> ready.getFirst()).content();
      assertEquals(FILES, content.files().size());
      assertEquals(FILES, content.reread().size());
      assertEquals(
          FILES * LINES,
          content.listedFiles().stream()
              .mapToInt(file -> file.file().document().source().lineCount())
              .sum());
      entries = content.entryCount();
      // Looking again finds the same files, and makes nothing of them.
      Path one = content.files().firstKey();
      assertSame(content, files.refresh(session, one).content());
    }
    Measures measures = new Measures("workspace-load");
    measures.add("files", FILES + " of " + LINES + " lines, " + entries + " entries");
    measures.add("files parsed", FILES);
    measures.addMillis("from the start of the session to the entries, each run", times);
    measures.write();
  }

  // --- Scrolling -----------------------------------------------------------------

  /** The nodes are those that fit in the list, wherever it is. */
  @Test
  void aListScrollsWithTheNodesInSight() {
    EntryWindow at = EntryWindow.opened(files, Messages.load(Messages.Language.ENGLISH));
    int rows = at.rows().size();
    assertEquals(content(at.session).entryCount(), rows);
    ScrollBar bar = fx(() -> (ScrollBar) at.list().lookup(".scroll-bar"));
    Pane viewport = fx(() -> (Pane) at.list().lookup(".list-viewport"));
    double row =
        fx(() ->
            viewport.getChildren().stream()
                .filter(node -> node.isVisible() && isRow(node))
                .findFirst()
                .orElseThrow()
                .getLayoutBounds()
                .getHeight());
    int limit = (int) Math.ceil(fx(viewport::getHeight) / row) + 1;
    int[] most = new int[1];
    Runnable count =
        () ->
            most[0] =
                Math.max(
                    most[0],
                    (int) viewport.getChildren().stream().filter(node -> isRow(node)).count());

    PulseRecorder.Work wheel =
        PulseRecorder.record(
            at.scene,
            60,
            300,
            _ -> {
              bar.setValue(bar.getValue() + 47);
              count.run();
            });
    PulseRecorder.Work jumps =
        PulseRecorder.record(
            at.scene,
            30,
            300,
            pulse -> {
              bar.setValue(bar.getMax() * ((pulse * 37) % 331) / 331);
              count.run();
            });
    HeadlessFx.run(count);

    Measures measures = new Measures("list-scrolling");
    measures.add("rows", rows);
    measures.add("row nodes at most", most[0] + ", limit " + limit);
    measures.add("47 px per pulse", wheel);
    measures.add("whole viewport per pulse", jumps);
    measures.write();
    assertTrue(0 < most[0] && most[0] <= limit, most[0] + " row nodes, limit " + limit);
  }

  private static boolean isRow(Node node) {
    return node.getClass().getSimpleName().equals("EntryRowNode");
  }

  // --- Changing --------------------------------------------------------------------

  /**
   * From the command to the row: one file is written and parsed, once, the others are those of the
   * state before, and the list is made once.
   */
  @Test
  void aChangeReadsItsOwnFileOnly() {
    EntryWindow at = EntryWindow.opened(files, Messages.load(Messages.Language.ENGLISH));
    EntryInfo entry = Sample.entries(at.session).filter(Sample::isOpen).findFirst().orElseThrow();
    Path file = Sample.path(entry);
    Sample.select(at, entry);
    HeadlessFx.awaitLayout(at.scene);

    List<Double> states = new ArrayList<>();
    List<Double> lists = new ArrayList<>();
    for (int run = 0; run < RUNS; run++) {
      Map<Path, FileOutline> before = outlines(at.session);
      Map<Path, String> disk = texts();
      List<WorkspaceContent> published = new ArrayList<>();
      List<Double> stateTimes = new ArrayList<>();
      List<Double> listTimes = new ArrayList<>();
      long[] start = new long[1];
      ChangeListener<SessionState> onState =
          (_, old, now) -> {
            if (old.content() != now.content()) {
              published.add(now.content());
              stateTimes.add(millisSince(start[0]));
            }
          };
      ChangeListener<AgendaList> onList = (_, _, _) -> listTimes.add(millisSince(start[0]));
      // A change, then its undo, and so on.
      CommandId command = run % 2 == 0 ? CommandId.MARK_DONE : CommandId.UNDO;
      HeadlessFx.waitUntil("enabled", () -> !at.window.commands().get(command).disabled().get());
      HeadlessFx.run(() -> {
        at.session.stateProperty().addListener(onState);
        at.list().listProperty().addListener(onList);
        start[0] = System.nanoTime();
        at.window.commands().get(command).run();
      });
      HeadlessFx.waitUntil(
          "list",
          () ->
              !published.isEmpty()
                  && !listTimes.isEmpty()
                  && listTimes.getLast() > stateTimes.getLast());
      HeadlessFx.awaitLayout(at.scene);
      HeadlessFx.run(() -> {
        at.session.stateProperty().removeListener(onState);
        at.list().listProperty().removeListener(onList);
      });

      assertEquals(1, published.size(), "states with other files");
      assertEquals(1, listTimes.size(), "lists");
      assertEquals(Set.of(file), published.getFirst().reread());
      Map<Path, FileOutline> after = outlines(at.session);
      assertEquals(before.keySet(), after.keySet());
      after.forEach((path, outline) -> {
        if (path.equals(file)) {
          assertNotSame(before.get(path), outline);
        } else {
          assertSame(before.get(path), outline, "a file that did not change");
        }
      });
      assertEquals(
          Set.of(file),
          texts().entrySet().stream()
              .filter(one -> !one.getValue().equals(disk.get(one.getKey())))
              .map(Map.Entry::getKey)
              .collect(Collectors.toSet()));
      states.add(stateTimes.getFirst());
      lists.add(listTimes.getFirst());
    }

    Measures measures = new Measures("edit-round-trip");
    measures.add("files", FILES + " of " + LINES + " lines");
    measures.add("files written, files parsed, lists made for a change", "1, 1, 1");
    measures.addMillis("from the command to the state with the written file, each run", states);
    measures.addMillis("from the command to the new list, each run", lists);
    measures.write();
  }

  private static Map<Path, FileOutline> outlines(Session session) {
    return content(session).listedFiles().stream()
        .collect(Collectors.toMap(file -> file.file().path(), Function.identity()));
  }

  private Map<Path, String> texts() {
    try (Stream<Path> all = Files.list(files.demo().getParent())) {
      return all.filter(file -> file.toString().endsWith(".org"))
          .collect(Collectors.toMap(Function.identity(), files::read));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
