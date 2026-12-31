package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.editor.LineMarks;
import orgami.app.editor.LineMarks.Former;
import orgami.app.editor.LineMarks.Kind;
import orgami.app.editor.LineMarks.Label;
import orgami.app.editor.LineMarks.Piece;
import orgami.app.editor.LineMarks.Range;
import orgami.app.editor.LineMarks.Removed;
import orgami.app.editor.text.TextDocument;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.engine.history.ChangedEntry;
import orgami.engine.history.EntryFact;
import orgami.engine.history.NoteChanges;
import orgami.engine.operations.GeneratedChanges;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

class MarkBuilderTest {
  private static final Path NOTE = Path.of("/note.org");
  private static final Messages ENGLISH = Messages.load(Language.ENGLISH);
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

  static Comparison compare(Preferences preferences, String before, String after) {
    SettingsReader settings = new SettingsReader(preferences);
    return Comparison.between(
        settings.read(NOTE, SourceText.of(before)), settings.read(NOTE, SourceText.of(after)));
  }

  static LineMarks marks(Comparison comparison) {
    return marks(comparison, ENGLISH);
  }

  private static LineMarks marks(Comparison comparison, Messages messages) {
    return MarkBuilder.of(
        comparison.earlier(),
        comparison.later(),
        comparison.changes(),
        new MarkBuilder.Part(0, comparison.later().document().source().length()),
        messages,
        new FactWords(messages, TODAY));
  }

  private static LineMarks marks(String before, String after) {
    return marks(compare(Preferences.DEFAULTS, before, after));
  }

  /** What is marked as added and removed is what the comparison says, to the character. */
  @Test
  void theMarksAreTheRangesOfTheChanges() {
    int added = 0;
    int removed = 0;
    for (long seed = 1; seed <= 60; seed++) {
      for (GeneratedChanges.Change change : GeneratedChanges.of(seed)) {
        String where = "seed " + seed + ", " + change.operation();
        Comparison comparison = compare(change.preferences(), change.before(), change.after());
        LineMarks marks = marks(comparison);
        TextDocument document = new TextDocument();
        document.load(change.after());
        assertEquals(
            charactersAdded(comparison.changes(), document),
            charactersMarked(marks, document),
            where);
        added += comparison.changes().added().size();
        removed += comparison.changes().removed().size();
        checkRemoved(comparison, marks, document, where);
        checkLines(comparison.changes(), marks, document, where);
      }
    }
    assertTrue(added > 1_000 && removed > 500, added + " " + removed);
  }

  private static List<Integer> charactersAdded(NoteChanges changes, TextDocument document) {
    List<Integer> all = new ArrayList<>();
    boolean[] ends = ends(document);
    for (NoteChanges.Added one : changes.added()) {
      for (int at = one.span().start(); at < one.span().end(); at++) {
        if (!ends[at]) {
          all.add(at);
        }
      }
    }
    return all;
  }

  /** The characters that end lines, which are not in a line. */
  private static boolean[] ends(TextDocument document) {
    boolean[] ends = new boolean[document.length() + 1];
    int at = 0;
    for (int line = 0; line < document.lineCount(); line++) {
      int next =
          line + 1 < document.lineCount()
              ? document.offsetOf(new orgami.app.editor.text.TextPoint(line + 1, 0))
              : document.length();
      java.util.Arrays.fill(ends, at + document.line(line).length(), next, true);
      at = next;
    }
    return ends;
  }

  private static List<Integer> charactersMarked(LineMarks marks, TextDocument document) {
    List<Integer> all = new ArrayList<>();
    for (int line = 0; line < document.lineCount(); line++) {
      int start = document.offsetOf(new orgami.app.editor.text.TextPoint(line, 0));
      for (Range range : marks.at(line).added()) {
        assertTrue(range.end() <= document.line(line).length());
        IntStream.range(start + range.start(), start + range.end()).forEach(all::add);
      }
    }
    return all;
  }

  private static void checkRemoved(
      Comparison comparison, LineMarks marks, TextDocument document, String where) {
    NoteChanges changes = comparison.changes();
    List<Integer> passages = new ArrayList<>();
    for (int line = 0; line <= document.lineCount(); line++) {
      for (Removed one : marks.at(line).removed()) {
        String expected =
            one.passages().stream()
                .map(index -> changes.text(changes.removed().get(index)))
                .collect(Collectors.joining());
        String struck =
            one.lines().stream()
                .flatMap(former -> former.pieces().stream())
                .filter(Piece::struck)
                .map(Piece::text)
                .filter(text -> !text.equals(MarkBuilder.LINE_END))
                .collect(Collectors.joining());
        assertEquals(withoutEnds(expected), withoutEnds(struck), where);
        for (int index : one.passages()) {
          int at = changes.removed().get(index).at();
          int place = document.pointAt(at).line();
          assertTrue(line == place || line == place + 1 && line == document.lineCount(), where);
        }
        passages.addAll(one.passages());
      }
    }
    assertEquals(
        IntStream.range(0, changes.removed().size()).boxed().toList(),
        passages.stream().sorted().toList(),
        where);
  }

  private static String withoutEnds(String text) {
    return text.replace("\r", "").replace("\n", "");
  }

  /** Every line that is not as it was is a change, and no other one is. */
  private static void checkLines(
      NoteChanges changes, LineMarks marks, TextDocument document, String where) {
    boolean[] changed = new boolean[document.lineCount() + 1];
    for (NoteChanges.Added one : changes.added()) {
      int last = document.pointAt(one.span().end() - 1).line();
      for (int line = document.pointAt(one.span().start()).line(); line <= last; line++) {
        changed[line] = true;
      }
    }
    for (NoteChanges.Removed one : changes.removed()) {
      int line = document.pointAt(one.at()).line();
      changed[line] |= marks.at(line).isChange();
      changed[document.lineCount()] |= marks.at(document.lineCount()).isChange();
      assertTrue(marks.at(line).isChange() || marks.at(line + 1).isChange(), where);
    }
    for (int line = 0; line <= document.lineCount(); line++) {
      assertEquals(changed[line], marks.at(line).isChange(), where + ", line " + line);
    }
  }

  /** The labels of each entry are those of its facts, whatever made the change. */
  @Test
  void theLabelsAreThoseOfTheFactsOfTheEntry() {
    Map<String, Integer> kinds = new HashMap<>();
    for (long seed = 1; seed <= 60; seed++) {
      for (GeneratedChanges.Change change : GeneratedChanges.of(seed)) {
        Comparison comparison = compare(change.preferences(), change.before(), change.after());
        LineMarks marks = marks(comparison);
        TextDocument document = new TextDocument();
        document.load(change.after());
        Map<Integer, List<String>> expected = new HashMap<>();
        for (ChangedEntry entry : comparison.changes().entries()) {
          switch (entry) {
            case ChangedEntry.Added(int _, Span heading) ->
                expected.put(document.pointAt(heading.start()).line(), List.of("New"));
            case ChangedEntry.Changed one when one.later() >= 0 ->
                expected.put(
                    document.pointAt(one.heading().start()).line(),
                    one.facts().stream().flatMap(MarkBuilderTest::kinds).toList());
            default -> {}
          }
        }
        for (int line = 0; line < document.lineCount(); line++) {
          List<String> texts = marks.at(line).labels().stream().map(Label::text).toList();
          List<String> wanted = expected.getOrDefault(line, List.of());
          List<String> logs =
              texts.stream()
                  .filter(List.of("Clocked", "Note added", "Log changed")::contains)
                  .toList();
          List<String> others = texts.stream().filter(text -> !logs.contains(text)).toList();
          List<String> facts = wanted.stream().filter(text -> !text.equals("Log")).toList();
          String where = "seed " + seed + ", " + change.operation() + ", line " + line;
          assertEquals(facts.size(), others.size(), where);
          for (int i = 0; i < facts.size(); i++) {
            assertTrue(others.get(i).contains(facts.get(i)), where + ": " + facts.get(i));
          }
          boolean told =
              comparison.changes().entries().stream()
                  .filter(ChangedEntry.Changed.class::isInstance)
                  .map(ChangedEntry.Changed.class::cast)
                  .flatMap(one -> one.facts().stream())
                  .anyMatch(
                      fact -> fact instanceof EntryFact.State || fact instanceof EntryFact.Planned);
          assertTrue(wanted.contains("Log") ? told || !logs.isEmpty() : logs.isEmpty(), where);
        }
        comparison.changes().entries().stream()
            .filter(ChangedEntry.Changed.class::isInstance)
            .map(ChangedEntry.Changed.class::cast)
            .flatMap(one -> one.facts().stream())
            .forEach(fact -> kinds.merge(fact.getClass().getSimpleName(), 1, Integer::sum));
      }
    }
    assertEquals(10, kinds.size(), kinds.toString());
  }

  /** A part of each label that a fact has. */
  private static Stream<String> kinds(EntryFact fact) {
    return switch (fact) {
      case EntryFact.State(var from, var to) -> Stream.of(to.or(() -> from).orElseThrow());
      case EntryFact.Priority(var from, var to) ->
          Stream.of("Priority " + from.or(() -> to).orElseThrow());
      case EntryFact.Tags(List<String> added, List<String> removed) ->
          Stream.concat(
              added.stream().map(tag -> "+" + head(tag)),
              removed.stream().map(tag -> "−" + head(tag)));
      case EntryFact.Planned planned ->
          Stream.of(
              switch (planned.which()) {
                case SCHEDULED -> "Scheduled ";
                case DEADLINE -> "Deadline ";
                case CLOSED -> "Closed ";
              });
      case EntryFact.Property(String name, var _, var _) -> Stream.of("Property " + head(name));
      case EntryFact.Title _ -> Stream.of("Title");
      case EntryFact.Level(int from, int to) -> Stream.of(to < from ? "Promoted" : "Demoted");
      case EntryFact.Moved _ -> Stream.of("Moved");
      case EntryFact.Log _ -> Stream.of("Log");
      case EntryFact.Body _ -> Stream.of();
    };
  }

  private static String head(String name) {
    return name.substring(0, Math.min(20, name.length()));
  }

  private static List<String> labels(String before, String after, Messages messages) {
    return marks(compare(Preferences.DEFAULTS, before, after), messages).at(0).labels().stream()
        .map(Label::text)
        .toList();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          * TODO A | * DONE A | TODO → DONE | TODO → DONE
          * A | * TODO A | State TODO | État TODO
          * TODO A | * A | State TODO removed | État TODO retiré
          * [#A] A | * [#B] A | Priority A → B | Priorité A → B
          * A | * A :work: | +work | +work
          * A :work: | * A | −work | −work
          * Tiles of the kitchen | * Tiles of the bathroom | Title | Titre
          * A~DEADLINE: <2026-12-12 Sat> | * A~DEADLINE: <2026-12-15 Tue> | Deadline 12 → 15 Dec | Échéance 12 → 15 déc.
          * A~DEADLINE: <2026-11-30 Mon> | * A~DEADLINE: <2026-12-15 Tue> | Deadline 30 Nov → 15 Dec | Échéance 30 nov. → 15 déc.
          * A~DEADLINE: <2026-12-12 Sat> | * A~DEADLINE: <2026-12-12 Sat +1w> | Deadline <2026-12-12 Sat> → <2026-12-12 Sat +1w> | Échéance <2026-12-12 Sat> → <2026-12-12 Sat +1w>
          * A | * A~SCHEDULED: <2026-12-15 Tue 09:30> | Scheduled 15 Dec, 9:30 | Date planifiée 15 déc., 9:30
          * A~SCHEDULED: <2026-12-15 Tue> | * A | Scheduled 15 Dec removed | Date planifiée 15 déc. retirée
          * A | * A~:PROPERTIES:~:EFFORT: 1h~:END: | Property EFFORT | Propriété EFFORT
          * A~:PROPERTIES:~:EFFORT: 1h~:END: | * A | Property EFFORT removed | Propriété EFFORT retirée
          * A | ** A | Demoted | Descendue d’un niveau
          ** A | * A | Promoted | Remontée d’un niveau
          * A | * A~:LOGBOOK:~CLOCK: [2026-12-12 Sat 10:00]--[2026-12-12 Sat 11:00] =>  1:00~:END: | Clocked | Temps noté
          * A | * A~:LOGBOOK:~- Note taken on [2026-12-12 Sat 10:00] \\\\~  Some words~:END: | Note added | Note ajoutée
          """)
  void aLabelIsInTheWordsOfOrg(String before, String after, String english, String french) {
    String from = before.replace('~', '\n') + "\n";
    String to = after.replace('~', '\n') + "\n";
    List<String> said = labels(from, to, ENGLISH);
    assertTrue(said.contains(english), said.toString());
    List<String> dit = labels(from, to, Messages.load(Language.FRENCH));
    assertTrue(dit.contains(french), dit.toString());
  }

  @Test
  void anEntrySaysWhereItCameFrom() {
    LineMarks marks =
        marks(
            "* House\n** Tiles\nGrey.\n** Roof\nBlack.\n* Garden\n** Trees\n",
            "* House\n** Roof\nBlack.\n* Garden\n** Trees\n** Tiles\nGrey.\n");
    assertEquals("Moved from House", marks.at(5).labels().getFirst().text());
    assertEquals("Moved", marks.at(1).removed().getFirst().word().orElseThrow());
    assertEquals(1, marks.at(1).removed().getFirst().first());
  }

  @Test
  void aRemovedEntryIsOneLineThatOpensAndAPassageIsAllThere() {
    LineMarks marks =
        marks("* A\nOne.\nTwo.\nThree.\n* B\nText.\nMore.\n* C\n", "* A\nOne.\nThree.\n* C\n");
    Removed passage = marks.at(2).removed().getFirst();
    assertEquals(List.of(new Former(List.of(new Piece("Two.", true)))), passage.lines());
    assertFalse(passage.word().isPresent());
    assertTrue(marks.at(2).gone());
    assertFalse(marks.at(2).kind().isPresent(), "the line itself is as it was");
    Removed entry = marks.at(3).removed().getFirst();
    assertEquals("Removed", entry.word().orElseThrow());
    assertEquals(1, entry.first());
    assertEquals(3, entry.lines().size());
  }

  @Test
  void aWordThatChangedHasTheOldLineAboveIt() {
    LineMarks marks = marks("Grey tiles for the floor.\n", "Blue tiles for the floor.\n");
    assertEquals(Kind.CHANGED, marks.at(0).kind().orElseThrow());
    assertEquals(List.of(new Range(0, 4)), marks.at(0).added());
    assertEquals(
        List.of(new Piece("Grey", true), new Piece(" tiles for the floor.", false)),
        marks.at(0).removed().getFirst().lines().getFirst().pieces());
  }

  @Test
  void whatIsRemovedAtTheEndStandsAfterTheLastLine() {
    LineMarks marks = marks("One.\nTwo.\n", "One.\n");
    assertTrue(marks.at(2).gone());
    assertEquals(1, marks.at(2).removed().size());
    assertEquals(List.of(1), marks.changes());
  }

  @Test
  void onlyLongStretchesAreHidden() {
    List<String> lines = new ArrayList<>();
    IntStream.range(0, 40).forEach(i -> lines.add("Line " + i));
    List<String> after = new ArrayList<>(lines);
    after.set(12, "Another");
    after.set(21, "Another");
    after.set(31, "Another");
    LineMarks marks = marks(String.join("\n", lines) + "\n", String.join("\n", after) + "\n");
    // Between 12 and 21 there are eight lines, between 21 and 31 nine.
    assertEquals(Map.of(0, 8, 24, 27, 34, 40), new HashMap<>(MarkBuilder.unchanged(marks, 41)));
  }

  @Test
  void whatIsKeptBesideATextThatIsWrittenAddsNoLine() {
    LineMarks marks = marks("* TODO A\nOne.\nTwo.\n", "* DONE A\nTwo.\nThree.\n").beside();
    assertTrue(IntStream.range(0, 5).allMatch(line -> marks.at(line).removed().isEmpty()));
    assertTrue(IntStream.range(0, 5).allMatch(line -> marks.at(line).added().isEmpty()));
    assertTrue(marks.at(1).gone());
    assertEquals("TODO → DONE", marks.at(0).labels().getFirst().text());
  }

  @Test
  void noTextIsInWhatTheMarksSayOfThemselves() {
    String said = marks("* Secret\nWord.\n", "* Other\n").toString();
    assertFalse(said.contains("Secret") || said.contains("Word"), said);
    assertFalse(new Piece("Secret", true).toString().contains("Secret"));
    assertFalse(new Label("Secret", "Secret").toString().contains("Secret"));
  }
}
