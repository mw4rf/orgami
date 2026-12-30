package orgami.app.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages.Language;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.PreferencesReader;

/** What is said of the preferences is said in the language of the interface. */
class PhrasesTest {
  private final Messages english = Messages.load(Language.ENGLISH);
  private final Messages french = Messages.load(Language.FRENCH);

  /** The command line and the interface say the same in English. */
  @ParameterizedTest
  @EnumSource
  void everyKindHasItsTextInBothLanguages(Kind kind) {
    String key = Phrases.PREFIX + kind.key();

    assertEquals(kind.english(), english.text(key));
    if (!EnumSet.of(Kind.ONE_OF, Kind.FILE_FAILED).contains(kind)) {
      assertNotEquals(kind.english(), french.text(key));
    }
  }

  @Test
  void theBundlesHaveNoOtherKind() {
    assertEquals(
        Kind.values().length,
        Messages.keys(Language.ENGLISH).stream()
            .filter(key -> key.startsWith(Phrases.PREFIX))
            .count());
  }

  /** A space that does not break is shown as {@code ~}. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          log.done = 1                  | log.done~: attendu~: "none", "time" ou "note"~; trouvé~: 1
          agenda.day_start_hour = 24    | agenda.day_start_hour~: attendu~: un nombre entier de 0 à 23~; trouvé~: 24
          tags.persistent = ["a b"]     | tags.persistent[0]~: attendu~: une étiquette~: lettres, chiffres, _, @, # ou %~; trouvé~: le texte "a b"
          agenda.day_end_hour = 7       | agenda.day_end_hour~: la journée finit à 7 h, et non après son début à 7 h
          notes.new_note_template = ["{x}"] | notes.new_note_template[0]~: attendu~: un texte dont les seuls mots entre accolades sont {title}, {yyyy}, {MM}, {dd}, {HH}, {mm}, {now}, {id} ({{ et }} donnent des accolades)~; trouvé~: le texte "{x}"
          strange = 1                   | strange~: clé inconnue, ignorée
          a = [/1,                       | trouvé~: la fin du fichier~; attendu~: ] ou une valeur. La liste ouverte à la ligne 1, colonne 5 n’est pas fermée
          a = 1 2                       | trouvé~: '2'~; attendu~: une nouvelle ligne ou la fin du fichier
          """)
  void aProblemIsSaidInFrench(String text, String expected) {
    assertEquals(
        expected,
        Phrases.withPath(
                new PreferencesReader().read(text.replace('/', '\n')).problems().getFirst(), french)
            .replace('\u00a0', '~')
            .replace('\u202f', '~'));
  }

  @Test
  void aPhraseDoesNotShowItsArgumentsToALog() {
    assertEquals(
        "Phrase[FOUND_TEXT]", Phrase.of(Kind.FOUND_TEXT, Phrase.quoted("secret")).toString());
  }
}
