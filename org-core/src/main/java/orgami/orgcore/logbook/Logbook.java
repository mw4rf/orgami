package orgami.orgcore.logbook;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.PlainList;

/** Reads the records in a drawer, on demand. The name of the drawer does not matter here. */
public final class Logbook {
  private Logbook() {}

  /** Returns the records of the lists of a drawer, in text order. Other items are left out. */
  public static List<LogRecord> records(SourceText source, Drawer drawer) {
    return drawer.elements().stream()
        .flatMap(
            element -> element instanceof PlainList list ? list.items().stream() : Stream.empty())
        .map(item -> record(source, item))
        .flatMap(Optional::stream)
        .toList();
  }

  /** Reads one item. */
  public static Optional<LogRecord> record(SourceText source, ListItem item) {
    return LogRecord.parse(source, item.contents());
  }

  /** Returns the clock lines of a drawer, in text order. */
  public static List<Clock> clocks(Drawer drawer) {
    return drawer.elements().stream()
        .filter(Clock.class::isInstance)
        .map(Clock.class::cast)
        .toList();
  }
}
