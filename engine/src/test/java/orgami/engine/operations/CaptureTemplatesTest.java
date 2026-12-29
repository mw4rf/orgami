package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.CaptureEntry.Position;
import orgami.engine.operations.CaptureEntry.Target;
import orgami.engine.operations.CaptureTemplates.Answers;
import orgami.engine.operations.CaptureTemplates.Asked;
import orgami.engine.operations.CaptureTemplates.Destination;
import orgami.engine.operations.CaptureTemplates.Draft;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.StructureDigest.Property;

/** From a template of the preferences and the answers of the user to the operation. */
class CaptureTemplatesTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final PlannedDate MARCH = PlannedDate.of(When.day(new OrgDate(2024, 3, 5)));

  private static Preferences template(String lines) {
    return orgami.engine.Files.preferences(
        "[[capture.template]]\nname = \"Test\"\nkey = \"z\"\n" + lines);
  }

  private static Draft fill(Preferences preferences, Answers answers) {
    Template template = CaptureTemplates.find(preferences, "z").orElseThrow();
    return CaptureTemplates.fill(preferences, template, TODAY, answers);
  }

  private static Set<Asked> asked(Preferences preferences) {
    return CaptureTemplates.asked(
        preferences, CaptureTemplates.find(preferences, "z").orElseThrow());
  }

  @Test
  void fillsWhatTheTemplateHas() {
    Preferences preferences =
        template(
            """
            target = { file = "work.org", outline = ["Plan"] }
            keyword = "TODO"
            tags = ["a"]
            scheduled = "today"
            properties = { K = "v" }
            body = "%t"
            position = "by-date-desc"
            """);
    NewEntry entry =
        new NewEntry(
            Optional.of("TODO"),
            Optional.empty(),
            "New",
            List.of("a"),
            Optional.of(PlannedDate.of(When.day(OrgDate.of(TODAY)))),
            Optional.empty(),
            List.of(new Property("K", "v")),
            "%t");
    assertEquals(
        new Draft(
            Optional.of("work.org"),
            new CaptureEntry(
                new Target.UnderOutline(List.of("Plan")), Position.BY_DATE_DESC, entry)),
        fill(preferences, Answers.titled("New")));
    assertEquals(Set.of(), asked(preferences));
    assertEquals(Optional.empty(), CaptureTemplates.find(preferences, "y"));
  }

  @Test
  void thePlaceIsThatOfTheTemplate() {
    Answers answers = Answers.titled("New");
    assertEquals(
        new Target.TopLevel(),
        fill(template("target = { file = \"a.org\" }"), answers).operation().target());
    assertEquals(
        new Target.InDateTree(TODAY, List.of("Log")),
        fill(template("target = { datetree = \"a.org\", outline = [\"Log\"] }"), answers)
            .operation()
            .target());
    Draft selected = fill(template("target = { selected = true }"), answers);
    assertEquals(Optional.empty(), selected.path());
    assertEquals(new Target.UnderSelected(), selected.operation().target());
    assertEquals(Position.FIRST, selected.operation().position());
  }

  @Test
  void takesTheAnswersThatItAsksFor() {
    Preferences preferences =
        template(
            """
            target = { ask = true }
            scheduled = "ask"
            deadline = "ask"
            position = "ask"
            """);
    assertEquals(EnumSet.allOf(Asked.class), asked(preferences));
    Destination destination = new Destination(Optional.of("b.org"), new Target.TopLevel());
    Draft draft =
        fill(
            preferences,
            new Answers(
                "New",
                Optional.of(destination),
                Optional.of(Position.LAST),
                Optional.empty(),
                Optional.of(MARCH)));
    assertEquals(Optional.of("b.org"), draft.path());
    assertEquals(Position.LAST, draft.operation().position());
    assertEquals(Optional.empty(), draft.operation().entry().scheduled());
    assertEquals(Optional.of(MARCH), draft.operation().entry().deadline());
    assertThrows(IllegalArgumentException.class, () -> fill(preferences, Answers.titled("New")));
  }

  @Test
  void ignoresTheAnswersThatItDoesNotAskFor() {
    Preferences preferences =
        orgami.engine.Files.preferences(
            """
            capture.position = "last-child"
            [[capture.template]]
            name = "Test"
            key = "z"
            target = { file = "a.org" }
            """);
    Destination other = new Destination(Optional.of("b.org"), new Target.TopLevel());
    assertEquals(
        fill(preferences, Answers.titled("New")),
        fill(
            preferences,
            new Answers(
                "New",
                Optional.of(other),
                Optional.of(Position.FIRST),
                Optional.of(MARCH),
                Optional.of(MARCH))));
    assertEquals(Position.LAST, fill(preferences, Answers.titled("New")).operation().position());
  }

  @Test
  void onlyTheSelectedEntryHasItsFile() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new Destination(Optional.of("a.org"), new Target.UnderSelected()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new Destination(Optional.empty(), new Target.TopLevel()));
  }

  @Test
  void descriptionsHaveNoContent() {
    Preferences preferences = template("target = { file = \"a.org\", outline = [\"secret\"] }");
    assertFalse(Answers.titled("secret").toString().contains("secret"));
    assertFalse(fill(preferences, Answers.titled("secret")).toString().contains("secret"));
  }
}
