package orgami.engine.index;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.Settings;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.logbook.LogNote;
import orgami.orgcore.logbook.LogRecord;
import orgami.orgcore.logbook.PlanningChange;
import orgami.orgcore.logbook.StateChange;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Trees;

/**
 * An inactive timestamp of a text, which names a day or, for a range, each of its days.
 *
 * <p>It is one of those that {@link InlineTimestamps} finds: in the title, the properties or the
 * body of an entry, or before the first headline, where the file has it. Planning lines and clock
 * lines have none. A repeater adds no day, a range that ends before it starts names its first day
 * only, and digits that are no date name none.
 *
 * @param entry the entry that has it, without its children; nothing before the first headline
 * @param stamp the timestamp with its brackets, both dates of a range
 * @param last included, not before {@code first}
 * @param logged whether Org wrote it to record what was done, and not the user to name a day: in
 *     the first line of a record of a logbook (a change of state or of a planned date, a note
 *     taken), inside the drawer or not, or in the property {@code LAST_REPEAT}. What the user wrote
 *     below that line, as the text of the note, is not
 */
public record NamedDay(
    Optional<EntryInfo> entry, Span stamp, LocalDate first, LocalDate last, boolean logged) {
  private static final String LAST_REPEAT = "LAST_REPEAT";
  private static final String LOGBOOK = "LOGBOOK";

  /** What Org writes before the date of a record that names no state, wherever the record is. */
  private static final Set<String> LABELS = Set.of("Note taken on", "CLOSING NOTE", "Refiled on");

  public NamedDay {
    Objects.requireNonNull(entry);
    Objects.requireNonNull(stamp);
    if (last.isBefore(first)) {
      throw new IllegalArgumentException("ends before it starts");
    }
  }

  /** Returns whether it names a day. */
  public boolean names(LocalDate day) {
    return !day.isBefore(first) && !day.isAfter(last);
  }

  /** Returns those of a file, in text order. */
  static List<NamedDay> all(FileOutline outline) {
    SourceText source = outline.file().document().source();
    List<NamedDay> found = new ArrayList<>();
    outline
        .file()
        .document()
        .zerothSection()
        .ifPresent(section ->
            add(
                found,
                outline,
                Optional.empty(),
                InlineTimestamps.in(source, section),
                List.of(section)));
    for (EntryInfo entry : outline.entries()) {
      List<InlineTimestamp> stamps = InlineTimestamps.of(entry);
      if (!stamps.isEmpty()) {
        List<Node> parts = new ArrayList<>();
        entry.entry().propertyDrawer().ifPresent(parts::add);
        entry.entry().section().ifPresent(parts::add);
        add(found, outline, Optional.of(entry), stamps, parts);
      }
    }
    return List.copyOf(found);
  }

  private static void add(
      List<NamedDay> found,
      FileOutline outline,
      Optional<EntryInfo> entry,
      List<InlineTimestamp> stamps,
      List<Node> parts) {
    List<InlineTimestamp> inactive =
        stamps.stream().filter(stamp -> !stamp.value().active()).toList();
    if (inactive.isEmpty()) {
      return;
    }
    List<Span> records = records(outline, parts);
    for (InlineTimestamp stamp : inactive) {
      firstDay(stamp.value())
          .ifPresent(first ->
              found.add(
                  new NamedDay(
                      entry,
                      stamp.span(),
                      first,
                      lastDay(stamp.value()).filter(last -> !last.isBefore(first)).orElse(first),
                      records.stream().anyMatch(record -> contains(record, stamp.span())))));
    }
  }

  private static Optional<LocalDate> firstDay(OrgTimestamp stamp) {
    return switch (stamp) {
      case DateStamp date -> date.date().toLocalDate();
      case DateRange range -> range.start().date().toLocalDate();
      case DiarySexp _ -> Optional.empty();
    };
  }

  private static Optional<LocalDate> lastDay(OrgTimestamp stamp) {
    return stamp instanceof DateRange range ? range.end().date().toLocalDate() : Optional.empty();
  }

  /** Returns the lines of the records of an entry, and the value of what a repetition leaves. */
  private static List<Span> records(FileOutline outline, List<Node> parts) {
    SourceText source = outline.file().document().source();
    List<Span> drawers = new ArrayList<>();
    List<Span> records = new ArrayList<>();
    for (Node part : parts) {
      Trees.walk(
          part,
          node -> {
            switch (node) {
              case Drawer drawer when isLog(outline, drawer) -> drawers.add(drawer.span());
              case ListItem item ->
                  LogRecord.parse(source, item.contents())
                      .filter(record ->
                          isRecord(source, record)
                              || drawers.stream()
                                  .anyMatch(drawer -> contains(drawer, record.span())))
                      .ifPresent(record ->
                          records.add(new Span(record.span().start(), record.at().span().end())));
              case NodeProperty property
                  when property
                      .name(source)
                      .filter(name -> Settings.propertyKey(source.text(name)).equals(LAST_REPEAT))
                      .isPresent() ->
                  records.add(property.span());
              default -> {}
            }
            return true;
          });
    }
    return records;
  }

  private static boolean isLog(FileOutline outline, Drawer drawer) {
    SourceText source = outline.file().document().source();
    return drawer
        .name()
        .map(source::text)
        .filter(name ->
            name.equalsIgnoreCase(LOGBOOK)
                || outline
                    .file()
                    .settings()
                    .log()
                    .intoDrawer()
                    .filter(name::equalsIgnoreCase)
                    .isPresent())
        .isPresent();
  }

  /** A line of the user may end with a date too: only the words of Org tell a record from it. */
  private static boolean isRecord(SourceText source, LogRecord record) {
    return switch (record) {
      case StateChange _, PlanningChange _ -> true;
      case LogNote note -> note.label().map(source::text).filter(LABELS::contains).isPresent();
    };
  }

  private static boolean contains(Span outer, Span inner) {
    return outer.start() <= inner.start() && inner.end() <= outer.end();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "NamedDay[stamp=" + stamp + ", logged=" + logged + "]";
  }
}
