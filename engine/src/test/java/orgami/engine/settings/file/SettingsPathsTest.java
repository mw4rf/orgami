package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;

class SettingsPathsTest {
  private static final String EVERY_KEY =
      "engine/src/test/resources/orgami/engine/preferences/every-key.toml";

  /**
   * The keys whose value looks like a path in {@code every-key.toml}, and is none of the file
   * system: a pattern or a name inside the workspace, a name of a file alone, or another text. Only
   * such a key needs to be here. A list, an array of tables and its items are one key.
   */
  private static final Set<String> NO_PATHS =
      Set.of(
          "workspace.include",
          "workspace.exclude",
          "workspace.archives",
          "workspace.area.paths",
          "capture.template.target.file",
          "capture.template.target.datetree",
          "notes.file_name",
          "notes.kind.directory",
          "notes.kind.file_name",
          "notes.daily.file_name",
          "notes.daily.datetree_file",
          "notes.daily.also_named",
          "notes.weekly.file_name",
          "notes.weekly.datetree_file",
          "notes.weekly.also_named",
          "notes.monthly.file_name",
          "notes.monthly.datetree_file",
          "notes.monthly.also_named",
          "notes.yearly.file_name",
          "notes.yearly.datetree_file",
          "notes.yearly.also_named");

  private static PreferencesDocument document(String text) {
    return PreferencesDocument.of(Samples.bytes(text));
  }

  /** Puts every text of a value under the key that has it. */
  private static void texts(String key, Object value, Map<String, Set<String>> found) {
    switch (value) {
      case Map<?, ?> table ->
          table.forEach(
              (name, inner) -> texts(key.isEmpty() ? "" + name : key + "." + name, inner, found));
      case List<?> list -> list.forEach(item -> texts(key, item, found));
      case String text -> found.computeIfAbsent(key, _ -> new TreeSet<>()).add(text);
      default -> {}
    }
  }

  private static boolean looksLikeAPath(String text) {
    return !text.contains("://")
        && (text.startsWith("~")
            || text.indexOf('/') >= 0
            || text.indexOf('\\') >= 0
            || text.matches("(?s).*\\.[A-Za-z]\\w{1,11}"));
  }

  /**
   * A key that is added to the preferences is added to that file, and is a path of the file system
   * or is not: whoever adds it says so here or in {@link SettingsPaths#KEYS}.
   */
  @Test
  void everyKeyThatLooksLikeAPathIsClassified() {
    Map<String, Set<String>> texts = new TreeMap<>();
    PreferencesDocument every = document(Samples.repositoryFile(EVERY_KEY));
    assertFalse(every.result().hasErrors());
    texts("", every.value(new PreferencePath(List.of())).orElseThrow(), texts);
    Set<String> paths =
        SettingsPaths.KEYS.stream().map(PreferencePath::toString).collect(Collectors.toSet());

    Set<String> looking = new TreeSet<>();
    texts.forEach((key, values) -> {
      if (values.stream().anyMatch(SettingsPathsTest::looksLikeAPath)) {
        looking.add(key);
      }
    });
    Set<String> unknown = new TreeSet<>(looking);
    unknown.removeAll(paths);
    unknown.removeAll(NO_PATHS);
    assertEquals(Set.of(), unknown, "add each to SettingsPaths.KEYS or to NO_PATHS");

    // No list has a key that is not there, and none is in both.
    assertTrue(texts.keySet().containsAll(paths));
    Set<String> stale = new TreeSet<>(NO_PATHS);
    stale.removeAll(looking);
    assertEquals(Set.of(), stale);
    Set<String> both = new HashSet<>(NO_PATHS);
    both.retainAll(paths);
    assertEquals(Set.of(), both);
  }

  @Test
  void eachItemOfAListIsAValueAndAnAddressIsNone() {
    List<SettingsPaths.Value> values =
        SettingsPaths.in(
            document(
                """
                [workspace]
                roots = ["~/a", "/b"]
                [archive]
                location = "~/old/%s_archive::* Old"
                [git]
                repository = "HTTPS://example.org/a"
                [ui]
                user_stylesheet = "webcal://example.org/own.css"
                """));

    assertEquals(
        List.of("workspace.roots[0]", "workspace.roots[1]", "archive.location"),
        values.stream().map(value -> value.at().toString()).toList());
    assertEquals(
        List.of("~/a", "/b", "~/old/%s_archive"),
        values.stream().map(SettingsPaths.Value::path).toList());
    assertEquals("::* Old", values.getLast().rest());
  }

  @Test
  void anArchiveBesideItsFileHasNoPath() {
    for (String location : List.of("%s_archive::", "::* Old", "old/a.org::")) {
      assertEquals(
          List.of(), SettingsPaths.in(document("archive.location = \"" + location + "\"\n")));
    }
  }

  @Test
  void aWholePathIsOneOfAnySystem() {
    for (String whole : List.of("~", "~/a", "/", "/a", "C:\\a", "d:/a", "\\\\server\\share")) {
      assertTrue(SettingsPaths.isWhole(whole), whole);
    }
    for (String other : List.of("", "a", "./a", "~a", "C:a", "\\a", "a/b")) {
      assertFalse(SettingsPaths.isWhole(other), other);
    }
  }
}
