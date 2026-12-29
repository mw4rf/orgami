package orgami.engine.clock;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Trees;

/**
 * Finds the clocks that run. Emacs remembers the one it started; orgami has the files only, so that
 * a clock started on one computer is seen on the others.
 *
 * <p>Only a line that Emacs could have written counts: the word in capitals, a date of the calendar
 * with one time of day, and nothing after it. Emacs does not close another one either ({@code
 * org-clock-out} wants the capitals).
 */
public final class RunningClocks {
  private static final String WORD = "CLOCK:";

  private RunningClocks() {}

  /** Returns the running clocks of every file, in the order of the files and of their text. */
  public static List<RunningClock> of(WorkspaceIndex index) {
    return index.files().stream()
        .map(FileIndex::outline)
        .flatMap(outline -> of(outline).stream())
        .toList();
  }

  /** Returns the running clocks of a file, in text order. */
  public static List<RunningClock> of(FileOutline file) {
    if (!file.file().document().source().text().contains(WORD)) {
      return List.of();
    }
    List<RunningClock> found = new ArrayList<>();
    for (int i = 0; i < file.entries().size(); i++) {
      found.addAll(of(file.entries().get(i), i));
    }
    return List.copyOf(found);
  }

  /**
   * Returns the running clocks of the own text of an entry.
   *
   * @param index the place of the entry in {@code Document.allEntries}
   */
  public static List<RunningClock> of(EntryInfo entry, int index) {
    SourceText source = entry.file().document().source();
    return clocks(entry).stream()
        .flatMap(clock ->
            start(clock, source)
                .map(start ->
                    new RunningClock(entry, index, clock.timestamp().orElseThrow().span(), start))
                .stream())
        .toList();
  }

  static List<Clock> clocks(EntryInfo entry) {
    Optional<Section> section = entry.entry().section();
    return section.map(text -> Trees.all(text, Clock.class)).orElse(List.of());
  }

  /** Returns when the clock of a line was started; nothing if it does not run. */
  public static Optional<LocalDateTime> start(Clock clock, SourceText source) {
    if (!source.text(clock.span()).stripLeading().startsWith(WORD)
        || clock.end().isPresent()
        || clock.duration().isPresent()) {
      return Optional.empty();
    }
    return clock
        .start()
        .filter(stamp ->
            !stamp.active()
                && stamp.end().isEmpty()
                && stamp.repeater().isEmpty()
                && stamp.delay().isEmpty()
                && stamp.rest().isEmpty())
        .flatMap(RunningClocks::time);
  }

  private static Optional<LocalDateTime> time(DateStamp stamp) {
    Optional<LocalDate> date = stamp.date().toLocalDate();
    Optional<ClockTime> time =
        stamp.start().filter(start -> start.hour() < 24 && start.minute() < 60);
    return date.flatMap(day -> time.map(start -> day.atTime(start.hour(), start.minute())));
  }
}
