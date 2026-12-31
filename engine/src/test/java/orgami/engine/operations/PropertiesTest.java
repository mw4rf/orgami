package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static orgami.engine.operations.PropertyHolder.ENTRY;
import static orgami.engine.operations.PropertyHolder.FILE;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.StructureDigest.Property;

/** What the oracle cases do not show of properties and identifiers, and what orgami refuses. */
class PropertiesTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Outcome NOTHING = new Outcome.NoChange();
  private static final String DRAWER = "* a\n:PROPERTIES:\n:A: 1\n:END:\n";

  static Outcome outcome(Operation operation, String preferences, String text, int entry) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return operation.plan(
        new Situation(Harness.file(read, text), OptionalInt.of(entry), read, NOW));
  }

  /** Through the gate. */
  static String after(Operation operation, String preferences, String text, int entry) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return Replay.after(operation, Harness.file(read, text), entry, read, NOW).text();
  }

  private static Outcome refused(Refusal reason, int offset) {
    return new Outcome.Refused(reason, offset);
  }

  private static SetProperty set(String key, String value) {
    return new SetProperty(ENTRY, key, value);
  }

  private static void refuses(Refusal reason, Operation operation, String text) {
    assertEquals(refused(reason, 0), outcome(operation, "", text, 0));
  }

  @Test
  void refusesNamesThatNoLineCanHave() {
    for (String key : List.of("", "two words", "a\tb", "a\nb", "a\u00A0b", "END", "end")) {
      refuses(Refusal.INVALID_PROPERTY_NAME, set(key, "x"), "* a\n");
      refuses(Refusal.INVALID_PROPERTY_NAME, new DeleteProperty(ENTRY, key), DRAWER);
    }
  }

  @Test
  void specialPropertiesNameTheOtherOperation() {
    refuses(Refusal.PROPERTY_IS_STATE, set("TODO", "DONE"), "* a\n");
    refuses(Refusal.PROPERTY_IS_PRIORITY, set("priority", "A"), "* a\n");
    refuses(Refusal.PROPERTY_IS_TAGS, set("TAGS", ":x:"), "* a\n");
    refuses(Refusal.PROPERTY_IS_TITLE, set("ITEM", "x"), "* a\n");
    refuses(Refusal.PROPERTY_IS_SCHEDULED, set("SCHEDULED", "<2024-02-29>"), "* a\n");
    refuses(Refusal.PROPERTY_IS_DEADLINE, set("DEADLINE+", "x"), "* a\n");
    refuses(Refusal.PROPERTY_IS_COMPUTED, set("CLOCKSUM", "1:00"), "* a\n");
    refuses(Refusal.PROPERTY_IS_STATE, new DeleteProperty(ENTRY, "TODO"), "* TODO a\n");
  }

  @Test
  void refusesSeveralLines() {
    refuses(Refusal.PROPERTY_VALUE_OF_SEVERAL_LINES, set("A", "x\n:END:"), "* a\n");
    refuses(Refusal.PROPERTY_VALUE_OF_SEVERAL_LINES, set("A", "x\r"), "* a\n");
  }

  @Test
  void refusesAValueOfAnotherType() {
    String types =
        """
        [[property]]
        key = "Count"
        type = "integer"
        [[property]]
        key = "Step"
        type = "enum"
        values = ["draft", "final"]
        """;
    Outcome invalid = refused(Refusal.INVALID_PROPERTY_VALUE, 0);
    assertEquals(invalid, outcome(set("COUNT", "x"), types, "* a\n", 0));
    assertEquals(invalid, outcome(set("Step", "Final"), types, "* a\n", 0));
    assertEquals(invalid, outcome(set("Count+", "1"), types, "* a\n", 0));
    assertEquals(invalid, outcome(set("Effort", "soon"), "", "* a\n", 0));
    assertEquals(
        "* a\n:PROPERTIES:\n:Step:     final\n:END:\n",
        after(set("Step", "final"), types, "* a\n", 0));
    assertEquals(
        "* a\n:PROPERTIES:\n:Count:\n:END:\n", after(set("Count", " "), types, "* a\n", 0));
    // The file says which values there are.
    String listed = "* b\n:PROPERTIES:\n:X_ALL: 1 2\n:END:\n** a\n";
    assertEquals(
        refused(Refusal.INVALID_PROPERTY_VALUE, 35), outcome(set("X", "3"), "", listed, 1));
    // What does not match stays as it is written.
    String wrong = "* a\n:PROPERTIES:\n:Effort: soon\n:END:\n";
    assertEquals(NOTHING, outcome(set("Effort", "soon"), "", wrong, 0));
  }

  @Test
  void theSameValueChangesNothing() {
    assertEquals(NOTHING, outcome(set("A", "1"), "", DRAWER, 0));
    assertEquals(NOTHING, outcome(set("a", " 1 "), "", DRAWER, 0));
    assertEquals(NOTHING, outcome(new DeleteProperty(ENTRY, "B"), "", DRAWER, 0));
    assertEquals(NOTHING, outcome(new DeleteProperty(ENTRY, "B"), "", "* a", 0));
    assertEquals(NOTHING, outcome(new DeleteProperty(FILE, "B"), "", "text\n* a", 0));
  }

  /** The format of the preferences can make a line that is no property. */
  @Test
  void refusesAFormatThatDoesNotReadBack() {
    for (String format : List.of("%s%s", "%s = %s", "x %s %s")) {
      assertEquals(
          refused(Refusal.PROPERTY_READ_DIFFERENTLY, 4),
          outcome(set("A", "1"), "format.property_format = \"" + format + "\"", "* a\n", 0));
    }
    assertEquals(
        "* a\n:PROPERTIES:\n:A: %1\n:END:\n",
        after(set("A", "%1"), "format.property_format = \"%s %s\"", "* a\n", 0));
  }

  /** The Kelvin sign is not a letter K for Emacs. */
  @Test
  void letterCaseFoldsAsInEmacs() {
    String text = "* a\n:PROPERTIES:\n:K: 1\n:É: 1\n:END:\n";
    assertEquals(
        "* a\n:PROPERTIES:\n:K: 1\n:É: 1\n:\u212A:        2\n:END:\n",
        after(set("\u212A", "2"), "", text, 0));
    assertEquals(
        "* a\n:PROPERTIES:\n:K: 1\n:é:        2\n:END:\n", after(set("é", "2"), "", text, 0));
  }

  @Test
  void refusesToMoveACarriageReturn() {
    String mixed = "* a\n:PROPERTIES:\n:A: 1\r\n:END:\ntext\r\n";
    assertEquals(refused(Refusal.CARRIAGE_RETURN, 22), outcome(set("A", "2"), "", mixed, 0));
    assertEquals(
        "* a\ntext\r\n",
        after(new DeleteProperty(ENTRY, "A"), "", mixed + "* b\n", 0).replace("* b\n", ""));
  }

  /** Emacs fails there. */
  @Test
  void refusesToChooseAmongLinesThatAdd() {
    String several = "* a\n:PROPERTIES:\n:A+: 1\n:a+: 2\n:END:\n";
    refuses(Refusal.SEVERAL_PROPERTY_LINES, set("A+", "1"), several);
    assertEquals(
        "* a\n:PROPERTIES:\n:A+: 1\n:a+: 2\n:A:        0\n:END:\n",
        after(set("A", "0"), "", several, 0));
  }

  /** Only the drawer directly below is that of the entry. */
  @Test
  void aDrawerElsewhereIsLeftAlone() {
    String below = "* a\n#+begin_example\n:PROPERTIES:\n:A: 1\n:END:\n#+end_example\n";
    assertEquals(NOTHING, outcome(new DeleteProperty(ENTRY, "A"), "", below, 0));
    assertEquals(
        "* a\n:PROPERTIES:\n:A:        2\n:END:\n" + below.substring(4),
        after(set("A", "2"), "", below, 0));
  }

  @Test
  void removingTheDrawerOfTheFileMakesNoOther() {
    String two = ":PROPERTIES:\n:A: 1\n:END:\n\n:PROPERTIES:\n:B: 2\n:END:\n* a\n";
    assertEquals(
        refused(Refusal.TEXT_BECOMES_PROPERTIES, 25),
        outcome(new DeleteProperty(FILE, "A"), "", two, 0));
  }

  @Test
  void aFileThatStartsWithAHeadlineHasNoPlaceForProperties() {
    refuses(Refusal.NO_TEXT_BEFORE_HEADLINES, new SetProperty(FILE, "A", "1"), "* a\n");
    refuses(Refusal.NO_TEXT_BEFORE_HEADLINES, new EnsureId(FILE, "x"), "* a\n");
    refuses(Refusal.NO_TEXT_BEFORE_HEADLINES, new SetProperty(FILE, "A", "1"), "\uFEFF* a\n");
  }

  /** oracle property-file-level-empty-file */
  @Test
  void aFileWithoutTextGetsADrawer() {
    String drawer = ":PROPERTIES:\n:A:        1\n:END:\n";
    assertEquals(drawer, after(new SetProperty(FILE, "A", "1"), "", "", -1));
    assertEquals("\uFEFF" + drawer, after(new SetProperty(FILE, "A", "1"), "", "\uFEFF", -1));
    assertEquals("", after(new DeleteProperty(FILE, "A"), "", drawer, -1));
    assertEquals("", after(new DeleteProperty(FILE, "A"), "", "", -1));
  }

  @Test
  void refusesADrawerOfTheFileBelowAnIndentedComment() {
    refuses(Refusal.UNUSUAL_PROPERTY_DRAWER, new SetProperty(FILE, "A", "1"), "  # c\n* a\n");
  }

  /** The operation on the file does not look at the entry of the situation. */
  @Test
  void changesTheFileWhateverTheEntry() {
    assertEquals(
        ":PROPERTIES:\n:A:        1\n:END:\ntext\n* a\n",
        after(new SetProperty(FILE, "A", "1"), "", "text\n* a\n", 0));
  }

  @Test
  void refusesAnIdentifierThatIsTaken() {
    String text = ":PROPERTIES:\n:ID: f\n:END:\n* a\n* b\n:PROPERTIES:\n:id: x\n:END:\n";
    int a = text.indexOf("* a");
    for (String id : List.of("x", "f")) {
      assertEquals(
          refused(Refusal.ID_ALREADY_USED, a), outcome(new EnsureId(ENTRY, id), "", text, 0));
      assertEquals(refused(Refusal.ID_ALREADY_USED, a), outcome(set("id", id), "", text, 0));
      assertEquals(
          refused(Refusal.ID_ALREADY_USED, a), outcome(new EnsureIds(List.of(id)), "", text, 0));
    }
    assertEquals(NOTHING, outcome(new EnsureId(ENTRY, "x"), "", text, 1));
    assertEquals(NOTHING, outcome(set("ID", "x"), "", text, 1));
  }

  @Test
  void refusesWhatIsNoIdentifier() {
    for (String id : List.of("", " ", "a b", "a\n", "nil")) {
      refuses(Refusal.INVALID_ID, new EnsureId(ENTRY, id), "* a\n");
      refuses(Refusal.INVALID_ID, new EnsureIds(List.of(id)), "* a\n");
    }
  }

  @Test
  void theWholeFileNeedsAnIdentifierForEachEntry() {
    String text = "* a\n** b\n:PROPERTIES:\n:ID: x\n:END:\n* c\n";
    OrgFile file = Harness.file(Preferences.DEFAULTS, text);
    assertEquals(2, EnsureIds.missing(file));
    int c = text.indexOf("* c");
    assertEquals(
        refused(Refusal.NOT_ENOUGH_IDS, c), outcome(new EnsureIds(List.of("1")), "", text, 0));
    assertEquals(
        refused(Refusal.ID_ALREADY_USED, c),
        outcome(new EnsureIds(List.of("1", "1")), "", text, 0));
    String complete = after(new EnsureIds(List.of("1", "2", "3")), "", text, 0);
    assertEquals(0, EnsureIds.missing(Harness.file(Preferences.DEFAULTS, complete)));
    assertEquals(NOTHING, outcome(new EnsureIds(List.of()), "", complete, 0));
  }

  /** The oracle cases of the whole file are not replayed among others: these would change too. */
  @Test
  void theWholeFileMayHaveMixedEndingsAndHostileEntries() {
    String drawer = ":PROPERTIES:\n:ID:       %s\n:END:\n";
    assertEquals(
        "* a\n" + drawer.formatted(1) + "* b\r\n" + drawer.formatted(2),
        after(new EnsureIds(List.of("1", "2")), "", "* a\n* b\r\n", 0));
    assertEquals(
        "* a\nSCHEDULED: <2020-01-01 Wed>\n"
            + drawer.formatted(1)
            + ":END:\n* b\n:PROPERTIES:\n:LOGGING:  nil\n:ID:       2\n:END:\n:LOGBOOK:\n* c\n"
            + drawer.formatted(3)
            + ":PROPERTIES:\n",
        after(
            new EnsureIds(List.of("1", "2", "3")),
            "",
            "* a\nSCHEDULED: <2020-01-01 Wed>\n:END:\n"
                + "* b\n:PROPERTIES:\n:LOGGING:  nil\n:END:\n:LOGBOOK:\n* c\n:PROPERTIES:\n",
            0));
  }

  private record Several() implements Operation {
    @Override
    public String name() {
      return "set-several";
    }

    @Override
    public Outcome plan(Situation situation) {
      PlanBuilder plan = new PlanBuilder(situation.file().document());
      PropertyDrawer drawer = PropertyHolder.entryDrawer(plan, situation, 0);
      drawer.set("B", "2");
      drawer.set("C", "3");
      drawer.delete("A");
      drawer.set("b", "4");
      assertEquals(Optional.of("4"), drawer.value("B"));
      drawer.write();
      return plan.build();
    }
  }

  /** What the operations to come need: several changes at once, and the text of a new entry. */
  @Test
  void severalChangesOfOneDrawer() {
    OrgFile file = Harness.file(Preferences.DEFAULTS, DRAWER);
    assertEquals(
        "* a\n:PROPERTIES:\n:b:        4\n:C:        3\n:END:\n",
        Replay.after(new Several(), file, 0, Preferences.DEFAULTS, NOW).text());
    FormatPreferences format = FormatPreferences.DEFAULTS;
    assertEquals(
        Optional.of(List.of("  :PROPERTIES:", "  :A:        1", "  :END:")),
        PropertyDrawer.newLines(List.of(new Property("A", "1")), 2, format));
    assertEquals(Optional.of(List.of()), PropertyDrawer.newLines(List.of(), 2, format));
    assertEquals(
        Optional.empty(), PropertyDrawer.newLines(List.of(new Property("a b", "1")), 2, format));
  }

  @Test
  void descriptionsHaveNoContent() {
    for (Operation operation :
        List.of(
            set("secret", "secret"),
            new DeleteProperty(ENTRY, "secret"),
            new EnsureId(ENTRY, "secret"),
            new EnsureIds(List.of("secret")))) {
      assertFalse(operation.toString().contains("secret"));
    }
  }
}
