package orgami.engine.sync;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.settings.SettingsReader;

/**
 * What git could not merge by itself, as a rehearsal has found it. Nothing in the repository has
 * changed. It has the text of the user: keep it in memory only.
 *
 * @param files those in conflict, each once; all the others merge by themselves
 */
public record NeedsChoice(Sides sides, List<ConflictedFile> files) {
  /**
   * The commits that were merged in the rehearsal, by their identifiers.
   *
   * @param head the commit checked out
   * @param upstream that of the branch followed, as last received
   * @param base the ancestor that both have; one of them if there are several
   */
  public record Sides(String head, String upstream, Optional<String> base) {
    public Sides {
      Objects.requireNonNull(head);
      Objects.requireNonNull(upstream);
      Objects.requireNonNull(base);
    }
  }

  public NeedsChoice {
    Objects.requireNonNull(sides);
    files = List.copyOf(files);
  }

  /**
   * Resolves the conflicts of git that are none by entries, for {@link GitSync#resolve}.
   *
   * @return a resolution for each file by its {@link ConflictedFile#path}; empty if one of them
   *     needs the user
   */
  public Optional<Map<String, FileResolution>> byThemselves(SettingsReader settings) {
    Map<String, FileResolution> resolutions = new LinkedHashMap<>();
    for (ConflictedFile file : files) {
      Optional<FileResolution> resolution = file.byItself(settings);
      if (resolution.isEmpty()) {
        return Optional.empty();
      }
      resolutions.put(file.path(), resolution.get());
    }
    return Optional.of(resolutions);
  }
}
