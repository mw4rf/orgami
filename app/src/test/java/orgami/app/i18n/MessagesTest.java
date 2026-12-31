package orgami.app.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateInput;
import orgami.app.model.Findings;
import orgami.app.model.PeriodMark;
import orgami.app.platform.SystemLocale;
import orgami.app.session.CalendarOutcome;
import orgami.app.session.ReportOutcome;
import orgami.app.session.SessionProblem;
import orgami.app.session.SyncRecord;
import orgami.app.shell.WindowStatus;
import orgami.app.write.CaptureForm;
import orgami.app.write.DateChanges;
import orgami.engine.editing.lists.ListRefusal;
import orgami.engine.editing.structure.Obstacle;
import orgami.engine.editing.tables.TableRefusal;
import orgami.engine.git.ConnectionCheck;
import orgami.engine.links.Resolution;
import orgami.engine.operations.Refusal;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.ReminderPreferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.query.DateField;
import orgami.engine.query.QueryError;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncStep;
import orgami.orgcore.timestamp.Interval;
import orgami.store.EmacsPolicy;
import orgami.store.EntryRef;
import orgami.store.ExportFile;
import orgami.store.WorkspaceFolder;
import orgami.store.WriteResult;

class MessagesTest {
  private static final Pattern ARGUMENT = Pattern.compile("\\{\\d\\}");

  private final Messages english = Messages.load(Language.ENGLISH);
  private final Messages french = Messages.load(Language.FRENCH);

  @Test
  void bothLanguagesHaveTheSameKeysAndArguments() {
    Set<String> keys = Messages.keys(Language.ENGLISH);

    assertEquals(new TreeSet<>(keys), new TreeSet<>(Messages.keys(Language.FRENCH)));
    for (String key : keys) {
      assertEquals(arguments(english.text(key)), arguments(french.text(key)), key);
    }
  }

  /** A mark of a merge would be read as a key like any other. */
  @ParameterizedTest
  @EnumSource
  void noKeyIsAMarkOfAMerge(Language language) {
    for (String key : Messages.keys(language)) {
      assertTrue(key.matches("[^<=>|].*"), key);
    }
  }

  @ParameterizedTest
  @EnumSource
  void everyCommandHasAName(Language language) {
    for (CommandId id : CommandId.values()) {
      assertTrue(Messages.keys(language).contains(id.messageKey()), id.messageKey());
    }
  }

  /** What the engine has to say, in the words of the user. */
  @ParameterizedTest
  @EnumSource
  void everyRefusalOfAnOperationHasItsWords(Language language) {
    Set<String> keys = Messages.keys(language);
    for (Refusal refusal : Refusal.values()) {
      assertTrue(keys.contains(refusal.key()), refusal.key());
    }
  }

  @Test
  void argumentsTakeTheirPlace() {
    assertEquals("3 files, 1 entry", english.text("status.workspace.loaded", "3 files", "1 entry"));
    assertThrows(IllegalArgumentException.class, () -> english.text("no.such.key"));
  }

  @Test
  void numbersFollowTheLanguage() {
    assertEquals("0 files", english.count("count.files", 0));
    assertEquals("0 fichier", french.count("count.files", 0));
    assertEquals("1 fichier", french.count("count.files", 1));
    assertEquals("1,234,567 files", english.count("count.files", 1_234_567));
    assertEquals("12\u202f345 fichiers", french.count("count.files", 12_345));
    assertEquals("145,5", french.decimal("145.5"));
    assertEquals("145.5", english.decimal("145.5"));
  }

  /** The preference is that of the file, and the system the one of this process. */
  @ParameterizedTest
  @CsvSource({
    "system, fr, FRENCH",
    "system, fr-CA, FRENCH",
    "system, en, ENGLISH",
    "system, de, ENGLISH",
    "fr, en, FRENCH",
    "en, fr, ENGLISH"
  })
  void theLanguageIsThatOfThePreferenceThenOfTheSystem(
      String preference, String system, Language expected) {
    InterfacePreferences read =
        new PreferencesReader()
            .read("[ui]\nlanguage = \"" + preference + "\"\n")
            .preferences()
            .ui();
    Locale before = Locale.getDefault(Locale.Category.DISPLAY);
    Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag(system));
    try {
      assertEquals(expected, Language.of(read.language(), SystemLocale.current()));
    } finally {
      Locale.setDefault(Locale.Category.DISPLAY, before);
    }
  }

  // --- Keys --------------------------------------------------------------------

  /** Those that the code writes in full. */
  @Test
  void everyKeyOfTheCodeExists() throws IOException {
    Pattern call =
        Pattern.compile("messages\\s*\\.(text|count)\\(\\s*\"([a-z0-9.-]+)\"(?=\\s*[,)])");
    Set<String> missing = new TreeSet<>();
    int found = 0;
    for (String source : sources(Path.of("src", "main", "java"))) {
      Matcher calls = call.matcher(source);
      while (calls.find()) {
        found++;
        missing.add(calls.group(2) + (calls.group(1).equals("count") ? ".one" : ""));
      }
    }
    missing.removeAll(Messages.keys(Language.ENGLISH));
    assertEquals(Set.of(), missing);
    assertTrue(found > 500, "calls found: " + found);
  }

  /** What an operation is called in the title of Undo, and in what is said of a refusal. */
  @Test
  void everyOperationHasAName() throws IOException {
    Pattern name =
        Pattern.compile("(?:String NAME = |String name\\(\\) \\{\\s*return )\"([a-z-]+)\";");
    Path operations =
        Path.of("..", "engine", "src", "main", "java", "orgami", "engine", "operations");
    Set<String> names = new TreeSet<>();
    for (String source : sources(operations)) {
      name.matcher(source).results().forEach(found -> names.add(found.group(1)));
    }
    assertTrue(names.size() > 30, names.toString());
    assertExist("operation.name.", names.toArray(String[]::new));
  }

  private static List<String> sources(Path folder) throws IOException {
    try (Stream<Path> files = Files.walk(folder)) {
      List<String> sources = new ArrayList<>();
      for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
        sources.add(Files.readString(file, StandardCharsets.UTF_8));
      }
      return sources;
    }
  }

  /** Those that the code makes from the name of a value. */
  @Test
  void everyKeyMadeFromANameExists() {
    assertExist("write.reason.", names(orgami.store.Refusal.Plain.values()));
    assertExist("operation.entry-", names(EntryRef.Resolution.Failure.values()));
    assertExist("write.unconfirmed.step.", names(WriteResult.Step.values()));
    assertExist("write.unconfirmed.holds.", names(WriteResult.Holds.values()));
    // The reasons of PassagePlace.
    assertExist("restore.passage.", "moved", "changed");
    for (SessionProblem.Kind kind : SessionProblem.Kind.values()) {
      assertExist("session.problem.", kind.key() + ".title", kind.key() + ".text");
    }
    for (Findings.Kind kind : Findings.Kind.values()) {
      assertExist("diagnostic.", name(kind), name(kind) + ".text");
    }
    for (QueryError.Kind kind : QueryError.Kind.values()) {
      assertExist("", kind.key());
    }
    for (DateInput.Problem problem : DateInput.Problem.values()) {
      assertExist("", problem.key());
    }
    for (DateChanges.Remark remark : DateChanges.Remark.values()) {
      assertExist("", remark.key());
    }
    for (String about : List.of("calendar.reason.", "calendar.help.")) {
      assertExist(about, names(CalendarOutcome.Reason.values()));
      assertExist(about, names(ExportFile.Reason.values()));
      assertExist(about, "not-written", "not-confirmed");
    }
    for (String about : List.of("report.reason.", "report.help.")) {
      assertExist(about, names(ReportOutcome.Reason.values()));
      assertExist(about, names(ExportFile.Reason.values()));
      assertExist(about, "not-written", "not-confirmed");
    }
    assertExist("notes.folder.reason.", names(ReportOutcome.Reason.values()));
    assertExist("notes.folder.reason.", names(WorkspaceFolder.Reason.values()));
    assertExist("sync.failure.", names(SyncFailure.values()));
    assertExist("sync.help.", names(SyncFailure.values()));
    assertExist("sync.not-started.", names(SyncRecord.Reason.values()));
    assertExist("sync.not-started.help.", names(SyncRecord.Reason.values()));
    assertExist("sync.step.", names(SyncStep.values()));
    assertExist("mark.refused.", "empty", "looks-made");
    assertCounts("mark.refused.too-long");
    for (SyncStep step : SyncStep.values()) {
      assertCounts("sync.count." + name(step));
    }
    assertExist("connection.item.", names(ConnectionCheck.Item.values()));
    assertExist("connection.failure.", names(ConnectionCheck.Failure.values()));
    assertExist("connection.help.", names(ConnectionCheck.Failure.values()));
    assertExist("connection.state.", "holds", "fails", "not-reached");
    for (ReminderPreferences.Unit unit : ReminderPreferences.Unit.values()) {
      assertCounts("reminders.before." + name(unit));
    }
    for (Interval.Unit unit : Interval.Unit.values()) {
      assertExist("popover.date.unit.", name(unit));
      assertCounts("popover.date.length." + name(unit));
    }
    for (TypedProperty.Type type : TypedProperty.Type.values()) {
      assertExist("property.invalid.", type.word());
      assertExist("property.example.", type.word());
    }
    for (String part : List.of("menu", "tray", "shortcut")) {
      assertExist("presence." + part + "-", "failed", "ended");
    }
    assertExist("capture.missing.", names(CaptureForm.Missing.values()));
    assertExist("editor.table.", names(TableRefusal.values()));
    assertExist("editor.list.", names(ListRefusal.ByCommand.values()));
    assertExist("editor.link.", names(Resolution.Unresolved.Reason.values()));
    assertExist("editor.link.", "outside-workspace.named", "not-a-workspace-file.named");
    assertExist("period.", PeriodMark.PRESETS.toArray(String[]::new));
    assertExist("period.field.", names(DateField.values()));
    assertExist("period.field.", "clocked");
    for (String date :
        List.of("scheduled", "deadline", "closed", "timestamp", "range", "clock", "state")) {
      assertExist("date." + date, "", ".short");
    }
    for (WindowStatus.Safety safety : WindowStatus.Safety.values()) {
      assertExist("status.safety.", safety.name().toLowerCase(Locale.ROOT));
    }
    for (Obstacle.OfEditor obstacle : Obstacle.OfEditor.values()) {
      assertExist("", obstacle.key());
    }
    assertExist("policy.", EmacsPolicy.LOCKED, EmacsPolicy.LOCKED + "-by", EmacsPolicy.AUTO_SAVED);
    assertExist("policy.", "recovery.changed-elsewhere", "recovery.in-both-places");
    for (int day = 1; day <= 7; day++) {
      assertExist("", "day." + day, "day.initial." + day, "calendar.day." + day);
    }
    for (int month = 1; month <= 12; month++) {
      assertExist("", "month." + month, "month.short." + month);
    }
  }

  private static String[] names(Enum<?>[] values) {
    return Stream.of(values).map(MessagesTest::name).toArray(String[]::new);
  }

  private static String name(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  private static void assertCounts(String key) {
    assertExist(key, ".one", ".other");
  }

  /** The two bundles have the same keys. */
  private static void assertExist(String prefix, String... names) {
    Set<String> keys = new TreeSet<>();
    for (String name : names) {
      keys.add(prefix + name);
    }
    keys.removeAll(Messages.keys(Language.ENGLISH));
    assertEquals(Set.of(), keys);
  }

  // --- Typography --------------------------------------------------------------

  /** A line must not begin with a sign, nor end with a quotation mark that opens. */
  @Test
  void frenchSignsStayWithTheirWords() {
    Pattern loose = Pattern.compile(" ([:;?!](?=[\\s\u00a0]|$)|\u00bb)|\u00ab |\u00ab[^\u00a0]");
    for (String key : Messages.keys(Language.FRENCH)) {
      String text = french.text(key);
      assertFalse(loose.matcher(text).find(), key + ": " + text);
      assertFalse(text.contains("'") || text.contains("..."), key + ": " + text);
      assertFalse(text.contains("\u201c") || text.contains("\u201d"), key + ": " + text);
    }
  }

  @Test
  void aNumberOfOneIsSingular() {
    Set<String> all = Messages.keys(Language.ENGLISH);
    Set<String> counted = new TreeSet<>(all);
    counted.removeIf(key ->
        !key.endsWith(".one")
            || !all.contains(key.substring(0, key.length() - ".one".length()) + ".other"));
    for (String one : counted) {
      String key = one.substring(0, one.length() - ".one".length());
      assertEquals(french.text(one, "0"), french.count(key, 0));
      assertEquals(french.text(one, "1"), french.count(key, 1));
      assertEquals(french.text(key + ".other", "2"), french.count(key, 2));
      assertEquals(english.text(key + ".other", "0"), english.count(key, 0));
      assertEquals(english.text(one, "1"), english.count(key, 1));
      assertEquals(english.text(key + ".other", "2"), english.count(key, 2));
    }
  }

  private static Set<String> arguments(String text) {
    return ARGUMENT.matcher(text).results().map(match -> match.group()).collect(Collectors.toSet());
  }
}
