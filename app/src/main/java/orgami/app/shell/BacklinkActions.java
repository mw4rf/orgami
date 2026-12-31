package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.links.Mentioned;
import orgami.app.links.PlaceNames;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.EntryMatches;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.BacklinkSection;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.Backlinks;
import orgami.engine.preferences.LinkPreferences;
import orgami.engine.preferences.NotePreferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Lists in the inspector what links to the entry that is selected or edited, or to the file that is
 * shown without an entry, and then what mentions it without a link. What links to what is found
 * again after each state of the files, in the background and after what the state shows. Used on
 * the JavaFX Application Thread.
 */
final class BacklinkActions {
  private static final Log LOG = Log.of(BacklinkActions.class);

  /** What the list is about. */
  private sealed interface Subject {}

  private record OfEntry(EntryInfo entry) implements Subject {}

  private record OfFile(Path file) implements Subject {}

  /** What was found, with the name of a file. */
  private record Listed(
      Subject subject,
      Optional<String> name,
      LinkedFrom links,
      Optional<Mentioned.Target> target) {}

  private final WorkspaceLinks links;
  private final Function<WorkspaceContent, PlaceNames> names;
  private final Background.Slot finding;
  private final Background.Slot listing;
  private final Background.Slot searching;
  private final BacklinkSection ofEntry;
  private final BacklinkSection ofFile;
  private Optional<Subject> subject = Optional.empty();

  private boolean inFull;

  /** What the section in sight is about; nothing if there is none. */
  private Optional<Listed> shown = Optional.empty();

  private Mentioned mentions = Mentioned.NONE;

  /** Grows with each search, so that one whose answer is not wanted any more ends early. */
  private volatile long searches;

  private Runnable onFound = () -> {};
  private Consumer<Mentioned> onMentions = _ -> {};

  /** The index that something is sought in or was found in. */
  private WorkspaceIndex sought;

  /** The folders whose notes the links could name then. */
  private List<Path> soughtNotes = List.of();

  /** What said then which days the links can name. */
  private NotePreferences soughtDays = NotePreferences.DEFAULTS;

  /** The state that the links are of. */
  private WorkspaceContent content;

  private LinkPreferences preferences = LinkPreferences.DEFAULTS;
  private Backlinks backlinks = Backlinks.EMPTY;

  /**
   * @param names what the pages of a state are called where they are listed
   * @param open goes to an entry or a file that has a link or a mention
   * @param link makes a mention a link
   */
  BacklinkActions(
      Background background,
      Messages messages,
      WorkspaceLinks links,
      Function<WorkspaceContent, PlaceNames> names,
      BiConsumer<Path, Optional<EntryInfo>> open,
      BiConsumer<Mentioned.Target, Mentioned.Row> link) {
    this.links = links;
    this.names = names;
    this.finding = background.slot();
    this.listing = background.slot();
    this.searching = background.slot();
    this.ofEntry = new BacklinkSection(messages, open, link);
    this.ofFile = new BacklinkSection(messages, open, link);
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

  /** Sets what runs once the links of another state are found; see {@link #found}. */
  void setOnFound(Runnable action) {
    onFound = action;
  }

  /**
   * Sets what gets the mentions of the file that is shown, whenever they are listed; none while an
   * entry is selected.
   */
  void setOnMentions(Consumer<Mentioned> action) {
    onMentions = action;
  }

  /** Lists them again, as the pages are called otherwise now. */
  void namesChanged() {
    list();
  }

  /** Follows the files, and what the preferences say of the lists. */
  void follow(WorkspaceContent now, LinkPreferences wanted) {
    boolean others = !wanted.equals(preferences);
    preferences = wanted;
    List<Path> notes = links.noteFolders(now);
    NotePreferences days = links.notes();
    if (now.index() == sought && notes.equals(soughtNotes) && days.equals(soughtDays)) {
      if (others) {
        list();
      }
      return;
    }
    sought = now.index();
    soughtNotes = notes;
    soughtDays = days;
    links.find(
        finding,
        now,
        found -> {
          backlinks = found;
          content = now;
          list();
          onFound.run();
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
   * @param inFull whether the name of the file is shown even if nothing leads to it
   */
  void show(List<EntryInfo> entries, Optional<Path> file, boolean inFull) {
    this.inFull = inFull;
    subject =
        switch (entries.size()) {
          case 0 -> file.map(OfFile::new);
          case 1 -> Optional.of(new OfEntry(entries.getFirst()));
          default -> Optional.empty();
        };
    list();
  }

  private void list() {
    searches++;
    searching.cancel();
    if (subject.isEmpty() || content == null) {
      listing.cancel();
      shown = Optional.empty();
      display();
      return;
    }
    Subject asked = subject.get();
    WorkspaceContent state = content;
    Backlinks known = backlinks;
    LinkPreferences wanted = preferences;
    PlaceNames named = names.apply(state);
    listing.submit(
        () -> listed(asked, state, named, known, wanted.shown()),
        found -> {
          if (!wanted.mentions() || !isSame(shown.flatMap(Listed::target), found.target())) {
            mentions = Mentioned.NONE;
          }
          shown = Optional.of(found);
          display();
          if (wanted.mentions()) {
            found.target().ifPresent(target -> search(target, state, wanted.mentionsShown()));
          }
        },
        failure -> LOG.error("The links could not be listed: {0}", LogValue.type(failure)));
  }

  /** Whether it is the same place after a change of its file: what was found for it stays. */
  private static boolean isSame(Optional<Mentioned.Target> old, Optional<Mentioned.Target> now) {
    return old.isPresent()
        && now.isPresent()
        && old.get().file().equals(now.get().file())
        && old.get().entry().map(EntryInfo::title).equals(now.get().entry().map(EntryInfo::title))
        && old.get()
            .entry()
            .map(EntryInfo::outlinePath)
            .equals(now.get().entry().map(EntryInfo::outlinePath));
  }

  /** Looks for the mentions once the links are in sight: every file is read for them. */
  private void search(Mentioned.Target target, WorkspaceContent state, int limit) {
    long search = searches;
    PlaceNames named = names.apply(state);
    searching.submit(
        () -> Mentioned.of(target, state, named, limit, () -> search != searches),
        found -> {
          mentions = found;
          display();
        },
        failure -> LOG.error("The mentions could not be found: {0}", LogValue.type(failure)));
  }

  private void display() {
    if (shown.isEmpty()) {
      mentions = Mentioned.NONE;
    }
    boolean entry = shown.filter(listed -> listed.subject() instanceof OfEntry).isPresent();
    LinkedFrom from = shown.map(Listed::links).orElse(LinkedFrom.NONE);
    ofEntry.show(
        Optional.empty(), false, entry ? from : LinkedFrom.NONE, entry ? mentions : Mentioned.NONE);
    ofFile.show(
        shown.flatMap(Listed::name),
        inFull,
        entry ? LinkedFrom.NONE : from,
        entry ? Mentioned.NONE : mentions);
    onMentions.accept(entry ? Mentioned.NONE : mentions);
  }

  private static Listed listed(
      Subject subject, WorkspaceContent content, PlaceNames names, Backlinks backlinks, int limit) {
    return switch (subject) {
      case OfEntry(EntryInfo entry) -> {
        Optional<EntryInfo> now =
            EntryMatches.between(
                    List.of(entry), content.outline(entry.file().path()).stream().toList())
                .now(entry);
        yield new Listed(
            subject,
            Optional.empty(),
            now.map(one -> LinkedFrom.of(backlinks.to(one), content, names, limit))
                .orElse(LinkedFrom.NONE),
            now.map(one -> new Mentioned.Target(one.file().path(), now)));
      }
      case OfFile(Path file) ->
          new Listed(
              subject,
              Optional.of(PlaceNames.name(file, Optional.empty(), content)),
              LinkedFrom.of(backlinks.to(file), content, names, limit),
              Optional.of(new Mentioned.Target(file, Optional.empty())));
    };
  }
}
