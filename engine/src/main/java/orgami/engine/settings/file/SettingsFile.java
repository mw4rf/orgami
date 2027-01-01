package orgami.engine.settings.file;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.preferences.PreferencePath;

/**
 * What a settings file holds (plan/CONFIG.md §20). Immutable, and always something that {@link
 * SettingsReader} takes, save for the size of the whole: each constructor of this class throws
 * {@link IllegalArgumentException}, without saying what the value was, for a part that a reader
 * would refuse. Every text is one that UTF-8 can express.
 *
 * @param preferences the text of {@code preferences.toml}, which may have errors: nothing here
 *     judges it
 * @param palettes in the order of their names, no two of them {@linkplain SettingsNames#alike
 *     alike}, at most {@link #MOST_PALETTES}; empty for no such part
 * @param pinned the pinned files as {@code places.toml} writes them; an empty list says that
 *     nothing is pinned, which is not the same as no such part
 * @param arrangement values of {@code state.toml} under their paths, which are made of keys alone
 *     and of which none leads through another: a {@code String}, {@code Long}, {@code Double},
 *     {@code Boolean} or a list of {@code String}; empty for no such part
 */
public record SettingsFile(
    Head head,
    Optional<String> preferences,
    List<Palette> palettes,
    Optional<Stylesheet> stylesheet,
    Optional<List<String>> pinned,
    Map<PreferencePath, Object> arrangement) {
  /** The format that is written, and the highest that is read. */
  public static final int FORMAT = 1;

  public static final int MOST_PALETTES = 100;

  /** The largest palette or stylesheet, in bytes of UTF-8. */
  public static final int LARGEST_SHEET = 1 << 20;

  public SettingsFile {
    Objects.requireNonNull(head);
    Objects.requireNonNull(stylesheet);
    preferences.ifPresent(text -> require(SettingsNames.isUnicode(text), "not Unicode"));
    palettes = palettes.stream().sorted(Comparator.comparing(Palette::name)).toList();
    require(palettes.size() <= MOST_PALETTES, "too many palettes");
    for (int i = 0; i < palettes.size(); i++) {
      for (Palette other : palettes.subList(0, i)) {
        require(!SettingsNames.alike(palettes.get(i).name(), other.name()), "a palette twice");
      }
    }
    pinned = pinned.map(List::copyOf);
    pinned.ifPresent(places -> places.forEach(SettingsFile::requireUnicode));
    Map<PreferencePath, Object> copy = new LinkedHashMap<>();
    arrangement.forEach((path, value) -> {
      requireKeys(path);
      require(isValue(value), "a value of another type");
      copy.put(path, value instanceof List<?> list ? List.copyOf(list) : value);
    });
    for (PreferencePath path : copy.keySet()) {
      for (int length = 1; length < path.steps().size(); length++) {
        require(
            !copy.containsKey(new PreferencePath(path.steps().subList(0, length))),
            "a value inside another");
      }
    }
    arrangement = Collections.unmodifiableMap(copy);
  }

  /** Tells whether the arrangement can have this value. */
  static boolean isValue(Object value) {
    return switch (value) {
      case String text -> SettingsNames.isUnicode(text);
      case Long _, Double _, Boolean _ -> true;
      case List<?> list ->
          list.stream().allMatch(item -> item instanceof String text && isValue(text));
      default -> false;
    };
  }

  /** Tells whether the text of a palette or of a stylesheet is larger than one may be. */
  static boolean isTooLarge(String sheet) {
    return sheet.length() > LARGEST_SHEET
        || sheet.getBytes(StandardCharsets.UTF_8).length > LARGEST_SHEET;
  }

  private static void requireKeys(PreferencePath path) {
    require(!path.steps().isEmpty(), "no path");
    for (Object step : path.steps()) {
      require(step instanceof String, "a path through a list");
      requireUnicode((String) step);
    }
  }

  private static void requireUnicode(String text) {
    require(SettingsNames.isUnicode(text), "not Unicode");
  }

  private static void requireSheet(String text) {
    requireUnicode(text);
    require(!isTooLarge(text), "too large");
  }

  private static void require(boolean condition, String otherwise) {
    if (!condition) {
      throw new IllegalArgumentException(otherwise);
    }
  }

  /** Describes sizes and counts only: the settings are the user's. */
  @Override
  public String toString() {
    return "SettingsFile[preferences="
        + preferences.map(String::length)
        + ", palettes="
        + palettes.size()
        + ", stylesheet="
        + stylesheet.map(sheet -> sheet.text().length())
        + ", pinned="
        + pinned.map(List::size)
        + ", arrangement="
        + arrangement.size()
        + "]";
  }

  /**
   * Where the file comes from. It is information only: what a reader cannot make out is empty, and
   * the file is taken all the same.
   *
   * @param orgami the version that wrote the file
   */
  public record Head(
      Optional<String> orgami, Optional<Instant> exported, Optional<Platform> system) {
    public Head {
      orgami.ifPresent(SettingsFile::requireUnicode);
      Objects.requireNonNull(exported);
      Objects.requireNonNull(system);
    }

    /** Returns the head of a file that is written now, by this version and on this system. */
    public static Head of(String orgami, Instant exported, Platform system) {
      return new Head(Optional.of(orgami), Optional.of(exported), Optional.of(system));
    }

    /** Leaves out the version, which a file may write as it likes. */
    @Override
    public String toString() {
      return "Head[" + system + "]";
    }
  }

  /** The system of a computer. */
  public enum Platform {
    MACOS("macos"),
    LINUX("linux"),
    WINDOWS("windows");

    private final String word;

    Platform(String word) {
      this.word = word;
    }

    /** Returns the word for it in a settings file. */
    public String word() {
      return word;
    }
  }

  /**
   * A palette of the user.
   *
   * @param name that of its file without the ending; one that {@link SettingsNames#isPalette} takes
   * @param text at most {@link #LARGEST_SHEET}
   */
  public record Palette(String name, String text) {
    public Palette {
      require(SettingsNames.isPalette(name), "not the name of a palette");
      requireSheet(text);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Palette[" + text.length() + "]";
    }
  }

  /**
   * The stylesheet of the user.
   *
   * @param name that of its file, without its folders; one that {@link SettingsNames#isStylesheet}
   *     takes
   * @param text at most {@link #LARGEST_SHEET}
   */
  public record Stylesheet(String name, String text) {
    public Stylesheet {
      require(SettingsNames.isStylesheet(name), "not the name of a stylesheet");
      requireSheet(text);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Stylesheet[" + text.length() + "]";
    }
  }
}
