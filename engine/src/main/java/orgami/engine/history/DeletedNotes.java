package orgami.engine.history;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.git.Commit;
import orgami.engine.git.DeletedFile;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.sync.WorkspaceFiles;
import orgami.store.WorkspaceSettings;

/** Finds the notes that were deleted. */
public final class DeletedNotes {
  /**
   * A note that a commit deleted and that is not there.
   *
   * @param file where it was, as the workspace names it; nothing is there now
   * @param commit the one that deleted it; its instant is the date of the deletion
   * @param last the last version, in the commit before
   */
  public record DeletedNote(Path file, Commit commit, NotePlace.InCommit last) {
    /** Without the name of the file. */
    @Override
    public String toString() {
      return "DeletedNote[" + commit + "]";
    }
  }

  private DeletedNotes() {}

  /**
   * Lists the files of the workspace, its archives included, that a commit deleted and that are not
   * there now, the last deleted first. Each is there once, with its last deletion. A renamed note
   * is not deleted, nor is one whose deletion is not committed yet.
   *
   * <p>Goes through the whole history, so it may take seconds.
   */
  public static List<DeletedNote> of(Repository repository, WorkspaceSettings workspace)
      throws GitException {
    WorkspaceFiles files = new WorkspaceFiles(repository.top(), repository.top(), workspace);
    if (files.isEmpty()) {
      return List.of();
    }
    List<DeletedNote> notes = new ArrayList<>();
    Set<Path> seen = new HashSet<>();
    try (Listing<DeletedFile> deleted = repository.deleted(List.of(repository.top()))) {
      for (Optional<DeletedFile> next = deleted.next(); next.isPresent(); next = deleted.next()) {
        DeletedFile one = next.get();
        Optional<Path> file = files.inWorkspace(one.path());
        if (file.isPresent()
            && seen.add(file.get())
            && !Files.exists(file.get(), LinkOption.NOFOLLOW_LINKS)) {
          notes.add(
              new DeletedNote(
                  file.get(), one.commit(), new NotePlace.InCommit(one.before(), one.path())));
        }
      }
    }
    return List.copyOf(notes);
  }
}
