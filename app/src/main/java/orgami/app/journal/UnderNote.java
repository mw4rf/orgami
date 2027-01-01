package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.links.PlaceNames;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.DayLinks;
import orgami.engine.journal.OnThisDay;
import orgami.engine.journal.OnThisDay.Past;
import orgami.engine.links.Backlinks;
import orgami.engine.links.Mentions;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.DayNotes;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.JournalPreferences.Linked;
import orgami.engine.query.ComputedDays;
import orgami.engine.query.DateField;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * What is under the note of a day, in words (plan/UI.md §3, "Under the note"): what is linked to
 * the day, and the notes of the same day of earlier years. Immutable.
 *
 * @param groups the kinds that have a line, in their order
 * @param years the last one first
 */
public record UnderNote(List<Group> groups, List<Year> years) {
  static final UnderNote NONE = new UnderNote(List.of(), List.of());

  /** How much of a line is kept before the words that name the day, and after them. */
  private static final int LENGTH = 160;

  private static final String CUT = "…";

  public UnderNote {
    groups = List.copyOf(groups);
    years = List.copyOf(years);
  }

  /** Where a line leads. */
  public sealed interface Target {
    /**
     * The note of a day.
     *
     * @param offset the place in its file, if it is not the note as a whole
     */
    record ToDay(LocalDate day, OptionalInt offset) implements Target {}

    /** An entry among the lines of a day that it has as its date. */
    record ToEntry(EntryInfo entry, LocalDate day) implements Target {
      /** Describes the day only: file content never reaches a log (plan/TESTING.md §7). */
      @Override
      public String toString() {
        return "ToEntry[" + day + "]";
      }
    }

    /** An entry, or a place of a file before its first headline. */
    record ToPlace(Path file, Optional<EntryInfo> entry, int offset) implements Target {
      @Override
      public String toString() {
        return "ToPlace[" + offset + "]";
      }
    }
  }

  /**
   * The line of a text on which a day is named; all empty if the title is this line.
   *
   * @param named the link, the date or the words that name it
   */
  record Words(String before, String named, String after) {
    static final Words NONE = new Words("", "", "");

    boolean isEmpty() {
      return whole().isEmpty();
    }

    String whole() {
      return before + named + after;
    }

    @Override
    public String toString() {
      return "Words[" + whole().length() + "]";
    }
  }

  /**
   * An entry or a file that is linked to the day.
   *
   * @param name the title of the entry or of the file
   * @param place the file and the titles above the entry
   */
  record Line(Linked kind, Target target, String name, String place, Words words) {
    @Override
    public String toString() {
      return "Line[" + kind + "]";
    }
  }

  /**
   * The lines of one kind.
   *
   * @param total how many places there are, which may be more than the lines
   * @param cut whether there may be more than that
   */
  record Group(Linked kind, List<Line> lines, int total, boolean cut) {
    Group {
      lines = List.copyOf(lines);
    }
  }

  /**
   * The note of the same day of an earlier year.
   *
   * @param ago how many years ago it was; nothing for a year that is not past
   * @param words what it begins with; may be empty
   */
  record Year(LocalDate day, OptionalInt ago, String words) {
    @Override
    public String toString() {
      return "Year[" + day + "]";
    }
  }

  boolean isEmpty() {
    return groups.isEmpty() && years.isEmpty();
  }

  /** How many places are linked to the day. */
  int linked() {
    return groups.stream().mapToInt(Group::total).sum();
  }

  /**
   * Finds what is under the note, in the background: the mentions are sought in every file.
   *
   * @param backlinks those of the files of the state
   * @param dropped asked between two steps; what is returned after it said yes means nothing
   */
  static UnderNote of(
      LocalDate day,
      SessionState state,
      Backlinks backlinks,
      Messages messages,
      BooleanSupplier dropped) {
    WorkspaceContent content = state.content();
    // Nothing is made of this plan, so its identifier is never seen.
    NoteWriter writer = new NoteWriter(state.preferences(), () -> "none");
    Optional<DailyNote> note =
        content.roots().isEmpty()
            ? Optional.empty()
            : writer.daily(content.index(), content.roots(), day);
    DayLinks linked =
        DayLinks.of(
            content.index(),
            backlinks,
            day,
            note,
            backlinks.toDay(day),
            state.preferences(),
            dropped);
    OnThisDay past =
        OnThisDay.of(content.index(), content.roots(), writer, day, state.preferences(), dropped);
    Reader reader = new Reader(state, messages);
    List<Group> groups =
        state.preferences().ui().journal().linked().stream()
            // What was changed that day is read from git, and has a list of its own below these.
            .filter(kind -> kind != Linked.CHANGES)
            .sorted()
            .map(kind ->
                switch (kind) {
                  case LINKS -> reader.group(kind, linked.links(), linked.links().size());
                  case DATES -> reader.group(kind, linked.dates(), linked.dates().size());
                  case MENTIONS -> reader.group(kind, linked.mentions(), linked.mentioned());
                  case CHANGES -> throw new IllegalStateException("not a list of links");
                })
            .filter(group -> !group.lines().isEmpty())
            .toList();
    return new UnderNote(groups, past.notes().stream().map(reader::year).toList());
  }

  /** Puts in words what the engine finds in a state of the files. */
  private static final class Reader {
    private final SessionState state;
    private final Messages messages;
    private final PlaceNames names;
    private final DayNotes days;
    private final ComputedDays computed;

    Reader(SessionState state, Messages messages) {
      this.state = state;
      this.messages = messages;
      names = PlaceNames.ofDays(state, messages);
      days = DayNotes.of(state.preferences().notes(), state.content().roots());
      computed = ComputedDays.of(state.preferences(), state.today());
    }

    Group group(Linked kind, List<DayLinks.Row> rows, int total) {
      return new Group(
          kind,
          rows.stream().limit(state.preferences().links().shown()).map(this::line).toList(),
          total,
          kind == Linked.MENTIONS && total == Mentions.COUNTED);
    }

    private Line line(DayLinks.Row row) {
      boolean inTitle =
          row.entry()
              .flatMap(entry -> entry.entry().headline().title())
              .filter(row.line()::equals)
              .isPresent();
      return new Line(
          row.kind(),
          target(row),
          names.name(row.path(), row.entry()),
          PlaceNames.place(row.path(), row.entry(), state.content()),
          inTitle
              ? Words.NONE
              : words(row.file().file().document().source(), row.line(), row.place()));
    }

    /** What is in the note of a day is read there, and an entry with a date on its day. */
    private Target target(DayLinks.Row row) {
      if (row.entry().isEmpty()) {
        return days.dayOf(row.path())
            .<Target>map(day -> new Target.ToDay(day, OptionalInt.of(row.offset())))
            .orElseGet(() -> new Target.ToPlace(row.path(), Optional.empty(), row.offset()));
      }
      EntryInfo entry = row.entry().get();
      return days.dayUnder(row.file().file(), row.file().entries().indexOf(entry))
          .<Target>map(day -> new Target.ToDay(day, OptionalInt.of(row.offset())))
          .or(() -> dayOf(row.file(), entry).map(day -> new Target.ToEntry(entry, day)))
          .orElseGet(() -> new Target.ToPlace(row.path(), Optional.of(entry), row.offset()));
    }

    /** The day under which the lists have an entry; nothing for one that no list has. */
    private Optional<LocalDate> dayOf(FileOutline file, EntryInfo entry) {
      return entry.hidden() || state.content().listed().file(file.file().path()).isEmpty()
          ? Optional.empty()
          : Stream.of(DateField.SCHEDULED, DateField.DEADLINE, DateField.ACTIVE)
              .flatMap(field -> field.days(entry, computed).stream())
              .map(found -> found.first())
              .findFirst();
    }

    Year year(Past past) {
      WorkspaceContent content = state.content();
      Optional<PageContent> page =
          content
              .outline(past.file())
              .map(file ->
                  past.note() instanceof DailyNote.AtHeading(EntryInfo heading)
                      ? PageContent.of(file, heading, state.preferences(), messages, state.today())
                      : PageContent.of(file, "", state.preferences(), messages, state.today()));
      int ago = state.today().getYear() - past.year();
      return new Year(
          past.day(),
          ago > 0 ? OptionalInt.of(ago) : OptionalInt.empty(),
          start(String.join(" ", page.map(one -> one.firstLines(2)).orElse(List.of())), LENGTH));
    }
  }

  /**
   * Returns a line in which each link is what is shown of it.
   *
   * @param named what names the day, which starts on the line
   */
  static Words words(SourceText source, Span line, Span named) {
    int end = Math.clamp(named.end(), named.start(), Math.max(named.start(), line.end()));
    List<Link> links =
        InlineParser.all(source, line).stream()
            .filter(Link.class::isInstance)
            .map(Link.class::cast)
            .toList();
    return new Words(
        end(shown(source, links, line.start(), named.start()), LENGTH),
        links.stream()
            .filter(link -> link.span().equals(named))
            .findFirst()
            .map(link -> shown(source, link))
            .orElseGet(() -> onOneLine(source.text(new Span(named.start(), end)))),
        start(shown(source, links, end, Math.max(end, line.end())), LENGTH));
  }

  private static String shown(SourceText source, List<Link> links, int start, int end) {
    List<String> pieces = new ArrayList<>();
    int at = start;
    for (Link link : links) {
      Span span = link.span();
      if (span.start() >= at && span.end() <= end) {
        pieces.add(source.text(new Span(at, span.start())));
        pieces.add(shown(source, link));
        at = span.end();
      }
    }
    pieces.add(source.text(new Span(at, end)));
    return String.join("", pieces);
  }

  private static String shown(SourceText source, Link link) {
    return onOneLine(source.text(link.description().orElse(link.target())));
  }

  private static String onOneLine(String text) {
    return text.replaceAll("\\R[ \t]*", " ");
  }

  private static String start(String text, int length) {
    if (text.length() <= length) {
      return text;
    }
    // Half a character is no text.
    int end = Character.isHighSurrogate(text.charAt(length - 1)) ? length - 1 : length;
    return text.substring(0, end).stripTrailing() + CUT;
  }

  private static String end(String text, int length) {
    if (text.length() <= length) {
      return text;
    }
    int start = text.length() - length;
    if (Character.isLowSurrogate(text.charAt(start))) {
      start++;
    }
    return CUT + text.substring(start).stripLeading();
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "UnderNote[linked=" + linked() + ", years=" + years.size() + "]";
  }
}
