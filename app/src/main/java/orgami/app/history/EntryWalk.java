package orgami.app.history;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.git.Commit;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.EntryEvent;
import orgami.engine.history.EntryHistory;
import orgami.engine.history.EntryPairs;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Follows an entry back through the versions in the background, one event after the other, so that
 * the first ones are there at once. It goes on until the end, or until {@link #close}, after which
 * no git runs for it. Used on the JavaFX Application Thread.
 */
final class EntryWalk implements AutoCloseable {
  private static final Log LOG = Log.of(EntryWalk.class);

  /** How far it is. */
  enum State {
    WALKING,
    /** As many versions were read as at once; {@link EntryWalk#more} goes on. */
    MORE,
    COMPLETE,
    /** The history begins earlier, but what was before could not be found. */
    LOST,
    /** Git gave no answer. */
    FAILED,
    NO_GIT,
    /** The repository is there and cannot be read. */
    UNREADABLE,
    NO_REPOSITORY
  }

  /** What was found since the last time. */
  private sealed interface Step {}

  /**
   * @param line of this event alone
   */
  private record Told(EntryLine line) implements Step {}

  private record Ended(State state) implements Step {}

  /** What the background goes on with: one step after the other, never two at once. */
  private static final class Walker {
    private final NoteRepository.Found found;
    private final EntryHistory history;
    private final SettingsReader settings;
    private final List<Path> notes;
    private final HistoryAccess access;

    /** The note whose version is told now, and the one that those before it are of. */
    private Path note;

    private Path before;

    /** The last version that was told of, where the entry is in it, and what finds it there. */
    private Optional<String> commit = Optional.empty();

    private Document document;
    private int entry;
    private Sight.Entry sight;

    Walker(
        NoteRepository.Found found,
        OrgFile today,
        int entry,
        SessionState state,
        HistoryAccess git,
        int limit)
        throws GitException {
      this.found = found;
      this.settings = new SettingsReader(state.preferences());
      this.history = EntryHistory.of(found.repository(), today, entry, settings, limit);
      this.notes = List.copyOf(state.content().files().keySet());
      this.access = git;
      this.note = today.path();
      this.before = note;
      this.document = today.document();
      this.entry = entry;
      this.sight = PastView.sightOf(FileOutline.of(today).entries().get(entry));
    }

    Step step() throws GitException {
      Optional<EntryEvent> next = history.next();
      if (next.isEmpty()) {
        return new Ended(
            switch (history.end().orElse(EntryHistory.End.INCOMPLETE)) {
              case COMPLETE -> State.COMPLETE;
              case MORE -> State.MORE;
              case INCOMPLETE -> State.LOST;
            });
      }
      EntryEvent event = next.get();
      Optional<String> now = event.commit().map(Commit::id);
      if (!now.equals(commit)) {
        commit = now;
        note = before;
        find(now.orElseThrow(), event.path());
      }
      if (event.what() instanceof EntryEvent.What.Moved(Optional<String> from, _, _)
          && from.isPresent()) {
        before = noteAt(found.repository().file(from.get()));
      }
      return new Told(new EntryLine(version(event), note, sight, List.of(event.what())));
    }

    private Version version(EntryEvent event) {
      return new Version(
          event
              .commit()
              .<VersionId>map(one -> new VersionId.Commit(one.id(), event.path()))
              .orElseGet(VersionId.Now::new),
          event.instant().orElse(Instant.EPOCH),
          event.author().map(found::origin).orElseGet(Version.Origin.Now::new),
          Optional.empty(),
          Optional.empty());
    }

    /** Finds the entry in a version, as it was called then: it may have no identifier. */
    private void find(String id, String path) throws GitException {
      if (!(found.repository().text(id, path) instanceof TextContent.Found(SourceText source))) {
        return;
      }
      OrgFile then = settings.read(found.repository().file(path), source);
      OptionalInt there = EntryPairs.between(then.document(), document).earlierOf(entry);
      if (there.isPresent()) {
        document = then.document();
        entry = there.getAsInt();
        sight = PastView.sightOf(FileOutline.of(then).entries().get(entry));
      }
    }

    /** The path that the window has for a file, whose folder may be a symbolic link. */
    private Path noteAt(Path file) {
      return notes.stream()
          .filter(one -> one.getFileName().equals(file.getFileName()))
          .filter(one -> one.equals(file) || access.vault().realPath(one).equals(file))
          .findFirst()
          .orElse(file);
    }
  }

  private final Background.Slot slot;
  private final Runnable onChange;

  /** How many versions it has been asked to look at. */
  private int limit;

  private final NoteRepository repository = new NoteRepository();
  private final List<EntryLine> lines = new ArrayList<>();
  private State state = State.WALKING;

  /** Null until the background has made it. */
  private Walker walker;

  /**
   * Starts at once.
   *
   * @param today the note as it is now, which may not be saved
   * @param entry the place of the entry in it
   * @param limit how many versions to look at before it stops with {@link State#MORE}
   * @param onChange is told whenever {@link #lines} or {@link #state} is another
   */
  EntryWalk(
      Background background,
      OrgFile today,
      int entry,
      SessionState session,
      HistoryAccess access,
      int limit,
      Runnable onChange) {
    this.slot = background.slot();
    this.onChange = onChange;
    this.limit = limit;
    slot.submit(
        () ->
            switch (repository.open(today.path(), access)) {
              case NoteRepository.None(Repository.Reason reason) -> Optional.of(reason);
              case NoteRepository.Found found -> {
                Walker made = new Walker(found, today, entry, session, access, limit);
                repository.keep(made.history::close);
                walker = made;
                yield Optional.<Repository.Reason>empty();
              }
            },
        none ->
            none.ifPresentOrElse(
                reason ->
                    end(
                        switch (reason) {
                          case NO_GIT -> State.NO_GIT;
                          case UNREADABLE_ANSWER -> State.UNREADABLE;
                          case NOT_A_REPOSITORY, BARE -> State.NO_REPOSITORY;
                        }),
                this::walk),
        this::fail);
  }

  /** What was found by now, the newest first. The last one may still get more events. */
  List<EntryLine> lines() {
    return List.copyOf(lines);
  }

  State state() {
    return state;
  }

  int limit() {
    return limit;
  }

  /**
   * Goes on where it stopped.
   *
   * @param versions how many further ones to look at
   */
  void more(int versions) {
    if (state == State.MORE) {
      state = State.WALKING;
      limit += versions;
      walker.history.more(versions);
      onChange.run();
      walk();
    }
  }

  /** Whether nothing is read any more, and nothing will be. */
  boolean isClosed() {
    return repository.isClosed();
  }

  @Override
  public void close() {
    slot.cancel();
    repository.close();
  }

  private void walk() {
    slot.submit(
        walker::step,
        step -> {
          switch (step) {
            case Told(EntryLine line) -> {
              add(line);
              onChange.run();
              walk();
            }
            case Ended(State ended) -> end(ended);
          }
        },
        this::fail);
  }

  private void add(EntryLine line) {
    if (!lines.isEmpty() && lines.getLast().version().id().equals(line.version().id())) {
      List<EntryEvent.What> events = new ArrayList<>(lines.getLast().events());
      events.addAll(line.events());
      lines.set(lines.size() - 1, new EntryLine(line.version(), line.note(), line.sight(), events));
    } else {
      lines.add(line);
    }
  }

  /** With nothing more to ask, no git waits. */
  private void end(State ended) {
    state = ended;
    if (ended != State.MORE) {
      repository.close();
    }
    onChange.run();
  }

  private void fail(Throwable failure) {
    if (failure instanceof GitException git) {
      LOG.warning("The history of an entry could not be read: {0}", LogValue.code(git.kind()));
    } else {
      // The message of another exception may hold a path or a text of a file.
      LOG.error("The history of an entry could not be read: {0}", LogValue.type(failure));
    }
    end(State.FAILED);
  }
}
