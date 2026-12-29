package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.EntryMatches;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.BacklinkSection;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.Backlinks;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Lists in the inspector what links to the entry that is selected or edited, or to the file that is
 * shown without an entry. What links to what is found again after each state of the files, in the
 * background and after what the state shows. Used on the JavaFX Application Thread.
 */
final class BacklinkActions {
  private static final Log LOG = Log.of(BacklinkActions.class);

  /** What the list is about. */
  private sealed interface Subject {}

  private record OfEntry(EntryInfo entry) implements Subject {}

  private record OfFile(Path file) implements Subject {}

  /** What was found, with the name of a file. */
  private record Listed(Subject subject, Optional<String> name, LinkedFrom links) {}

  private final WorkspaceLinks links;
  private final Background.Slot finding;
  private final Background.Slot listing;
  private final BacklinkSection ofEntry;
  private final BacklinkSection ofFile;
  private Optional<Subject> subject = Optional.empty();

  /** The index that something is sought in or was found in. */
  private WorkspaceIndex sought;

  /** The state that the links are of. */
  private WorkspaceContent content;

  private Backlinks backlinks = Backlinks.EMPTY;

  /**
   * @param open goes to an entry or a file that has a link
   */
  BacklinkActions(
      Background background,
      Messages messages,
      WorkspaceLinks links,
      Consumer<LinkedFrom.Row> open) {
    this.links = links;
    this.finding = background.slot();
    this.listing = background.slot();
    this.ofEntry = new BacklinkSection(messages, open);
    this.ofFile = new BacklinkSection(messages, open);
  }

  /** The list for the form of an entry. */
  BacklinkSection ofEntry() {
    return ofEntry;
  }

  /** The list for a file that is shown while no entry is selected. */
  BacklinkSection ofFile() {
    return ofFile;
  }

  /** What links to what, once it is that of a state of the files. */
  Optional<Backlinks> found(WorkspaceContent state) {
    return content != null && content.index() == state.index()
        ? Optional.of(backlinks)
        : Optional.empty();
  }

  /** Follows the files. */
  void follow(WorkspaceContent now) {
    if (now.index() == sought) {
      return;
    }
    sought = now.index();
    links.find(
        finding,
        now,
        found -> {
          backlinks = found;
          content = now;
          list();
        },
        failure -> {
          // The next state is another attempt.
          sought = null;
          LOG.error("The links could not be found: {0}", LogValue.type(failure));
        });
  }

  /**
   * Shows what links to something.
   *
   * @param entries what is selected
   * @param file the file that is shown, if there is one
   */
  void show(List<EntryInfo> entries, Optional<Path> file) {
    subject =
        switch (entries.size()) {
          case 0 -> file.map(OfFile::new);
          case 1 -> Optional.of(new OfEntry(entries.getFirst()));
          default -> Optional.empty();
        };
    list();
  }

  private void list() {
    if (subject.isEmpty() || content == null) {
      listing.cancel();
      ofEntry.show(Optional.empty(), LinkedFrom.NONE);
      ofFile.show(Optional.empty(), LinkedFrom.NONE);
      return;
    }
    Subject asked = subject.get();
    WorkspaceContent state = content;
    Backlinks known = backlinks;
    listing.submit(
        () -> listed(asked, state, known),
        found -> {
          boolean entry = found.subject() instanceof OfEntry;
          ofEntry.show(Optional.empty(), entry ? found.links() : LinkedFrom.NONE);
          ofFile.show(found.name(), entry ? LinkedFrom.NONE : found.links());
        },
        failure -> LOG.error("The links could not be listed: {0}", LogValue.type(failure)));
  }

  private static Listed listed(Subject subject, WorkspaceContent content, Backlinks backlinks) {
    return switch (subject) {
      case OfEntry(EntryInfo entry) ->
          new Listed(
              subject,
              Optional.empty(),
              EntryMatches.between(
                      List.of(entry), content.outline(entry.file().path()).stream().toList())
                  .now(entry)
                  .map(now -> LinkedFrom.of(backlinks.to(now), content))
                  .orElse(LinkedFrom.NONE));
      case OfFile(Path file) ->
          new Listed(
              subject,
              Optional.of(PlaceNames.name(file, Optional.empty(), content)),
              LinkedFrom.of(backlinks.to(file), content));
    };
  }
}
