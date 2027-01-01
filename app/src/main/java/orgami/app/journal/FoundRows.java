package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.journal.FoundRow.Day;
import orgami.app.journal.FoundRow.Group;
import orgami.app.journal.FoundRow.Sign;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.Notice;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.FoundLink;
import orgami.engine.notes.JournalNotes;
import orgami.engine.notes.Note;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.JournalPreferences.StreamOrder;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.query.DateField;
import orgami.engine.query.Days;
import orgami.engine.query.FileMatcher;
import orgami.engine.query.GroupKey;
import orgami.engine.query.LinkMatcher;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.query.TagGroups;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewProblem;
import orgami.engine.view.ViewResult;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;

/**
 * Everything that a query finds for the search page, in the order of the page: the entries with a
 * date by day and time, those without one in the order of the files, then the notes, each file
 * before its headings. The entries are those that the same query finds in a view: {@link
 * ViewEvaluator} finds them. Files are found too, by {@link FileMatcher}: those in the folders of
 * the notes, and for {@link SearchKind#LINKS} alone the others that have a link that matches before
 * their first headline.
 *
 * <p>The notes of the journal are found wherever they are ({@link JournalNotes}): the files of the
 * days and of the periods, and in a date tree what is under the heading of one.
 *
 * <p>The notes are searched even if their area is kept out of the lists. Their headings are then no
 * entries of a list: they are found as a part of their note, with no day and no task among them.
 * Immutable.
 *
 * @param text the query, in the search language
 * @param problems why a query that is valid cannot be answered, such as one about projects while
 *     the preferences do not say what they are
 * @param links those of each file, kept for the next query of the same files
 * @param newestFirst whether the notes of the last days come first among those of the journal
 */
record FoundRows(
    String text,
    List<FoundRow> rows,
    List<String> problems,
    Map<FileOutline, List<FoundLink>> links,
    boolean newestFirst) {
  static final FoundRows NONE = none("", Map.of());

  FoundRows {
    rows = List.copyOf(rows);
    problems = List.copyOf(problems);
  }

  /** Returns no rows. */
  static FoundRows none(String text, Map<FileOutline, List<FoundLink>> links) {
    return new FoundRows(text, List.of(), List.of(), links, true);
  }

  /**
   * Returns the rows of a kind. What is found in the journal is in the order in which its days are
   * read one under another, but for what has a date of its own: the days, then the weeks, the
   * months and the years. Each note stays before its headings.
   */
  List<FoundRow> of(SearchKind kind) {
    Stream<FoundRow> of = rows.stream().filter(row -> row.kinds().contains(kind));
    return (kind == SearchKind.JOURNAL ? of.sorted(inJournal()) : of).toList();
  }

  private Comparator<FoundRow> inJournal() {
    Comparator<LocalDate> days =
        newestFirst ? Comparator.reverseOrder() : Comparator.naturalOrder();
    Comparator<JournalNotes.Of> notes =
        Comparator.comparing(
                (JournalNotes.Of of) -> of.period().map(period -> period.ordinal() + 1).orElse(0))
            .thenComparing(JournalNotes.Of::day, days);
    return (one, other) -> {
      int groups = Integer.compare(place(one.group()), place(other.group()));
      return groups != 0 || one.group() instanceof Day
          ? groups
          : notes.compare(one.journal().orElseThrow(), other.journal().orElseThrow());
    };
  }

  private static int place(Group group) {
    return switch (group) {
      case Day _ -> 0;
      case FoundRow.Undated _ -> 1;
      case FoundRow.Notes _ -> 2;
    };
  }

  /** Returns the view of a query, grouped by day as this page is. */
  static ViewPreferences view(String query) {
    return new ViewPreferences(
        "",
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "",
                query,
                Optional.empty(),
                NamedGroup.DAY,
                List.of(),
                List.of(),
                Optional.empty())));
  }

  /**
   * Finds what a valid query asks for. Not on the JavaFX Application Thread: the text of every file
   * is read.
   *
   * @param text a query of the search language
   * @param before what was found last
   */
  static FoundRows find(
      String text, Filter filter, SessionState state, Messages messages, FoundRows before) {
    ViewPreferences view = filter.in(view(text), state.preferences());
    List<FileOutline> files = state.content().listedFiles();
    ViewResult result =
        new ViewEvaluator(state.preferences(), state.content().agenda())
            .evaluate(view, files, state.today());
    if (!(QueryParser.parse(view.blocks().getFirst().query(), state.preferences().properties())
        instanceof ParsedQuery.Valid(Query query))) {
      return none(text, before.links());
    }
    // Their words are those of a view. Without one there is no need for the rows of a view.
    // The query says no order, so a wrong one is of lists.default_sort: the views tell of it.
    List<String> problems =
        result.blocks().getFirst().problems().stream()
                .allMatch(ViewProblem.UnknownSort.class::isInstance)
            ? List.of()
            : new ViewRows(state.preferences(), messages, state.today())
                .of(result).items().stream()
                    .filter(Notice.class::isInstance)
                    .map(Notice.class::cast)
                    .filter(notice -> notice.kind() == Notice.Kind.PROBLEM)
                    .map(Notice::text)
                    .toList();
    Map<FileOutline, List<FoundLink>> links = new IdentityHashMap<>();
    Set<Path> notes = notes(state);
    JournalNotes journal = JournalNotes.of(state.preferences().notes(), state.content().roots());
    List<FileOutline> searched =
        state.content().listedFilesAnd(notesAnd(journal, notes, state.content()));
    for (FileOutline file : searched) {
      List<FoundLink> known = before.links().get(file);
      links.put(file, known == null ? FoundLink.all(file) : known);
    }
    return new FoundRows(
        text,
        problems.isEmpty()
            ? new Finder(query, state, searched, notes, journal, links).rows(result)
            : List.of(),
        problems,
        links,
        state.preferences().ui().journal().streamOrder() == StreamOrder.NEWEST_FIRST);
  }

  /** The files in the folders of the notes, whatever their area says. */
  private static Set<Path> notes(SessionState state) {
    WorkspaceContent content = state.content();
    return Notes.list(
            content.index(),
            Notes.folders(content.roots(), state.preferences().notes()),
            content::isArchive)
        .stream()
        .map(Note::file)
        .collect(Collectors.toSet());
  }

  /** Adds the notes of the journal, which may be in no folder of the notes. */
  private static Set<Path> notesAnd(
      JournalNotes journal, Set<Path> notes, WorkspaceContent content) {
    Set<Path> all = new HashSet<>(notes);
    content.index().files().stream()
        .map(file -> file.outline().file().path())
        .filter(path -> !content.isArchive(path))
        .filter(path -> journal.isTree(path) || journal.file(path).isPresent())
        .forEach(all::add);
    return all;
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FoundRows[rows=" + rows.size() + "]";
  }

  private static final class Finder {
    /** What may give an entry its day, if the query does not ask for another date. */
    private static final List<DateField> FIELDS =
        List.of(
            DateField.SCHEDULED,
            DateField.DEADLINE,
            DateField.ACTIVE,
            DateField.CLOSED,
            DateField.INACTIVE);

    private final QueryMatcher headings;
    private final FileMatcher files;
    private final LinkMatcher links;
    private final WorkspaceIndex listed;
    private final List<FileOutline> searched;
    private final Set<Path> notes;
    private final JournalNotes journal;

    /** The entries that belong to a note of the journal. */
    private final Map<EntryInfo, JournalNotes.Of> ofJournal = new IdentityHashMap<>();

    private final Map<FileOutline, List<FoundLink>> known;

    /**
     * @param searched the files of the lists and the notes, in the order of the workspace
     */
    Finder(
        Query query,
        SessionState state,
        List<FileOutline> searched,
        Set<Path> notes,
        JournalNotes journal,
        Map<FileOutline, List<FoundLink>> known) {
      this.listed = state.content().listed();
      this.searched = searched;
      this.notes = notes;
      this.journal = journal;
      this.known = known;
      TagGroups groups = TagGroups.of(searched, state.preferences());
      this.headings = new QueryMatcher(query, state.preferences(), groups, state.today());
      this.files = new FileMatcher(query, state.preferences(), groups, state.today());
      this.links = new LinkMatcher(query, state.preferences(), groups, state.today());
    }

    List<FoundRow> rows(ViewResult result) {
      Map<EntryInfo, Group> found = new IdentityHashMap<>();
      List<EntryInfo> entries = new ArrayList<>();
      for (ViewResult.Group group : result.blocks().getFirst().groups()) {
        Group under =
            group.key() instanceof GroupKey.Day(LocalDate date)
                ? new Day(date)
                : new FoundRow.Undated();
        for (ViewResult.Row row : group.rows()) {
          found.put(row.entry(), under);
          entries.add(row.entry());
        }
      }
      for (FileOutline file : searched) {
        ofJournal.putAll(journal.entries(file));
        if (!isListed(file)) {
          file.entries().stream()
              .filter(entry -> !entry.hidden() && headings.test(entry))
              // Of another file that is no note, only what belongs to the journal.
              .filter(entry -> notes.contains(path(file)) || ofJournal.containsKey(entry))
              .forEach(entry -> found.put(entry, new FoundRow.Notes()));
        }
      }
      Map<Path, FileOutline> outlines =
          searched.stream().collect(Collectors.toMap(this::path, Function.identity(), (a, _) -> a));
      Set<EntryInfo> linked = Collections.newSetFromMap(new IdentityHashMap<>());
      List<FoundRow> dated = new ArrayList<>();
      List<FoundRow> undated = new ArrayList<>();
      List<FoundRow> ofFiles = new ArrayList<>();
      for (FileOutline file : searched) {
        boolean note = notes.contains(path(file));
        Optional<JournalNotes.Of> day = journal.file(path(file));
        boolean linkedFile = false;
        SourceText source = file.file().document().source();
        for (FoundLink link : known.get(file)) {
          List<String> words = words(link, source);
          if (link.entry().isEmpty()) {
            linkedFile = linkedFile || files.test(file, words);
          } else if (found.containsKey(link.entry().get())
              && !linked.contains(link.entry().get())
              && links.test(link.entry().get(), words)) {
            linked.add(link.entry().get());
          }
        }
        // Of a date tree that is in no list, only what is in its notes is searched.
        linkedFile = linkedFile && (note || day.isPresent() || isListed(file));
        boolean matches = (note || day.isPresent()) && files.test(file);
        if (matches || linkedFile) {
          Set<SearchKind> kinds = EnumSet.noneOf(SearchKind.class);
          if (note) {
            kinds.addAll(Set.of(SearchKind.ALL, SearchKind.NOTES));
          }
          if (linkedFile) {
            kinds.add(SearchKind.LINKS);
          }
          if (matches && day.isPresent()) {
            kinds.addAll(Set.of(SearchKind.ALL, SearchKind.JOURNAL));
          }
          ofFiles.add(
              new FoundRow(
                  file,
                  Optional.empty(),
                  new FoundRow.Notes(),
                  Optional.empty(),
                  Sign.FILE,
                  day,
                  kinds));
        }
        if (note || !isListed(file)) {
          for (EntryInfo entry : file.entries()) {
            if (found.containsKey(entry) && !(found.get(entry) instanceof Day)) {
              ofFiles.add(row(entry, file, new FoundRow.Notes(), linked.contains(entry), note));
            }
          }
        }
      }
      for (EntryInfo entry : entries) {
        FileOutline file = outlines.get(entry.file().path());
        boolean note = notes.contains(entry.file().path());
        Group group = found.get(entry);
        if (group instanceof Day) {
          dated.add(row(entry, file, group, linked.contains(entry), note));
        } else if (!note && isListed(file)) {
          undated.add(row(entry, file, group, linked.contains(entry), false));
        }
      }
      // Stable: the entries of one time stay in the order of the files.
      dated.sort(
          Comparator.comparing((FoundRow row) -> row.day().orElseThrow())
              .thenComparing(
                  row -> row.time().map(time -> time.hour() * 60 + time.minute()).orElse(24 * 60)));
      return Stream.of(dated, undated, ofFiles).flatMap(List::stream).toList();
    }

    private Path path(FileOutline file) {
      return file.file().path();
    }

    private boolean isListed(FileOutline file) {
      return listed.file(path(file)).isPresent();
    }

    private static List<String> words(FoundLink link, SourceText source) {
      List<String> words = new ArrayList<>();
      for (Span span :
          Stream.concat(Stream.of(link.link().target()), link.link().description().stream())
              .toList()) {
        words.add(source.text(span));
      }
      return words;
    }

    private FoundRow row(
        EntryInfo entry, FileOutline file, Group group, boolean linked, boolean note) {
      Set<SearchKind> kinds = EnumSet.of(SearchKind.ALL);
      if (group instanceof Day) {
        kinds.add(SearchKind.AGENDA);
      }
      if (entry.keyword().isPresent() && isListed(file)) {
        kinds.add(SearchKind.TASKS);
      }
      if (note) {
        kinds.add(SearchKind.NOTES);
      }
      if (linked) {
        kinds.add(SearchKind.LINKS);
      }
      Optional<JournalNotes.Of> day = Optional.ofNullable(ofJournal.get(entry));
      if (day.isPresent()) {
        kinds.add(SearchKind.JOURNAL);
      }
      Optional<ClockTime> time = Optional.empty();
      boolean deadline = false;
      if (group instanceof Day(LocalDate date)) {
        search:
        for (DateField field : FIELDS) {
          for (OrgTimestamp stamp : field.stamps(entry)) {
            if (Days.of(stamp).filter(days -> days.first().equals(date)).isPresent()) {
              time = time(stamp);
              deadline = field == DateField.DEADLINE;
              break search;
            }
          }
        }
      }
      boolean done = entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
      Sign sign =
          done
              ? Sign.TASK_DONE
              : deadline
                  ? Sign.DEADLINE
                  : entry.keyword().isPresent()
                      ? Sign.TASK
                      : group instanceof Day ? Sign.DATE : Sign.HEADING;
      return new FoundRow(file, Optional.of(entry), group, time, sign, day, kinds);
    }

    private static Optional<ClockTime> time(OrgTimestamp stamp) {
      return switch (stamp) {
        case DateStamp one -> one.start();
        case DateRange range -> range.start().start();
        default -> Optional.empty();
      };
    }
  }
}
