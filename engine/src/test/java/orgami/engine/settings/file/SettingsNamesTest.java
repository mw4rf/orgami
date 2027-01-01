package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SettingsNamesTest {
  @ParameterizedTest
  @ValueSource(strings = {"mine", "Ma palette", "\u00e9t\u00e9", "a.b", "-", "\ud83d\ude00"})
  void aPlainNameIsTaken(String name) {
    assertTrue(SettingsNames.isPalette(name));
    assertTrue(SettingsNames.isStylesheet(name + ".css"));
  }

  @Test
  void aNameHasAtMostOneHundredCharacters() {
    assertTrue(SettingsNames.isPalette("a".repeat(100)));
    assertFalse(SettingsNames.isPalette("a".repeat(101)));
    assertTrue(SettingsNames.isStylesheet("a".repeat(96) + ".css"));
    assertFalse(SettingsNames.isStylesheet("a".repeat(97) + ".css"));
    // 100 characters, of 400 bytes: no system but Windows has such a name.
    assertFalse(SettingsNames.isPalette("\ud83d\ude00".repeat(100)));
  }

  @Test
  void aStylesheetHasItsEnding() {
    assertFalse(SettingsNames.isStylesheet("own"));
    assertFalse(SettingsNames.isStylesheet("own.toml"));
    assertFalse(SettingsNames.isStylesheet(".css"));
  }

  @Test
  void halfACharacterIsNoName() {
    assertFalse(SettingsNames.isPalette("a\ud800"));
  }

  @Test
  void namesAreAlikeWhateverTheLetterCaseAndTheAccents() {
    assertTrue(SettingsNames.alike("Mine", "mINE"));
    assertTrue(SettingsNames.alike("\u00e9", "E\u0301"));
    assertFalse(SettingsNames.alike("mine", "mine2"));
    assertEquals(".css", SettingsNames.ENDING);
  }
}
