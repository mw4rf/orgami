package orgami.app.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.UnaryOperator;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.InterfacePreferences;

/**
 * Every text that the interface shows, in one language (DEC-021). Only the way in which dates are
 * said may change, with the preferences.
 *
 * <p>Nothing here depends on the default locale, nor on the locale data of the JDK, which the
 * runtime image does not have for French: names of days, patterns of dates and the characters of
 * numbers are entries of the bundles like the others.
 */
public final class Messages {
  /** The languages of the interface. The first form of a plural covers 0 in French only. */
  public enum Language {
    ENGLISH("en"),
    FRENCH("fr");

    private final String code;

    Language(String code) {
      this.code = code;
    }

    /** Returns the language that a preference asks for, English if there is no bundle for it. */
    public static Language of(InterfacePreferences.Language preference, Locale system) {
      return switch (preference) {
        case ENGLISH -> ENGLISH;
        case FRENCH -> FRENCH;
        case SYSTEM -> system.getLanguage().equals(FRENCH.code) ? FRENCH : ENGLISH;
      };
    }

    String path() {
      return "/orgami/app/i18n/messages_" + code + ".properties";
    }
  }

  private final Language language;
  private final UnaryOperator<String> patterns;

  /** Set on the JavaFX Application Thread, and read by what makes texts in the background too. */
  private volatile DatePreferences dates = DatePreferences.DEFAULTS;

  private final ReadOnlyObjectWrapper<DatePreferences> datesProperty =
      new ReadOnlyObjectWrapper<>(this, "dates", dates);

  /**
   * Makes messages from a look-up of their own, for tests that must recognise every text.
   *
   * @param patterns gives the text of a key, with {@code {0}}, {@code {1}}… for the arguments
   */
  public Messages(Language language, UnaryOperator<String> patterns) {
    this.language = language;
    this.patterns = patterns;
  }

  /** Reads the bundle of a language. */
  public static Messages load(Language language) {
    Properties texts = read(language);
    return new Messages(
        language,
        key -> {
          String text = texts.getProperty(key);
          if (text == null) {
            throw new IllegalArgumentException("no message " + key);
          }
          return text;
        });
  }

  /** Returns the keys of a bundle. */
  static Set<String> keys(Language language) {
    return Set.copyOf(read(language).stringPropertyNames());
  }

  private static Properties read(Language language) {
    try (InputStream stream = Messages.class.getResourceAsStream(language.path())) {
      if (stream == null) {
        throw new IllegalStateException("Missing messages " + language.path());
      }
      Properties texts = new Properties();
      texts.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
      return texts;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public Language language() {
    return language;
  }

  /** How dates are said and read. May be called on any thread. */
  public DatePreferences dates() {
    return dates;
  }

  /** The same, for what stays in sight. Used on the JavaFX Application Thread only. */
  public ReadOnlyObjectProperty<DatePreferences> datesProperty() {
    return datesProperty.getReadOnlyProperty();
  }

  /** Changes how dates are said and read, on the JavaFX Application Thread. */
  public void setDates(DatePreferences value) {
    dates = value;
    datesProperty.set(value);
  }

  /** Returns a text with its arguments put in. */
  public String text(String key, Object... arguments) {
    String pattern = patterns.apply(key);
    if (arguments.length == 0) {
      return pattern;
    }
    StringBuilder text = new StringBuilder(pattern.length() + 16);
    int at = 0;
    while (at < pattern.length()) {
      int close = pattern.charAt(at) == '{' ? pattern.indexOf('}', at) : -1;
      if (close < 0) {
        text.append(pattern.charAt(at++));
      } else {
        text.append(arguments[Integer.parseInt(pattern, at + 1, close, 10)]);
        at = close + 1;
      }
    }
    return text.toString();
  }

  /** Returns the text of a key that comes from elsewhere and that the bundle may not have. */
  public Optional<String> find(String key) {
    try {
      return Optional.of(patterns.apply(key));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /**
   * Returns the text for a number of things: that of {@code key.one} or {@code key.other}, where
   * {@code {0}} is the number.
   */
  public String count(String key, long number) {
    boolean one = number == 1 || (language == Language.FRENCH && number == 0);
    return text(key + (one ? ".one" : ".other"), whole(number));
  }

  /** Returns a whole number as the language writes it. */
  public String whole(long number) {
    String digits = Long.toString(Math.abs(number));
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < digits.length(); i++) {
      if (i > 0 && (digits.length() - i) % 3 == 0) {
        text.append(text("number.group"));
      }
      text.append(digits.charAt(i));
    }
    return number < 0 ? "-" + text : text.toString();
  }

  /** Returns a number written with a point as the language writes it. */
  public String decimal(String plain) {
    return plain.replace(".", text("number.decimal"));
  }
}
