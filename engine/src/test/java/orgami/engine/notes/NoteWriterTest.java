package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.CreatePeriod;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.Refusal;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences.SlugSeparator;

class NoteWriterTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final Path OTHER = Path.of("/home/anna/other").toAbsolutePath();
  private static final Path FOLDER = ROOT.resolve("notes");
  private static final LocalDate DAY = LocalDate.of(2024, 2, 9);
  private static final String ID = "11111111-1111-4111-8111-000000000001";
  private static final String DRAWER = ":PROPERTIES:\n:ID:       " + ID + "\n:END:\n";
  private static final String TREE = "notes.daily.mode = \"datetree\"\n";

  private static NoteWriter writer(String preferences) {
    return new NoteWriter(Files.preferences(preferences), () -> ID);
  }

  private static NewNote note(String preferences, String title, Path... taken) {
    return writer(preferences).note(title, FOLDER, List.of(taken), DAY);
  }

  private static String text(String preferences, String title) {
    return assertInstanceOf(NewNote.Planned.class, note(preferences, title)).operation().text();
  }

  /** The drawer is that of the oracle case id-file-level. */
  @Test
  void aNoteIsTheTemplateByteForByte() {
    assertEquals(DRAWER + "#+title: Caf\u00E9 & [Co]\n", text("", "  Caf\u00E9 & [Co] "));
    assertEquals("#+title: a $1 \\ {dd}\n", text("notes.file_id = false", "a $1 \\ {dd}"));
    String template =
        "notes.new_note_template = [\"#+title: {title}\", \"#+date: {yyyy}-{MM}-{dd}\", \"\","
            + " \"{{{{x}} { }\", \"* {title} \"]\n";
    String filled = "#+title: T\n#+date: 2024-02-09\n\n{{x} { }\n* T \n";
    assertEquals(DRAWER + filled, text(template, "T"));
    assertEquals(filled, text(template + "notes.file_id = false", "T"));
    assertEquals("\n", text("notes = { new_note_template = [], file_id = false }", "T"));
  }

  private static Set<LocalDate> days(String preferences, Map<String, String> files) {
    LocalDate first = LocalDate.of(2024, 1, 29);
    LocalDate last = LocalDate.of(2024, 3, 10);
    NoteWriter writer = writer(preferences);
    WorkspaceIndex index = index(ROOT, files);
    Set<LocalDate> found = writer.days(index, List.of(ROOT), first, last);
    // What is marked is what opens.
    assertEquals(
        first
            .datesUntil(last.plusDays(1))
            .filter(day ->
                writer
                    .daily(index, List.of(ROOT), day)
                    .filter(note ->
                        note instanceof DailyNote.InFile || note instanceof DailyNote.AtHeading)
                    .isPresent())
            .collect(Collectors.toSet()),
        found);
    return found;
  }

  @Test
  void theDaysThatHaveANote() {
    Map<String, String> files =
        Map.of(
            "journal/2024-02-09.org",
            "x\n",
            "journal/20240210.org",
            "x\n",
            "journal/2024-03-11.org",
            "after the last day\n",
            "2024-02-12.org",
            "in another folder\n",
            "journal.org",
            "* 2024\n** 2024-02 February\n*** 2024-02-14 Wednesday\n*** 2024-02-15 Thursday\n");
    LocalDate day = LocalDate.of(2024, 2, 9);
    assertEquals(Set.of(day), days("", files));
    assertEquals(
        Set.of(day, day.plusDays(1)),
        days("notes.daily.also_named = [\"{yyyy}{MM}{dd}.org\"]", files));
    assertEquals(Set.of(day.plusDays(5), day.plusDays(6)), days(TREE, files));
    assertEquals(Set.of(), days("notes.daily.mode = \"off\"", files));
    assertEquals(Set.of(), days(TREE, Map.of()));
  }

  @Test
  void aTemplateKeepsItsIdentifier() {
    String drawer = ":PROPERTIES:\\n:ID: own\\n:END:";
    assertEquals(
        ":PROPERTIES:\n:ID: own\n:END:\n",
        text("notes.new_note_template = [\"" + drawer + "\"]", "T"));
  }

  private static NewNote ofKind(String kind, String title, Path... taken) {
    String preferences = "[[notes.kind]]\nname = \"Walk\"\n" + kind;
    return writer(preferences)
        .note(
            title,
            Files.preferences(preferences).notes().kinds().getFirst(),
            FOLDER,
            List.of(taken),
            DAY);
  }

  @Test
  void aNoteOfAKindIsItsTemplateInItsDirectory() {
    String kind =
        "directory = \"walks/long\"\nfile_name = \"{yyyy}-{slug}.org\"\n"
            + "template = [\"#+title: Walk to {title}\", \"#+date: {yyyy}-{MM}-{dd}\", \"* Birds\"]";
    Path folder = FOLDER.resolve("walks").resolve("long");
    NewNote.Planned made = assertInstanceOf(NewNote.Planned.class, ofKind(kind, "The Dam"));
    assertEquals(folder.resolve("2024-the-dam.org"), made.file());
    assertEquals(
        DRAWER + "#+title: Walk to The Dam\n#+date: 2024-02-09\n* Birds\n",
        made.operation().text());
    assertEquals(
        folder.resolve("2024-the-dam-2.org"),
        assertInstanceOf(NewNote.Planned.class, ofKind(kind, "The Dam", made.file())).file());
    assertEquals(
        folder.resolve("con_.org"),
        assertInstanceOf(NewNote.Planned.class, ofKind("directory = \"walks/long\"", "Con"))
            .file());
  }

  /** The preferences refuse the templates that would be refused here for their first line. */
  @Test
  void whatThePreferencesSayOfTheTemplateOfAKindIsWhatHappens() {
    for (String template :
        List.of(
            "[]",
            "[\"\"]",
            "[\"* {title}\"]",
            "[\"*{title}\"]",
            "[\"\", \"* {title}\"]",
            "[\"# x\", \"* {title}\"]",
            "[\"* {title}\\nx\"]",
            "[\"* {title}\", \":PROPERTIES:\", \":ID: {id}\", \":END:\"]")) {
      boolean refused =
          new orgami.engine.preferences.PreferencesReader()
              .read("[[notes.kind]]\nname = \"A\"\ntemplate = " + template).errors().stream()
                  .anyMatch(problem -> problem.path().equals("notes.kind[0].template"));
      assertEquals(
          refused,
          note("notes.new_note_template = " + template, "T") instanceof NewNote.Refused,
          template);
    }
  }

  /** plan/CONFIG.md §10, although Org writes a drawer in a file without text. */
  @Test
  void aTemplateWithoutTextBeforeItsHeadlineHasNoPlaceForAnIdentifier() {
    for (String template : List.of("[\"* {title}\"]", "[]")) {
      assertEquals(
          new NewNote.Refused(Refusal.NO_TEXT_BEFORE_HEADLINES),
          note("notes.new_note_template = " + template, "T"),
          template);
    }
  }

  @Test
  void aTemplateThatIsHalfABlockIsRefused() {
    assertEquals(
        new NewNote.Refused(Refusal.UNUSUAL_NEW_TEXT),
        note("notes.new_note_template = [\"#+begin_quote\"]", "T"));
  }

  @Test
  void unusualTitles() {
    assertEquals(new NewNote.Refused(Refusal.EMPTY_TITLE), note("", " \t\u2003"));
    assertEquals(new NewNote.Refused(Refusal.TITLE_OF_SEVERAL_LINES), note("", "a\nb"));
    assertEquals(new NewNote.Refused(Refusal.TITLE_OF_SEVERAL_LINES), note("", "a\rb"));
    assertEquals(new NewNote.Refused(Refusal.INVALID_CHARACTER), note("", "a\u0000b"));
    assertEquals(new NewNote.Refused(Refusal.INVALID_CHARACTER), note("", "a\uD83Db"));
  }

  @Test
  void theNameOfTheFile() {
    Map<String, String> names =
        Map.ofEntries(
            Map.entry("Water the Plants", "water-the-plants"),
            Map.entry("  \u00C9t\u00E9: l'\u0153uvre, n\u00B0 2!", "ete-l-\u0153uvre-n-2"),
            Map.entry("E\u0301te\u0301", "ete"),
            Map.entry("../a/b\\c.org", "a-b-c-org"),
            Map.entry(".hidden", "hidden"),
            Map.entry("a -- b --", "a-b"),
            Map.entry("~#*?\uD83D\uDE00", "note"),
            Map.entry("\u0130stanbul", "istanbul"),
            // The short sign of this letter is no accent to remove.
            Map.entry("\u0418\u0306\u043E\u0434", "\u0439\u043E\u0434"),
            Map.entry("\u6771\u4EAC 1", "\u6771\u4EAC-1"));
    names.forEach(
        (title, name) -> assertEquals(name, NoteWriter.name(title, SlugSeparator.HYPHEN), name));
    assertEquals("x".repeat(100), NoteWriter.name("x".repeat(300), SlugSeparator.HYPHEN));
    assertEquals("x".repeat(99), NoteWriter.name("x".repeat(99) + " y", SlugSeparator.HYPHEN));
    String cut = NoteWriter.name("\u6771".repeat(100), SlugSeparator.HYPHEN);
    assertEquals(99, cut.getBytes(StandardCharsets.UTF_8).length);
  }

  /** What org-roam's own function gives in the reference Emacs for these titles. */
  @Test
  void withAnUnderscoreTheNameIsThatOfOrgRoam() {
    Map<String, String> names =
        Map.ofEntries(
            Map.entry("..L'\u00C9t\u00E9 \u00E0 \u00D1and\u00FA!", "l_ete_a_nandu"),
            // Greek: smooth breathing stays, circumflex (U+0342) stays, tonos goes.
            Map.entry(
                "\u1F08\u03B8\u1FC6\u03BD\u03B1\u03B9: \u0389",
                "\u1F00\u03B8\u1FC6\u03BD\u03B1\u03B9_\u03B7"),
            Map.entry("\u039F\u0394\u039F\u03A3", "\u03BF\u03B4\u03BF\u03C2"),
            Map.entry(
                "\u0419\u043E\u0434 \u0438 \u0401\u0436", "\u0438\u043E\u0434_\u0438_\u0435\u0436"),
            // An arrow above is not among the marks that go.
            Map.entry("x\u20D7 A", "x\u20D7_a"),
            Map.entry("n\u00B0 \u00B2 \u2167 \u00BD \u00AA", "n_\u2177_\u00AA"),
            Map.entry("a_ _b -", "a_b"),
            Map.entry("\u2026", "note"));
    names.forEach((title, name) ->
        assertEquals(name, NoteWriter.name(title, SlugSeparator.UNDERSCORE), name));
    // org-roam does not cut.
    assertEquals("x".repeat(99), NoteWriter.name("x".repeat(99) + " y", SlugSeparator.UNDERSCORE));
  }

  @Test
  void aNameThatIsTakenGetsANumber() {
    assertEquals(FOLDER.resolve("a-b.org"), file(note("", "A b", ROOT.resolve("a-b.org"))));
    assertEquals(FOLDER.resolve("a-b-2.org"), file(note("", "A b", FOLDER.resolve("A-B.org"))));
    assertEquals(
        FOLDER.resolve("a-b-4.org"),
        file(
            note(
                "",
                "A b",
                FOLDER.resolve("a-b.org"),
                FOLDER.resolve("a-b-2.org"),
                FOLDER.resolve("x/../a-b-3.org"))));
    assertEquals(
        FOLDER.resolve("\u0439-2.org"),
        file(note("", "\u0439", FOLDER.resolve("\u0438\u0306.org"))));
  }

  private static Path file(NewNote note) {
    return assertInstanceOf(NewNote.Planned.class, note).file();
  }

  @Test
  void noDailyNotes() {
    Supplier<String> none =
        () -> {
          throw new AssertionError("no identifier is needed");
        };
    NoteWriter off = new NoteWriter(Files.preferences("notes.daily.mode = \"off\""), none);
    WorkspaceIndex index = index(ROOT, Map.of("journal/2024-02-09.org", "x\n"));
    assertEquals(Optional.empty(), off.daily(index, List.of(ROOT), DAY));
  }

  /** The language is that of whoever makes the note, and not one of the computer. */
  @Test
  void theNamesOfTheDayAndTheMonthAreThoseThatAreGiven() {
    String preferences =
        "notes.file_id = false\n"
            + "[notes.daily]\n"
            + "template = [\"#+title: {EEEE} {d} {MMMM} {yyyy}\", \"{xxxx}-W{ww}\"]\n"
            + "entry = \"* {EEEE} {d} {MMMM} (W{ww}) {HH}:{mm} {text}\"\n"
            + "[notes.weekly]\nmode = \"file\"\ntemplate = [\"{EEEE} {d} {MMMM}, {xxxx}-W{ww}\"]\n"
            + "[notes.monthly]\nmode = \"file\"\ntemplate = [\"{EEEE} {d} {MMMM}, {xxxx}-W{ww}\"]\n"
            + "[notes.yearly]\nmode = \"file\"\ntemplate = [\"{EEEE} {d} {MMMM}, {xxxx}-W{ww}\"]\n";
    DateNames others =
        new DateNames(
            List.of("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"),
            IntStream.rangeClosed(1, 12).mapToObj(month -> "mois " + month).toList());
    assertNames(
        preferences,
        DateNames.ENGLISH,
        "Friday 9 February",
        "Monday 5 February, 2024-W06",
        "Thursday 1 February, 2024-W05",
        "Monday 1 January, 2024-W01");
    assertNames(
        preferences,
        others,
        "vendredi 9 mois 2",
        "lundi 5 mois 2, 2024-W06",
        "jeudi 1 mois 2, 2024-W05",
        "lundi 1 mois 1, 2024-W01");
  }

  private static void assertNames(String text, DateNames names, String day, String... periods) {
    NoteWriter writer = new NoteWriter(Files.preferences(text), () -> ID, DAY.atTime(14, 5), names);
    assertEquals(
        new CreateFile("#+title: " + day + " 2024\n2024-W06\n"),
        assertInstanceOf(
                DailyNote.Missing.class,
                writer.daily(WorkspaceIndex.EMPTY, List.of(ROOT), DAY).orElseThrow())
            .operation());
    List<NotePeriod> kinds = List.of(NotePeriod.WEEK, NotePeriod.MONTH, NotePeriod.YEAR);
    for (int i = 0; i < kinds.size(); i++) {
      assertEquals(
          new CreateFile(periods[i] + "\n"),
          assertInstanceOf(
                  DailyNote.Missing.class,
                  writer
                      .periodic(kinds.get(i), WorkspaceIndex.EMPTY, List.of(ROOT), DAY)
                      .orElseThrow())
              .operation());
    }
    assertEquals(day + " (W06) 14:05 Rain", writer.entry("Rain", DAY).entry().title());
  }

  @Test
  void aFilePerDay() {
    DailyNote.Missing missing = missing("", WorkspaceIndex.EMPTY);
    assertEquals(ROOT.resolve("journal/2024-02-09.org"), missing.file());
    assertEquals(new CreateFile(DRAWER + "#+title: 2024-02-09\n"), missing.operation());
    assertTrue(missing.newFile());

    WorkspaceIndex index = index(OTHER, Map.of("journal/2024-02-09.org", "x\n"));
    assertEquals(new DailyNote.InFile(OTHER.resolve("journal/2024-02-09.org")), daily("", index));

    String named =
        "notes.file_id = false\nnotes.daily = { directory = \"\", file_name = \"{dd}{MM}.org\","
            + " template = [\"* {yyyy}\"] }";
    missing = missing(named, index);
    assertEquals(ROOT.resolve("0902.org"), missing.file());
    assertEquals(new CreateFile("* 2024\n"), missing.operation());
    assertEquals(
        new DailyNote.Refused(Refusal.NOT_AN_ORG_NAME),
        daily("notes.daily.file_name = \"{dd}.txt\"", index));
    assertEquals(
        new DailyNote.Refused(Refusal.NAME_NOT_PORTABLE),
        daily("notes.daily.directory = \"\\u0000\"", index));
  }

  @Test
  void aDateTree() {
    DailyNote.Missing missing = missing(TREE, WorkspaceIndex.EMPTY);
    assertEquals(ROOT.resolve("journal.org"), missing.file());
    assertEquals(new CreateDay(DAY), missing.operation());
    assertTrue(missing.newFile());

    for (String end : List.of("\n", "\r\n")) {
      String text =
          "* 2024\n** 2024-02 February\n*** 2024-02-08 Thursday\n*** 2024-02-09 vendredi\nx\n"
              .replace("\n", end);
      WorkspaceIndex index = index(OTHER, Map.of("journal.org", text));
      DailyNote.AtHeading found = assertInstanceOf(DailyNote.AtHeading.class, daily(TREE, index));
      assertEquals("2024-02-09 vendredi", found.day().title());

      // The day goes into the file that is there, not into a new one of the first folder.
      DailyNote.Missing next =
          assertInstanceOf(
              DailyNote.Missing.class,
              writer(TREE).daily(index, List.of(ROOT, OTHER), DAY.plusDays(1)).orElseThrow());
      assertEquals(OTHER.resolve("journal.org"), next.file());
      assertFalse(next.newFile());
    }
    assertEquals(
        new DailyNote.Refused(Refusal.TARGET_NOT_FOUND),
        daily(
            TREE,
            index(ROOT, Map.of("journal.org", ":PROPERTIES:\n:DATE_TREE: t\n:END:\n* 2024\n"))));
    assertEquals(
        new DailyNote.Refused(Refusal.NOT_AN_ORG_NAME),
        daily(TREE + "notes.daily.datetree_file = \"journal.txt\"", WorkspaceIndex.EMPTY));
  }

  /** What is typed says more of the entry than the pattern does. */
  @Test
  void aKeywordTypedFirstMakesATask() {
    NewEntry task = writer("").entry("TODO  call the plumber", DAY).entry();
    assertEquals(Optional.of("TODO"), task.keyword());
    assertEquals("00:00 call the plumber", task.title());
    assertEquals(Optional.empty(), task.scheduled());

    String scheduled = "[notes.daily]\ntasks = \"schedule\"\nentry = \"* TODO {text}\"\n";
    NewEntry done = writer(scheduled).entry("DONE paid", DAY).entry();
    assertEquals(Optional.of("DONE"), done.keyword());
    assertEquals("paid", done.title());
    assertEquals(Optional.empty(), done.scheduled());
    NewEntry open = writer(scheduled).entry("Rain", DAY).entry();
    assertEquals(Optional.of("TODO"), open.keyword());
    assertTrue(open.scheduled().isPresent());

    // A word alone is a text, and so is one that is no keyword of the file.
    for (String text : List.of("TODO", "TODOS are many", "todo call")) {
      NewEntry plain = writer("").entry(text, DAY).entry();
      assertEquals(Optional.empty(), plain.keyword());
      assertEquals("00:00 " + text, plain.title());
    }
  }

  @Test
  void theFileOfAMissingNoteAsItWouldBe() {
    assertEquals(
        DRAWER + "#+title: 2024-02-09\n",
        writer("")
            .with(missing("", WorkspaceIndex.EMPTY), WorkspaceIndex.EMPTY)
            .document()
            .source()
            .text());
    String text = "* 2024\n** 2024-02 February\n*** 2024-02-08 Thursday\n";
    WorkspaceIndex index = index(OTHER, Map.of("journal.org", text));
    DailyNote.Missing next =
        assertInstanceOf(
            DailyNote.Missing.class,
            writer(TREE).daily(index, List.of(ROOT, OTHER), DAY).orElseThrow());
    assertEquals(
        text + "*** 2024-02-09 Friday\n",
        writer(TREE).with(next, index).document().source().text());
  }

  @Test
  void theFileOfAMissingNoteOfAPeriodAsItWouldBe() {
    assertEquals(
        DRAWER + "#+title: 2024-W06\n",
        writer(WEEKLY)
            .with(
                assertInstanceOf(
                    DailyNote.Missing.class, week(WEEKLY, WorkspaceIndex.EMPTY, "2024-02-09")),
                WorkspaceIndex.EMPTY)
            .document()
            .source()
            .text());
    String tree = "[notes.yearly]\nmode = \"datetree\"\n";
    WorkspaceIndex index = index(OTHER, Map.of("journal.org", "* 2023\n"));
    DailyNote.Missing year =
        assertInstanceOf(DailyNote.Missing.class, period(tree, NotePeriod.YEAR, index));
    assertEquals("* 2023\n* 2024\n", writer(tree).with(year, index).document().source().text());
  }

  private static final String WEEKLY = "notes.weekly.mode = \"file\"\n";

  private static DailyNote week(String preferences, WorkspaceIndex index, String day) {
    return writer(preferences)
        .periodic(NotePeriod.WEEK, index, List.of(ROOT, OTHER), LocalDate.parse(day))
        .orElseThrow();
  }

  /** The seven days of a week have one note, in the year that the week belongs to. */
  @Test
  void theNoteOfAWeekAtTheTurnOfTheYear() {
    for (String day : List.of("2026-12-28", "2026-12-31", "2027-01-01", "2027-01-03")) {
      DailyNote.Missing missing =
          assertInstanceOf(DailyNote.Missing.class, week(WEEKLY, WorkspaceIndex.EMPTY, day));
      assertEquals(ROOT.resolve("journal/2026-W53.org"), missing.file(), day);
      assertEquals(new CreateFile(DRAWER + "#+title: 2026-W53\n"), missing.operation(), day);
    }
    assertEquals(
        ROOT.resolve("journal/2025-W01.org"),
        ((DailyNote.Missing) week(WEEKLY, WorkspaceIndex.EMPTY, "2024-12-30")).file());
    // The other placeholders are those of the Monday.
    String named = WEEKLY + "notes.weekly.file_name = \"{xxxx}{ww}-{yyyy}{MM}{dd}.org\"";
    assertEquals(
        ROOT.resolve("journal/202653-20261228.org"),
        ((DailyNote.Missing) week(named, WorkspaceIndex.EMPTY, "2027-01-02")).file());
  }

  /** A number of a week without its own year names two weeks: the default stays. */
  @Test
  void aWeekHasItsOwnYearInItsName() {
    String wrong = "notes.weekly.file_name = \"{yyyy}-W{ww}.org\"";
    var read = new orgami.engine.preferences.PreferencesReader().read(wrong);
    assertEquals(1, read.problems().size());
  }

  @Test
  void theNoteOfAPeriodIsLookedForInEveryFolder() {
    WorkspaceIndex index =
        index(OTHER, Map.of("journal/2024-W06.org", "x\n", "journal/2024.org", "x\n"));
    assertEquals(
        new DailyNote.InFile(OTHER.resolve("journal/2024-W06.org")),
        week(WEEKLY, index, "2024-02-09"));
    String all = "notes.monthly.mode = \"file\"\nnotes.yearly.mode = \"file\"\n";
    assertEquals(
        ROOT.resolve("journal/2024-02.org"),
        ((DailyNote.Missing) period(all, NotePeriod.MONTH, index)).file(),
        "a new one is in the first folder");
    assertEquals(
        new DailyNote.InFile(OTHER.resolve("journal/2024.org")),
        period(all, NotePeriod.YEAR, index));
    for (NotePeriod period : NotePeriod.values()) {
      assertEquals(Optional.empty(), writer("").periodic(period, index, List.of(ROOT, OTHER), DAY));
    }
  }

  private static DailyNote period(String preferences, NotePeriod period, WorkspaceIndex index) {
    return writer(preferences).periodic(period, index, List.of(ROOT, OTHER), DAY).orElseThrow();
  }

  @Test
  void aPeriodInADateTree() {
    String tree =
        "notes.weekly.mode = \"datetree\"\nnotes.monthly.mode = \"datetree\"\n"
            + "notes.yearly.mode = \"datetree\"\n";
    WorkspaceIndex index =
        index(OTHER, Map.of("journal.org", "* 2024\n** 2024-02 February\n*** 2024-02-09 Friday\n"));
    DailyNote.Missing week =
        assertInstanceOf(DailyNote.Missing.class, period(tree, NotePeriod.WEEK, index));
    assertEquals(new CreatePeriod(NotePeriod.WEEK, LocalDate.of(2024, 2, 5)), week.operation());
    assertEquals(OTHER.resolve("journal.org"), week.file());
    assertFalse(week.newFile());
    Map<NotePeriod, String> titles =
        Map.of(NotePeriod.MONTH, "2024-02 February", NotePeriod.YEAR, "2024");
    titles.forEach((period, title) ->
        assertEquals(
            title,
            assertInstanceOf(DailyNote.AtHeading.class, period(tree, period, index))
                .day()
                .title()));
  }

  /** A second identifier would make the first one of the template a lie. */
  @Test
  void aTemplateThatGivesAnIdentifierGetsNoSecondOne() {
    String line = "\":PROPERTIES:\", \":ID:       {id}\", \":END:\"";
    assertEquals(
        "* T\n" + DRAWER, text("notes.new_note_template = [\"* {title}\", " + line + "]", "T"));
    assertEquals(
        "#+title: T\n* One\n" + DRAWER,
        text("notes.new_note_template = [\"#+title: {title}\", \"* One\", " + line + "]", "T"));
  }

  /** Windows opens a device under these names, whatever the extension. */
  @Test
  void aNameThatWindowsReservesGetsAnUnderscore() {
    for (String separator : List.of("-", "_")) {
      String same = "notes.slug_separator = \"" + separator + "\"";
      assertEquals(FOLDER.resolve("con_.org"), file(note(same, "Con")));
      assertEquals(FOLDER.resolve("aux_.org"), file(note(same, "  A\u00fbx! ")));
      assertEquals(FOLDER.resolve("com1_.org"), file(note(same, "COM1")));
      assertEquals(FOLDER.resolve("console.org"), file(note(same, "Console")));
      // The number is that of a name which is taken, as for any note.
      assertEquals(
          FOLDER.resolve("nul_-2.org"), file(note(same, "Nul", FOLDER.resolve("nul_.org"))));
    }
    assertEquals(
        FOLDER.resolve("con_.2024.org"),
        file(note("notes.file_name = \"{slug}.{yyyy}.org\"", "Con")));
    assertEquals(
        FOLDER.resolve("2024-con.org"),
        file(note("notes.file_name = \"{yyyy}-{slug}.org\"", "Con")));
  }

  /** A file that is there is used under any name; a new one is not made. */
  @Test
  void aFileThatIsThereKeepsAnyName() {
    // The preferences warn of this name.
    var read =
        new orgami.engine.preferences.PreferencesReader()
            .read(TREE + "notes.daily.datetree_file = \"aux.org\"");
    NoteWriter writer = new NoteWriter(read.preferences(), () -> ID);
    DailyNote.Missing day =
        assertInstanceOf(
            DailyNote.Missing.class,
            writer
                .daily(index(ROOT, Map.of("aux.org", "* 2023\n")), List.of(ROOT), DAY)
                .orElseThrow());
    assertEquals(ROOT.resolve("aux.org"), day.file());
    assertFalse(day.newFile());
    assertEquals(
        Optional.of(new DailyNote.Refused(Refusal.NAME_NOT_PORTABLE)),
        writer.daily(WorkspaceIndex.EMPTY, List.of(ROOT), DAY));

    String also = "notes.daily.also_named = [\"con.org\"]";
    assertEquals(
        new DailyNote.InFile(ROOT.resolve("journal/con.org")),
        daily(also, index(ROOT, Map.of("journal/con.org", "x\n"))));
  }

  /** The notes that a pattern has made on macOS or Linux are used; no other is made. */
  @Test
  void aPatternThatNotEverySystemTakesFindsItsNotes() {
    String pattern = "'con.{yyyy}{MM}{dd}.org'";
    var read =
        new orgami.engine.preferences.PreferencesReader()
            .read(
                "notes.file_name = 'con.{slug}.org'\nnotes.daily.file_name = "
                    + pattern
                    + "\nnotes.monthly = { mode = 'file', file_name = "
                    + pattern
                    + " }");
    NoteWriter writer = new NoteWriter(read.preferences(), () -> ID);
    WorkspaceIndex there =
        index(ROOT, Map.of("journal/con.20240209.org", "x\n", "journal/con.20240201.org", "x\n"));
    List<Path> roots = List.of(ROOT);

    assertEquals(
        Optional.of(new DailyNote.InFile(ROOT.resolve("journal/con.20240209.org"))),
        writer.daily(there, roots, DAY));
    assertEquals(
        Optional.of(new DailyNote.InFile(ROOT.resolve("journal/con.20240201.org"))),
        writer.periodic(NotePeriod.MONTH, there, roots, DAY));
    Optional<DailyNote> refused = Optional.of(new DailyNote.Refused(Refusal.NAME_NOT_PORTABLE));
    assertEquals(
        new NewNote.Refused(Refusal.NAME_NOT_PORTABLE),
        writer.note("Walk", FOLDER, List.of(), DAY),
        "a word that the user wrote is not changed");
    assertEquals(refused, writer.daily(WorkspaceIndex.EMPTY, roots, DAY));
    assertEquals(refused, writer.periodic(NotePeriod.MONTH, WorkspaceIndex.EMPTY, roots, DAY));
  }

  /** The slug is cut, and the rest of the pattern is counted when the note is made. */
  @Test
  void aNameWithTooManyBytesIsRefused() {
    String title = "a".repeat(200);
    String pattern = "notes.file_name = \"%s{slug}.org\"";
    assertInstanceOf(
        NewNote.Planned.class, note(pattern.formatted("b".repeat(151)), title), "255 bytes");
    assertEquals(
        new NewNote.Refused(Refusal.NAME_NOT_PORTABLE),
        note(pattern.formatted("b".repeat(152)), title));
  }

  @Test
  void theNameOfANewNoteStaysInItsFolder() {
    assertEquals(
        FOLDER.resolve("2024-a_b.org"),
        file(
            note(
                "notes = { file_name = \"{yyyy}-{slug}.org\", slug_separator = \"_\" }",
                "../A  b")));
    assertEquals(
        FOLDER.resolve("2024-2.org"),
        file(note("notes.file_name = \"{yyyy}.org\"", "A", FOLDER.resolve("2024.org"))));
    assertEquals(
        new NewNote.Refused(Refusal.NOT_AN_ORG_NAME),
        note("notes.file_name = \"{slug}.txt\"", "A"));
    var read =
        new orgami.engine.preferences.PreferencesReader()
            .read("notes.file_name = \"../{slug}.org\"");
    assertEquals(1, read.problems().size());
  }

  @Test
  void describesNothingOfTheUser() {
    NewNote note = note("", "Secret");
    assertFalse(note.toString().toLowerCase().contains("secret"), note.toString());
    String named = "notes.daily.directory = \"secret\"";
    WorkspaceIndex index = index(ROOT, Map.of("secret/2024-02-09.org", "secret\n"));
    for (DailyNote daily : List.of(daily(named, index), daily(named, WorkspaceIndex.EMPTY))) {
      assertFalse(daily.toString().contains("secret"), daily.toString());
    }
    WorkspaceIndex tree =
        index(ROOT, Map.of("journal.org", "* 2024\n** 2024-02 F\n*** 2024-02-09 secret\n"));
    assertFalse(daily(TREE, tree).toString().contains("secret"));
  }

  private static DailyNote daily(String preferences, WorkspaceIndex index) {
    return writer(preferences).daily(index, List.of(ROOT, OTHER), DAY).orElseThrow();
  }

  private static DailyNote.Missing missing(String preferences, WorkspaceIndex index) {
    return assertInstanceOf(DailyNote.Missing.class, daily(preferences, index));
  }

  private static WorkspaceIndex index(Path root, Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream()
            .map(text ->
                FileIndex.of(
                    Files.file(root.resolve(text.getKey()).toString(), "", text.getValue())))
            .toList());
  }

  private static NewNote.Planned ofLink(String preferences, Path file, String... shown) {
    return assertInstanceOf(
        NewNote.Planned.class,
        writer(preferences)
            .ofLink(
                file,
                Optional.of(shown).filter(all -> all.length > 0).map(all -> all[0]),
                List.of(FOLDER),
                DAY));
  }

  /** Records are equal: the file and the text are those of {@link NoteWriter#note}. */
  @Test
  void theNoteOfALinkIsTheOneOfItsTitleOrElseOfItsName() {
    Path walk = FOLDER.resolve("the-old-dam.org");
    assertEquals(note("", "The old dam"), ofLink("", walk, "The old dam"));
    assertEquals(note("", "the-old-dam"), ofLink("", walk, "There"));
    assertEquals(note("", "the-old-dam"), ofLink("", walk));
  }

  /** New Note makes no such name; the link must lead to its file all the same. */
  @Test
  void theNoteOfALinkHasTheNameOfTheLink() {
    Path file = FOLDER.resolve("Old Dam.org");
    NewNote.Planned made = ofLink("", file, "Old dam");
    assertEquals(file, made.file());
    assertEquals(DRAWER + "#+title: Old Dam\n", made.operation().text());
    assertEquals(
        new NewNote.Refused(Refusal.NAME_NOT_PORTABLE),
        writer("").ofLink(FOLDER.resolve("con.org"), Optional.empty(), List.of(FOLDER), DAY));
  }

  @Test
  void theNoteOfALinkIsOfTheKindOfItsFolder() {
    String kind =
        "[[notes.kind]]\nname = \"Walk\"\ndirectory = \"walks\"\n"
            + "file_name = \"{yyyy}-{slug}.org\"\ntemplate = [\"#+title: To {title}\"]\n";
    Path walks = FOLDER.resolve("walks");
    assertEquals(
        DRAWER + "#+title: To Dam\n",
        ofLink(kind, walks.resolve("2024-dam.org"), "Dam").operation().text());
    assertEquals(
        DRAWER + "#+title: To dam\n", ofLink(kind, walks.resolve("dam.org")).operation().text());
    // Below a folder of notes that is of no kind.
    assertEquals(
        DRAWER + "#+title: dam\n", ofLink(kind, FOLDER.resolve("far/dam.org")).operation().text());
  }
}
