package orgami.app.shell;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.app.controls.BannerBar;
import orgami.app.model.EntryMatches;
import orgami.app.model.Followed;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.Concern;
import orgami.app.write.Outcome.Finished;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.OrgText;
import orgami.store.WriteResult;

/**
 * Finds the entries of the refusals in sight again when their files change, and takes a refusal
 * away once its entry was changed after all, or went away with a write of orgami. Used on the
 * JavaFX Application Thread.
 */
final class RefusalFollower {
  private static final Log LOG = Log.of(RefusalFollower.class);

  private final BannerBar banners;
  private final Background.Slot slot;
  private SessionState state;

  /** What happened, the oldest first: a write is judged with the entries as it has left them. */
  private final Deque<Runnable> events = new ArrayDeque<>();

  /** Whether the entries are being looked for. */
  private boolean looking;

  RefusalFollower(BannerBar banners, Background background, SessionState state) {
    this.banners = banners;
    this.slot = background.slot();
    this.state = state;
    // A new one may be about a file as it was before.
    banners.keptProperty().addListener((_, _, _) -> follow(this.state));
  }

  void follow(SessionState now) {
    state = now;
    after(() -> look(now));
  }

  /**
   * Takes note of a write that was made.
   *
   * @param concern what it was for
   */
  void wrote(Finished finished, Concern concern) {
    if (finished.result() instanceof WriteResult.Written written) {
      settled(concern, Optional.of(finished.file()));
      if (written.snapshot().content() instanceof OrgText text) {
        after(() -> banners.clearGone(finished.file(), text.document().text()));
      }
    }
  }

  /**
   * Takes note that a command has done all that it was asked for.
   *
   * @param file the one that was changed, if there is one
   */
  void settled(Concern concern, Optional<Path> file) {
    after(() -> banners.clearSettled(concern, file));
  }

  private void after(Runnable event) {
    events.add(event);
    next();
  }

  private void next() {
    while (!looking && !events.isEmpty()) {
      events.poll().run();
    }
  }

  private void look(SessionState now) {
    List<Followed.One> changed =
        banners.followed().stream()
            .flatMap(followed -> followed.entries().stream())
            .filter(one -> !one.isMissing())
            .filter(one ->
                outline(now, one).filter(file -> file.file() != one.now().file()).isPresent())
            .toList();
    if (changed.isEmpty()) {
      return;
    }
    looking = true;
    List<EntryInfo> before = changed.stream().map(Followed.One::now).toList();
    List<FileOutline> files =
        changed.stream().map(one -> outline(now, one).orElseThrow()).distinct().toList();
    slot.submit(
        () -> found(before, files),
        found -> {
          for (Followed.One one : changed) {
            Concern.Designated entry = found.get(one.now());
            if (entry != null) {
              one.become(entry);
            } else {
              one.miss(outline(now, one).orElseThrow().file().document().text());
            }
          }
          looking = false;
          next();
        },
        failure -> {
          LOG.error("The entries of a refusal were not found: {0}", LogValue.type(failure));
          looking = false;
          next();
        });
  }

  private static Optional<FileOutline> outline(SessionState now, Followed.One one) {
    return now.content().outline(one.now().file().path());
  }

  private static Map<EntryInfo, Concern.Designated> found(
      List<EntryInfo> before, List<FileOutline> files) {
    EntryMatches matches = EntryMatches.between(before, files);
    Map<EntryInfo, Concern.Designated> found = new IdentityHashMap<>();
    for (EntryInfo entry : before) {
      matches
          .now(entry)
          .map(SelectedEntry::new)
          .map(Concern::designated)
          .ifPresent(now -> found.put(entry, now));
    }
    return found;
  }
}
