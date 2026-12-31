package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.views.preferences.SettingSearch.Hit;
import orgami.engine.preferences.PreferencesDocument;

/** The search in the words of the catalogue; no control is made here. */
class SettingSearchTest {
  private static final List<Setting> SETTINGS =
      Catalog.settings(new Host(Place.MENU_BAR, OperatingSystem.MACOS));

  private static List<Hit> find(Language language, String typed) {
    return new SettingSearch(SETTINGS, Messages.load(language)).find(typed, _ -> true);
  }

  private static List<String> keys(Language language, String typed) {
    return find(language, typed).stream().map(hit -> hit.setting().key()).toList();
  }

  @ParameterizedTest
  @EnumSource
  void everySettingIsFoundByItsTitleItsKeyAndItsVariables(Language language) {
    Messages messages = Messages.load(language);
    SettingSearch search = new SettingSearch(SETTINGS, messages);
    for (Setting setting : SETTINGS) {
      for (String typed :
          Stream.concat(Stream.of(setting.title(messages), setting.key()), setting.org().stream())
              .toList()) {
        assertTrue(
            search.find(typed, _ -> true).stream().anyMatch(hit -> hit.setting().equals(setting)),
            setting.key() + " by " + typed);
      }
    }
  }

  @Test
  void neitherCaseNorAccentsCount() {
    List<String> found = keys(Language.FRENCH, "échéance");
    assertTrue(found.contains("agenda.deadline_warning_days"));
    assertEquals(found, keys(Language.FRENCH, "ECHEANCE"));
    assertEquals(found, keys(Language.FRENCH, "  echeance "));
    // The apostrophe of a keyboard is not the one of the titles.
    assertEquals(keys(Language.FRENCH, "l’échéance"), keys(Language.FRENCH, "l'echeance"));
    assertFalse(keys(Language.FRENCH, "l'echeance").isEmpty());
  }

  @Test
  void everyWordMustBeFoundWhateverTheOrder() {
    List<String> both = keys(Language.ENGLISH, "days deadline");
    assertTrue(both.contains("agenda.deadline_warning_days"));
    assertEquals(both, keys(Language.ENGLISH, "deadline days"));
    assertEquals(
        keys(Language.ENGLISH, "days").stream()
            .filter(keys(Language.ENGLISH, "deadline")::contains)
            .sorted()
            .toList(),
        both.stream().sorted().toList());
    assertEquals(List.of(), keys(Language.ENGLISH, "deadline zebra"));
    assertEquals(List.of(), keys(Language.ENGLISH, "  "));
  }

  /** The texts that have the word, in the order in which they count. */
  private static int rank(Setting setting, Messages messages, QueryWords word) {
    List<List<String>> texts =
        List.of(
            List.of(setting.title(messages)),
            setting.words(messages),
            setting.path(messages),
            setting.field().stream().flatMap(field -> field.choiceNames(messages)).toList(),
            setting.explanation(messages).stream().toList(),
            Stream.concat(Stream.of(setting.key()), setting.org().stream()).toList());
    for (int i = 0; i < texts.size(); i++) {
      if (texts.get(i).stream()
          .anyMatch(text -> word.in(FoldedText.of(text), word.all().getFirst()).isFound())) {
        return i;
      }
    }
    throw new AssertionError(setting.key());
  }

  @ParameterizedTest
  @CsvSource({"ENGLISH, day", "ENGLISH, note", "FRENCH, jour", "FRENCH, titre"})
  void theTitleComesFirstAndTheKeyLast(Language language, String typed) {
    Messages messages = Messages.load(language);
    QueryWords word = QueryWords.of(typed, language);
    List<Integer> ranks =
        find(language, typed).stream()
            .map(Hit::setting)
            .filter(setting -> setting.field().isPresent())
            .map(setting -> rank(setting, messages, word))
            .toList();
    assertEquals(ranks.stream().sorted().toList(), ranks);
    assertTrue(ranks.stream().distinct().count() >= 4, ranks.toString());
  }

  @Test
  void theWholeTitleThenItsBeginningThenTheOrderOfTheCatalogue() {
    List<String> found = keys(Language.ENGLISH, "colour");
    assertEquals(
        List.of("ui.palette", "todo.keyword.<name>.color", "tags.color.<name>"),
        found.subList(0, 3));
    // A title that has the word further on comes after.
    assertTrue(found.indexOf("editor.level_colors") > found.indexOf("agenda.color_by"));
  }

  @Test
  void aKeyAndAnOrgVariableAreFoundFirst() {
    assertEquals("log.done", keys(Language.ENGLISH, "log.done").getFirst());
    assertEquals("log.done", keys(Language.ENGLISH, "org-log-done").getFirst());
    assertEquals("agenda.week_start", keys(Language.FRENCH, "week_start").getFirst());
  }

  /** Who looks for what a command does wants its settings before its shortcut. */
  @Test
  void aShortcutComesAfterTheSettings() {
    List<String> found = keys(Language.FRENCH, "synchroniser");
    assertEquals("git.enabled", found.getFirst());
    assertTrue(found.contains("shortcuts.sync"));
  }

  @Test
  void theNameOfAChoiceAndAnExplanationAreFoundAndShown() {
    Messages messages = Messages.load(Language.ENGLISH);
    Hit choice =
        find(Language.ENGLISH, "another drawer").stream()
            .filter(hit -> hit.setting().key().equals("log.clock_into_drawer"))
            .findFirst()
            .orElseThrow();
    assertEquals("Choice: In another drawer, or a number", choice.excerpt().orElseThrow().text());
    Setting explained =
        SETTINGS.stream()
            .filter(setting -> setting.key().equals("log.into_drawer"))
            .findFirst()
            .orElseThrow();
    assertTrue(explained.explanation(messages).orElseThrow().contains("stays folded"));
    Hit found =
        find(Language.ENGLISH, "stays folded").stream()
            .filter(hit -> hit.setting().equals(explained))
            .findFirst()
            .orElseThrow();
    assertTrue(found.excerpt().orElseThrow().text().contains("stays folded"));
    // What is in sight already is not said again.
    assertTrue(find(Language.ENGLISH, "org-log-into-drawer").getFirst().excerpt().isEmpty());
  }

  @Test
  void theTitlesAboveASettingAreFound() {
    assertTrue(keys(Language.ENGLISH, "org text logging").contains("log.clock_into_drawer"));
    assertTrue(keys(Language.ENGLISH, "where it is written").contains("log.into_drawer"));
  }

  /** What a file sets and what is found in it are the same places. */
  @ParameterizedTest
  @CsvSource({
    "agenda.deadline_warning_days, true",
    "agenda.day_end_hour, false",
    "view[].name, true",
    "view[].key, false",
    "view[].block[].query, true",
    "view[].block[].title, false"
  })
  void aSettingKnowsWhetherAFileHasIt(String key, boolean set) {
    PreferencesDocument document =
        PreferencesDocument.of(
            """
            [agenda]
            deadline_warning_days = 3
            [[view]]
            name = "One"
            [[view.block]]
            query = "done"
            """
                .getBytes(StandardCharsets.UTF_8));
    Setting setting =
        SETTINGS.stream().filter(one -> one.key().equals(key)).findFirst().orElseThrow();
    assertEquals(set, setting.isSet(document));
  }
}
