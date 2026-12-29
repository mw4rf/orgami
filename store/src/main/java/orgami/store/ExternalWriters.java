package orgami.store;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import orgami.store.Assessment.Allowed;
import orgami.store.Assessment.AutoSaved;
import orgami.store.Assessment.Reason;
import orgami.store.Assessment.Refused;

/**
 * Tells before a write whether Emacs holds unsaved changes to the file (DEC-030). Only reads, and
 * keeps nothing from one call to the next.
 */
final class ExternalWriters {
  private final FileOps ops;
  private final LockFiles locks;

  ExternalWriters(FileOps ops, LockFiles.Machine machine) {
    this.ops = ops;
    this.locks = new LockFiles(ops, machine);
  }

  /**
   * Assesses a file about to be written.
   *
   * <p>A lock whose Emacs is gone counts for nothing, as in Emacs. Changes saved apart are a
   * warning only, whatever the rule: they may be those of an Emacs that stopped long ago.
   *
   * @param file its absolute path, by the name the workspace knows it: Emacs puts the lock beside
   *     the real file and the auto-save file beside the name it was asked for
   * @param rule the preference, or what the user chose for this write
   */
  Assessment assess(Path file, WhenLocked rule) {
    if (rule == WhenLocked.IGNORE) {
      return new Allowed(List.of());
    }
    Path real = realPath(file);
    Optional<Assessment.Locked> lock = locks.find(real);
    List<Reason> reasons = new ArrayList<>();
    lock.ifPresent(reasons::add);
    for (Path name : new LinkedHashSet<>(List.of(file, real))) {
      autoSaved(name, real).ifPresent(reasons::add);
    }
    return lock.isPresent() && rule == WhenLocked.REFUSE
        ? new Refused(reasons)
        : new Allowed(reasons);
  }

  private Path realPath(Path file) {
    try {
      return ops.realPath(file);
    } catch (FileOpsException e) {
      return file; // Whatever is wrong with it, the write will find out.
    }
  }

  /** Uses the comparison of {@code recover-file}: strictly more recent. */
  private Optional<Reason> autoSaved(Path name, Path real) {
    Path autoSave = name.resolveSibling("#" + name.getFileName() + "#");
    try {
      FileStat saved = ops.stat(autoSave);
      return saved.type() == FileStat.Type.FILE
              && saved.modified().isAfter(ops.stat(real).modified())
          ? Optional.of(new AutoSaved(autoSave, saved.modified()))
          : Optional.empty();
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }
}
