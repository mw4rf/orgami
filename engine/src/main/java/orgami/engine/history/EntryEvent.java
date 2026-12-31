package orgami.engine.history;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.git.Commit;

/**
 * One thing that happened to an entry.
 *
 * @param commit the commit that did it; empty for now: a change that is in no commit yet
 * @param path the file that has the entry after it, as {@link Commit} names files: relative to the
 *     top of the repository, with {@code /}
 */
public record EntryEvent(Optional<Commit> commit, String path, What what) {
  /** What happened. */
  public sealed interface What {
    /**
     * The entry is there, and was not just before. One that was deleted and brought back into the
     * same file is made again.
     */
    record Made() implements What {}

    /**
     * Something of the entry changed.
     *
     * @param fact a {@code State}, {@code Priority}, {@code Tags}, {@code Planned}, {@code Title}
     *     or {@code Body}, and no other
     */
    record Changed(EntryFact fact) implements What {
      public Changed {
        if (!isTold(fact)) {
          throw new IllegalArgumentException("not an event");
        }
      }

      /** Whether a fact is an event of its own. Properties, the log and the level are not. */
      static boolean isTold(EntryFact fact) {
        return switch (fact) {
          case EntryFact.State _,
              EntryFact.Priority _,
              EntryFact.Tags _,
              EntryFact.Planned _,
              EntryFact.Title _,
              EntryFact.Body _ ->
              true;
          case EntryFact.Property _, EntryFact.Level _, EntryFact.Moved _, EntryFact.Log _ -> false;
        };
      }
    }

    /**
     * The entry is at another place.
     *
     * @param fromFile the path of the file that it came from; empty if it stayed in its file
     * @param from the titles from the first level down to its former parent
     * @param to the same of its parent now; equal to {@code from} within one file if the entry
     *     changed its place among its neighbours
     */
    record Moved(Optional<String> fromFile, List<String> from, List<String> to) implements What {
      public Moved {
        Objects.requireNonNull(fromFile);
        from = List.copyOf(from);
        to = List.copyOf(to);
      }

      /** Without the titles and the path. */
      @Override
      public String toString() {
        return fromFile.isPresent() ? "Moved[file]" : "Moved[]";
      }
    }
  }

  public EntryEvent {
    Objects.requireNonNull(commit);
    Objects.requireNonNull(path);
    Objects.requireNonNull(what);
  }

  /** When it was written; empty for now. */
  public Optional<Instant> instant() {
    return commit.map(Commit::instant);
  }

  /** The name of who wrote it, text of the user; empty for now. */
  public Optional<String> author() {
    return commit.map(Commit::author);
  }

  /** Without the path. */
  @Override
  public String toString() {
    return "EntryEvent[" + commit.map(Commit::toString).orElse("now") + ", " + what + "]";
  }
}
