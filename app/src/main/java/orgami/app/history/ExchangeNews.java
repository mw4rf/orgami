package orgami.app.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import javafx.beans.property.Property;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.history.Received.Range;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.history.ChangedNote;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * What another machine brought: tells it once, and knows which of these notes the user has not
 * opened since. Used on the JavaFX Application Thread; the notes are looked for in the background.
 *
 * <p>What is kept from one start to the next is {@link Received}, which has no note in it. The
 * notes are found again from it, so an exchange of which the user has opened some notes and not
 * others has all of them marked again after a restart; one whose notes were all opened is
 * forgotten.
 */
public final class ExchangeNews {
  private static final Log LOG = Log.of(ExchangeNews.class);

  private final Property<Received> kept;
  private final Background.Slot slot;
  private final IntConsumer onNews;
  private final ReadOnlyObjectWrapper<Set<Path>> unopened =
      new ReadOnlyObjectWrapper<>(this, "unopened", Set.of());

  /** The notes of each exchange that were not opened yet, for those that were looked at. */
  private final Map<Range, Set<Path>> notes = new LinkedHashMap<>();

  /** The exchanges that the user has not been told of. */
  private final Set<Range> untold = new HashSet<>();

  /** What was opened while the notes of an exchange were looked for. */
  private final Map<Range, Set<Path>> openedMeanwhile = new HashMap<>();

  /** Null while no folder is open, or nothing is exchanged. */
  private ChangesFolder folder;

  /** The files whose text is in sight. */
  private Set<Path> inSight = Set.of();

  /**
   * @param kept the state of the window has it
   * @param onNews receives how many notes an exchange changed, once for each that changed any
   */
  public ExchangeNews(Property<Received> kept, Background background, IntConsumer onNews) {
    this.kept = kept;
    this.slot = background.slot();
    this.onNews = onNews;
  }

  /** The notes that another machine changed and that were not opened since. */
  public ReadOnlyObjectProperty<Set<Path>> unopenedProperty() {
    return unopened.getReadOnlyProperty();
  }

  /** What the last exchange that brought something brought. */
  public Optional<Range> last() {
    return kept.getValue().last();
  }

  /**
   * An exchange has brought commits. To be called after each one, on the JavaFX Application Thread;
   * it does nothing if the two are the same, if one of them is no whole identifier (there was no
   * commit before), or if it is told the same exchange again.
   *
   * @param headBefore the commit that was checked out before the commits of the other machine came
   *     in, what this machine has committed itself included
   * @param headAfter the one that is checked out now
   */
  public void received(String headBefore, String headAfter) {
    Optional<Range> range = Range.of(headBefore, headAfter);
    if (range.isEmpty() || range.equals(last())) {
      return;
    }
    kept.setValue(kept.getValue().with(range.get()));
    notes.remove(range.get());
    untold.add(range.get());
    look();
  }

  /**
   * Follows the folder that is open.
   *
   * @param now empty while none is, and while nothing is exchanged: then nothing is marked
   */
  public void follow(Optional<ChangesFolder> now) {
    ChangesFolder before = folder;
    folder = now.orElse(null);
    if (folder == null) {
      slot.cancel();
      notes.clear();
      show();
    } else if (before == null
        || !before.repository().equals(folder.repository())
        || !before.workspace().equals(folder.workspace())) {
      notes.clear();
      look();
    }
  }

  /** Looks for the notes of the exchanges that were not looked at yet. */
  private void look() {
    List<Range> wanted =
        kept.getValue().unopened().stream().filter(range -> !notes.containsKey(range)).toList();
    if (folder == null || wanted.isEmpty()) {
      show();
      return;
    }
    wanted.forEach(range -> openedMeanwhile.computeIfAbsent(range, _ -> new HashSet<>()));
    ChangesFolder looked = folder;
    slot.submit(
        () -> {
          Map<Range, Optional<List<ChangedNote>>> found = new LinkedHashMap<>();
          for (Range range : wanted) {
            found.put(range, brought(looked, range));
          }
          return found;
        },
        this::found,
        ExchangeNews::tell);
  }

  /** The notes of one exchange; empty if its commits cannot be read any more. */
  private static Optional<List<ChangedNote>> brought(ChangesFolder folder, Range range)
      throws GitException {
    try {
      // No repository there now is nothing for ever: the folder may be a disk that is away.
      return new ChangesReader(folder)
          .brought(range)
          .or(() -> {
            throw new Away();
          });
    } catch (GitException e) {
      if (e.kind() != GitException.Kind.UNREADABLE_ANSWER) {
        throw e;
      }
      tell(e);
      return Optional.empty();
    }
  }

  /** The repository is not there. */
  private static final class Away extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Away() {
      super(null, null, false, false);
    }
  }

  private void found(Map<Range, Optional<List<ChangedNote>>> found) {
    Set<Path> news = new HashSet<>();
    List<Range> lost = new ArrayList<>();
    found.forEach((range, all) -> {
      Set<Path> opened = openedMeanwhile.getOrDefault(range, Set.of());
      openedMeanwhile.remove(range);
      boolean isNew = untold.remove(range);
      if (all.isEmpty()) {
        lost.add(range);
        return;
      }
      if (isNew) {
        all.get().forEach(note -> news.add(note.file()));
      }
      notes.put(
          range,
          all.get().stream()
              .filter(note -> note.kind() != ChangedNote.Kind.DELETED)
              .map(ChangedNote::file)
              // The files may come later than the news, but not the other way round.
              .filter(file -> isNew || folder.files().containsKey(file))
              .filter(file -> !opened.contains(file) && !inSight.contains(file))
              .collect(Collectors.toCollection(LinkedHashSet::new)));
    });
    forget(lost);
    show();
    if (!news.isEmpty()) {
      onNews.accept(news.size());
    }
  }

  private static void tell(Throwable failure) {
    switch (failure) {
      case Away _ -> LOG.info("What another machine brought was not looked for: no repository");
      case GitException git ->
          LOG.warning("What another machine brought was not read: {0}", LogValue.code(git.kind()));
      default ->
          LOG.error("What another machine brought was not read: {0}", LogValue.type(failure));
    }
  }

  private void forget(List<Range> ranges) {
    ranges.forEach(notes::remove);
    if (!ranges.isEmpty()) {
      kept.setValue(kept.getValue().opened(ranges));
    }
  }

  /** Tells the notes that are marked, and forgets the exchanges that have none left. */
  private void show() {
    forget(
        notes.entrySet().stream()
            .filter(one -> one.getValue().isEmpty())
            .map(Map.Entry::getKey)
            .toList());
    Set<Path> all = new LinkedHashSet<>();
    notes.values().forEach(all::addAll);
    if (!all.equals(unopened.get())) {
      unopened.set(Set.copyOf(all));
    }
  }

  /** Follows which files have their text in sight: they are opened. */
  public void setInSight(Set<Path> files) {
    if (files.equals(inSight)) {
      return;
    }
    inSight = Set.copyOf(files);
    openedMeanwhile.values().forEach(opened -> opened.addAll(files));
    boolean changed = false;
    for (Set<Path> marked : notes.values()) {
      changed |= marked.removeAll(files);
    }
    if (changed) {
      show();
    }
  }

  /** Follows files that have another path. */
  public void moved(UnaryOperator<Path> move) {
    notes.replaceAll((_, files) ->
        files.stream().map(move).collect(Collectors.toCollection(LinkedHashSet::new)));
    show();
  }
}
