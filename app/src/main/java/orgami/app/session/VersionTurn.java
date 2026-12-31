package orgami.app.session;

import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncListener;
import orgami.engine.sync.SyncLook;
import orgami.engine.sync.SyncRequest;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.engine.sync.VersionName;
import orgami.engine.sync.VersionRhythm;
import orgami.engine.sync.VersionRhythm.Due;
import orgami.store.GitIndexLock;

/**
 * One turn of git: what is due, or what the user asks for, one part after the other. It has its own
 * {@link Knowledge}, which each part changes, so that the rhythm is asked again between two parts.
 * For the thread of git.
 *
 * <p>A commit and a send hold no write; the merge of a receive does, through the listener.
 */
final class VersionTurn {
  /** More than any turn needs: each part takes away the reason for it, or makes it wait. */
  private static final int MOST_PARTS = 8;

  /** What a turn works with. */
  record Ground(GitPreferences git, GitSync sync, SyncRequest request, SettingsReader reader) {}

  private final Ground ground;
  private final InstantSource clock;
  private final AtomicLong changes;
  private final SyncListener listener;
  private final Knowledge known;
  private final List<SyncResult> results = new ArrayList<>();

  /** What {@link #changes} was before git was last asked what has changed. */
  private long seen;

  /**
   * @param known changed by the turn; nobody else has it meanwhile
   * @param changes counts what is seen of changes, by another thread
   */
  VersionTurn(
      Ground ground,
      InstantSource clock,
      AtomicLong changes,
      SyncListener listener,
      Knowledge known) {
    this.ground = ground;
    this.clock = clock;
    this.changes = changes;
    this.listener = listener;
    this.known = known;
    this.seen = changes.get();
  }

  Knowledge known() {
    return known;
  }

  /** How many changes were seen before the last look. */
  long seen() {
    return seen;
  }

  /** All that git did, as one result; empty if it did nothing but look. */
  Optional<SyncResult> result() {
    return results.isEmpty() ? Optional.empty() : Optional.of(joined(results));
  }

  /** What each exchange of the turn brought, in order. */
  List<SyncResult.Arrival> arrivals() {
    return results.stream().map(SyncResult::arrival).flatMap(Optional::stream).toList();
  }

  // --- The turns --------------------------------------------------------------

  /**
   * Looks, then does what is due.
   *
   * @param mayExchange asked before each exchange
   */
  void due(boolean quitting, BooleanSupplier mayExchange) {
    look();
    for (int part = 0; part < MOST_PARTS && !Thread.currentThread().isInterrupted(); part++) {
      Set<Due> due = VersionRhythm.due(known.state(quitting), clock.instant(), ground.git());
      if (due.contains(Due.COMMIT)) {
        commit();
      } else if (due.isEmpty() || !mayExchange.getAsBoolean()) {
        return;
      } else if (due.contains(Due.RECEIVE)) {
        if (receive() && ground.git().push() && isToSend()) {
          // What the merge has made goes at once, whenever the last send was.
          send();
        }
      } else {
        send();
      }
    }
  }

  /**
   * Everything at once, because the user asks for it. The writes are held from the beginning.
   *
   * @return false if the repository has no remote, so that only a version was made
   */
  boolean everything() {
    Instant from = journalNow();
    Instant began = clock.instant();
    SyncResult result = settled(ground.sync().run(ground.request(), listener));
    boolean exchanged = failure(result).filter(reason -> reason == SyncFailure.NO_REMOTE).isEmpty();
    if (!exchanged) {
      results.clear();
      commit();
      return false;
    }
    learn(result, from, began);
    if (Knowledge.isAutomatic(ground.git())) {
      look();
    }
    return true;
  }

  /** Receives now, whatever the rhythm says, and sends what a merge by entries has joined. */
  void receiveNow() {
    if (receive() && ground.git().push() && isToSend()) {
      send();
    }
  }

  /** Ends a conflict as the user wants, then sends. */
  void resolve(NeedsChoice.Sides sides, Map<String, FileResolution> resolutions) {
    SyncResult result = ground.sync().resolve(ground.request(), sides, resolutions, listener);
    results.add(result);
    Optional<SyncFailure> failure = failure(result);
    if (failure.isEmpty()) {
      known.done(Due.RECEIVE, clock.instant());
    } else if (failure.get() == SyncFailure.STALE) {
      known.outdated();
    }
    look();
    if (failure.isEmpty() && ground.git().push()) {
      send();
    }
  }

  /** Makes a version with a name, whatever is known of git: the user is told what git says. */
  void mark(VersionName name) {
    Instant from = journalNow();
    Instant began = clock.instant();
    SyncResult result = ground.sync().mark(ground.request(), name.words());
    results.add(result);
    learnCommit(failure(result), from, began);
    if (Knowledge.isAutomatic(ground.git())) {
      look();
    }
  }

  // --- The parts --------------------------------------------------------------

  private void look() {
    seen = changes.get();
    known.looked(ground.sync().look(ground.request()), clock.instant());
  }

  /** Whether git cannot do its work at all: then a part has failed without being tried. */
  private Optional<SyncFailure> obstacle(Due due) {
    Optional<SyncLook> look = known.look();
    return look.flatMap(SyncLook::failure)
        .or(() -> due == Due.COMMIT ? Optional.empty() : look.flatMap(SyncLook::noExchange));
  }

  private void commit() {
    // Before git looks: what is written from now on is in the next commit, or in both.
    Instant from = journalNow();
    Instant began = clock.instant();
    Optional<SyncFailure> obstacle = obstacle(Due.COMMIT);
    if (obstacle.isPresent()) {
      known.failed(Due.COMMIT, began, obstacle.get());
      return;
    }
    SyncResult result = ground.sync().commit(ground.request(), listener);
    results.add(result);
    learnCommit(failure(result), from, began);
    look();
  }

  /** Returns whether something was merged. */
  private boolean receive() {
    Optional<SyncFailure> obstacle = obstacle(Due.RECEIVE);
    if (obstacle.isPresent()) {
      known.failed(Due.RECEIVE, clock.instant(), obstacle.get());
      return false;
    }
    SyncResult result = settled(ground.sync().receive(ground.request(), listener));
    learnReceive(failure(result), result);
    look();
    return failure(result).isEmpty()
        && result.steps().stream()
            .anyMatch(step ->
                step instanceof StepResult.Done(SyncStep name, _) && name == SyncStep.MERGE);
  }

  private void send() {
    Optional<SyncFailure> obstacle = obstacle(Due.SEND);
    if (obstacle.isPresent()) {
      known.failed(Due.SEND, clock.instant(), obstacle.get());
      return;
    }
    SyncResult result = ground.sync().send(ground.request(), listener);
    results.add(result);
    learnSend(failure(result));
    look();
  }

  private boolean isToSend() {
    return known.look().filter(look -> look.toSend() > 0).isPresent();
  }

  /**
   * Ends a conflict that is none by entries, since the user is asked nothing that orgami can
   * answer.
   */
  private SyncResult settled(SyncResult result) {
    results.add(result);
    Optional<NeedsChoice> choice = result.needsChoice();
    if (choice.isEmpty()) {
      return result;
    }
    Optional<Map<String, FileResolution>> alone = choice.get().byThemselves(ground.reader());
    if (alone.isEmpty()) {
      return result;
    }
    SyncResult merged =
        ground.sync().resolve(ground.request(), choice.get().sides(), alone.get(), listener);
    results.add(merged);
    return merged;
  }

  // --- What the parts tell ----------------------------------------------------

  /** Of a run that has every part: those before the one that failed did their work. */
  private void learn(SyncResult result, Instant from, Instant began) {
    Optional<SyncFailure> reason = failure(result);
    Optional<SyncStep> at = result.failure().map(StepResult.Failed::step);
    boolean ofCommit =
        at.filter(
                step -> step == SyncStep.STATUS || step == SyncStep.ADD || step == SyncStep.COMMIT)
            .isPresent();
    // A merge by entries that has failed began with a status of its own.
    if (ofCommit && results.size() == 1) {
      learnCommit(reason, from, began);
      return;
    }
    learnCommit(Optional.empty(), from, began);
    boolean ofPush = at.equals(Optional.of(SyncStep.PUSH));
    if (ground.git().pull()) {
      learnReceive(ofPush ? Optional.empty() : reason, result);
    }
    if (!ground.git().push() || reason.isPresent() && !ofPush) {
      return;
    }
    if (results.size() > 1) {
      // The merge by entries has sent nothing yet.
      send();
    } else {
      learnSend(reason);
    }
  }

  private void learnCommit(Optional<SyncFailure> failure, Instant from, Instant began) {
    if (failure.isPresent()) {
      known.failed(Due.COMMIT, clock.instant(), failure.get());
    } else {
      // When it began: what has changed since may not be in it.
      known.done(Due.COMMIT, began);
      known.committed(from);
    }
  }

  private void learnReceive(Optional<SyncFailure> failure, SyncResult result) {
    if (failure.isPresent()) {
      known.failed(Due.RECEIVE, clock.instant(), failure.get());
      result.needsChoice().ifPresent(known::needs);
    } else {
      known.done(Due.RECEIVE, clock.instant());
    }
  }

  private void learnSend(Optional<SyncFailure> failure) {
    if (failure.isPresent()) {
      known.failed(Due.SEND, clock.instant(), failure.get());
    } else {
      known.done(Due.SEND, clock.instant());
    }
  }

  private static Optional<SyncFailure> failure(SyncResult result) {
    return result.failure().map(StepResult.Failed::reason);
  }

  /** The journal has its own clock, and no more than milliseconds. */
  private static Instant journalNow() {
    return InstantSource.system().instant().truncatedTo(ChronoUnit.MILLIS);
  }

  /** The results of parts as one: of a step that came again, what it did last. */
  static SyncResult joined(List<SyncResult> results) {
    if (results.size() == 1) {
      return results.getFirst();
    }
    Map<SyncStep, StepResult> steps = new EnumMap<>(SyncStep.class);
    Set<Path> changed = new TreeSet<>();
    int others = 0;
    int leftAlone = 0;
    Optional<GitIndexLock.Removal> lock = Optional.empty();
    for (SyncResult result : results) {
      result.steps().forEach(step -> steps.merge(step.step(), step, VersionTurn::later));
      changed.addAll(result.changedFiles());
      others += result.otherChangedFiles();
      leftAlone = Math.max(leftAlone, result.leftAlone());
      lock = lock.or(result::lock);
    }
    // Of the failures that nothing has mended since, the last one is told, after all that was done.
    SyncResult last =
        results.reversed().stream()
            .filter(result -> result.failure().filter(steps::containsValue).isPresent())
            .findFirst()
            .orElseGet(results::getLast);
    List<StepResult> order = new ArrayList<>(steps.values());
    order.removeIf(StepResult.Failed.class::isInstance);
    last.failure().ifPresent(order::add);
    return new SyncResult(
        order,
        List.copyOf(changed),
        others,
        last.conflictedFiles(),
        last.blockingFiles(),
        leftAlone,
        lock,
        results.getFirst().inPart(),
        last.needsChoice(),
        results.reversed().stream().map(SyncResult::arrival).flatMap(Optional::stream).findFirst());
  }

  /** Each part has a status of its own, which finds nothing once the first one did. */
  private static StepResult later(StepResult before, StepResult now) {
    return now instanceof StepResult.NothingToDo && before instanceof StepResult.Done
        ? before
        : now;
  }
}
