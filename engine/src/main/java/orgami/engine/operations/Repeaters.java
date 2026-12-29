package orgami.engine.operations;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.InlineTimestamps;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.Trees;

/**
 * The active timestamps of one entry that have a repeater, and what {@code org-auto-repeat-maybe}
 * makes of them: those of the title, the planning line, the properties and the body, but not those
 * of raw blocks, comments, verbatim text and links, nor those of the children (oracle {@code
 * repeat-body-timestamps}, {@code repeat-body-places}, {@code repeat-headline-timestamp}, {@code
 * repeat-property-timestamp}).
 *
 * <p>First {@link #move} or {@link #end} says what the new texts are, then each part of the entry
 * takes its own, when the operation writes that part.
 */
final class Repeaters {
  /** So many steps of {@code ++} and Emacs asks (oracle {@code repeat-ten-steps}). */
  private static final int MANY = 10;

  /** {@code org-repeat-re}, up to the end of the timestamp. */
  private static final Pattern REPEATING =
      Pattern.compile("<\\d{4}-\\d\\d-\\d\\d [^>\\n]*?[.+]?\\+(\\d+)[hdwmy][^>\\n]*>");

  /**
   * {@code org-ts-regexp3}: with more text after the time, Emacs stops half way (oracle {@code
   * repeat-long-cookies}).
   */
  private static final Pattern CHANGEABLE =
      Pattern.compile(
          "<\\d{4}-\\d\\d-\\d\\d(?: *[^\\]+0-9>\\r\\n -]+)?(?: \\d{1,2}:\\d\\d)?[^\\]>\\n]{0,16}>");

  private static final String DELAYS = "(?: +--?\\d+[hdwmy])*";

  /** One repeater, with or without the end of a habit, and any delays. */
  private static final Pattern COOKIES =
      Pattern.compile(
          DELAYS + " +([.+]?)\\+(\\d{1,4})([hdwmy])(?:/\\d{1,4}[hdwmy])?" + DELAYS + " *");

  /** What {@code org-cancel-repeaters} looks for: a timestamp, then the repeater before its end. */
  private static final Pattern ACTIVE = Pattern.compile("<\\d{4}-\\d\\d-\\d\\d(?: [^\\n]*?)?>");

  private static final Pattern REPEATER = Pattern.compile("[ \\t][.+]?\\+\\d+[hdwmy]");

  private final PlanBuilder plan;
  private final int index;
  private final Entry entry;
  private final SourceText source;

  /** The places in text order, each with its new text once it is known. */
  private final Map<Span, String> stamps = new LinkedHashMap<>();

  /** Those that Emacs also moves, and orgami does not (oracle {@code repeat-caption}). */
  private final List<Span> captions;

  private boolean many;

  Repeaters(PlanBuilder plan, int index, EntryInfo info) {
    this.plan = plan;
    this.index = index;
    this.entry = info.entry();
    this.source = plan.document().source();
    Optional<Span> drawer = entry.propertyDrawer().map(PropertyDrawer::span);
    this.captions =
        entry
            .section()
            .map(section -> Trees.all(section, KeywordLine.class))
            .orElse(List.of())
            .stream()
            .filter(line -> line.key().map(source::text).filter(Repeaters::isCaption).isPresent())
            .flatMap(line -> repeating(line.span()))
            .toList();
    Stream.of(
            InlineTimestamps.of(info).stream()
                .map(InlineTimestamp::span)
                .filter(place -> drawer.filter(span -> contains(span, place)).isEmpty())
                .flatMap(this::repeating),
            entry.planning().stream().flatMap(line -> repeating(line.span())),
            // In a line of the property drawer Org also takes what looks like verbatim text.
            properties().stream().flatMap(line -> line.value().stream()).flatMap(this::repeating),
            captions.stream())
        .flatMap(found -> found)
        .sorted(Comparator.comparingInt(Span::start))
        .forEach(place -> stamps.put(place, source.text(place)));
  }

  private Stream<Span> repeating(Span place) {
    return REPEATING
        .matcher(source.text(place))
        .results()
        .map(found -> new Span(place.start() + found.start(), place.start() + found.end()));
  }

  private static boolean isCaption(String key) {
    return key.regionMatches(true, 0, "caption", 0, "caption".length());
  }

  /**
   * Returns whether completing the entry starts it again. Only the first repeater counts, which may
   * be zero (oracle {@code repeat-zero}, {@code repeat-zero-first}).
   */
  boolean repeat() {
    return stamps.values().stream()
        .findFirst()
        .map(REPEATING::matcher)
        .filter(Matcher::matches)
        .filter(found -> !found.group(1).matches("0+"))
        .isPresent();
  }

  /** Returns whether a date needs so many steps that the user is asked. */
  boolean areManySteps() {
    return many;
  }

  /** Moves each timestamp by its own repeater, or refuses. */
  void move(LocalDateTime now, Stamps names) {
    requireUsualPlaces();
    stamps.replaceAll((place, text) -> {
      Optional<StampText> old =
          CHANGEABLE.matcher(text).matches() ? StampText.of(text) : Optional.empty();
      Matcher cookies = COOKIES.matcher(old.map(StampText::cookies).orElse(""));
      if (!cookies.matches()) {
        plan.refuse(Refusal.UNUSUAL_TIMESTAMP, place.start());
        return text;
      }
      Step step = new Step(Integer.parseInt(cookies.group(2)), cookies.group(3).charAt(0));
      if (step.byHours() && old.get().start().isEmpty()) {
        plan.refuse(Refusal.TIME_MISSING, place.start());
        return text;
      }
      if (cookies.group(1).equals("+") && step.count() == 0) {
        // Emacs would go on for ever.
        plan.refuse(Refusal.UNUSUAL_TIMESTAMP, place.start());
        return text;
      }
      StampText moved =
          switch (cookies.group(1)) {
            case "." -> step.from(today(old.get(), step, now));
            case "+" -> after(old.get(), step, now);
            default -> step.from(old.get());
          };
      if (moved.date().getYear() < 0 || moved.date().getYear() > 9999) {
        plan.refuse(Refusal.INVALID_DATE, place.start());
        return text;
      }
      return withoutFirstDelay(moved).write(names);
    });
  }

  /**
   * Makes a zero of each repeater (oracle {@code repeat-cancel-places}). Refuses if Emacs would
   * also change one that is not in a timestamp of the entry, as in a block (oracle {@code
   * repeat-cancel-in-block}), and if an active timestamp without repeater follows one that has one:
   * the command of Emacs then goes back to that one for ever, and no case can show a result.
   */
  void end() {
    if (stamps.isEmpty()) {
      return;
    }
    requireUsualPlaces();
    Span own = entry.ownSpan();
    String text = source.text(own);
    List<Integer> repeaters =
        REPEATER.matcher(text).results().map(found -> own.start() + found.start()).toList();
    for (MatchResult active : ACTIVE.matcher(text).results().toList()) {
      int start = own.start() + active.start();
      int end = own.start() + active.end();
      Optional<Integer> nearest =
          repeaters.stream().filter(at -> at < end).reduce((_, last) -> last);
      if (nearest.filter(at -> at < start || !isInStamp(at)).isPresent()) {
        plan.refuse(Refusal.UNUSUAL_TIMESTAMP, start);
      }
    }
    stamps.replaceAll((place, stamp) -> {
      if (REPEATER.matcher(stamp).results().count() != 1) {
        plan.refuse(Refusal.UNUSUAL_TIMESTAMP, place.start());
      }
      return stamp.replaceFirst("([ \\t][.+]?\\+)\\d+(?=[hdwmy])", "$10");
    });
  }

  private boolean isInStamp(int offset) {
    return stamps.keySet().stream().anyMatch(place -> place.contains(offset));
  }

  /** The number and the unit of a repeater. */
  private record Step(int count, char unit) {
    boolean byHours() {
      return unit == 'h';
    }

    StampText from(StampText stamp) {
      return times(stamp, 1);
    }

    StampText times(StampText stamp, long times) {
      return switch (unit) {
        case 'h' -> stamp.later(60 * times * count);
        case 'd', 'w' -> stamp.on(stamp.date().plusDays(times * days()));
        default -> {
          LocalDate date = stamp.date();
          for (long i = 0; i < times; i++) {
            date = monthsAfter(date);
          }
          yield stamp.on(date);
        }
      };
    }

    int days() {
      return unit == 'w' ? 7 * count : count;
    }

    /**
     * A day that the month does not have goes on into the next month (oracle {@code
     * repeat-month-end}, {@code repeat-year}).
     */
    LocalDate monthsAfter(LocalDate date) {
      return date.withDayOfMonth(1)
          .plusMonths(unit == 'y' ? 12L * count : count)
          .plusDays(date.getDayOfMonth() - 1);
    }
  }

  /**
   * {@code .+}: counts from today, or from this minute (oracle {@code repeat-hour-dot-plus}). To
   * get to this minute Emacs moves the end by one hour at most, and drops an end that does not fit
   * then (oracle {@code repeat-hour-range}, {@code repeat-hour-range-near}).
   */
  private static StampText today(StampText old, Step step, LocalDateTime now) {
    if (!step.byHours()) {
      return old.on(now.toLocalDate());
    }
    long minutes = minutesSince(old, now);
    StampText moved = old.later(minutes);
    boolean fits =
        old.end()
            .map(end -> end.minute() + minutes)
            .filter(minute -> minute >= -60 && minute < 120)
            .isPresent();
    return fits ? moved : moved.at(moved.date(), moved.start(), Optional.empty());
  }

  /** {@code ++}: at least one step, and on until the date is to come. */
  private StampText after(StampText old, Step step, LocalDateTime now) {
    long times;
    if (step.byHours()) {
      long past = minutesSince(old, now);
      times = past < 0 ? 1 : past / (60L * step.count()) + 1;
    } else if (step.unit() == 'd' || step.unit() == 'w') {
      long past = ChronoUnit.DAYS.between(old.date(), now.toLocalDate());
      times = past < 0 ? 1 : past / step.days() + 1;
    } else {
      times = 0;
      LocalDate date = old.date();
      do {
        date = step.monthsAfter(date);
        times++;
      } while (!date.isAfter(now.toLocalDate()));
    }
    many |= times >= MANY;
    return step.times(old, times);
  }

  private static long minutesSince(StampText stamp, LocalDateTime now) {
    LocalDateTime time =
        stamp.start().map(at -> stamp.date().atTime(at.hour(), at.minute())).orElseThrow();
    return Math.floorDiv(Duration.between(time, now).getSeconds(), 60L);
  }

  /** A delay {@code --2d} is for the first time only (oracle {@code repeat-first-delay-only}). */
  private static StampText withoutFirstDelay(StampText stamp) {
    return new StampText(
        stamp.active(),
        stamp.date(),
        stamp.start(),
        stamp.end(),
        stamp.cookies().replaceAll(" --\\d+[hdwmy]", ""));
  }

  /**
   * Refuses a planning line of which Org and orgami would not see the same items: a word that is
   * not in capitals (plan/DECISIONS.md, DEC-038), a kind that is there twice, a repeater that is in
   * no single date. Refuses a repeater in a caption too, and one on the line of half a block.
   */
  private void requireUsualPlaces() {
    Part own = Part.of(plan.document(), index);
    stamps.keySet().stream()
        .filter(place -> plan.isLoneDelimiter(own, place.start()))
        .forEach(place -> plan.refuse(Refusal.TIMESTAMP_NOT_MOVABLE, place.start()));
    captions.forEach(place -> plan.refuse(Refusal.UNUSUAL_TIMESTAMP, place.start()));
    if (entry.planning().isEmpty()) {
      return;
    }
    Span line = entry.planning().get().span();
    Set<PlanningKeyword> kinds = EnumSet.noneOf(PlanningKeyword.class);
    boolean usual =
        entry.planning().get().pairs().stream()
                .allMatch(pair -> pair.inCapitals() && kinds.add(pair.keyword()))
            && stamps.keySet().stream()
                .filter(place -> contains(line, place))
                .allMatch(place -> pairOf(place).isPresent());
    if (!usual) {
      plan.refuse(Refusal.UNUSUAL_PLANNING_LINE, line.start());
    }
  }

  private Optional<PlanningPair> pairOf(Span place) {
    return entry.planning().stream()
        .flatMap(line -> line.pairs().stream())
        .filter(pair -> pair.keyword() != PlanningKeyword.CLOSED)
        .filter(pair ->
            pair.timestamp()
                .filter(stamp -> stamp.span().equals(place) && stamp.value() instanceof DateStamp)
                .isPresent())
        .findFirst();
  }

  /** Returns the title with the new timestamps. */
  String title() {
    return entry.headline().title().map(this::written).orElse("");
  }

  /** Writes the timestamps of the title into a line that has the same title. */
  Headline inTitle(Headline line) {
    String old = entry.headline().title().map(source::text).orElse("");
    if (title().equals(old)) {
      return line;
    }
    if (!line.title().equals(old)) {
      plan.refuse(Refusal.HEADLINE_READ_DIFFERENTLY, entry.span().start());
      return line;
    }
    Span place = line.line().title().orElseThrow();
    return line.changed(place.start(), place.end(), title());
  }

  /** Writes the timestamps of the planning line, whose items may have changed since. */
  void inPlanning(Metadata metadata) {
    stamps.forEach((place, text) ->
        pairOf(place)
            .map(PlanningPair::keyword)
            .ifPresent(kind -> {
              List<PlanningKeyword> kinds =
                  metadata.items().stream().map(item -> item.keyword()).toList();
              if (kinds.contains(kind)) {
                metadata.restamp(kinds.indexOf(kind), text);
              }
            }));
  }

  /**
   * Removes the scheduled date if it does not repeat, now that something else does (oracle {@code
   * repeat-deadline-only-repeats}). Emacs also removes those of the body; orgami does not, as when
   * the user removes a date (oracle {@code repeat-remove-body-scheduled}).
   */
  void removeOtherSchedule(Metadata metadata) {
    boolean other =
        entry.planning().stream()
            .flatMap(line -> line.pairs().stream())
            .anyMatch(pair ->
                pair.keyword() == PlanningKeyword.SCHEDULED
                    && stamps.keySet().stream().noneMatch(place -> contains(pair.span(), place)));
    if (!other) {
      return;
    }
    Span line = entry.planning().orElseThrow().span();
    StringBuilder rest = new StringBuilder(source.text(line));
    for (PlanningPair pair : entry.planning().get().pairs().reversed()) {
      rest.delete(pair.span().start() - line.start(), pair.span().end() - line.start());
    }
    if (!rest.toString().isBlank()) {
      plan.refuse(Refusal.PLANNING_TEXT_LOST, line.start());
      return;
    }
    int column = metadata.indentation();
    metadata.removeDates(PlanningKeyword.SCHEDULED);
    if (metadata.indentation() != column) {
      // In Emacs a new drawer still has the column of the line that goes away; no case shows it.
      plan.refuse(Refusal.UNUSUAL_PLANNING_LINE, line.start());
    }
  }

  /** Writes the timestamps of the properties, after any other change of the drawer. */
  void inProperties() {
    List<NodeProperty> lines = properties();
    for (int i = 0; i < lines.size(); i++) {
      Optional<Span> value = lines.get(i).value();
      if (value.isEmpty()) {
        continue;
      }
      String old = source.text(value.get());
      List<Property> now = new ArrayList<>(plan.outline(index).body().properties());
      String text = written(value.get());
      // A line that was written again has another value.
      if (!text.equals(old) && now.get(i).value().equals(old)) {
        now.set(i, new Property(now.get(i).key(), text));
        plan.outline(
            index, outline -> outline.withBody(outline.body().withProperties(List.copyOf(now))));
        plan.withinLine(index, value.get(), text);
      }
    }
  }

  /** Returns a part of the entry with the new timestamps that are in it. */
  private String written(Span value) {
    StringBuilder text = new StringBuilder(source.text(value));
    for (Span place : List.copyOf(stamps.keySet()).reversed()) {
      if (contains(value, place)) {
        text.replace(place.start() - value.start(), place.end() - value.start(), stamps.get(place));
      }
    }
    return text.toString();
  }

  /** Writes the timestamps of the text of the entry. */
  void inBody() {
    entry
        .section()
        .ifPresent(section ->
            stamps.forEach((place, text) -> {
              if (contains(section.span(), place)) {
                plan.withinLine(index, place, text);
              }
            }));
  }

  private List<NodeProperty> properties() {
    return entry.propertyDrawer().map(PropertyDrawer::properties).orElse(List.of());
  }

  private static boolean contains(Span outer, Span inner) {
    return outer.start() <= inner.start() && inner.end() <= outer.end();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "Repeaters[stamps=" + stamps.size() + "]";
  }
}
