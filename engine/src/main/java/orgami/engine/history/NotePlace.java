package orgami.engine.history;

import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.text.SourceText;

/** Where one version of a note is to be read. */
public sealed interface NotePlace {
  /** There was no note. */
  record Nothing() implements NotePlace {}

  /**
   * A file of a commit.
   *
   * @param commit its whole identifier
   * @param path the name that the file has there, relative to the top, with {@code /}
   */
  record InCommit(String commit, String path) implements NotePlace {
    public InCommit {
      Objects.requireNonNull(commit);
      Objects.requireNonNull(path);
    }

    /** Without the path. */
    @Override
    public String toString() {
      return "InCommit[" + commit + "]";
    }
  }

  /**
   * The file as the workspace has it.
   *
   * @param text empty if the workspace could not read it as text
   */
  record Working(Optional<SourceText> text) implements NotePlace {
    public Working {
      Objects.requireNonNull(text);
    }

    /** Without the text. */
    @Override
    public String toString() {
      return "Working[]";
    }
  }
}
