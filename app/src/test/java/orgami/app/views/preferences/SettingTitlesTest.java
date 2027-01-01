package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.engine.preferences.PreferencePath;

/** What the window calls the keys of the preferences, by category. */
class SettingTitlesTest {
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final SettingTitles titles =
      new SettingTitles(messages, Place.MENU_BAR, OperatingSystem.MACOS);

  private String name(Object... steps) {
    PreferencePath path = new PreferencePath(List.of(steps));
    return titles.group(List.of(path), Function.identity()).getFirst().items().getFirst().name();
  }

  @Test
  void aKeyHasTheTitleOfItsField() {
    assertEquals(
        messages.text("preferences.field.agenda.week_start"), name("agenda", "week_start"));
  }

  @Test
  void aNameOfTheUserStandsAfterTheTitle() {
    assertEquals(
        messages.text("preferences.field.keyword.color") + " (NEXT)",
        name("todo", "keyword", "NEXT", "color"));
  }

  @Test
  void aListHasTheTitleOfItsSection() {
    assertEquals(messages.text("preferences.list.view"), name("view"));
  }

  @Test
  void groupsAreInTheOrderOfTheWindowAndUnknownKeysComeLastAsTheyAreWritten() {
    PreferencePath unknown = PreferencePath.of("zqx", "key");
    PreferencePath agenda = PreferencePath.of("agenda", "week_start");
    PreferencePath theme = PreferencePath.of("ui", "theme");
    PreferencePath clock = PreferencePath.of("dates", "clock");
    List<SettingTitles.Group<PreferencePath>> groups =
        titles.group(List.of(unknown, agenda, theme, clock), Function.identity());
    List<String> order =
        Catalog.pages().stream()
            .map(page -> messages.text(page.category().titleKey()))
            .distinct()
            .toList();
    List<String> known = groups.stream().flatMap(group -> group.title().stream()).toList();
    assertEquals(order.stream().filter(known::contains).toList(), known);
    assertEquals(Optional.empty(), groups.getLast().title());
    assertEquals("zqx.key", groups.getLast().items().getFirst().name());
    assertEquals(4, groups.stream().mapToInt(group -> group.items().size()).sum());
  }
}
