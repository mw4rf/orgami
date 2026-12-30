package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.links.AttachmentFolder.Holder;

/** What the comparison with Emacs does not have; see {@link AttachmentsDumpTest}. */
class AttachmentFolderTest {
  private static final Path HOME = Path.of("home").toAbsolutePath();
  private static final Path FILE = HOME.resolve("org").resolve("a.org");

  private static Holder identified(String identifier) {
    return new Holder(Optional.empty(), Optional.of(identifier));
  }

  /** The folders are asked for in the order of Org, and no other is. */
  @Test
  void theFoldersOfAnIdentifierAreTriedInOrder() {
    List<String> asked = new ArrayList<>();
    AttachmentFolder folders =
        new AttachmentFolder(
            "store",
            HOME,
            path -> {
              asked.add(HOME.relativize(path).toString().replace('\\', '/'));
              return false;
            });

    assertEquals(Optional.empty(), folders.folder(FILE, identified("abcdefgh")));
    assertEquals(
        List.of(
            "org/store/ab/cdefgh",
            "org/data/ab/cdefgh",
            "org/store/abcdef/gh",
            "org/data/abcdef/gh",
            "org/store/__/a/abcdefgh",
            "org/data/__/a/abcdefgh"),
        asked);
  }

  /** Emacs fails here. */
  @Test
  void anEmptyIdentifierHasNoFolder() {
    AttachmentFolder folders = new AttachmentFolder("data", HOME, _ -> true);

    assertEquals(Optional.empty(), folders.folder(FILE, identified("")));
  }

  @Test
  void theHomeOfSomebodyElseIsNotKnown() {
    AttachmentFolder folders = new AttachmentFolder("data", HOME, _ -> true);

    assertEquals(Optional.empty(), folders.file(FILE, identified("abc"), "~other/a.png"));
    assertEquals(
        Optional.of(HOME.resolve("a.png")), folders.file(FILE, identified("abc"), "~/a.png"));
  }

  @Test
  void theFolderOfThePreferencesMayBeAnywhere() {
    AttachmentFolder folders = new AttachmentFolder("~/kept", HOME, _ -> true);

    assertEquals(
        Optional.of(HOME.resolve("kept").resolve("ab").resolve("c")),
        folders.folder(FILE, identified("abc")));
  }

  @Test
  void theValuesAreNotInItsDescription() {
    assertEquals("Holder[false, true]", identified("secret").toString());
  }
}
