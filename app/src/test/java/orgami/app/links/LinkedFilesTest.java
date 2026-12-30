package orgami.app.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.links.LinkedFiles.Place.Missing;
import orgami.engine.links.AttachmentFolder.Holder;

class LinkedFilesTest {
  @TempDir private Path root;

  /** U+0000 is in no name of any system; on Windows, a colon or a star is refused like it. */
  @Test
  void aNameThatTheSystemDoesNotHaveIsMissing() {
    Path from = root.resolve("a.org");
    String name = "a\0b.png";
    Holder none = new Holder(Optional.empty(), Optional.empty());
    LinkedFiles files = new LinkedFiles(List.of(root), root, "data");

    assertEquals(new Missing(), files.file(from, name));
    assertEquals(new Missing(), files.file(from, "~/" + name));
    assertEquals(new Missing(), files.attachment(from, none, name));
    for (Holder holder :
        List.of(
            new Holder(Optional.of(name), Optional.empty()),
            new Holder(Optional.empty(), Optional.of(name)))) {
      assertEquals(new Missing(), files.attachment(from, holder, "b.png"));
    }
    assertEquals(
        new Missing(),
        new LinkedFiles(List.of(root), root, name)
            .attachment(from, new Holder(Optional.empty(), Optional.of("abc")), "b.png"));
  }
}
