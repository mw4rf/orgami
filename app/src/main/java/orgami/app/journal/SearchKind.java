package orgami.app.journal;

/** What the search page shows of what is found. */
public enum SearchKind {
  ALL,
  /** The entries that have a date. */
  AGENDA,
  /** The entries that have a state. */
  TASKS,
  /** The files in the folders of the notes, and their headings. */
  NOTES,
  /** The entries and the files that have a link that matches. */
  LINKS,
  /** The notes of the days and of the periods, and what is in them. */
  JOURNAL,
  /**
   * The versions of the notes in which the words came or went. Git finds them, not the query: the
   * words are taken as they are typed.
   */
  PAST
}
