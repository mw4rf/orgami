package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeywordChangesTest {
  private static PreferencesDocument document(String text) {
    return PreferencesDocument.of(text.getBytes(StandardCharsets.UTF_8));
  }

  private static TodoPreferences after(PreferencesDocument document, String from, String to) {
    PreferencesEdit edit = document.apply(KeywordChanges.renaming(document, from, to));
    return assertInstanceOf(PreferencesEdit.Done.class, edit).result().preferences().todo();
  }

  @Test
  void theWordAndItsSettingsMove() {
    PreferencesDocument before =
        document(
            """
            [[todo.sequence]]
            active = ["TODO", "WAIT"]
            done = ["DONE"]
            [[todo.sequence]]
            type = "type"
            active = ["CALL"]
            done = ["CALLED"]
            [todo.keyword.WAIT]
            key = "w"
            color = "red"
            requires = ["Owner"]
            [todo.keyword.CALL]
            key = "c"
            """);
    TodoPreferences old = before.result().preferences().todo();
    TodoPreferences now = after(before, "WAIT", "HOLD");
    assertEquals(List.of("TODO", "HOLD"), now.sequences().getFirst().active());
    assertEquals(old.sequences().getLast(), now.sequences().getLast());
    assertEquals(old.keyword("WAIT"), now.keyword("HOLD"));
    assertEquals(old.keyword("CALL"), now.keyword("CALL"));
    assertEquals(TodoPreferences.Keyword.DEFAULTS, now.keyword("WAIT"));
    assertEquals(
        List.of("FINISHED"), after(before, "CALLED", "FINISHED").sequences().getLast().done());
    assertEquals(List.of(), KeywordChanges.renaming(before, "NONE", "HOLD"));
  }

  @Test
  void theBuiltInWordsAreWrittenFirst() {
    TodoPreferences now = after(PreferencesDocument.EMPTY, "TODO", "OPEN");
    assertEquals(1, now.sequences().size());
    assertEquals(List.of("OPEN"), now.sequences().getFirst().active());
    assertEquals(List.of("DONE"), now.sequences().getFirst().done());
  }
}
