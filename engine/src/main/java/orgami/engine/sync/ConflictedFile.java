package orgami.engine.sync;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.history.EntryMerge;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.Utf8;

/**
 * A file that git could not merge, with its versions. When one side has given the file another
 * name, the versions are those of the same file under its former name.
 *
 * @param path the name that git gives to it in the merged tree, relative to the top directory, with
 *     {@code /}
 * @param file as the workspace names it, or else a name under the repository
 * @param inWorkspace whether it is a file of the workspace
 * @param ancestor what both sides had; empty if both added the file, or if nothing sure is known
 * @param mine empty if my side does not have the file
 * @param theirs empty if the other side does not have it
 */
public record ConflictedFile(
    String path,
    Path file,
    boolean inWorkspace,
    Optional<Version> ancestor,
    Optional<Version> mine,
    Optional<Version> theirs) {
  /**
   * A content that is or was in the repository; never one that git has made for a conflict.
   *
   * @param bytes as the repository has them; not copied
   * @param text empty if they are no UTF-8
   */
  public record Version(byte[] bytes, Optional<String> text) {
    public Version {
      Objects.requireNonNull(bytes);
      Objects.requireNonNull(text);
    }

    static Version of(byte[] bytes) {
      return new Version(
          bytes,
          Utf8.decode(bytes) instanceof Utf8.Decoded.Valid valid
              ? Optional.of(valid.source().text())
              : Optional.empty());
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Version[" + bytes.length + "]";
    }
  }

  /** Describes neither the name nor the text. */
  @Override
  public String toString() {
    return "ConflictedFile[inWorkspace=" + inWorkspace + "]";
  }

  /**
   * Merges the versions by entries. A file that is not of the workspace, that one side does not
   * have, or that is no text, is whole. If both sides added the file, it has an empty ancestor.
   */
  public EntryMerge merge(SettingsReader settings) {
    Optional<String> before =
        ancestor.isEmpty() ? Optional.of("") : ancestor.flatMap(Version::text);
    Optional<String> here = mine.flatMap(Version::text);
    Optional<String> there = theirs.flatMap(Version::text);
    return inWorkspace && before.isPresent() && here.isPresent() && there.isPresent()
        ? EntryMerge.of(before.get(), here.get(), there.get(), settings, file)
        : EntryMerge.whole();
  }

  /**
   * Turns the end of {@link #merge} into what {@link GitSync#resolve} takes; empty if a choice is
   * missing or the text was refused.
   */
  public static Optional<FileResolution> resolution(EntryMerge.Resolution end) {
    return switch (end) {
      case EntryMerge.Resolved(String text) ->
          Optional.of(new FileResolution.Merged(Utf8.encode(text)));
      case EntryMerge.WholeFile(EntryMerge.Choice side) ->
          Optional.of(
              side == EntryMerge.Choice.MINE
                  ? new FileResolution.TakeMine()
                  : new FileResolution.TakeTheirs());
      case EntryMerge.MissingChoice _, EntryMerge.ContentRefused _ -> Optional.empty();
    };
  }

  /** The resolution if there is nothing to choose; empty if the user has to. */
  Optional<FileResolution> byItself(SettingsReader settings) {
    if (ancestor.isEmpty() && (mine.isEmpty() || theirs.isEmpty())) {
      // One side alone has it: only its place was in question.
      return Optional.of(
          mine.isPresent() ? new FileResolution.TakeMine() : new FileResolution.TakeTheirs());
    }
    if (mine.isEmpty() && theirs.isEmpty()) {
      return Optional.of(new FileResolution.Deletion());
    }
    EntryMerge merge = merge(settings);
    return merge.clean() ? resolution(merge.resolve(Map.of())) : Optional.empty();
  }
}
