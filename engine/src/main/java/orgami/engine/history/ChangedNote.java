package orgami.engine.history;

import java.nio.file.Path;
import java.util.Optional;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * A note that is not the same at two moments. What changed in it is read and compared only when
 * asked for, each time anew: that waits for git, so it does not belong on the thread of the
 * interface. It may be asked for by any thread until the repository is closed.
 */
public final class ChangedNote {
  /** What became of the note. */
  public enum Kind {
    CHANGED,
    /** It was not there before. */
    MADE,
    /** It has another name, and perhaps another text too. */
    RENAMED,
    DELETED
  }

  /** Both versions, read, and what changed between them. */
  record Comparison(OrgFile earlier, OrgFile later, NoteChanges changes) {}

  private final Repository repository;
  private final SettingsReader settings;
  private final Kind kind;
  private final Path file;
  private final Optional<Path> formerFile;
  private final NotePlace before;
  private final NotePlace after;

  private ChangedNote(
      Repository repository,
      SettingsReader settings,
      Kind kind,
      Path file,
      Optional<Path> formerFile,
      NotePlace before,
      NotePlace after) {
    this.repository = repository;
    this.settings = settings;
    this.kind = kind;
    this.file = file;
    this.formerFile = formerFile;
    this.before = before;
    this.after = after;
  }

  /**
   * Describes a note by its two versions.
   *
   * @param formerFile the name that the workspace gives to the file of {@code before}; empty if
   *     there was none, or it was no file of the workspace, which is the same here
   * @param file as {@code formerFile}, for {@code after}
   * @return nothing if the workspace had no such note at either moment
   */
  static Optional<ChangedNote> of(
      Repository repository,
      SettingsReader settings,
      Optional<Path> formerFile,
      NotePlace before,
      Optional<Path> file,
      NotePlace after) {
    if (file.isEmpty()) {
      return formerFile.map(former ->
          new ChangedNote(
              repository,
              settings,
              Kind.DELETED,
              former,
              Optional.empty(),
              before,
              new NotePlace.Nothing()));
    }
    if (formerFile.isEmpty()) {
      return Optional.of(
          new ChangedNote(
              repository,
              settings,
              Kind.MADE,
              file.get(),
              Optional.empty(),
              new NotePlace.Nothing(),
              after));
    }
    boolean renamed = !formerFile.equals(file);
    return Optional.of(
        new ChangedNote(
            repository,
            settings,
            renamed ? Kind.RENAMED : Kind.CHANGED,
            file.get(),
            renamed ? formerFile : Optional.empty(),
            before,
            after));
  }

  public Kind kind() {
    return kind;
  }

  /** Returns the file as the workspace names it; of a deleted note, the one it was. */
  public Path file() {
    return file;
  }

  /** Returns the file that a renamed note was; empty for every other kind. */
  public Optional<Path> formerFile() {
    return formerFile;
  }

  /** Returns the earlier version; {@code Nothing} for a note that was made. */
  public NotePlace before() {
    return before;
  }

  /** Returns the later version; {@code Nothing} for a note that was deleted. */
  public NotePlace after() {
    return after;
  }

  /**
   * Compares the two versions. A note that was made or deleted is compared with an empty text.
   *
   * @return nothing if one of them is no text, or too large to be read
   */
  public Optional<NoteChanges> changes() throws GitException {
    return compare().map(Comparison::changes);
  }

  Optional<Comparison> compare() throws GitException {
    Optional<SourceText> earlier = read(repository, before);
    Optional<SourceText> later = read(repository, after);
    if (earlier.isEmpty() || later.isEmpty()) {
      return Optional.empty();
    }
    OrgFile one = settings.read(file, earlier.get());
    OrgFile other = settings.read(file, later.get());
    return Optional.of(new Comparison(one, other, NoteChanges.between(one, other)));
  }

  /** Reads a version; empty if it is no text or too large. {@code Nothing} is the empty text. */
  static Optional<SourceText> read(Repository repository, NotePlace place) throws GitException {
    return switch (place) {
      case NotePlace.Nothing _ -> Optional.of(SourceText.of(""));
      case NotePlace.Working(var text) -> text;
      case NotePlace.InCommit(var commit, var path) ->
          repository.text(commit, path) instanceof TextContent.Found(var source)
              ? Optional.of(source)
              : Optional.empty();
    };
  }

  /** Without the names of the files. */
  @Override
  public String toString() {
    return "ChangedNote[" + kind + "]";
  }
}
