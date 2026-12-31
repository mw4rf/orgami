package orgami.engine.properties;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.DurationPreferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.settings.Settings;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.OrgTimestamp;

/**
 * What a property of an entry may hold.
 *
 * <p>The type is that of the preferences. Without one, a property for which the file lists values,
 * {@code NAME_ALL}, is an enumeration; {@code Effort} is a duration and {@code LAST_REPEAT} a date,
 * as in Org; any other is text.
 *
 * @param values the values to choose from: those of {@code NAME_ALL} for the entry, else those of
 *     the preferences. They are suggestions unless the type is {@link Type#ENUM}.
 * @param open whether an enumeration accepts other values, which {@code :ETC} says in {@code
 *     NAME_ALL}
 * @param durations how long the units of a duration are
 */
public record PropertyDefinition(
    Type type, List<String> values, boolean open, DurationPreferences durations) {
  private static final String VALUES_SUFFIX = "_ALL";
  private static final String OPEN_MARK = ":ETC";
  private static final Map<String, Type> TYPES_OF_ORG =
      Map.of("EFFORT", Type.DURATION, "LAST_REPEAT", Type.DATE);

  /** A longer text is no number, date or identifier, and patterns need not look at it. */
  private static final int LONGEST_VALUE = 200;

  private static final Pattern WHOLE = Pattern.compile("[+-]?\\d{1,18}");
  private static final Pattern DECIMAL = Pattern.compile("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)");
  private static final Pattern URL = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*:\\S+");
  private static final Pattern UUID_FORM =
      Pattern.compile("[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}");

  public PropertyDefinition {
    values = List.copyOf(values);
  }

  /** The same with the units of Org. */
  public PropertyDefinition(Type type, List<String> values, boolean open) {
    this(type, values, open, DurationPreferences.DEFAULTS);
  }

  /** Returns what a property of a type may hold, whatever the entry. */
  public static PropertyDefinition of(Type type, DurationPreferences durations) {
    return new PropertyDefinition(type, List.of(), true, durations);
  }

  /** Returns the definition of a property for an entry; letter case does not matter in the name. */
  public static PropertyDefinition of(EntryInfo entry, String name) {
    return of(
        entry.file().settings(),
        name,
        entry.inheritedProperty(name + VALUES_SUFFIX).map(PropertyValue::text));
  }

  /** Returns the definition of a property for a file as a whole. */
  public static PropertyDefinition of(FileOutline file, String name) {
    return of(file.file().settings(), name, file.inheritedProperty(name + VALUES_SUFFIX));
  }

  private static PropertyDefinition of(Settings settings, String name, Optional<String> list) {
    Optional<TypedProperty> declared = settings.property(name);
    List<String> listed = list.map(PropertyDefinition::readList).orElse(List.of());
    boolean open = listed.contains(OPEN_MARK);
    List<String> values = listed.stream().filter(value -> !value.equals(OPEN_MARK)).toList();
    Type type =
        declared
            .map(TypedProperty::type)
            .orElseGet(() ->
                TYPES_OF_ORG.getOrDefault(
                    Settings.propertyKey(name), values.isEmpty() ? Type.TEXT : Type.ENUM));
    return new PropertyDefinition(
        type,
        values.isEmpty() ? declared.map(TypedProperty::values).orElse(List.of()) : values,
        open,
        settings.durations());
  }

  /**
   * Returns the type of a property as far as the preferences and Org give it one. A list {@code
   * NAME_ALL} in a file can still make an enumeration of a property that is a text here.
   */
  public static Type declaredType(List<TypedProperty> properties, String name) {
    return properties.stream()
        .filter(property -> property.key().equalsIgnoreCase(name))
        .findFirst()
        .map(TypedProperty::type)
        .orElseGet(() -> TYPES_OF_ORG.getOrDefault(Settings.propertyKey(name), Type.TEXT));
  }

  /** Returns whether the preferences declare a property or Org itself gives it a type. */
  public static boolean isTyped(List<TypedProperty> properties, String name) {
    return TYPES_OF_ORG.containsKey(Settings.propertyKey(name))
        || properties.stream().anyMatch(property -> property.key().equalsIgnoreCase(name));
  }

  /**
   * Returns the value of a text, or nothing if it does not match the type: it is then shown as text
   * and never rewritten (plan/CONFIG.md §6).
   */
  public Optional<TypedValue> parse(String text) {
    if (type == Type.TEXT) {
      return Optional.of(new TypedValue.Text(text));
    }
    if (type == Type.ENUM) {
      return open || values.contains(text)
          ? Optional.of(new TypedValue.Choice(text))
          : Optional.empty();
    }
    if (type == Type.URL) {
      return URL.matcher(text).matches() ? Optional.of(new TypedValue.Url(text)) : Optional.empty();
    }
    if (text.length() > LONGEST_VALUE) {
      return Optional.empty();
    }
    return switch (type) {
      case INTEGER ->
          WHOLE.matcher(text).matches()
              ? Optional.of(new TypedValue.Whole(Long.parseLong(text)))
              : Optional.empty();
      case DECIMAL ->
          DECIMAL.matcher(text).matches()
              ? Optional.of(new TypedValue.Decimal(new BigDecimal(text)))
              : Optional.empty();
      case DURATION -> Durations.seconds(text, durations).map(TypedValue.Duration::new);
      case DATE -> date(text).map(TypedValue.Date::new);
      case UUID ->
          UUID_FORM.matcher(text).matches()
              ? Optional.of(new TypedValue.Identifier(UUID.fromString(text)))
              : Optional.empty();
      case TEXT, ENUM, URL -> throw new IllegalStateException("read above");
    };
  }

  /**
   * Returns whether a text is a duration that would be another one with the units of Org. Written
   * in hours it would no longer say what the user means, so it is kept as it is typed.
   */
  public boolean dependsOnUnits(String text) {
    return type == Type.DURATION
        && !durations.equals(DurationPreferences.DEFAULTS)
        && !parse(text).equals(of(type, DurationPreferences.DEFAULTS).parse(text));
  }

  /**
   * Returns the text that gives a property a new value: {@code original} itself if it already means
   * that value, else the usual spelling. A date that was written as a timestamp stays one, with its
   * time and its brackets but without a day name, which depends on the language.
   */
  public String formatOver(String original, TypedValue value) {
    if (parse(original).equals(Optional.of(value))) {
      return original;
    }
    return value instanceof TypedValue.Date(LocalDate date)
        ? stamp(original).map(stamp -> withDate(stamp, date).format()).orElse(value.format())
        : value.format();
  }

  private static DateStamp withDate(DateStamp stamp, LocalDate date) {
    return new DateStamp(
        stamp.active(),
        OrgDate.of(date),
        Optional.empty(),
        stamp.start(),
        stamp.end(),
        stamp.repeater(),
        stamp.delay(),
        stamp.rest());
  }

  /** A date is written alone, {@code 2026-12-02}, or as one timestamp of a single date. */
  private static Optional<LocalDate> date(String text) {
    return stamp(text)
        .or(() -> text.length() == 10 ? stamp("[" + text + "]") : Optional.empty())
        .flatMap(stamp -> stamp.date().toLocalDate());
  }

  private static Optional<DateStamp> stamp(String text) {
    return OrgTimestamp.parse(text).filter(DateStamp.class::isInstance).map(DateStamp.class::cast);
  }

  /**
   * Reads the value of a property {@code NAME_ALL}: words, or texts between quotes, in which a
   * backslash protects a character. Org reads it as Lisp, and then writes a number such as {@code
   * 1.50} in another way; here a value is what is written.
   */
  static List<String> readList(String text) {
    List<String> values = new ArrayList<>();
    StringBuilder value = new StringBuilder();
    boolean started = false;
    boolean quoted = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\\' && i + 1 < text.length()) {
        value.append(text.charAt(++i));
        started = true;
      } else if (c == '"') {
        // Quotes separate values, also without a space.
        if (started) {
          values.add(value.toString());
          value.setLength(0);
        }
        started = !quoted;
        quoted = !quoted;
      } else if (!quoted && (c == ' ' || c == '\t')) {
        if (started) {
          values.add(value.toString());
          value.setLength(0);
          started = false;
        }
      } else {
        value.append(c);
        started = true;
      }
    }
    if (started) {
      values.add(value.toString());
    }
    return values;
  }

  /** Describes the type only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PropertyDefinition[type=" + type + ", values=" + values.size() + "]";
  }
}
