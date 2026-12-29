package orgami.app.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.app.model.FileNames;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.LinkWriter;
import orgami.engine.notes.Notes;

/** What the entries and the files that links are about are called in the window. */
public final class PlaceNames {
  private static final String STEP = " › ";

  private PlaceNames() {}

  /** Returns the title of an entry, with what is shown of its links, or that of a file. */
  public static String name(Path file, Optional<EntryInfo> entry, WorkspaceContent content) {
    return entry
        .map(LinkWriter::description)
        .or(() -> content.outline(file).map(Notes::title))
        .orElseGet(() -> file.getFileName().toString());
  }

  /** Returns the name of a file, then the titles above an entry. */
  public static String place(Path file, Optional<EntryInfo> entry, WorkspaceContent content) {
    List<String> steps = new ArrayList<>(List.of(FileNames.of(content.roots(), file)));
    entry.ifPresent(one -> steps.addAll(one.outlinePath()));
    return join(steps);
  }

  /** Puts the steps of a way to an entry on one line. */
  public static String join(List<String> steps) {
    return String.join(STEP, steps);
  }
}
