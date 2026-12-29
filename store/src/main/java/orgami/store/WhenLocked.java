package orgami.store;

/** What to do before writing a file that Emacs has locked (DEC-030, {@code emacs.lock_files}). */
public enum WhenLocked {
  /** Write, and say so. */
  WARN,
  /** Do not write. */
  REFUSE,
  /** Write without looking. */
  IGNORE
}
