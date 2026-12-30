package orgami.store;

/** What became of the word of the user that a case is dealt with. */
public enum Settled {
  /** It is on record: the case is not told again. */
  RECORDED,
  /** Nothing waits for that word: the case has ended otherwise, or orgami concludes by itself. */
  NOT_OPEN,
  /** The journal cannot be written now, and the case is still open. */
  NOT_RECORDED
}
