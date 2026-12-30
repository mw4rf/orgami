package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.notes.NoteTree.Folder;
import orgami.engine.notes.NoteTree.Length;
import orgami.engine.preferences.NotePreferences;

class NoteTreeTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final Path OTHER = Path.of("/home/anna/work").toAbsolutePath();

  private static WorkspaceIndex index(Stream<Path> files) {
    return WorkspaceIndex.of(
        files.map(file -> FileIndex.of(Files.file(file.toString(), "", "* One\n"))).toList());
  }

  private static NoteTree tree(List<String> files, List<String> folders, String preferences) {
    return Notes.tree(
        index(files.stream().map(ROOT::resolve)),
        List.of(ROOT),
        Files.preferences(preferences).notes(),
        _ -> false,
        folders.stream().map(ROOT::resolve).toList());
  }

  /** Returns each folder with its count, those in it between parentheses, and its notes. */
  private static String text(Folder folder) {
    return folder.path().getFileName()
        + " "
        + folder.count()
        + Stream.concat(
                folder.folders().stream().map(NoteTreeTest::text),
                folder.notes().stream().map(Note::title))
            .toList();
  }

  private static List<String> text(NoteTree tree) {
    return tree.tops().stream().map(NoteTreeTest::text).toList();
  }

  @Test
  void aFolderHasTheNotesOfItsFoldersAndMayBeEmpty() {
    NoteTree tree =
        tree(
            List.of("notes/z.org", "notes/b/deep/x.org", "notes/b/y.org", "elsewhere/n.org"),
            List.of("notes", "notes/É", "notes/f", "notes/b", "elsewhere/no", "notes/b/deep"),
            "");
    assertEquals(List.of("notes 3[b 2[deep 1[x], y], É 0[], f 0[], z]"), text(tree));
    assertEquals(Map.of(), tree.periods());
    assertFalse(tree.tops().toString().contains("deep"));
  }

  @Test
  void aFolderOfNotesThatIsNotThereIsLeftOut() {
    String roots = "notes.roots = [\"notes\", \"ideas\"]";
    assertEquals(List.of("ideas 0[]"), text(tree(List.of(), List.of("ideas"), roots)));
    assertEquals(List.of(), text(tree(List.of(), List.of(), roots)));
  }

  @Test
  void aFolderOfNotesInAnotherIsOneOfItsFolders() {
    assertEquals(
        List.of("notes 1[work 1[a]]"),
        text(
            tree(
                List.of("notes/work/a.org"),
                List.of(),
                "notes.roots = [\"notes/work\", \"notes\"]")));
  }

  @Test
  void theNotesOfALengthOfTimeAreUnderIt() {
    NoteTree tree =
        tree(
            List.of(
                "notes/a.org",
                "notes/days/2024-02-09.org",
                "notes/days/2024-W06.org",
                "notes/days/2024-13-99.txt.org",
                "notes/old/2023/2023-01-01.org",
                "journal/2024-02.org"),
            List.of("notes/days/empty"),
            "notes.daily.directory = \"notes/days\"\n"
                + "notes.weekly = { mode = \"file\", directory = \"notes/days\" }\n"
                + "notes.monthly.mode = \"file\"\n");
    assertEquals(
        List.of("notes 3[days 1[empty 0[], 2024-13-99.txt], old 1[2023 1[2023-01-01]], a]"),
        text(tree));
    assertEquals(Set.of(Length.DAY, Length.WEEK, Length.MONTH), tree.periods().keySet());
    assertEquals("2024-W06", tree.periods().get(Length.WEEK).getFirst().title());
  }

  /** It would say that nothing is in it. */
  @Test
  void aFolderWithNothingButDaysIsLeftOut() {
    NoteTree tree =
        tree(
            List.of("notes/a.org", "notes/days/2024/2024-02-09.org"),
            List.of("notes/days", "notes/days/2024", "notes/days/2025"),
            "notes.daily = { directory = \"notes/days\", file_name = \"{yyyy}/{yyyy}-{MM}-{dd}.org\" }");
    assertEquals(List.of("notes 1[a]"), text(tree));
    assertEquals(1, tree.periods().get(Length.DAY).size());
  }

  // --- Generated folders -----------------------------------------------------

  static IntStream seeds() {
    return IntStream.range(0, 300);
  }

  private static <T> T one(List<T> all, Random random) {
    return all.get(random.nextInt(all.size()));
  }

  private static String folder(Random random) {
    List<String> names = List.of("notes", "days", "a", "É", "e", "2024");
    return String.join(
        "/", random.ints(random.nextInt(4), 0, names.size()).mapToObj(names::get).toList());
  }

  /** The list is that of the flat layout; the folders on the way may or may not be known. */
  @ParameterizedTest
  @MethodSource("seeds")
  void everyNoteOfTheListIsInTheTreeOnce(int seed) {
    Random random = new Random(seed);
    List<String> names =
        List.of("a.org", "b.org", "2024-02-09.org", "2024-W06.org", "2024-02.org", "2024.org");
    Set<Path> files = new TreeSet<>();
    for (int i = random.nextInt(40); i > 0; i--) {
      files.add(
          one(List.of(ROOT, OTHER), random).resolve(folder(random)).resolve(one(names, random)));
    }
    List<Path> folders =
        IntStream.range(0, random.nextInt(8))
            .mapToObj(_ -> one(List.of(ROOT, OTHER), random).resolve(folder(random)))
            .toList();
    StringBuilder text = new StringBuilder("notes.roots = [");
    for (int i = random.nextInt(3); i >= 0; i--) {
      String root = folder(random);
      text.append('"').append(root.isEmpty() ? "." : root).append("\", ");
    }
    text.append("]\n");
    for (String period : List.of("daily", "weekly", "monthly", "yearly")) {
      String on = period.equals("daily") ? "file-per-day" : "file";
      text.append("notes." + period + ".mode = \"" + (random.nextBoolean() ? on : "off") + "\"\n");
      String directory = folder(random);
      text.append(
          "notes." + period + ".directory = \"" + (directory.isEmpty() ? "." : directory) + "\"\n");
    }
    NotePreferences preferences = Files.preferences(text.toString()).notes();
    WorkspaceIndex index = index(files.stream());
    Predicate<Path> isArchive = path -> path.endsWith("b.org");

    List<Note> list = Notes.list(index, List.of(ROOT, OTHER), preferences, isArchive);
    NoteTree tree = Notes.tree(index, List.of(ROOT, OTHER), preferences, isArchive, folders);

    List<Note> found = new ArrayList<>();
    tree.periods().values().forEach(found::addAll);
    tree.tops().forEach(top -> collect(top, found));
    assertEquals(
        list.stream().map(NoteTreeTest::written).sorted().toList(),
        found.stream().map(NoteTreeTest::written).sorted().toList(),
        text.toString());
  }

  private static String written(Note note) {
    return WrittenPath.of(note.file());
  }

  /** Adds the notes, and checks the counts and the places on the way. */
  private static void collect(Folder folder, List<Note> found) {
    int before = found.size();
    folder.notes().forEach(note -> assertEquals(folder.path(), note.file().getParent()));
    found.addAll(folder.notes());
    assertEquals(
        folder.folders().size(), folder.folders().stream().map(Folder::path).distinct().count());
    for (Folder one : folder.folders()) {
      assertTrue(one.path().getParent().equals(folder.path()));
      collect(one, found);
    }
    assertEquals(found.size() - before, folder.count());
  }
}
