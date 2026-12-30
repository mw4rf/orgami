package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** What a {@link FileCommand} would do. Nothing was written, not even in the application folder. */
public sealed interface FilePreview {
  /**
   * The operation itself is possible.
   *
   * @param from the file or the folder; that of the workspace for a restoration
   * @param to where it would go; empty if that is the trash
   * @param files the files of the workspace that would go with it, by their present paths
   * @param others all else that would go with the folder, folders left out, by the same
   * @param warnings what the user should know before
   * @param writes what each request would do, in the order of the command
   */
  record Change(
      Path from,
      Optional<Path> to,
      List<Path> files,
      List<Path> others,
      List<WritePolicy.Reason> warnings,
      List<Write> writes)
      implements FilePreview {
    public Change {
      Objects.requireNonNull(from);
      Objects.requireNonNull(to);
      files = List.copyOf(files);
      others = List.copyOf(others);
      warnings = List.copyOf(warnings);
      writes = List.copyOf(writes);
    }

    /** Whether the command would be made: it is not if one of its writes is refused. */
    public boolean isPossible() {
      return writes.stream().allMatch(Write::isPossible);
    }
  }

  /** The file or the folder is there already. */
  record NoChange() implements FilePreview {}

  /**
   * The operation is refused.
   *
   * @param file what is in the way: the file or the folder, its new place, or a file in the folder
   */
  record Refused(Path file, List<Refusal> reasons) implements FilePreview {
    public Refused {
      Objects.requireNonNull(file);
      reasons = List.copyOf(reasons);
    }
  }

  /**
   * What one request of the command would do.
   *
   * @param isPossible whether it stands in the way of nothing; one that changes nothing does not
   */
  record Write(Path file, Preview preview, boolean isPossible) {
    public Write {
      Objects.requireNonNull(file);
      Objects.requireNonNull(preview);
    }

    static Write of(WriteRequest request, Preview preview) {
      boolean possible =
          switch (preview) {
            case Preview.NoChange _ -> true;
            case Preview.Refused _ -> false;
            case Preview.Change(_, GateVerdict verdict, var policy) ->
                verdict instanceof GateVerdict.Passed
                    && (request.overridesPolicy()
                        || !(policy.orElse(null) instanceof WritePolicy.Answer.Refuse));
          };
      return new Write(request.file(), preview, possible);
    }
  }
}
