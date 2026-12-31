package orgami.cli.corpus;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import orgami.cli.corpus.Corpus.Problem;
import orgami.engine.agenda.AgendaFile;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.diagnostics.WorkspaceDiagnostics;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.InlineTimestamps;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TagPreferences;
import orgami.engine.preferences.TodoPreferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Trees;

/**
 * What the engine finds in the files of a corpus, as counts (DEC-017).
 *
 * <p>A label is a word of Org, or a keyword or a tag that the preferences declare. The settings
 * that the engine computes for a file also have what the file declares, so labels never come from
 * them: any name that is not in the preferences goes to {@link HiddenNames}.
 */
final class EngineInventory {
  /** The lines that set something for a file, and the names under which Org knows each. */
  private static final List<List<String>> FILE_SETTINGS =
      List.of(
          List.of("TODO", "SEQ_TODO", "TYP_TODO"),
          List.of("TAGS"),
          List.of("PRIORITIES"),
          List.of("CATEGORY"),
          List.of("FILETAGS"),
          List.of("SETUPFILE"),
          List.of("ARCHIVE"),
          List.of("STARTUP"));

  /** The names in {@code org-startup-options} of Org 9.8.7, in lower case. */
  private static final Set<String> STARTUP_OPTIONS =
      Set.of(
          ("fold overview nofold showall show2levels show3levels show4levels show5levels"
                  + " showeverything content indent noindent num nonum hidestars showstars odd"
                  + " oddeven align noalign shrink descriptivelinks literallinks inlineimages"
                  + " noinlineimages linkpreviews nolinkpreviews latexpreview nolatexpreview"
                  + " customtime logdone lognotedone nologdone lognoteclock-out nolognoteclock-out"
                  + " logrepeat lognoterepeat logdrawer nologdrawer logstatesreversed"
                  + " nologstatesreversed nologrepeat logreschedule lognotereschedule"
                  + " nologreschedule logredeadline lognoteredeadline nologredeadline logrefile"
                  + " lognoterefile nologrefile fninline nofninline fnlocal fnauto fnprompt"
                  + " fnconfirm fnplain fnadjust nofnadjust fnanon constcgs constsi noptag"
                  + " hideblocks nohideblocks hidedrawers nohidedrawers beamer entitiespretty"
                  + " entitiesplain")
              .split(" "));

  private final Preferences preferences;
  private final Optional<LocalDate> today;
  private final SettingsReader reader;
  private final Set<String> declaredKeywords;
  private final Set<String> declaredTags;
  private final List<FileIndex> files = new ArrayList<>();

  final Tally settings = new Tally();
  final Tally startup = new Tally();
  final HiddenNames otherStartup = new HiddenNames();
  final Tally keywords = new Tally();
  final HiddenNames otherKeywords = new HiddenNames();
  final Tally tags = new Tally();
  final HiddenNames otherTags = new HiddenNames();
  final HiddenNames categories = new HiddenNames();
  final Tally priorities = new Tally();
  final Tally repeaters = new Tally();
  final Tally diagnostics = new Tally();
  final Tally agenda = new Tally();
  final List<Problem> failures = new ArrayList<>();

  /** Files whose every line end is a carriage return alone, of which Emacs sees other lines. */
  int loneCarriageReturns;

  /**
   * @param today the first day of the agenda, which is not computed without it
   */
  EngineInventory(Preferences preferences, Optional<LocalDate> today) {
    this.preferences = preferences;
    this.today = today;
    this.reader = new SettingsReader(preferences);
    this.declaredKeywords = keywords(preferences.todo());
    this.declaredTags = tags(preferences.tags());
    FILE_SETTINGS.forEach(names -> settings.with(label(names)));
    keywords.with(declaredKeywords.toArray(String[]::new));
    tags.with(declaredTags.toArray(String[]::new));
    for (Repeater.Kind kind : Repeater.Kind.values()) {
      repeaters.with(kind.mark());
    }
    repeaters.with(HABIT);
    for (Diagnostic.Kind kind : Diagnostic.Kind.values()) {
      diagnostics.with(label(kind));
    }
  }

  private static final String HABIT = "with a limit, as in +2d/4d";

  private static Set<String> keywords(TodoPreferences preferences) {
    Set<String> words = new TreeSet<>();
    for (TodoPreferences todo : List.of(preferences, TodoPreferences.DEFAULTS)) {
      for (TodoPreferences.Sequence sequence : todo.sequences()) {
        words.addAll(sequence.active());
        words.addAll(sequence.done());
      }
    }
    return words;
  }

  private static Set<String> tags(TagPreferences preferences) {
    Set<String> names = new TreeSet<>(preferences.persistent());
    preferences.groups().forEach(group -> names.addAll(group.all()));
    names.add(EntryInfo.ARCHIVE_TAG);
    return names;
  }

  /** Reads a file with the engine. A failure is kept without its message, which may quote it. */
  void add(Path path, SourceText source) {
    LineEndings endings = source.lineEndings();
    if (endings.style() == LineEndings.Style.NONE && endings.loneCarriageReturns() > 0) {
      loneCarriageReturns++;
    }
    try {
      OrgFile file = reader.read(path, source);
      FileIndex index = FileIndex.of(file);
      addSettings(file.document());
      index.outline().entries().forEach(this::addEntry);
      addRepeaters(index.outline());
      files.add(index);
    } catch (RuntimeException | StackOverflowError e) {
      failures.add(new Problem(path, "exception " + e.getClass().getName()));
    }
  }

  /** Computes what needs all the files. Called once, after the last one. */
  Optional<String> finish() {
    try {
      WorkspaceIndex index = WorkspaceIndex.of(files);
      for (Diagnostic diagnostic : WorkspaceDiagnostics.of(index, preferences).all()) {
        diagnostics.add(label(diagnostic.kind()));
      }
      addAgenda(files.stream().map(FileIndex::outline).toList());
      return Optional.empty();
    } catch (RuntimeException | StackOverflowError e) {
      return Optional.of("exception " + e.getClass().getName());
    }
  }

  private void addAgenda(List<FileOutline> outlines) {
    WorkspaceAgenda dates = WorkspaceAgenda.of(outlines, preferences.agenda());
    String read = "expressions of the diary, read";
    String unread = "expressions of the diary, not read";
    agenda.with(read, unread);
    for (FileOutline outline : outlines) {
      AgendaFile file = AgendaFile.of(outline, preferences.agenda());
      int others = file.unreadDiaryExpressions(preferences.agenda().diaryDateStyle()).size();
      for (int i = 0; i < file.diaryExpressions(); i++) {
        agenda.add(i < others ? unread : read);
      }
    }
    if (today.isPresent()) {
      LocalDate first = today.get();
      for (int days : new int[] {7, 30}) {
        String label = String.format(Locale.ROOT, "occurrences in %2d days", days);
        agenda.with(label);
        dates.items(outlines, first, first.plusDays(days - 1L), first).stream()
            .filter(item -> item.kind() != AgendaItem.Kind.DIARY)
            .forEach(_ -> agenda.add(label));
      }
    }
  }

  private void addSettings(Document document) {
    SourceText source = document.source();
    Set<String> found = new HashSet<>();
    Set<String> options = new HashSet<>();
    for (KeywordLine line : Trees.all(document, KeywordLine.class)) {
      String key = line.key().map(source::text).orElse("").toUpperCase(Locale.ROOT);
      found.add(key);
      if (key.equals("STARTUP")) {
        line.value()
            .map(source::text)
            .ifPresent(value -> options.addAll(Arrays.asList(value.strip().split("\\s+"))));
      }
    }
    for (List<String> names : FILE_SETTINGS) {
      if (names.stream().anyMatch(found::contains)) {
        settings.add(label(names));
      }
    }
    Set<String> known = new HashSet<>();
    for (String option : options) {
      String name = option.toLowerCase(Locale.ROOT);
      if (!STARTUP_OPTIONS.contains(name)) {
        otherStartup.add(name);
      } else if (known.add(name)) {
        startup.add(name);
      }
    }
  }

  private void addEntry(EntryInfo entry) {
    entry.keyword().ifPresent(word -> addName(word, declaredKeywords, keywords, otherKeywords));
    entry.ownTags().forEach(tag -> addName(tag, declaredTags, tags, otherTags));
    categories.add(entry.category());
    entry.priority().ifPresent(value -> priorities.add(priority(value)));
  }

  private static void addName(String name, Set<String> declared, Tally tally, HiddenNames others) {
    if (declared.contains(name)) {
      tally.add(name);
    } else {
      others.add(name);
    }
  }

  /** Writes a priority as its cookie. Org knows one letter, or a number from 0 to 64. */
  private static String priority(int value) {
    if (value >= 0 && value < 'A') {
      return "[#" + value + "]";
    }
    boolean letter = value <= 'Z' || value >= 'a' && value <= 'z';
    return letter ? "[#" + (char) value + "]" : "other";
  }

  /** Counts the repeaters of planning lines, and of the other places that the agenda reads. */
  private void addRepeaters(FileOutline outline) {
    Document document = outline.file().document();
    Trees.all(document, TimestampNode.class).forEach(node -> addRepeaters(node.value()));
    for (EntryInfo entry : outline.entries()) {
      for (InlineTimestamp stamp : InlineTimestamps.of(entry)) {
        addRepeaters(stamp.value());
      }
    }
  }

  private void addRepeaters(OrgTimestamp stamp) {
    switch (stamp) {
      case DateStamp date -> date.repeater().ifPresent(this::addRepeater);
      case DateRange range -> {
        range.start().repeater().ifPresent(this::addRepeater);
        range.end().repeater().ifPresent(this::addRepeater);
      }
      case DiarySexp _ -> {}
    }
  }

  private void addRepeater(Repeater repeater) {
    repeaters.add(repeater.kind().mark());
    if (repeater.limit().isPresent()) {
      repeaters.add(HABIT);
    }
  }

  private static String label(List<String> names) {
    return "#+" + String.join(", #+", names);
  }

  private static String label(Diagnostic.Kind kind) {
    return kind.key().substring(kind.key().indexOf('.') + 1);
  }
}
