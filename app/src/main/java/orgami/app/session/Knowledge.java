package orgami.app.session;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.preferences.GitPreferences.Rhythm;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncLook;
import orgami.engine.sync.VersionRhythm;
import orgami.engine.sync.VersionRhythm.Attempt;
import orgami.engine.sync.VersionRhythm.Due;
import orgami.engine.sync.VersionRhythm.Result;

/**
 * What the session knows of a repository, from which the rhythm says what is due and the status bar
 * what there is to say. It can be changed; one thread has it at a time, and hands on a {@link
 * #copy}.
 */
final class Knowledge {
  /** How often in a row something may fail before the user is told, if it can pass by itself. */
  private static final int PATIENCE = 3;

  /** A failure, and how many times in a row its step has failed. */
  private record Trouble(SyncFailure reason, int times) {}

  /** Null before the first one. */
  private SyncLook look;

  private Optional<Instant> lastChange = Optional.empty();
  private boolean changesWait;
  private final Map<Due, Attempt> attempts = new EnumMap<>(Due.class);
  private final Map<Due, Trouble> troubles = new EnumMap<>(Due.class);
  private int networkFailures;
  private Optional<Instant> lastExchange = Optional.empty();
  private Optional<NeedsChoice> conflict = Optional.empty();

  /** Whether a side of the conflict has moved: it has to be looked for again. */
  private boolean moved;

  /** From when on the writes are in no commit, by the clock of the journal. */
  private Optional<Instant> uncommitted = Optional.empty();

  Knowledge copy() {
    Knowledge copy = new Knowledge();
    copy.look = look;
    copy.lastChange = lastChange;
    copy.changesWait = changesWait;
    copy.attempts.putAll(attempts);
    copy.troubles.putAll(troubles);
    copy.networkFailures = networkFailures;
    copy.lastExchange = lastExchange;
    copy.conflict = conflict;
    copy.moved = moved;
    copy.uncommitted = uncommitted;
    return copy;
  }

  Optional<SyncLook> look() {
    return Optional.ofNullable(look);
  }

  Optional<NeedsChoice> conflict() {
    return conflict;
  }

  /** What the rhythm wants to know. */
  VersionRhythm.State state(boolean quitting) {
    return new VersionRhythm.State(
        lastChange,
        changesWait,
        Optional.ofNullable(attempts.get(Due.COMMIT)),
        look == null ? 0 : look.toSend(),
        Optional.ofNullable(attempts.get(Due.RECEIVE)),
        Optional.ofNullable(attempts.get(Due.SEND)),
        networkFailures,
        conflict.isPresent() && !moved,
        quitting);
  }

  /** From when on writes are to be told of in the next commit; empty if nothing is known. */
  Optional<Instant> uncommitted() {
    return uncommitted.or(() -> look().flatMap(SyncLook::headTime));
  }

  /** A file of the folder is another one. */
  void changed(Instant now) {
    lastChange = Optional.of(now);
    changesWait = true;
  }

  /** Takes over what was changed while somebody else had the copy that this is. */
  void addChanges(Knowledge meanwhile) {
    lastChange =
        Stream.of(lastChange, meanwhile.lastChange)
            .flatMap(Optional::stream)
            .max(Instant::compareTo);
    changesWait = true;
  }

  /**
   * What git says counts more than what was seen: a file may have changed unseen, or be as it was.
   */
  void looked(SyncLook found, Instant now) {
    if (found.failure().isPresent()) {
      if (look == null || !isPassing(found)) {
        look = found;
      }
      return;
    }
    look = found;
    changesWait = found.changed() > 0;
    Attempt last = attempts.get(Due.COMMIT);
    if (!changesWait) {
      troubles.remove(Due.COMMIT);
    } else if (last != null
        && last.result() == Result.OK
        && lastChange.stream().allMatch(last.at()::isAfter)) {
      lastChange = Optional.of(now);
    }
    moved |= conflict.filter(choice -> !found.isAt(choice.sides())).isPresent();
  }

  /** Something was tried and is done, or there was nothing to do. */
  void done(Due due, Instant at) {
    attempts.put(due, new Attempt(at, Result.OK));
    troubles.remove(due);
    if (due != Due.COMMIT) {
      networkFailures = 0;
      lastExchange = Optional.of(at);
    }
    if (due == Due.RECEIVE) {
      conflict = Optional.empty();
      moved = false;
    }
  }

  void failed(Due due, Instant at, SyncFailure reason) {
    Result result = resultOf(reason);
    attempts.put(due, new Attempt(at, result));
    Trouble before = troubles.get(due);
    troubles.put(due, new Trouble(reason, before == null ? 1 : before.times() + 1));
    if (due != Due.COMMIT) {
      networkFailures = result == Result.NO_NETWORK ? networkFailures + 1 : 0;
    }
  }

  void needs(NeedsChoice choice) {
    conflict = Optional.of(choice);
    moved = false;
  }

  /** The two sides are no longer those of the conflict: another receive has to tell. */
  void outdated() {
    moved = conflict.isPresent();
  }

  /**
   * @param from an instant before git was asked what has changed
   */
  void committed(Instant from) {
    uncommitted = Optional.of(from);
  }

  /** What a failure means for the rhythm. */
  static Result resultOf(SyncFailure failure) {
    return switch (failure) {
      // A command that asks the remote takes too long when nothing answers.
      case REMOTE_UNREACHABLE, TIMEOUT -> Result.NO_NETWORK;
      case NEEDS_CHOICE -> Result.CONFLICT;
      case GIT_NOT_FOUND,
          NO_DIRECTORY,
          NOT_A_REPOSITORY,
          INSIDE_ANOTHER_REPOSITORY,
          OUTSIDE_WORKSPACE,
          ALREADY_RUNNING,
          NO_BRANCH,
          NO_REMOTE,
          NO_UPSTREAM,
          FORCED_PUSH_CONFIGURED,
          CONFLICT,
          UNFINISHED_OPERATION,
          LOCAL_CHANGES_IN_THE_WAY,
          MERGE_BY_HAND,
          OLD_GIT,
          HELD_BY_ANOTHER_PROGRAM,
          MERGE_CUT_SHORT,
          STALE,
          MISSING_CHOICE,
          CONTENT_REFUSED,
          DRY_RUN,
          AUTHENTICATION,
          PUSH_REJECTED,
          PUSH_REFUSED_BY_REMOTE,
          IDENTITY_MISSING,
          COMMIT_REFUSED,
          LOCKED,
          INTERRUPTED,
          UNREADABLE_ANSWER,
          GIT_FAILED ->
          Result.FAILED;
    };
  }

  private static boolean isPassing(SyncLook look) {
    return look.failure().filter(Knowledge::passes).isPresent();
  }

  /** Whether a failure can pass without the user. */
  private static boolean passes(SyncFailure failure) {
    return switch (failure) {
      case ALREADY_RUNNING,
          HELD_BY_ANOTHER_PROGRAM,
          INTERRUPTED,
          LOCAL_CHANGES_IN_THE_WAY,
          LOCKED,
          PUSH_REJECTED,
          REMOTE_UNREACHABLE,
          STALE,
          TIMEOUT ->
          true;
      default -> false;
    };
  }

  /** Where the versions stand, for the user. */
  Standing standing(GitPreferences git) {
    boolean exchanges = git.sync() == Rhythm.AUTO && (git.pull() || git.push());
    Optional<SyncFailure> own =
        look().flatMap(SyncLook::failure).or(() -> trouble(Due.COMMIT, git));
    Optional<SyncFailure> none = look().flatMap(SyncLook::noExchange);
    Optional<SyncFailure> ofExchange =
        !exchanges
            ? Optional.empty()
            : none.filter(reason -> reason != SyncFailure.NO_REMOTE)
                .or(() -> trouble(Due.RECEIVE, git))
                .or(() -> trouble(Due.SEND, git));
    Optional<SyncFailure> trouble = own.or(() -> ofExchange);
    Standing.Kind kind;
    if (!isAutomatic(git)) {
      // The window then says what became of the last run, as nobody looks between two of them.
      return Standing.UNKNOWN;
    } else if (conflict.isPresent()) {
      kind = Standing.Kind.NEEDS_CHOICE;
      trouble = Optional.empty();
    } else if (look == null || isPassing(look)) {
      kind = Standing.Kind.UNKNOWN;
      trouble = Optional.empty();
    } else if (own.isPresent() || ofExchange.filter(reason -> !isOfPush(reason)).isPresent()) {
      kind = Standing.Kind.NOT_READY;
    } else if (none.equals(Optional.of(SyncFailure.NO_REMOTE))) {
      kind = Standing.Kind.HERE_ONLY;
      trouble = Optional.empty();
    } else if (networkFailures > 0) {
      kind = Standing.Kind.NO_NETWORK;
    } else if (look.toReceive() > 0) {
      kind = Standing.Kind.TO_RECEIVE;
    } else if (look.toSend() > 0) {
      kind = Standing.Kind.TO_SEND;
    } else {
      kind = Standing.Kind.UP_TO_DATE;
    }
    return new Standing(
        kind,
        look == null ? 0 : look.changed(),
        look == null ? 0 : look.toSend(),
        look == null ? 0 : look.toReceive(),
        trouble,
        lastExchange,
        Optional.empty());
  }

  static boolean isAutomatic(GitPreferences git) {
    return git.commit() == Rhythm.AUTO || git.sync() == Rhythm.AUTO && (git.pull() || git.push());
  }

  private static boolean isOfPush(SyncFailure reason) {
    return reason == SyncFailure.PUSH_REFUSED_BY_REMOTE || reason == SyncFailure.PUSH_REJECTED;
  }

  /** The failure of a step that asks something of the user. */
  private Optional<SyncFailure> trouble(Due due, GitPreferences git) {
    Trouble trouble = troubles.get(due);
    if (trouble == null
        || trouble.reason() == SyncFailure.NEEDS_CHOICE
        || trouble.reason() == SyncFailure.NO_REMOTE
        || due != Due.COMMIT && resultOf(trouble.reason()) == Result.NO_NETWORK) {
      return Optional.empty();
    }
    boolean told =
        !passes(trouble.reason())
            || trouble.times() >= PATIENCE
            // Nothing of orgami will put these out of the way.
            || trouble.reason() == SyncFailure.LOCAL_CHANGES_IN_THE_WAY
                && (git.commit() == Rhythm.MANUAL || look != null && look.changed() == 0)
            || trouble.reason() == SyncFailure.PUSH_REJECTED && !git.pull();
    return told ? Optional.of(trouble.reason()) : Optional.empty();
  }
}
