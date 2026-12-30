package orgami.engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem.Kind;

/** The lines of the agenda that have no entry of a dump; the entries are in DependenciesTest. */
class BlockedTasksTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** As in Org, whose line of an expression has no {@code org-hd-marker}. */
  @Test
  void aLineOfTheDiaryIsNoTaskButAComputedDateOfATaskIs() {
    String text =
        """
        * TODO Waits
        SCHEDULED: <%%(diary-date 12 2 2026)>
        %%(diary-date 12 2 2026) A line
        ** TODO Goes on
        """;
    assertEquals(List.of("SCHEDULED: DIMMED", "SEXP: PLAIN"), looks(text, "true"));
    assertEquals(List.of("SCHEDULED: HIDDEN", "SEXP: PLAIN"), looks(text, "\"hide\""));
    assertEquals(List.of("SCHEDULED: PLAIN", "SEXP: PLAIN"), looks(text, "false"));
  }

  @Test
  void anExpressionThatIsNotReadIsNeverLeftOut() {
    String text = "* TODO Waits\n%%(some-function) A line\n** TODO Goes on\n";
    assertEquals(List.of(Kind.DIARY + ": PLAIN"), looks(text, "\"hide\""));
  }

  private static List<String> looks(String text, String dimBlocked) {
    Preferences preferences =
        Files.preferences("todo.enforce_dependencies = true\nagenda.dim_blocked = " + dimBlocked);
    List<FileOutline> files = List.of(FileOutline.of(Files.file("a.org", "", text)));
    BlockedTasks blocked = new BlockedTasks(preferences);
    return WorkspaceAgenda.of(files, preferences.agenda())
        .items(files, TODAY, TODAY, TODAY)
        .stream()
        .map(item -> item.kind() + ": " + blocked.look(item))
        .sorted()
        .toList();
  }
}
