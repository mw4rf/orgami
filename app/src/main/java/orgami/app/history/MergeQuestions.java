package orgami.app.history;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.editor.LineMarks;
import orgami.app.i18n.Messages;
import orgami.engine.history.EntryMerge;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.history.EntryMerge.Conflict;
import orgami.engine.history.EntryPairs;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.ConflictedFile;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.NeedsChoice;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Entry;

/**
 * What a rehearsed merge leaves for the user to choose, ready to be shown: for each file its
 * entries in conflict, each as both sides have it with its changes against the common version.
 * Immutable, and in memory only: it has the text of the user.
 *
 * @param sides the commits that were compared
 * @param notes the files that need a choice
 * @param settled what becomes of the files in conflict that need none, by their paths
 * @param merged how many entries have something from one side without a question
 */
record MergeQuestions(
    NeedsChoice.Sides sides, List<Note> notes, Map<String, FileResolution> settled, int merged) {

  /**
   * What makes a question the same one after another rehearsal: the file, the entry and all that a
   * choice depends on, to the character.
   *
   * @param seen the texts, and where they are
   * @param turn among the questions of the file that are the same otherwise
   * @param of how many these are, so that none of them is taken for another one
   */
  record Key(String path, List<Object> seen, int turn, int of) {
    /** Without the path and the texts. */
    @Override
    public String toString() {
      return "Key[" + turn + " of " + of + "]";
    }
  }

  /** What is to be chosen in a file. */
  enum Kind {
    /** What becomes of each entry in conflict. */
    ENTRIES,
    /** The file of one side. */
    WHOLE,
    /** One side deleted the file and the other changed it: whether it stays. */
    DELETION
  }

  /** What there is to see of a side. */
  sealed interface Sight {
    /** The side removed it. */
    record Gone() implements Sight {}

    /** It is no text. */
    record NoText(int bytes) implements Sight {}

    /**
     * A text with what changed since the common version.
     *
     * @param settings those of the note; empty if it is not to be read as Org
     */
    record Text(String text, LineMarks marks, Optional<Settings> settings) implements Sight {
      /** Describes the sizes only. */
      @Override
      public String toString() {
        return "Text[length=" + text.length() + "]";
      }
    }
  }

  /**
   * What a side has.
   *
   * @param place the titles of the entries that it is in, the outermost first
   * @param under how many entries are in it
   */
  record Version(Sight sight, List<String> place, int under) {
    /** Without the titles. */
    @Override
    public String toString() {
      return "Version[" + sight + "]";
    }
  }

  /**
   * One choice.
   *
   * @param id the number of the conflict in {@link Note#merge}
   * @param title of the entry; empty for a whole file and before the first headline
   * @param text whether the choice decides the text
   * @param place whether it decides where the entry is
   */
  record Question(
      Key key,
      int id,
      Optional<String> title,
      Version mine,
      Version theirs,
      boolean text,
      boolean place,
      Set<Choice> choices) {
    /** Without the title. */
    @Override
    public String toString() {
      return "Question[" + id + "]";
    }
  }

  /**
   * A file that needs a choice.
   *
   * @param whole names the choice of the whole file of one side; that of the only question if there
   *     is no other choice
   */
  record Note(
      ConflictedFile file, EntryMerge merge, Kind kind, Key whole, List<Question> questions) {
    /** Whether the changed file is mine, in a {@link Kind#DELETION}. */
    boolean isKeptByMine() {
      return file.mine().isPresent();
    }
  }

  MergeQuestions {
    notes = List.copyOf(notes);
    settled = Map.copyOf(settled);
  }

  /** Reads what a rehearsal has found. Not for the JavaFX thread. */
  static MergeQuestions of(
      NeedsChoice choice, SettingsReader settings, Messages messages, FactWords words) {
    Reader reader = new Reader(settings, messages, words);
    List<Note> notes = new ArrayList<>();
    Map<String, FileResolution> settled = new LinkedHashMap<>();
    int merged = 0;
    for (ConflictedFile file : choice.files()) {
      Optional<Map<String, FileResolution>> alone =
          new NeedsChoice(choice.sides(), List.of(file)).byThemselves(settings);
      EntryMerge merge = file.merge(settings);
      merged += merge.mergedByThemselves();
      if (alone.isPresent()) {
        settled.putAll(alone.get());
      } else {
        notes.add(reader.note(file, merge));
      }
    }
    return new MergeQuestions(choice.sides(), notes, settled, merged);
  }

  /** Makes the notes with the settings and the words of one reading. */
  private record Reader(SettingsReader settings, Messages messages, FactWords words) {
    Note note(ConflictedFile file, EntryMerge merge) {
      Key whole =
          new Key(
              file.path(),
              Stream.of(file.ancestor(), file.mine(), file.theirs())
                  .<Object>map(version ->
                      version.map(one -> ByteBuffer.wrap(one.bytes()).asReadOnlyBuffer()))
                  .toList(),
              0,
              1);
      if (!merge.wholeFileOnly()) {
        return new Note(file, merge, Kind.ENTRIES, whole, questions(file, merge));
      }
      boolean deletion =
          file.ancestor().isPresent() && file.mine().isPresent() != file.theirs().isPresent();
      Question question =
          new Question(
              whole,
              0,
              Optional.empty(),
              wholeFile(file, file.mine()),
              wholeFile(file, file.theirs()),
              true,
              false,
              merge.conflicts().getFirst().choices());
      return new Note(file, merge, deletion ? Kind.DELETION : Kind.WHOLE, whole, List.of(question));
    }

    private Version wholeFile(ConflictedFile file, Optional<ConflictedFile.Version> version) {
      if (version.isEmpty()) {
        return new Version(new Sight.Gone(), List.of(), 0);
      }
      if (version.get().text().isEmpty()) {
        return new Version(new Sight.NoText(version.get().bytes().length), List.of(), 0);
      }
      String text = version.get().text().get();
      OrgFile now = settings.read(file.file(), SourceText.of(text));
      // Without a text to compare with there is nothing to mark.
      LineMarks marks =
          file.ancestor()
              .flatMap(ConflictedFile.Version::text)
              .map(before -> marks(settings.read(file.file(), SourceText.of(before)), now))
              .orElse(LineMarks.NONE);
      return new Version(
          file.inWorkspace()
              ? new Sight.Text(text, marks, Optional.of(now.settings()))
              : new Sight.Text(text, withoutLabels(marks, text), Optional.empty()),
          List.of(),
          0);
    }

    /** The words of Org say nothing about a text that is none of Org. */
    private static LineMarks withoutLabels(LineMarks marks, String text) {
      int lines = (int) text.chars().filter(c -> c == '\n').count() + 1;
      return LineMarks.of(
          IntStream.rangeClosed(0, lines)
              .mapToObj(marks::at)
              .map(mark ->
                  new LineMarks.Mark(
                      mark.kind(), mark.gone(), mark.added(), List.of(), mark.removed()))
              .toList());
    }

    private LineMarks marks(OrgFile earlier, OrgFile later) {
      Comparison comparison = Comparison.between(earlier, later);
      return MarkBuilder.of(
          earlier,
          later,
          comparison.changes(),
          new MarkBuilder.Part(0, later.document().source().text().length()),
          messages,
          words);
    }

    /** One of the three texts, by its entries. */
    private record Text(OrgFile file, List<EntryInfo> entries) {
      String of(EntryMerge.Version version) {
        return file.document().source().text(version.text());
      }

      List<String> place(EntryMerge.Version version) {
        return version.entry() == EntryPairs.TOP
            ? List.of()
            : entries.get(version.entry()).outlinePath();
      }

      int under(EntryMerge.Version version) {
        if (version.entry() == EntryPairs.TOP) {
          return 0;
        }
        List<Entry> all = file.document().allEntries();
        int level = all.get(version.entry()).level();
        int next = version.entry() + 1;
        while (next < all.size() && all.get(next).level() > level) {
          next++;
        }
        return next - version.entry() - 1;
      }

      /** With the entries in it. */
      String whole(EntryMerge.Version version) {
        return version.entry() == EntryPairs.TOP
            ? of(version)
            : file.document()
                .source()
                .text(file.document().allEntries().get(version.entry()).span());
      }

      /** The entry alone, read as in its file. */
      OrgFile alone(EntryMerge.Version version) {
        return part(of(version));
      }

      OrgFile part(String text) {
        return new OrgFile(
            file.path(),
            OrgParser.parse(SourceText.of(text), file.settings().syntax()),
            file.settings());
      }
    }

    private Text text(ConflictedFile file, Optional<ConflictedFile.Version> version) {
      OrgFile read =
          settings.read(
              file.file(), SourceText.of(version.flatMap(ConflictedFile.Version::text).orElse("")));
      return new Text(read, FileOutline.of(read).entries());
    }

    private List<Question> questions(ConflictedFile file, EntryMerge merge) {
      Text ancestor = text(file, file.ancestor());
      Text mine = text(file, file.mine());
      Text theirs = text(file, file.theirs());
      Map<List<Object>, Integer> count = new HashMap<>();
      List<List<Object>> seen = new ArrayList<>();
      for (Conflict conflict : merge.conflicts()) {
        // What was removed with an entry comes back with it.
        boolean all = conflict.mine().isEmpty() || conflict.theirs().isEmpty();
        List<Object> one = new ArrayList<>();
        one.addAll(seen(ancestor, conflict.ancestor(), all));
        one.addAll(seen(mine, conflict.mine(), all));
        one.addAll(seen(theirs, conflict.theirs(), all));
        one.addAll(Arrays.asList(conflict.text(), conflict.place(), conflict.choices()));
        seen.add(List.copyOf(one));
        count.merge(seen.getLast(), 1, Integer::sum);
      }
      Map<List<Object>, Integer> turn = new HashMap<>();
      List<Question> questions = new ArrayList<>();
      for (Conflict conflict : merge.conflicts()) {
        List<Object> one = seen.get(conflict.id());
        questions.add(
            new Question(
                new Key(file.path(), one, turn.merge(one, 1, Integer::sum), count.get(one)),
                conflict.id(),
                title(mine, conflict.mine()).or(() -> title(theirs, conflict.theirs())),
                version(ancestor, conflict.ancestor(), mine, conflict.mine()),
                version(ancestor, conflict.ancestor(), theirs, conflict.theirs()),
                conflict.text(),
                conflict.place(),
                conflict.choices()));
      }
      return List.copyOf(questions);
    }

    private static List<Object> seen(Text text, Optional<EntryMerge.Version> version, boolean all) {
      return version.isEmpty()
          ? List.of(false)
          : List.of(
              all ? text.whole(version.get()) : text.of(version.get()), text.place(version.get()));
    }

    private static Optional<String> title(Text text, Optional<EntryMerge.Version> version) {
      return version
          .filter(one -> one.entry() != EntryPairs.TOP)
          .map(one -> text.entries().get(one.entry()).title());
    }

    private Version version(
        Text ancestor,
        Optional<EntryMerge.Version> before,
        Text side,
        Optional<EntryMerge.Version> now) {
      if (now.isEmpty()) {
        return new Version(new Sight.Gone(), List.of(), 0);
      }
      OrgFile later = side.alone(now.get());
      OrgFile earlier = before.map(ancestor::alone).orElseGet(() -> side.part(""));
      return new Version(
          new Sight.Text(
              side.of(now.get()), marks(earlier, later), Optional.of(side.file().settings())),
          side.place(now.get()),
          side.under(now.get()));
    }
  }
}
