package orgami.engine.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.NamedDay;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.Backlinks;
import orgami.engine.links.Backlinks.Backlink;
import orgami.engine.links.FoundLink;
import orgami.engine.links.Mentions;
import orgami.engine.notes.DailyNote;
import orgami.engine.preferences.JournalPreferences.Linked;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * What is linked to a day (plan/UI.md §3, "Under the note"). Immutable, and a pure function of the
 * index. Whatever is in the note of the day itself is left out: its file, or what is under its
 * heading in a date tree.
 *
 * <p>Rows are in the order of the paths of the files, then of the text. Archived and commented
 * entries are there, as in what links to a note.
 *
 * @param links the entries and the files that link to the note of the day, or to the day by a link
 *     that the caller knows; each once, at its first link
 * @param dates the entries and the files whose text names the day by an inactive date, which may be
 *     a range around it; each once, at the first of them. What Org itself wrote is no such text:
 *     {@code CLOSED}, clock lines, the first line of a record of a logbook and {@code LAST_REPEAT}
 *     say what was done, which the part Done of the Journal lists. A date in the text of a note of
 *     a logbook counts
 * @param mentions the places that name the note of the day without a link; an entry may have
 *     several. No more than {@code links.mentions_shown}
 * @param mentioned how many mentions there are, counted as {@link Mentions#total}
 */
public record DayLinks(List<Row> links, List<Row> dates, List<Row> mentions, int mentioned) {
  public static final DayLinks NONE = new DayLinks(List.of(), List.of(), List.of(), 0);

  public DayLinks {
    links = List.copyOf(links);
    dates = List.copyOf(dates);
    mentions = List.copyOf(mentions);
  }

  /**
   * An entry or a file that is linked to the day.
   *
   * @param entry the entry; nothing for the text of a file before its first headline
   * @param place the link, the timestamp or the words, in the file
   * @param line the line on which the place starts, without the blanks around it; for a place in a
   *     title, the title without its stars, keyword, priority and tags
   */
  public record Row(
      Linked kind, FileOutline file, Optional<EntryInfo> entry, Span place, Span line) {
    public Row {
      Objects.requireNonNull(kind);
      Objects.requireNonNull(file);
      Objects.requireNonNull(entry);
      Objects.requireNonNull(place);
      Objects.requireNonNull(line);
    }

    public Path path() {
      return file.file().path();
    }

    /** Returns where to go in the file. */
    public int offset() {
      return place.start();
    }

    /** Returns the line as written. */
    public String text() {
      return file.file().document().source().text(line);
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Row[kind=" + kind + ", place=" + place + "]";
    }
  }

  /**
   * Finds what is linked to a day, as {@code ui.journal.linked} and {@code links.mentions} want it.
   * For the mentions every file is read: not for the thread of the interface.
   *
   * @param backlinks made with the same index
   * @param note what {@link orgami.engine.notes.NoteWriter#daily} says of the day with this index.
   *     Without a note nothing links to it nor mentions it
   * @param toDay the links that lead to the day otherwise than by its note, such as those that name
   *     a day that has none; from files of the index, in any order. One that leads to the note too
   *     may be there
   * @param dropped asked between two steps; what is returned after it said yes means nothing
   */
  public static DayLinks of(
      WorkspaceIndex index,
      Backlinks backlinks,
      LocalDate day,
      Optional<DailyNote> note,
      Collection<FoundLink> toDay,
      Preferences preferences,
      BooleanSupplier dropped) {
    List<Linked> wanted = preferences.ui().journal().linked();
    Own own = Own.of(index, note);
    List<Row> links =
        wanted.contains(Linked.LINKS) ? links(index, own.links(backlinks), toDay, own) : List.of();
    if (dropped.getAsBoolean()) {
      return NONE;
    }
    List<Row> dates = wanted.contains(Linked.DATES) ? dates(index, day, own) : List.of();
    if (dropped.getAsBoolean()) {
      return NONE;
    }
    Mentions mentions =
        wanted.contains(Linked.MENTIONS) && preferences.links().mentions()
            ? own.mentions(index, preferences.links().mentionsShown(), dropped)
            : Mentions.NONE;
    if (dropped.getAsBoolean()) {
      return NONE;
    }
    return new DayLinks(
        links,
        dates,
        mentions.first().stream()
            .map(one -> row(Linked.MENTIONS, one.file(), one.entry(), one.words()))
            .toList(),
        mentions.total());
  }

  public boolean isEmpty() {
    return links.isEmpty() && dates.isEmpty() && mentions.isEmpty();
  }

  private static List<Row> links(
      WorkspaceIndex index, List<Backlink> toNote, Collection<FoundLink> toDay, Own own) {
    List<Row> rows =
        Stream.concat(toNote.stream().map(Backlink::link), toDay.stream())
            .filter(link -> !own.has(link.file(), link.link().span()))
            .flatMap(link ->
                index.file(link.file()).map(FileIndex::outline).stream()
                    .map(file -> row(Linked.LINKS, file, link.entry(), link.link().span())))
            .sorted(
                Comparator.comparing((Row row) -> row.path().toString())
                    .thenComparingInt(Row::offset))
            .toList();
    return first(rows);
  }

  private static List<Row> dates(WorkspaceIndex index, LocalDate day, Own own) {
    List<Row> rows = new ArrayList<>();
    for (FileIndex file : index.files()) {
      Path path = file.outline().file().path();
      for (NamedDay named : file.naming(day)) {
        if (!named.logged() && !own.has(path, named.stamp())) {
          rows.add(row(Linked.DATES, file.outline(), named.entry(), named.stamp()));
        }
      }
    }
    return first(rows);
  }

  /** Leaves the first row of each entry, and of each file for what is before its headlines. */
  private static List<Row> first(List<Row> rows) {
    record Holder(Path file, Optional<Span> entry) {}

    Set<Holder> known = new HashSet<>();
    return rows.stream()
        .filter(row ->
            known.add(new Holder(row.path(), row.entry().map(entry -> entry.entry().span()))))
        .toList();
  }

  private static Row row(Linked kind, FileOutline file, Optional<EntryInfo> entry, Span place) {
    Optional<Span> title =
        entry
            .flatMap(one -> one.entry().headline().title())
            .filter(one -> one.start() <= place.start() && place.end() <= one.end());
    return new Row(kind, file, entry, place, title.orElseGet(() -> line(file, place)));
  }

  private static Span line(FileOutline file, Span place) {
    SourceText source = file.file().document().source();
    int number = source.positionAt(place.start()).line();
    int start = source.lineStart(number);
    int end = source.lineContentEnd(number);
    while (start < end && Character.isWhitespace(source.charAt(start))) {
      start++;
    }
    while (end > start && Character.isWhitespace(source.charAt(end - 1))) {
      end--;
    }
    return new Span(start, end);
  }

  /** The note of the day, if there is one. */
  private record Own(Optional<FileOutline> file, Optional<EntryInfo> heading) {
    static Own of(WorkspaceIndex index, Optional<DailyNote> note) {
      if (note.isEmpty()) {
        return new Own(Optional.empty(), Optional.empty());
      }
      return switch (note.get()) {
        case DailyNote.InFile(Path path) ->
            new Own(index.file(path).map(FileIndex::outline), Optional.empty());
        case DailyNote.AtHeading(EntryInfo day) -> new Own(Optional.empty(), Optional.of(day));
        case DailyNote.Missing _, DailyNote.Refused _ ->
            new Own(Optional.empty(), Optional.empty());
      };
    }

    boolean has(Path path, Span place) {
      return file.filter(own -> own.file().path().equals(path)).isPresent()
          || heading
              .filter(day -> day.file().path().equals(path))
              .map(day -> day.entry().span())
              .filter(span -> span.start() <= place.start() && place.end() <= span.end())
              .isPresent();
    }

    List<Backlink> links(Backlinks backlinks) {
      return file.map(own -> backlinks.to(own.file().path()))
          .or(() -> heading.map(backlinks::to))
          .orElse(List.of());
    }

    Mentions mentions(WorkspaceIndex index, int limit, BooleanSupplier dropped) {
      return file.map(own -> Mentions.of(index, own, limit, dropped))
          .or(() -> heading.map(day -> Mentions.of(index, day, limit, dropped)))
          .orElse(Mentions.NONE);
    }
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayLinks[links="
        + links.size()
        + ", dates="
        + dates.size()
        + ", mentions="
        + mentions.size()
        + "]";
  }
}
