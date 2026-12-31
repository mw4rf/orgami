package orgami.engine.query;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.agenda.ComputedDate;
import orgami.engine.agenda.UnevaluatedDate.Place;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.InlineTimestamps;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TimestampNode;

/** The dates of an entry that a query can ask about, each with the name of its filter. */
public enum DateField {
  SCHEDULED("sched"),
  DEADLINE("dead"),
  CLOSED("closed"),
  /**
   * Any active timestamp: scheduled, deadline, and those of the title, of the body and of
   * properties.
   */
  ACTIVE("date"),
  /**
   * Any inactive timestamp of the title, of the body and of properties, as {@link InlineTimestamps}
   * finds them: those that Org writes in a logbook included, those of clock lines and {@code
   * CLOSED} not.
   */
  INACTIVE("inactive");

  private final String filter;

  DateField(String filter) {
    this.filter = filter;
  }

  public String filter() {
    return filter;
  }

  /** Returns the timestamps of an entry, without its children, in text order. */
  public List<OrgTimestamp> stamps(EntryInfo entry) {
    return switch (this) {
      case SCHEDULED -> planned(entry, PlanningKeyword.SCHEDULED).stream().toList();
      case DEADLINE -> planned(entry, PlanningKeyword.DEADLINE).stream().toList();
      case CLOSED -> planned(entry, PlanningKeyword.CLOSED).stream().toList();
      case ACTIVE ->
          Stream.of(
                  planned(entry, PlanningKeyword.SCHEDULED).stream(),
                  planned(entry, PlanningKeyword.DEADLINE).stream(),
                  InlineTimestamps.of(entry).stream().map(InlineTimestamp::value))
              .flatMap(stamps -> stamps)
              .filter(OrgTimestamp::active)
              .toList();
      case INACTIVE ->
          InlineTimestamps.of(entry).stream()
              .map(InlineTimestamp::value)
              .filter(stamp -> !stamp.active())
              .toList();
    };
  }

  /**
   * Returns those of the dates of an entry, without its children, that an expression of the diary
   * gives. For {@link #ACTIVE} they are also those of the lines {@code %%(…)}, which are no
   * timestamps.
   */
  public List<ComputedDate> computed(EntryInfo entry) {
    return switch (this) {
      case SCHEDULED -> computed(entry, Place.SCHEDULED);
      case DEADLINE -> computed(entry, Place.DEADLINE);
      case CLOSED, INACTIVE -> List.of();
      case ACTIVE -> ComputedDate.of(entry);
    };
  }

  private static List<ComputedDate> computed(EntryInfo entry, Place place) {
    return entry.entry().planning().isEmpty()
        ? List.of()
        : ComputedDate.of(entry).stream().filter(date -> date.place() == place).toList();
  }

  /**
   * Returns the first day that these timestamps have, as {@link Days#of} counts them, or else the
   * day of the computed dates that {@link ComputedDays#nearest} gives.
   */
  public Optional<Days> days(EntryInfo entry, ComputedDays computed) {
    return stamps(entry).stream()
        .flatMap(stamp -> Days.of(stamp).stream())
        .findFirst()
        .or(() -> computed.nearest(computed(entry)).map(Days::of));
  }

  private static Optional<OrgTimestamp> planned(EntryInfo entry, PlanningKeyword keyword) {
    return entry
        .entry()
        .planning()
        .flatMap(line -> line.agendaPair(keyword))
        .flatMap(PlanningPair::timestamp)
        .map(TimestampNode::value);
  }
}
