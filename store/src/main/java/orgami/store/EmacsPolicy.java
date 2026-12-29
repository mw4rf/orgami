package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Heeds the changes that Emacs has not saved (DEC-030): the lock beside a file, and an auto-save
 * file more recent than it. {@link ExternalWriters} finds them and applies the preference; this
 * class only gives its answer the form of a policy.
 */
public final class EmacsPolicy implements WritePolicy {
  /** The key of a lock: {@link Reason#sign} is an {@link Assessment.Locked}. */
  public static final String LOCKED = "emacs.locked";

  /** The key of changes saved apart: {@link Reason#sign} is an {@link Assessment.AutoSaved}. */
  public static final String AUTO_SAVED = "emacs.auto-saved";

  private final ExternalWriters writers;
  private final WhenLocked rule;

  EmacsPolicy(ExternalWriters writers, WhenLocked rule) {
    this.writers = writers;
    this.rule = Objects.requireNonNull(rule);
  }

  /**
   * Makes the policy for the files of this machine.
   *
   * @param rule the preference {@code emacs.lock_files}. For one write, {@link
   *     WriteRequest#overridingPolicy} makes a warning of a refusal
   */
  public static WritePolicy of(WhenLocked rule) {
    return new EmacsPolicy(new ExternalWriters(new RealFileOps(), new ThisMachine()), rule);
  }

  @Override
  public Answer mayWrite(Path file, Path realFile) {
    return switch (writers.assess(file, rule)) {
      case Assessment.Allowed(List<Assessment.Reason> warnings) ->
          warnings.isEmpty() ? new Answer.Allow() : new Answer.Warn(reasons(warnings));
      case Assessment.Refused(List<Assessment.Reason> signs) -> new Answer.Refuse(reasons(signs));
    };
  }

  private static List<Reason> reasons(List<Assessment.Reason> signs) {
    return signs.stream().map(EmacsPolicy::reason).toList();
  }

  private static Reason reason(Assessment.Reason sign) {
    return switch (sign) {
      case Assessment.Locked locked ->
          new Reason(LOCKED, locked.lock().toString(), Optional.of(sign));
      case Assessment.AutoSaved saved ->
          new Reason(AUTO_SAVED, saved.autoSave().toString(), Optional.of(sign));
    };
  }
}
