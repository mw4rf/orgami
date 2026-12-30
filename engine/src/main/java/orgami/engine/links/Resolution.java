package orgami.engine.links;

import java.nio.file.Path;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.text.Span;

/** Where a link leads. Immutable. */
public sealed interface Resolution {

  /** The link leads into a file of the workspace. */
  sealed interface Found extends Resolution {
    Path file();

    /**
     * Returns the entry that the link leads to, or that holds the place it leads to; nothing for a
     * whole file or a place before the first headline.
     */
    Optional<EntryInfo> entry();

    /** Returns the offset in the text of the file where the cursor goes. */
    int offset();
  }

  /** The link leads to an entry: by its identifier, its custom identifier or its title. */
  record ToEntry(EntryInfo target) implements Found {
    @Override
    public Path file() {
      return target.file().path();
    }

    @Override
    public Optional<EntryInfo> entry() {
      return Optional.of(target);
    }

    @Override
    public int offset() {
      return target.entry().span().start();
    }
  }

  /** The link leads to a file as a whole: by its path, or by an identifier before any headline. */
  record ToFile(Path file) implements Found {
    @Override
    public Optional<EntryInfo> entry() {
      return Optional.empty();
    }

    @Override
    public int offset() {
      return 0;
    }
  }

  /**
   * The link leads to a place that is not an entry.
   *
   * @param span the target with its angle brackets, the line {@code #+NAME:}, or the line that the
   *     link numbers, which is empty after the end of the text
   */
  record ToPlace(Path file, Optional<EntryInfo> entry, Kind kind, Span span) implements Found {
    /** What is at the place. */
    public enum Kind {
      /** {@code <<target>>}. */
      TARGET,
      /** A line {@code #+NAME:} above the element that it names. */
      NAME,
      /** A line given by its number. */
      LINE
    }

    @Override
    public int offset() {
      return span.start();
    }
  }

  /**
   * The link leads out of Org: there is nothing to resolve.
   *
   * @param type the type in lower case, such as {@code https}
   * @param path what follows the type and its colon
   */
  record External(String type, String path) implements Resolution {
    /** Without the path: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "External[type=" + type + "]";
    }
  }

  /**
   * The link leads nowhere that orgami knows.
   *
   * @param path the file that a link to a file names, absolute if the workspace is; nothing for the
   *     other links, and for a path that cannot be read
   */
  record Unresolved(Reason reason, Optional<Path> path) implements Resolution {
    /** Why a link is not resolved. */
    public enum Reason {
      /** No entry and no file has the identifier. */
      NO_SUCH_ID,
      /** Several entries or files have the identifier. */
      DUPLICATE_ID,
      /** No entry of the file has the {@code CUSTOM_ID}. */
      NO_SUCH_CUSTOM_ID,
      /** No entry has the title that follows a star. */
      NO_SUCH_HEADING,
      /** There is no target, no name and no title with this text. */
      NO_SUCH_TARGET,
      /** The path is in no folder of the workspace. It may well exist. */
      OUTSIDE_WORKSPACE,
      /**
       * The path is in a folder of the workspace, whose files do not include it: it is missing,
       * left out by the preferences, not readable, a directory, or no Org file.
       */
      NOT_A_WORKSPACE_FILE,
      /**
       * No file has the path as written, and several differ from it only by the letter case or by
       * the composition of accents.
       */
      SEVERAL_FILES_ALIKE,
      /** The abbreviation of a line {@code #+LINK:} names a function, which orgami does not run. */
      COMPUTED_ABBREVIATION,
      /** The search is empty, a regular expression or a reference to a line of code. */
      UNSUPPORTED_SEARCH
    }

    static Unresolved of(Reason reason) {
      return new Unresolved(reason, Optional.empty());
    }
  }
}
