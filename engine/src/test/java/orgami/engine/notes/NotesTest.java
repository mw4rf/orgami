package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.preferences.NotePreferences;

class NotesTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();

  private static List<Path> folders(String roots) {
    NotePreferences preferences = Files.preferences("notes.roots = " + roots).notes();
    return Notes.folders(List.of(ROOT, Path.of("/b/../c").toAbsolutePath()), preferences);
  }

  @Test
  void theFoldersAreInTheWorkspace() {
    assertEquals(
        List.of(
            ROOT.resolve("notes"),
            ROOT.resolve("a/b"),
            Path.of("/c/notes").toAbsolutePath(),
            Path.of("/c/a/b").toAbsolutePath()),
        folders("[\"notes\", \"./a/x/../b/\", \"notes\"]"));
    assertEquals(List.of(ROOT, Path.of("/c").toAbsolutePath()), folders("[\".\"]"));
    assertEquals(List.of(), folders("[\"../x\", \"/etc\", \"a/../..\", \"\\u0000\"]"));
  }

  @Test
  void theNotesAreSortedByTitle() {
    Map<String, String> texts =
        Map.of(
            "notes/z.org", "#+title: \u00C9clair\n",
            "notes/y.org", "#+TITLE: Two\n#+title: lines\n",
            "notes/sub/x.org", "#+title: echo\n",
            "notes/sub/a.b.org", "* A headline is no title\n",
            "notes/blank.org", "#+title:  \n",
            "notes/1.org", "#+title: echo\n",
            "notes/old.org_archive", "#+title: Archive\n",
            "notesx/n.org", "#+title: Elsewhere\n",
            "n.org", "#+title: Elsewhere\n");
    WorkspaceIndex index =
        WorkspaceIndex.of(
            texts.entrySet().stream()
                .map(text ->
                    FileIndex.of(
                        Files.file(ROOT.resolve(text.getKey()).toString(), "", text.getValue())))
                .toList());
    List<Note> notes =
        Notes.list(index, folders("[\"notes\"]"), path -> path.toString().endsWith("_archive"));
    assertEquals(
        List.of(
            "sub/a.b.org a.b",
            "blank.org blank",
            "1.org echo",
            "sub/x.org echo",
            "z.org \u00C9clair",
            "y.org Two lines"),
        notes.stream()
            .map(note ->
                WrittenPath.of(ROOT.resolve("notes").relativize(note.file())) + " " + note.title())
            .toList());
    assertFalse(notes.toString().contains("echo"));
  }

  /** The notes of days have their place above their day, and stay out of the list. */
  @Test
  void theNotesOfPeriodsAreKnownByTheirNames() {
    WorkspaceIndex index =
        WorkspaceIndex.of(
            Stream.of(
                    "notes/A note with spaces.org",
                    "journal/2024-W06.org",
                    "journal/2024-02.org",
                    "journal/202402.org",
                    "journal/2024-02-09.org",
                    "journal/2024.org",
                    "journal/deep/2024.org",
                    "2024.org")
                .map(name -> FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", "* One\n")))
                .toList());
    assertEquals(List.of("A note with spaces"), titles(index, ""));
    assertEquals(
        List.of("2024", "2024-02", "2024-W06", "202402", "A note with spaces"),
        titles(
            index,
            "notes.weekly.mode = \"file\"\n"
                + "notes.monthly = { mode = \"file\", also_named = [\"{yyyy}{MM}.org\"] }\n"
                + "notes.yearly.mode = \"file\"\n"));
  }

  /** A name of the preferences has slashes on every system; Windows also reads its own form. */
  @Test
  void theNameOfAPeriodMayHaveFolders() {
    WorkspaceIndex index =
        WorkspaceIndex.of(
            Stream.of("notes/a.org", "journal/2024/02.org", "journal/2024/x.org", "2024/02.org")
                .map(name -> FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", "* One\n")))
                .toList());
    String separator = ROOT.getFileSystem().getSeparator().replace("\\", "\\\\");
    for (String name : List.of("{yyyy}/{MM}.org", "{yyyy}" + separator + "{MM}.org")) {
      assertEquals(
          List.of("02", "a"),
          titles(index, "notes.monthly = { mode = \"file\", file_name = \"" + name + "\" }\n"),
          name);
    }
  }

  private static List<String> titles(WorkspaceIndex index, String preferences) {
    return Notes.list(index, List.of(ROOT), Files.preferences(preferences).notes(), _ -> false)
        .stream()
        .map(Note::title)
        .sorted()
        .toList();
  }
}
