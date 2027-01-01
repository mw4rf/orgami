package orgami.engine.settings.file;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;

/**
 * The keys of the preferences that hold a path of the file system: what may be elsewhere on another
 * computer. A name inside the workspace, such as the folder of the notes, is none: it is the same
 * wherever the workspace is. Nor is an address, whatever the key.
 */
public final class SettingsPaths {
  static final PreferencePath ROOTS = PreferencePath.of("workspace", "roots");
  static final PreferencePath STYLESHEET = PreferencePath.of("ui", "user_stylesheet");

  /** Its file, which is what stands before {@code ::}, may be given by a whole path. */
  static final PreferencePath ARCHIVE = PreferencePath.of("archive", "location");

  /** In the order of plan/CONFIG.md. A key that has a list holds a path in each item. */
  public static final List<PreferencePath> KEYS =
      List.of(
          ROOTS,
          ARCHIVE,
          PreferencePath.of("git", "repository"),
          PreferencePath.of("git", "executable"),
          PreferencePath.of("ical", "output"),
          PreferencePath.of("calendar", "ics"),
          STYLESHEET);

  private static final Pattern ADDRESS = Pattern.compile("(?is)\\s*[a-z][a-z0-9+.-]*://.*");

  private static final Pattern WHOLE = Pattern.compile("(?s)~|~?/.*|[A-Za-z]:[/\\\\].*|\\\\\\\\.*");

  private SettingsPaths() {}

  /**
   * A path that the preferences hold.
   *
   * @param key one of {@link #KEYS}
   * @param at the value itself: the key, or an item of its list
   * @param path as it is written; for an archive, its file alone, still with the directives of the
   *     location
   * @param rest what follows the path in the value
   */
  record Value(PreferencePath key, PreferencePath at, String path, String rest) {
    @Override
    public String toString() {
      return "Value[" + key + "]";
    }
  }

  /** Returns the paths that a file gives itself, in the order of {@link #KEYS}. */
  static List<Value> in(PreferencesDocument document) {
    List<Value> values = new ArrayList<>();
    for (PreferencePath key : KEYS) {
      switch (document.value(key).orElse(null)) {
        case String text -> add(values, key, key, text);
        case List<?> list -> {
          for (int i = 0; i < list.size(); i++) {
            if (list.get(i) instanceof String text) {
              add(values, key, key.item(i), text);
            }
          }
        }
        case null, default -> {}
      }
    }
    return values;
  }

  private static void add(List<Value> values, PreferencePath key, PreferencePath at, String text) {
    if (text.isBlank() || isAddress(text)) {
      return;
    }
    if (!key.equals(ARCHIVE)) {
      values.add(new Value(key, at, text, ""));
      return;
    }
    int end = text.indexOf("::");
    if (end > 0 && isWhole(text.substring(0, end))) {
      values.add(new Value(key, at, text.substring(0, end), text.substring(end)));
    }
  }

  /** Tells whether a text is an address, such as that of a calendar. */
  static boolean isAddress(String text) {
    return ADDRESS.matcher(text).matches();
  }

  /** Tells whether a path starts at the home or at the top of a disk, of any system. */
  static boolean isWhole(String path) {
    return WHOLE.matcher(path).matches();
  }
}
