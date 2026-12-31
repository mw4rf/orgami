package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;

/**
 * Every field of the window says what it is and what it changes, in both languages and on every
 * system. The shortcuts of the commands have no field: a command is explained by its name.
 */
class ExplainedSettingsTest {
  /** The titles that are the same word in English and in French. */
  private static final Set<String> SAME_TITLE = Set.of("workspace.archives", "property[].type");

  private static final Messages ENGLISH = Messages.load(Language.ENGLISH);
  private static final Messages FRENCH = Messages.load(Language.FRENCH);

  /** A field may have other texts on another system. */
  private static List<Setting> fields() {
    return Stream.of(Place.values())
        .flatMap(
            place -> Stream.of(OperatingSystem.values()).map(system -> new Host(place, system)))
        .flatMap(host -> Catalog.settings(host).stream())
        .filter(setting -> setting.field().isPresent())
        .toList();
  }

  private static void assertNone(String fault, Predicate<Setting> isWrong) {
    Set<String> wrong = new TreeSet<>();
    for (Setting setting : fields()) {
      if (isWrong.test(setting)) {
        wrong.add(setting.key() + " (" + setting.entry().hintKey() + ")");
      }
    }
    assertEquals(Set.of(), wrong, fault);
  }

  private static boolean isMissing(Messages messages, String key) {
    return messages.find(key).filter(text -> !text.isBlank()).isEmpty();
  }

  @ParameterizedTest
  @EnumSource
  void everyFieldHasATitle(Language language) {
    Messages messages = Messages.load(language);
    assertNone("without a title", setting -> isMissing(messages, setting.entry().titleKey()));
  }

  @ParameterizedTest
  @EnumSource
  void everyFieldHasAnExplanation(Language language) {
    Messages messages = Messages.load(language);
    assertNone("without an explanation", setting -> isMissing(messages, setting.entry().hintKey()));
  }

  @Test
  void everyTitleIsTranslated() {
    assertNone(
        "the same title in both languages",
        setting ->
            !SAME_TITLE.contains(setting.key())
                && ENGLISH
                    .find(setting.entry().titleKey())
                    .equals(FRENCH.find(setting.entry().titleKey())));
  }

  @Test
  void everyExplanationIsTranslated() {
    assertNone(
        "the same explanation in both languages",
        setting -> setting.explanation(ENGLISH).equals(setting.explanation(FRENCH)));
  }

  /** The key and the Org variables are shown apart, for those who know them. */
  @ParameterizedTest
  @EnumSource
  void noExplanationNamesTheKeyOrAnOrgVariable(Language language) {
    Messages messages = Messages.load(language);
    assertNone(
        "names its key or its Org variable",
        setting -> {
          String text = setting.explanation(messages).orElse("");
          return Stream.concat(
                  Stream.of(setting.key(), setting.field().orElseThrow().id())
                      .filter(key -> key.contains(".")),
                  setting.org().stream())
              .anyMatch(text::contains);
        });
  }
}
