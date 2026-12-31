package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.History;
import orgami.engine.git.Repository;
import orgami.engine.history.EntryEvent.What;
import orgami.engine.history.EntryHistory.End;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.Repositories;
import orgami.orgcore.text.SourceText;

/** Follows entries through temporary repositories with the real git. */
class EntryHistoryTest {
  private static final long START = History.START;
  private static final SettingsReader SETTINGS = new SettingsReader(Preferences.DEFAULTS);
  private static final String DRAWER = ":PROPERTIES:\n:ID: seed-1\n:END:\n";
  private static final String OTHER = "* Weather\nIt rained on the roof all day.\n";

  @TempDir private Path directory;
  private Repositories repositories;
  private Path here;
  private final List<Repository> opened = new ArrayList<>();
  private final List<Process> processes = new CopyOnWriteArrayList<>();

  @BeforeEach
  void makeRepositories() throws IOException {
    repositories = new Repositories(directory);
    here = repositories.here;
  }

  @AfterEach
  void close() {
    opened.forEach(Repository::close);
  }

  @Test
  void tellsTheLifeOfAnEntryAcrossTwoFiles() throws Exception {
    String scheduled = "SCHEDULED: <2026-04-12 Sun>\n" + DRAWER;
    Path made =
        new History()
            .commit(START, "0", "a.org", OTHER, "b.org", "* Garden\n")
            .commit(START + 1, "1", "a.org", OTHER + "* TODO Sow\n" + DRAWER)
            .commit(START + 2, "2", "a.org", OTHER + "* TODO Sow\n" + scheduled)
            .commit(START + 3, "3", "a.org", OTHER + "* DONE Sow\n" + scheduled)
            .commit(START + 4, "4", "a.org", OTHER, "b.org", "* Garden\n** DONE Sow\n" + scheduled)
            // The file that it left goes on.
            .commit(START + 5, "5", "a.org", OTHER + "* Else\n")
            .commit(START + 6, "6", "b.org", "* Garden\n** DONE Sow\n" + scheduled + "Beans.\n")
            .writeTo(repositories, "made");

    List<EntryEvent> events = all(history(made, "b.org", "Sow", 500));

    assertEquals(
        List.of(
            "6 b.org TEXT",
            "4 b.org MOVED a.org [] [Garden]",
            "3 a.org STATE TODO DONE",
            "2 a.org SCHEDULED - <2026-04-12 Sun>",
            "1 a.org MADE"),
        told(events));
    assertEquals(Optional.of(Instant.ofEpochSecond(START + 6)), events.getFirst().instant());
    assertEquals(Optional.of("Ann"), events.getFirst().author());
    assertEquals(
        repositories.git(made, "rev-parse", "HEAD"), events.getFirst().commit().orElseThrow().id());
  }

  @Test
  void tellsEveryKindOfEvent() throws Exception {
    Path made =
        new History()
            .commit(START, "0", "a.org", "* One\n* Two\n** Sow\n")
            .commit(START + 1, "1", "a.org", "* One\n* Two\n** [#A] Sow\n")
            .commit(START + 2, "2", "a.org", "* One\n* Two\n** [#A] Sow :warm:\n")
            .commit(START + 3, "3", "a.org", "* One\n** [#A] Sow :warm:\n* Two\n")
            .commit(
                START + 4,
                "4",
                "a.org",
                "* One\n** [#A] Sow :dry:\nDEADLINE: <2026-05-01 Fri>\n* Two\n")
            // Nothing of the entry itself, and a property, which is no event.
            .commit(
                START + 5,
                "5",
                "a.org",
                "* One\nText.\n** [#A] Sow :dry:\nDEADLINE: <2026-05-01 Fri>\n"
                    + ":PROPERTIES:\n:ROWS: 3\n:END:\n* Two\n")
            .writeTo(repositories, "made");

    EntryHistory history = history(made, "a.org", "Sow", 500);

    assertEquals(
        List.of(
            "4 a.org TAGS +[dry] -[warm]",
            "4 a.org DEADLINE - <2026-05-01 Fri>",
            "3 a.org MOVED - [Two] [One]",
            "2 a.org TAGS +[warm] -[]",
            "1 a.org PRIORITY - A",
            "0 a.org MADE"),
        told(all(history)));
    assertEquals(Optional.of(End.COMPLETE), history.end());
  }

  @Test
  void followsAnEntryWithoutIdentifierThatWasRenamedInAFileThatWasRenamed() throws Exception {
    String text = "Beans, peas and lentils in two long rows.\n";
    Path made =
        new History()
            .commit(START, "0", "old.org", OTHER + "* Sow\n" + text)
            .commit(START + 1, "1", "old.org", null, "new.org", OTHER + "* Sow\n" + text)
            .commit(START + 2, "2", "new.org", OTHER + "* Plant them\n" + text)
            .writeTo(repositories, "made");

    assertEquals(
        List.of("2 new.org TITLE Sow > Plant them", "0 old.org MADE"),
        told(all(history(made, "new.org", "Plant them", 500))));
  }

  @Test
  void whatIsNotCommittedComesFirst() throws Exception {
    Path made =
        new History().commit(START, "0", "a.org", "* TODO Sow\n").writeTo(repositories, "made");

    assertEquals(
        List.of("now a.org STATE TODO DONE", "0 a.org MADE"),
        told(all(history(made, "a.org", "* DONE Sow\n", "Sow", 500))));
    // Another entry is not this one.
    assertEquals(
        List.of("0 a.org MADE"),
        told(all(history(made, "a.org", "* TODO Sow\n* New\n", "Sow", 500))));
    assertEquals(
        List.of("now a.org MADE"),
        told(all(history(made, "a.org", "* TODO Sow\n* New\n", "New", 500))));
    assertEquals(
        List.of("now sub/new.org MADE"),
        told(all(history(made, "sub/new.org", "* New\n", "New", 500))));
  }

  @Test
  void findsTheFileThatAnEntryCameFromInAnotherCommit() throws Exception {
    String entry = "* Sow\n" + DRAWER;
    String link = "* Note\n[[id:seed-1]]\n";
    Path taken =
        new History()
            .commit(START, "0", "a.org", OTHER + entry, "c.org", link)
            .commit(START + 1, "1", "a.org", OTHER)
            .commit(START + 2, "2", "c.org", OTHER)
            .commit(START + 3, "3", "b.org", entry)
            .writeTo(repositories, "taken");
    Path left =
        new History()
            .commit(START, "0", "a.org", OTHER + entry)
            .commit(START + 1, "1", "b.org", entry)
            .commit(START + 2, "2", "a.org", OTHER)
            .writeTo(repositories, "left");

    assertEquals(
        List.of("3 b.org MOVED a.org [] []", "0 a.org MADE"),
        told(all(history(taken, "b.org", "Sow", 500))));
    assertEquals(
        List.of("1 b.org MOVED a.org [] []", "0 a.org MADE"),
        told(all(history(left, "b.org", "Sow", 500))));
    // Refiled a moment ago: neither file is committed.
    assertEquals(
        List.of("now d.org MOVED b.org [] []", "1 b.org MOVED a.org [] []", "0 a.org MADE"),
        told(all(history(left, "d.org", entry, "Sow", 500))));
  }

  @Test
  void anEntryThatWentAndCameBackTakesTheRightVersionsOfEachFile() throws Exception {
    String todo = "* TODO Sow\n" + DRAWER;
    String done = "* DONE Sow\n" + DRAWER;
    Path made =
        new History()
            .commit(START, "0", "a.org", OTHER + todo, "b.org", "")
            .commit(START + 1, "1", "a.org", OTHER, "b.org", todo)
            .commit(START + 2, "2", "b.org", done)
            .commit(START + 3, "3", "a.org", OTHER + todo, "b.org", "")
            .commit(START + 4, "4", "a.org", OTHER + done)
            .writeTo(repositories, "made");

    assertEquals(
        List.of(
            "4 a.org STATE TODO DONE",
            "3 a.org MOVED b.org [] []",
            "3 a.org STATE DONE TODO",
            "2 b.org STATE TODO DONE",
            "1 b.org MOVED a.org [] []",
            "0 a.org MADE"),
        told(all(history(made, "a.org", "Sow", 500))));
  }

  @Test
  void anEntryThatTakesThePlaceOfOneWithItsTitleIsNotThatOne() throws Exception {
    Path made =
        new History()
            .commit(START, "0", "a.org", OTHER + "* Sow\n" + DRAWER, "b.org", "* Sow\n")
            .commit(START + 1, "1", "a.org", OTHER, "b.org", "* Sow\n" + DRAWER)
            .writeTo(repositories, "made");

    assertEquals(
        List.of("1 b.org MOVED a.org [] []", "0 a.org MADE"),
        told(all(history(made, "b.org", "Sow", 500))));
  }

  @Test
  void tellsWhatTwoBranchesDidOnceAndOfTheRightCommit() throws Exception {
    String space = "\n" + "Some text between.\n".repeat(10);
    commit("a.org", "* TODO Sow\n" + space + "* Other\n", "made", 0);
    repositories.git(here, "checkout", "--quiet", "-b", "side");
    commit("a.org", "* TODO Sow\n" + space + "* Other\nMore.\n", "side 1", 1);
    commit("a.org", "* TODO Sow\n" + space + "* Other\nMore again.\n", "side 2", 3);
    repositories.git(here, "checkout", "--quiet", "main");
    commit("a.org", "* DONE Sow\n" + space + "* Other\n", "done", 2);
    repositories.git(here, "merge", "--quiet", "--no-edit", "side");

    EntryHistory sow = history(here, "a.org", "Sow", 500);
    assertEquals(List.of("done a.org STATE TODO DONE", "made a.org MADE"), told(all(sow)));
    assertEquals(Optional.of(End.COMPLETE), sow.end());
    // Made within one second, the commits of two branches come in any order.
    EntryHistory other = history(here, "a.org", "Other", 500);
    assertEquals(
        Set.of("side 2 a.org TEXT", "side 1 a.org TEXT", "made a.org MADE"),
        Set.copyOf(told(all(other))));
    assertEquals(Optional.of(End.COMPLETE), other.end());
  }

  @Test
  void saysWhenAnOlderVersionCannotBeRead() throws Exception {
    Files.write(here.resolve("a.org"), "* Sow\n\u00e9\n".getBytes(StandardCharsets.ISO_8859_1));
    repositories.git(here, "add", "a.org");
    repositories.git(here, "commit", "--quiet", "-m", "latin");
    commit("a.org", "* Sow\n\u00e9\n", "read", 1);
    commit("a.org", "* TODO Sow\n\u00e9\n", "todo", 2);

    EntryHistory history = history(here, "a.org", "Sow", 500);

    assertEquals(List.of("todo a.org STATE - TODO"), told(all(history)));
    assertEquals(Optional.of(End.INCOMPLETE), history.end());
  }

  @Test
  void stopsAfterTheVersionsAskedForAndGoesOn() throws Exception {
    EntryHistory history = history(versions(10), "a.org", "Sow", 4);

    assertEquals(4, all(history).size());
    assertEquals(Optional.of(End.MORE), history.end());
    history.more(3);
    assertEquals(3, all(history).size());
    assertEquals(Optional.of(End.MORE), history.end());
    history.more(100);
    assertEquals(3, all(history).size());
    assertEquals(Optional.of(End.COMPLETE), history.end());
    history.more(1);
    assertEquals(Optional.empty(), history.next());
  }

  @Test
  void theFirstEventsOfManyVersionsComeAtOnceAndTheWalkCanBeStopped() throws Exception {
    Path made = versions(500);
    long best = Long.MAX_VALUE;
    for (int i = 0; i < 5; i++) {
      EntryHistory history = history(made, "a.org", "Sow", 500);
      long start = System.nanoTime();
      for (int event = 0; event < 5; event++) {
        assertTrue(history.next().isPresent());
      }
      best = Math.min(best, System.nanoTime() - start);
      history.close();
      assertEquals(
          GitException.Kind.INTERRUPTED, assertThrows(GitException.class, history::next).kind());
    }
    // The budget is 300 ms; twice that for a machine that has other work.
    assertTrue(best < Duration.ofMillis(600).toNanos(), "took " + best / 1_000_000 + " ms");

    assertEquals(500, all(history(made, "a.org", "Sow", 500)).size());
    opened.forEach(Repository::close);
    for (Process process : processes) {
      assertTrue(process.waitFor(20, TimeUnit.SECONDS));
    }
  }

  @Test
  void describesNoTextOfTheUser() throws Exception {
    EntryHistory history = history(versions(2), "a.org", "Sow", 500);
    EntryEvent event = history.next().orElseThrow();

    for (String text : List.of(history.toString(), event.toString())) {
      assertFalse(text.contains("Ann") || text.contains("a.org") || text.contains("Sow"), text);
    }
    assertThrows(IllegalArgumentException.class, () -> new What.Changed(new EntryFact.Level(1, 2)));
  }

  /** A file whose entry changes in every commit. */
  private Path versions(int count) throws Exception {
    History history = new History();
    IntStream.range(0, count)
        .forEach(i ->
            history.commit(START + i, "" + i, "a.org", OTHER + "* Sow\nRow " + i + " of beans.\n"));
    return history.writeTo(repositories, "versions" + count);
  }

  private void commit(String file, String text, String subject, int second) throws IOException {
    Repositories.write(here, file, text);
    repositories.git(here, "add", file);
    String date = (START + second) + " +0000";
    repositories.git(
        here, "-c", "user.name=Ann", "commit", "--quiet", "--date=" + date, "-m", subject);
  }

  private EntryHistory history(Path where, String file, String title, int limit) throws Exception {
    return history(where, file, Repositories.read(where, file), title, limit);
  }

  private EntryHistory history(Path where, String file, String text, String title, int limit)
      throws Exception {
    Repository repository =
        assertInstanceOf(
                Repository.Search.Found.class,
                Repository.find(
                    at ->
                        new GitProcess(
                            description -> {
                              Process process = repositories.startAny(description);
                              processes.add(process);
                              return process;
                            },
                            at),
                    where))
            .repository();
    opened.add(repository);
    OrgFile today = SETTINGS.read(where.resolve(file), SourceText.of(text));
    Side side = new Side(today.document());
    int entry =
        IntStream.range(0, side.count())
            .filter(i -> side.name(i).equals(title))
            .findFirst()
            .orElseThrow();
    return EntryHistory.of(repository, today, entry, SETTINGS, limit);
  }

  private static List<EntryEvent> all(EntryHistory history) throws GitException {
    List<EntryEvent> events = new ArrayList<>();
    for (Optional<EntryEvent> one = history.next(); one.isPresent(); one = history.next()) {
      events.add(one.get());
    }
    return events;
  }

  /** The subject of the commit, the path and what happened, as a line for each event. */
  private static List<String> told(List<EntryEvent> events) {
    return events.stream()
        .map(event ->
            event.commit().map(commit -> commit.subject()).orElse("now")
                + " "
                + event.path()
                + " "
                + told(event.what()))
        .toList();
  }

  private static String told(What what) {
    return switch (what) {
      case What.Made _ -> "MADE";
      case What.Moved(var file, var from, var to) ->
          "MOVED " + file.orElse("-") + " " + from + " " + to;
      case What.Changed(EntryFact fact) ->
          switch (fact) {
            case EntryFact.State(var from, var to) -> "STATE " + told(from, to);
            case EntryFact.Priority(var from, var to) -> "PRIORITY " + told(from, to);
            case EntryFact.Planned(var which, var from, var to) -> which + " " + told(from, to);
            case EntryFact.Tags(var added, var removed) -> "TAGS +" + added + " -" + removed;
            case EntryFact.Title(var from, var to) -> "TITLE " + from + " > " + to;
            case EntryFact.Body _ -> "TEXT";
            default -> throw new AssertionError("no event");
          };
    };
  }

  private static String told(Optional<String> from, Optional<String> to) {
    return from.orElse("-") + " " + to.orElse("-");
  }
}
