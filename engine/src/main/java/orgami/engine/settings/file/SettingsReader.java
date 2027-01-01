package orgami.engine.settings.file;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Palette;
import orgami.engine.settings.file.SettingsFile.Platform;
import orgami.engine.settings.file.SettingsFile.Stylesheet;
import orgami.engine.toml.SourcePosition;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;
import orgami.engine.toml.TomlNode.Entry;
import orgami.engine.toml.TomlNode.Scalar;
import orgami.engine.toml.TomlNode.Sequence;
import orgami.engine.toml.TomlNode.Table;
import orgami.engine.toml.TomlSyntax;
import orgami.engine.toml.tomlj.TomljSyntax;

/**
 * Reads a settings file (plan/CONFIG.md §20). Total: whatever the bytes are, the result says what
 * they hold or why they are refused, as a whole. The preferences that the file carries are given as
 * their text, and not judged.
 */
public final class SettingsReader {
  /** The largest settings file, in bytes. */
  public static final int LARGEST = 8 << 20;

  private static final int MEBIBYTE = 1 << 20;

  private static final TomlSyntax SYNTAX = new TomljSyntax();

  private static final String HEAD = "orgami_settings";

  /** What is made of a file. */
  public sealed interface Result {}

  /**
   * A file that can be imported.
   *
   * @param unknown how many of its tables and keys this orgami does not know, and left out; a table
   *     counts once, with all it holds
   */
  public record Read(SettingsFile file, int unknown) implements Result {}

  /**
   * A file that is refused.
   *
   * @param place where in the file, if the reason has a place
   * @param what the reason in words, without the place. It never quotes the file.
   */
  public record Refused(Reason reason, Optional<Place> place, Phrase what) implements Result {
    /** Returns the reason in words, behind its line and column if it has a place. */
    public Phrase phrase() {
      return place
          .map(at -> Phrase.of(Kind.SETTINGS_AT, at.line(), at.column(), what))
          .orElse(what);
    }
  }

  /**
   * A place in the file.
   *
   * @param line from 1
   * @param column from 1, counted in code points
   */
  public record Place(int line, int column) {}

  /** Why a file is refused. */
  public enum Reason {
    TOO_LARGE,
    NOT_UTF_8,
    NOT_TOML,
    /** It is a {@code preferences.toml}, given by mistake. */
    PREFERENCES_FILE,
    /** It has no table {@code [orgami_settings]}, the mark of a settings file. */
    NO_HEAD,
    /** The format is not there, or is not a whole number from 1 on. */
    NO_FORMAT,
    NEWER_FORMAT,
    /** A part, or a value of one, is missing or of another type. */
    WRONG_TYPE,
    TOO_MANY_PALETTES,
    /** A palette or a stylesheet. */
    SHEET_TOO_LARGE,
    /** Of a palette or of a stylesheet: {@link SettingsNames}. */
    WRONG_NAME,
    PALETTE_TWICE,
    PINNED_NOT_TEXT
  }

  /** Ends the reading. It never leaves this class. */
  private static final class Refusal extends Exception {
    private static final long serialVersionUID = 1L;

    private final transient Refused refused;

    Refusal(Reason reason, SourcePosition position, Kind kind, Object... arguments) {
      super(reason.name(), null, false, false);
      this.refused =
          new Refused(
              reason,
              Optional.of(new Place(position.line(), position.column())),
              Phrase.of(kind, arguments));
    }
  }

  private final Set<PreferencePath> known;
  private int unknown;

  private SettingsReader(Set<PreferencePath> known) {
    this.known = known;
  }

  /**
   * Reads the bytes of a file.
   *
   * @param arrangement the paths that the arrangement may have; any other is left out and counted
   */
  public static Result read(byte[] content, Set<PreferencePath> arrangement) {
    if (content.length > LARGEST) {
      return refused(Reason.TOO_LARGE, Kind.SETTINGS_TOO_LARGE, LARGEST / MEBIBYTE);
    }
    CharBuffer decoded = CharBuffer.allocate(content.length);
    boolean damaged =
        StandardCharsets.UTF_8
            .newDecoder()
            .decode(ByteBuffer.wrap(content), decoded, true)
            .isError();
    String all = decoded.flip().toString();
    // What some editors put at the start of a file; TOML does not know it.
    String text = all.startsWith("\ufeff") ? all.substring(1) : all;
    if (damaged) {
      return new Refused(Reason.NOT_UTF_8, Optional.of(endOf(text)), Phrase.of(Kind.NOT_UTF_8));
    }
    TomlDocument document = SYNTAX.parse(text);
    if (!document.errors().isEmpty()) {
      SourcePosition at = document.errors().getFirst().position();
      return new Refused(
          Reason.NOT_TOML,
          Optional.of(new Place(at.line(), at.column())),
          Phrase.of(Kind.NOT_TOML));
    }
    Entry head = document.root().entries().get(HEAD);
    if (head == null || !(head.value() instanceof Table)) {
      return isPreferences(text, document.root())
          ? refused(Reason.PREFERENCES_FILE, Kind.SETTINGS_ARE_PREFERENCES)
          : refused(Reason.NO_HEAD, Kind.SETTINGS_NO_HEAD, "[" + HEAD + "]");
    }
    try {
      SettingsReader reader = new SettingsReader(Set.copyOf(arrangement));
      SettingsFile file = reader.file(document.root(), (Table) head.value());
      return new Read(file, reader.unknown);
    } catch (Refusal e) {
      return e.refused;
    }
  }

  private static Refused refused(Reason reason, Kind kind, Object... arguments) {
    return new Refused(reason, Optional.empty(), Phrase.of(kind, arguments));
  }

  private static Place endOf(String text) {
    int lineStart = text.lastIndexOf('\n') + 1;
    return new Place(
        1 + (int) text.chars().filter(c -> c == '\n').count(),
        1 + text.codePointCount(lineStart, text.length()));
  }

  /** Tells whether the preferences know every table and key at the top of a text. */
  private static boolean isPreferences(String text, Table root) {
    return !root.entries().isEmpty()
        && new PreferencesReader()
            .read(text).problems().stream()
                .filter(problem -> problem.what().kind() == Kind.UNKNOWN_KEY)
                .noneMatch(problem ->
                    root.entries().keySet().stream()
                        .anyMatch(key -> PreferencePath.of(key).toString().equals(problem.path())));
  }

  private SettingsFile file(Table root, Table head) throws Refusal {
    format(head);
    Head from = head(head);
    Optional<String> preferences = Optional.empty();
    List<Palette> palettes = List.of();
    Optional<Stylesheet> stylesheet = Optional.empty();
    Optional<List<String>> pinned = Optional.empty();
    Map<PreferencePath, Object> arrangement = new LinkedHashMap<>();
    for (Map.Entry<String, Entry> part : root.entries().entrySet()) {
      Entry entry = part.getValue();
      switch (part.getKey()) {
        case HEAD -> {}
        case "preferences" -> {
          Table table = table(entry, "preferences");
          preferences = Optional.of(text(table, "preferences", "text"));
          countOthers(table, "text");
        }
        case "palette" -> palettes = palettes(entry);
        case "stylesheet" -> {
          Table table = table(entry, "stylesheet");
          String name = text(table, "stylesheet", "name");
          requireName(SettingsNames.isStylesheet(name), table);
          stylesheet = Optional.of(new Stylesheet(name, sheet(table, "stylesheet")));
          countOthers(table, "name", "text");
        }
        case "places" -> {
          Table table = table(entry, "places");
          Entry places = table.entries().get("pinned");
          if (places != null) {
            pinned = Optional.of(pinned(places));
          }
          countOthers(table, "pinned");
        }
        case "arrangement" -> arrange(table(entry, "arrangement"), List.of(), arrangement);
        default -> unknown++;
      }
    }
    return new SettingsFile(from, preferences, palettes, stylesheet, pinned, arrangement);
  }

  private static void format(Table head) throws Refusal {
    Entry format = head.entries().get("format");
    if (format == null) {
      throw new Refusal(Reason.NO_FORMAT, head.position(), Kind.SETTINGS_NO_FORMAT);
    }
    if (!(format.value() instanceof Scalar(_, Long number)) || number < 1) {
      throw new Refusal(Reason.NO_FORMAT, format.keyPosition(), Kind.SETTINGS_NO_FORMAT);
    }
    if (number > SettingsFile.FORMAT) {
      throw new Refusal(Reason.NEWER_FORMAT, format.keyPosition(), Kind.SETTINGS_NEWER);
    }
  }

  /** What makes no sense here is for information only, so that it is left out as if unknown. */
  private Head head(Table head) {
    Optional<String> orgami = information(head, "orgami");
    Optional<Instant> exported = information(head, "exported").flatMap(SettingsReader::instant);
    Optional<Platform> system =
        information(head, "system")
            .flatMap(word ->
                Stream.of(Platform.values())
                    .filter(platform -> platform.word().equals(word))
                    .findFirst());
    int understood =
        1
            + (orgami.isPresent() ? 1 : 0)
            + (exported.isPresent() ? 1 : 0)
            + (system.isPresent() ? 1 : 0);
    unknown += head.entries().size() - understood;
    return new Head(orgami, exported, system);
  }

  private static Optional<String> information(Table head, String key) {
    return Optional.ofNullable(head.entries().get(key)).flatMap(entry -> asText(entry.value()));
  }

  private static Optional<Instant> instant(String text) {
    try {
      return Optional.of(Instant.parse(text));
    } catch (DateTimeParseException e) {
      return Optional.empty();
    }
  }

  private List<Palette> palettes(Entry entry) throws Refusal {
    if (!(entry.value() instanceof Sequence(_, List<TomlNode> items))) {
      throw wrongType(entry.keyPosition(), "palette", Phrase.of(Kind.ARRAY));
    }
    if (items.size() > SettingsFile.MOST_PALETTES) {
      throw new Refusal(
          Reason.TOO_MANY_PALETTES,
          items.get(SettingsFile.MOST_PALETTES).position(),
          Kind.SETTINGS_PALETTES,
          SettingsFile.MOST_PALETTES);
    }
    List<Palette> palettes = new ArrayList<>();
    for (TomlNode item : items) {
      if (!(item instanceof Table table)) {
        throw wrongType(item.position(), "palette", Phrase.of(Kind.TABLE));
      }
      String name = text(table, "palette", "name");
      requireName(SettingsNames.isPalette(name), table);
      if (palettes.stream().anyMatch(other -> SettingsNames.alike(other.name(), name))) {
        throw new Refusal(
            Reason.PALETTE_TWICE,
            table.entries().get("name").keyPosition(),
            Kind.SETTINGS_PALETTE_TWICE);
      }
      palettes.add(new Palette(name, sheet(table, "palette")));
      countOthers(table, "name", "text");
    }
    return palettes;
  }

  private static List<String> pinned(Entry entry) throws Refusal {
    if (!(entry.value() instanceof Sequence(_, List<TomlNode> items))) {
      throw wrongType(entry.keyPosition(), "places.pinned", Phrase.of(Kind.ARRAY));
    }
    List<String> places = new ArrayList<>();
    for (TomlNode item : items) {
      places.add(
          asText(item)
              .orElseThrow(() ->
                  new Refusal(
                      Reason.PINNED_NOT_TEXT, item.position(), Kind.SETTINGS_PINNED_NOT_TEXT)));
    }
    return places;
  }

  /** Puts into {@code found} what a table of the arrangement has under paths that are known. */
  private void arrange(Table table, List<Object> above, Map<PreferencePath, Object> found)
      throws Refusal {
    for (Map.Entry<String, Entry> part : table.entries().entrySet()) {
      List<Object> steps = new ArrayList<>(above);
      steps.add(part.getKey());
      PreferencePath path = new PreferencePath(steps);
      TomlNode node = part.getValue().value();
      if (known.contains(path)) {
        Object value = node.plain();
        if (!SettingsFile.isValue(value)) {
          throw wrongType(
              part.getValue().keyPosition(), "arrangement." + path, Phrase.of(Kind.SETTINGS_VALUE));
        }
        found.put(path, value);
      } else if (known.stream().anyMatch(longer -> leadsTo(steps, longer))) {
        arrange(table(part.getValue(), "arrangement." + path), steps, found);
      } else {
        unknown++;
      }
    }
  }

  private static boolean leadsTo(List<Object> steps, PreferencePath path) {
    return path.steps().size() > steps.size()
        && path.steps().subList(0, steps.size()).equals(steps);
  }

  private static Table table(Entry entry, String name) throws Refusal {
    if (entry.value() instanceof Table table) {
      return table;
    }
    throw wrongType(entry.keyPosition(), name, Phrase.of(Kind.TABLE));
  }

  private static String text(Table table, String part, String key) throws Refusal {
    Entry entry = table.entries().get(key);
    return Optional.ofNullable(entry)
        .flatMap(found -> asText(found.value()))
        .orElseThrow(() ->
            wrongType(
                entry == null ? table.position() : entry.keyPosition(),
                part + "." + key,
                Phrase.of(Kind.TEXT)));
  }

  private static String sheet(Table table, String part) throws Refusal {
    String text = text(table, part, "text");
    if (SettingsFile.isTooLarge(text)) {
      throw new Refusal(
          Reason.SHEET_TOO_LARGE,
          table.entries().get("text").keyPosition(),
          Kind.SETTINGS_SHEET_TOO_LARGE,
          SettingsFile.LARGEST_SHEET / MEBIBYTE);
    }
    return text;
  }

  private static void requireName(boolean taken, Table table) throws Refusal {
    if (!taken) {
      throw new Refusal(
          Reason.WRONG_NAME, table.entries().get("name").keyPosition(), Kind.SETTINGS_WRONG_NAME);
    }
  }

  private static Refusal wrongType(SourcePosition position, String name, Phrase expected) {
    return new Refusal(Reason.WRONG_TYPE, position, Kind.SETTINGS_WRONG_TYPE, name, expected);
  }

  private static Optional<String> asText(TomlNode node) {
    return node instanceof Scalar(_, String text) ? Optional.of(text) : Optional.empty();
  }

  private void countOthers(Table table, String... keys) {
    unknown +=
        (int) table.entries().keySet().stream().filter(key -> !List.of(keys).contains(key)).count();
  }
}
