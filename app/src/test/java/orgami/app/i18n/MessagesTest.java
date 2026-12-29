package orgami.app.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages.Language;
import orgami.engine.operations.Refusal;
import orgami.engine.preferences.InterfacePreferences;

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

  @Test
  void theLanguageIsThatOfThePreferenceThenOfTheSystem() {
    assertEquals(
        Language.FRENCH, Language.of(InterfacePreferences.Language.SYSTEM, Locale.CANADA_FRENCH));
    assertEquals(
        Language.ENGLISH, Language.of(InterfacePreferences.Language.SYSTEM, Locale.GERMAN));
    assertEquals(
        Language.ENGLISH, Language.of(InterfacePreferences.Language.ENGLISH, Locale.FRENCH));
  }

  private static Set<String> arguments(String text) {
    return ARGUMENT.matcher(text).results().map(match -> match.group()).collect(Collectors.toSet());
  }
}
