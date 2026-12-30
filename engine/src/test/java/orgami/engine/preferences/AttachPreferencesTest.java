package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AttachPreferencesTest {
  @Test
  void onlyDocumentsAreOpenedAtFirst() {
    AttachPreferences.DOCUMENTS.forEach(one -> assertTrue(opens(List.of(), one), one));
    for (String one :
        List.of("svg", "html", "htm", "zip", "doc", "xls", "ppt", "docm", "org", "PDF", "x", "")) {
      assertFalse(opens(List.of(), one), one);
    }
  }

  @Test
  void theUserAddsOthersButNoProgram() {
    assertTrue(opens(List.of("html"), "html"));
    assertTrue(opens(List.of("html"), "pdf"));
    // The reader of the preferences refuses it before.
    AttachPreferences.PROGRAMS.forEach(one -> assertFalse(opens(List.of(one), one), one));
  }

  @Test
  void theListsAreOfExtensionsAndHaveNothingInCommon() {
    Set<String> both = new HashSet<>(AttachPreferences.DOCUMENTS);
    both.retainAll(AttachPreferences.PROGRAMS);
    assertEquals(Set.of(), both);
    AttachPreferences.DOCUMENTS.forEach(one -> assertTrue(AttachPreferences.isExtension(one), one));
    AttachPreferences.PROGRAMS.forEach(one -> assertTrue(AttachPreferences.isExtension(one), one));
  }

  @Test
  void aSeparatorIsInNoExtension() {
    for (String one : List.of("a/b", "a\\b", "a:b", "a.b", "a b", "\u0440df", "A")) {
      assertFalse(AttachPreferences.isExtension(one), one);
    }
  }

  private static boolean opens(List<String> added, String extension) {
    return new AttachPreferences("data", added).opens(extension);
  }
}
