package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.NotePreferences;

class NotesTest {
  private static final Path ROOT = Path.of("/home/anna/org");

  private static List<Path> folders(String roots) {
    NotePreferences preferences = Files.preferences("notes.roots = " + roots).notes();
    return Notes.folders(List.of(ROOT, Path.of("/b/../c")), preferences);
  }

  @Test
  void theFoldersAreInTheWorkspace() {
    assertEquals(
        List.of(ROOT.resolve("notes"), ROOT.resolve("a/b"), Path.of("/c/notes"), Path.of("/c/a/b")),
        folders("[\"notes\", \"./a/x/../b/\", \"notes\"]"));
    assertEquals(List.of(ROOT, Path.of("/c")), folders("[\".\"]"));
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
            .map(note -> ROOT.resolve("notes").relativize(note.file()) + " " + note.title())
            .toList());
    assertFalse(notes.toString().contains("echo"));
  }
}
