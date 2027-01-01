package orgami.engine.settings.file;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.PreferencePath;

/**
 * The keys of {@code state.toml} that a settings file carries (plan/CONFIG.md §20): how the user
 * has arranged the window. The list is closed: no other key is ever read for an export or changed
 * by an import.
 */
public final class Arrangement {
  /** What a value must be. */
  public enum Kind {
    /** A whole or a finite decimal number. */
    NUMBER,
    FLAG,
    TEXT,
    TEXTS,
    /**
     * Texts of which some name a place: a word, a colon and a whole path. They are for this
     * computer in {@code state.toml}, and for any one in a settings file, as a pinned file is.
     */
    PLACES;

    /** Tells whether a value, as TOML gives it, is of this kind. */
    public boolean fits(Object value) {
      return switch (this) {
        case NUMBER ->
            value instanceof Long || value instanceof Double number && Double.isFinite(number);
        case FLAG -> value instanceof Boolean;
        case TEXT -> value instanceof String;
        case TEXTS, PLACES ->
            value instanceof List<?> list && list.stream().allMatch(String.class::isInstance);
      };
    }
  }

  /** A key and what its value must be. */
  public record Key(PreferencePath path, Kind kind) {
    public Key {
      Objects.requireNonNull(path);
      Objects.requireNonNull(kind);
    }
  }

  public static final List<Key> KEYS =
      List.of(
          key(Kind.NUMBER, "window", "width"),
          key(Kind.NUMBER, "window", "height"),
          key(Kind.FLAG, "window", "full_screen"),
          key(Kind.NUMBER, "strip", "width"),
          key(Kind.NUMBER, "strip", "height"),
          key(Kind.FLAG, "sidebar", "shown"),
          key(Kind.NUMBER, "sidebar", "width"),
          key(Kind.PLACES, "sidebar", "groups"),
          key(Kind.TEXT, "sidebar", "notes_order"),
          key(Kind.TEXT, "sidebar", "files_order"),
          key(Kind.FLAG, "inspector", "shown"),
          key(Kind.NUMBER, "inspector", "width"),
          key(Kind.NUMBER, "entries_column", "width"),
          key(Kind.NUMBER, "day_list", "width"),
          key(Kind.NUMBER, "agenda_panel", "height"),
          key(Kind.NUMBER, "calendar", "hours_zoom"),
          key(Kind.NUMBER, "calendar", "lines_zoom"),
          key(Kind.FLAG, "last", "closed_entries"),
          key(Kind.FLAG, "last", "text_age"),
          key(Kind.FLAG, "last", "system_events"),
          key(Kind.FLAG, "last", "entries_column"),
          key(Kind.TEXTS, "journal", "parts"),
          key(Kind.FLAG, "journal", "hours"),
          key(Kind.TEXTS, "journal", "under"),
          key(Kind.TEXT, "journal", "level"));

  /** The paths of {@link #KEYS}, in their order; what {@link SettingsReader#read} is given. */
  public static final Set<PreferencePath> PATHS =
      Collections.unmodifiableSet(new LinkedHashSet<>(KEYS.stream().map(Key::path).toList()));

  /** A word has two letters at least: one letter and a colon begin a path of Windows. */
  private static final Pattern PLACE = Pattern.compile("(?s)([\\w-]{2,}:)(.+)");

  private Arrangement() {}

  /**
   * Returns a value that fits its key, with the path of each place changed. Every other text, and
   * every value of another kind, is as it was.
   */
  static Object withPaths(Key key, Object value, UnaryOperator<String> change) {
    return key.kind() == Kind.PLACES
        ? ((List<?>) value).stream().map(text -> withPath((String) text, change)).toList()
        : value;
  }

  private static String withPath(String text, UnaryOperator<String> change) {
    Matcher place = PLACE.matcher(text);
    return place.matches() && SettingsPaths.isWhole(place.group(2))
        ? place.group(1) + change.apply(place.group(2))
        : text;
  }

  private static Key key(Kind kind, String table, String key) {
    return new Key(PreferencePath.of(table, key), kind);
  }
}
