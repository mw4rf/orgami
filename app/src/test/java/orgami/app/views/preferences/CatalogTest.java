package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;

/** The declarations alone: no control is made here, and JavaFX is not started. */
class CatalogTest {
  private static final Host MACOS = new Host(Place.MENU_BAR, OperatingSystem.MACOS);

  private static Map<String, Setting> settings() {
    return Catalog.settings(MACOS).stream()
        .collect(Collectors.toMap(Setting::key, setting -> setting));
  }

  @ParameterizedTest
  @EnumSource
  void everyCategoryPageAndSectionHasItsTitle(Language language) {
    Messages messages = Messages.load(language);
    for (Category category : Category.values()) {
      assertTrue(messages.find(category.titleKey()).isPresent(), category.titleKey());
    }
    for (Page page : Catalog.pages()) {
      assertTrue(messages.find(page.titleKey()).isPresent(), page.titleKey());
      for (Block block : page.blocks()) {
        assertTrue(messages.find(block.titleKey(page)).isPresent(), block.titleKey(page));
      }
    }
  }

  @Test
  void pagesFollowTheirCategoriesAndStaySmall() {
    assertEquals(
        Stream.of(Category.values()).flatMap(category -> Catalog.pages(category).stream()).toList(),
        Catalog.pages());
    assertEquals(Catalog.pages().size(), Catalog.pages().stream().map(Page::id).distinct().count());
    for (Category category : Category.values()) {
      assertTrue(Catalog.pages(category).size() <= 7, category.id());
    }
    for (Page page : Catalog.pages()) {
      int sections = page.blocks().size();
      assertTrue(sections >= 1 && sections <= 6, page + ": " + sections);
      assertEquals(sections, page.blocks().stream().map(Block::id).distinct().count(), page.id());
    }
  }

  @ParameterizedTest
  @EnumSource
  void everyFieldIsNamedByItsKeyAndHasATitle(Language language) {
    Messages messages = Messages.load(language);
    for (Place place : Place.values()) {
      for (OperatingSystem system : OperatingSystem.values()) {
        List<Setting> all = Catalog.settings(new Host(place, system));
        assertEquals(all.size(), all.stream().map(Setting::key).distinct().count());
        for (Setting setting : all) {
          assertFalse(setting.key().isBlank());
          assertFalse(setting.title(messages).isBlank(), setting.key());
          assertFalse(setting.path(messages).isEmpty(), setting.key());
          // Another sentence than the usual one was asked for by name.
          setting
              .field()
              .filter(field -> !field.hint().equals("hint"))
              .ifPresent(
                  field -> assertTrue(setting.explanation(messages).isPresent(), field.hintKey()));
        }
      }
    }
  }

  @ParameterizedTest
  @CsvSource({
    "workspace.roots, org-directory org-agenda-files",
    "todo.sequence[].active, org-todo-keywords",
    "todo.keyword.<name>.color, org-todo-keyword-faces",
    "tags.key.<name>, org-tag-alist org-tag-persistent-alist",
    "tags.column, org-tags-column",
    "priorities.default, org-priority-default",
    "property[].inherit, org-use-property-inheritance",
    "agenda.week_start, org-agenda-start-on-weekday",
    "agenda.diary_date_style, calendar-date-style",
    "agenda.habit.show_all_today, org-habit-show-all-today",
    "agenda.holiday[].float, calendar-holidays",
    "projects.match, org-stuck-projects",
    "view[].block[].query, org-agenda-custom-commands",
    "capture.template[].name, org-capture-templates",
    "startup.folded, org-startup-folded",
    "log.done, org-log-done",
    "log.clock_into_drawer, org-clock-into-drawer",
    "format.property_format, org-property-format",
    "ids.link_with_id, org-id-link-to-org-use-id",
    "refile.targets[].max_level, org-refile-targets",
    "archive.location, org-archive-location",
    "attach.directory, org-attach-id-dir",
    "ui.theme, ''"
  })
  void aFieldNamesItsOrgVariables(String key, String variables) {
    assertEquals(variables, String.join(" ", settings().get(key).org()), key);
  }

  /** Each variable that plan/CONFIG.md section 12 gives a preference for. */
  @Test
  void everyOrgVariableOfTheConfigurationIsNamed() {
    Set<String> missing =
        new TreeSet<>(
            List.of(
                "calendar-date-style",
                "calendar-holidays",
                "org-adapt-indentation",
                "org-agenda-custom-commands",
                "org-agenda-dim-blocked-tasks",
                "org-agenda-files",
                "org-agenda-log-mode-items",
                "org-agenda-search-headline-for-time",
                "org-agenda-include-inactive-timestamps",
                "org-agenda-show-future-repeats",
                "org-agenda-skip-deadline-if-done",
                "org-agenda-skip-deadline-prewarning-if-scheduled",
                "org-agenda-skip-scheduled-if-deadline-is-shown",
                "org-agenda-skip-scheduled-if-done",
                "org-agenda-skip-timestamp-if-done",
                "org-agenda-sort-notime-is-late",
                "org-agenda-span",
                "org-agenda-start-on-weekday",
                "org-archive-location",
                "org-attach-id-dir",
                "org-blank-before-new-entry",
                "org-capture-templates",
                "org-clock-into-drawer",
                "org-deadline-past-days",
                "org-deadline-warning-days",
                "org-directory",
                "org-enforce-todo-checkbox-dependencies",
                "org-enforce-todo-dependencies",
                "org-global-properties",
                "org-group-tags",
                "org-habit-following-days",
                "org-habit-preceding-days",
                "org-habit-scheduled-past-days",
                "org-habit-show-all-today",
                "org-habit-show-habits-only-for-today",
                "org-id-link-to-org-use-id",
                "org-list-indent-offset",
                "org-log-done",
                "org-log-into-drawer",
                "org-log-redeadline",
                "org-log-repeat",
                "org-log-reschedule",
                "org-log-states-order-reversed",
                "org-priority-default",
                "org-priority-highest",
                "org-priority-lowest",
                "org-property-format",
                "org-refile-targets",
                "org-roam-dailies-directory",
                "org-roam-directory",
                "org-scheduled-past-days",
                "org-startup-folded",
                "org-startup-with-inline-images",
                "org-startup-with-link-previews",
                "org-stuck-projects",
                "org-tag-alist",
                "org-tag-persistent-alist",
                "org-tags-column",
                "org-tags-exclude-from-inheritance",
                "org-todo-keyword-faces",
                "org-todo-keywords",
                "org-use-property-inheritance",
                "org-use-tag-inheritance"));
    Catalog.settings(MACOS).forEach(setting -> missing.removeAll(setting.org()));
    assertEquals(Set.of(), missing);
  }

  @Test
  void theLanguageAndTheShortcutsApplyAtTheNextStart() {
    assertTrue(settings().get("ui.language").nextStart());
    assertFalse(settings().get("log.done").nextStart());
    assertTrue(settings().get("shortcuts.capture").nextStart());
  }

  @Test
  void aSettingSaysWhereItIsAndWhatItDoes() {
    Messages messages = Messages.load(Language.ENGLISH);
    Setting query = settings().get("view[].block[].query");
    assertEquals("Query", query.title(messages));
    assertEquals(List.of("Agenda", "Views"), query.path(messages));
    assertEquals(
        messages.text("preferences.field.block.query.hint"),
        query.explanation(messages).orElseThrow());
    assertEquals(
        List.of("Org text", "Logging", "What is recorded"),
        settings().get("log.done").path(messages));
    assertEquals(
        messages.text(CommandId.CAPTURE.messageKey()),
        settings().get("shortcuts.capture").title(messages));
  }

  // --- The file --------------------------------------------------------------

  /** Every key of the configuration has a field, whatever the names that the user has chosen. */
  @Test
  void everyKeyOfTheConfigurationIsListed() throws IOException {
    PreferencesDocument all =
        PreferencesDocument.of(
            Files.readString(
                    Path.of(
                        "../engine/src/test/resources/orgami/engine/preferences/every-key.toml"))
                .replace("\"go to today\"", '"' + CommandId.GO_TODAY.action() + '"')
                .getBytes(StandardCharsets.UTF_8));
    Set<String> known = settings().keySet();
    Set<String> missing = new TreeSet<>();
    Set<String> found = new TreeSet<>();
    look("", all.value(new PreferencePath(List.of())).orElseThrow(), known, found, missing);
    assertEquals(Set.of(), missing);

    Set<String> unused = new TreeSet<>(known);
    unused.removeAll(found);
    unused.removeIf(key -> key.startsWith("shortcuts."));
    assertEquals(Set.of(), unused, "fields whose key is not in the configuration");
  }

  private static void look(
      String key, Object value, Set<String> known, Set<String> found, Set<String> missing) {
    if (known.contains(key)) {
      found.add(key);
    } else if (value instanceof Map<?, ?> table) {
      boolean named =
          Set.of("todo.keyword", "tags.key", "tags.color", "agenda.category_color").contains(key);
      table.forEach((name, part) ->
          look(
              (key.isEmpty() ? "" : key + ".") + (named ? "<name>" : name),
              part,
              known,
              found,
              missing));
    } else if (value instanceof List<?> items
        && !items.isEmpty()
        && items.getFirst() instanceof Map<?, ?>) {
      items.forEach(item -> look(key + "[]", item, known, found, missing));
    } else {
      missing.add(key);
    }
  }
}
