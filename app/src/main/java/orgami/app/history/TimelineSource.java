package orgami.app.history;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.app.session.HistoryAccess;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.Timeline;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;

/** The versions that git and the backups of orgami have. Looking writes nothing. */
public final class TimelineSource implements VersionSource {
  private static final Duration FOR_THE_NAME = Duration.ofSeconds(30);

  private final Optional<Repository> repository;
  private final Timeline timeline;
  private final Optional<Limit> limit;

  private TimelineSource(
      Optional<Repository> repository, Timeline timeline, Optional<Limit> limit) {
    this.repository = repository;
    this.timeline = timeline;
    this.limit = limit;
  }

  /**
   * Looks for the repository of a note, and makes the source. Not for the JavaFX thread.
   *
   * @throws GitException if git gives no answer in time
   */
  public static VersionSource of(
      Path note, HistoryAccess access, HistoryPreferences preferences, InstantSource clock)
      throws GitException {
    Path directory = Objects.requireNonNull(access.vault().realPath(note).getParent());
    while (!Files.isDirectory(directory) && directory.getParent() != null) {
      directory = directory.getParent();
    }
    Optional<Limit> limit = Optional.empty();
    Optional<Repository> repository = Optional.empty();
    switch (Repository.find(access.git(), directory)) {
      case Repository.Search.Found(Repository found) -> repository = Optional.of(found);
      case Repository.Search.None(Repository.Reason reason) ->
          limit =
              switch (reason) {
                case NO_GIT -> Optional.of(Limit.NO_GIT);
                case UNREADABLE_ANSWER -> Optional.of(Limit.GIT_UNREADABLE);
                case NOT_A_REPOSITORY, BARE -> Optional.empty();
              };
    }
    try {
      Predicate<String> isMine =
          repository.isPresent() ? isMine(access.git().apply(directory)) : _ -> false;
      Timeline timeline =
          Timeline.of(
              note,
              repository,
              access.vault(),
              new Timeline.Settings(
                  isMine, Optional.of(access.names()::isNamed), preferences, clock));
      return new TimelineSource(repository, timeline, limit);
    } catch (GitException e) {
      repository.ifPresent(Repository::close);
      throw e;
    }
  }

  /** Whether a name is the one that git gives to the commits that are made here. */
  private static Predicate<String> isMine(GitProcess git) throws GitException {
    GitProcess.Answer answer = git.run(FOR_THE_NAME, List.of("config", "--get", "user.name"));
    String mine = answer.output().strip();
    return answer.exitCode() == 0 && !mine.isEmpty() ? mine::equals : _ -> false;
  }

  @Override
  public boolean isInRepository() {
    return timeline.source() == Timeline.Source.REPOSITORY;
  }

  @Override
  public Optional<Limit> limit() {
    return timeline.backupsUnreadable() ? Optional.of(Limit.BACKUPS_UNREADABLE) : limit;
  }

  @Override
  public List<Version> next(int count) throws GitException {
    return timeline.next(count);
  }

  @Override
  public TextContent text(VersionId version) throws GitException {
    return timeline.text(version);
  }

  @Override
  public void close() {
    timeline.close();
    repository.ifPresent(Repository::close);
  }
}
