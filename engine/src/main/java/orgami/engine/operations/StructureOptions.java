package orgami.engine.operations;

import java.util.Locale;
import java.util.Optional;
import orgami.engine.preferences.LogMode;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Trees;

/**
 * The options of the {@code #+STARTUP:} lines of a file about levels, refiling and the notes of
 * clocks, read in the text that a change is made to. The last word on a subject wins.
 *
 * @param oddLevels whether only odd levels are used (oracle {@code demote-subtree-odd-levels})
 * @param refileLog what refiling an entry to this file records, if the file says it (oracle {@code
 *     refile-log-time-startup}, {@code refile-file-log-startup})
 * @param clockOutNote whether a clock that stops wants a note, if the file says it (oracle {@code
 *     clock-out-note-startup}, {@code clock-switch-entry-note-cancelled})
 */
record StructureOptions(
    boolean oddLevels, Optional<LogMode> refileLog, Optional<Boolean> clockOutNote) {
  private static final String STARTUP = "STARTUP";

  static StructureOptions of(Document document) {
    SourceText source = document.source();
    boolean odd = false;
    Optional<LogMode> log = Optional.empty();
    Optional<Boolean> clockOutNote = Optional.empty();
    for (KeywordLine line : Trees.all(document, KeywordLine.class)) {
      if (line.key().map(source::text).filter(STARTUP::equalsIgnoreCase).isEmpty()) {
        continue;
      }
      for (String word : line.value().map(source::text).orElse("").trim().split("\\s+")) {
        switch (word.toLowerCase(Locale.ROOT)) {
          case "odd" -> odd = true;
          case "oddeven" -> odd = false;
          case "logrefile" -> log = Optional.of(LogMode.TIME);
          case "lognoterefile" -> log = Optional.of(LogMode.NOTE);
          case "nologrefile" -> log = Optional.of(LogMode.NONE);
          case "lognoteclock-out" -> clockOutNote = Optional.of(true);
          case "nolognoteclock-out" -> clockOutNote = Optional.of(false);
          default -> {}
        }
      }
    }
    return new StructureOptions(odd, log, clockOutNote);
  }

  /** Returns the level below one, as {@code org-get-valid-level}: that of a child. */
  int below(int level) {
    return oddLevels ? 1 + 2 * ((level + 1) / 2) : level + 1;
  }

  /** Returns the level above one that is not the first. */
  int above(int level) {
    return oddLevels ? 1 + 2 * ((level - 2) / 2) : level - 1;
  }
}
