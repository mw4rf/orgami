package orgami.engine.settings;

import java.nio.file.Path;
import java.util.Objects;
import orgami.orgcore.tree.Document;

/**
 * A file as the engine receives it: parsed, with the settings in force in it.
 *
 * <p>Invariant expected of the caller: the document was parsed with {@link Settings#syntax}.
 *
 * @param path names the file and gives its default category; it is never opened here
 */
public record OrgFile(Path path, Document document, Settings settings) {
  public OrgFile {
    Objects.requireNonNull(path);
    Objects.requireNonNull(document);
    Objects.requireNonNull(settings);
  }
}
