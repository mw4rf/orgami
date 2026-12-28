package orgami.checks.samples;

import java.nio.charset.Charset;
import java.text.BreakIterator;
import java.text.Collator;
import java.text.DateFormat;
import java.text.DateFormatSymbols;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DecimalStyle;
import java.time.format.FormatStyle;
import java.util.Calendar;
import java.util.Currency;
import java.util.Date;
import java.util.Formatter;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Scanner;
import java.util.TimeZone;
import java.util.function.UnaryOperator;

/**
 * One use of the default locale per nested class, against A5. Never executed: the tests read the
 * class files.
 */
final class DefaultLocaleSamples {
  private DefaultLocaleSamples() {}

  static final class LowerCase {
    static String get(String text) {
      return text.toLowerCase();
    }
  }

  static final class UpperCase {
    static String get(String text) {
      return text.toUpperCase();
    }
  }

  static final class LowerCaseAsMethodReference {
    static final UnaryOperator<String> FOLD = String::toLowerCase;
  }

  static final class StringFormat {
    static String get(int number) {
      return String.format("%d", number);
    }
  }

  static final class StringFormatted {
    static String get(int number) {
      return "%d".formatted(number);
    }
  }

  static final class NewFormatter {
    static Formatter get() {
      return new Formatter();
    }
  }

  static final class NewFormatterOnBuilder {
    static Formatter get(StringBuilder out) {
      return new Formatter(out);
    }
  }

  static final class DatePattern {
    static DateTimeFormatter get() {
      return DateTimeFormatter.ofPattern("EEE");
    }
  }

  static final class LocalizedDate {
    static DateTimeFormatter get() {
      return DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT);
    }
  }

  static final class BuiltDateFormatter {
    static DateTimeFormatter get(DateTimeFormatterBuilder builder) {
      return builder.toFormatter();
    }
  }

  static final class DefaultDecimalStyle {
    static DecimalStyle get() {
      return DecimalStyle.ofDefaultLocale();
    }
  }

  static final class AnyNumberFormat {
    static NumberFormat get() {
      return NumberFormat.getInstance();
    }
  }

  static final class NumberFormatThroughSubclass {
    static NumberFormat get() {
      return DecimalFormat.getInstance();
    }
  }

  static final class DefaultCollator {
    static Collator get() {
      return Collator.getInstance();
    }
  }

  static final class NumberInstance {
    static NumberFormat get() {
      return NumberFormat.getNumberInstance();
    }
  }

  static final class IntegerInstance {
    static NumberFormat get() {
      return NumberFormat.getIntegerInstance();
    }
  }

  static final class CurrencyInstance {
    static NumberFormat get() {
      return NumberFormat.getCurrencyInstance();
    }
  }

  static final class PercentInstance {
    static NumberFormat get() {
      return NumberFormat.getPercentInstance();
    }
  }

  static final class CompactNumberInstance {
    static NumberFormat get() {
      return NumberFormat.getCompactNumberInstance();
    }
  }

  static final class DateInstance {
    static DateFormat get() {
      return DateFormat.getDateInstance();
    }
  }

  static final class DateInstanceOfStyle {
    static DateFormat get() {
      return DateFormat.getDateInstance(DateFormat.SHORT);
    }
  }

  static final class TimeInstance {
    static DateFormat get() {
      return DateFormat.getTimeInstance();
    }
  }

  static final class TimeInstanceOfStyle {
    static DateFormat get() {
      return DateFormat.getTimeInstance(DateFormat.SHORT);
    }
  }

  static final class DateTimeInstance {
    static DateFormat get() {
      return DateFormat.getDateTimeInstance();
    }
  }

  static final class DateTimeInstanceOfStyle {
    static DateFormat get() {
      return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
    }
  }

  static final class CharacterInstance {
    static BreakIterator get() {
      return BreakIterator.getCharacterInstance();
    }
  }

  static final class WordInstance {
    static BreakIterator get() {
      return BreakIterator.getWordInstance();
    }
  }

  static final class LineInstance {
    static BreakIterator get() {
      return BreakIterator.getLineInstance();
    }
  }

  static final class SentenceInstance {
    static BreakIterator get() {
      return BreakIterator.getSentenceInstance();
    }
  }

  static final class NewDecimalFormat {
    static DecimalFormat get() {
      return new DecimalFormat();
    }
  }

  static final class NewDecimalFormatOfPattern {
    static DecimalFormat get() {
      return new DecimalFormat("0.0");
    }
  }

  static final class NewDecimalSymbols {
    static DecimalFormatSymbols get() {
      return new DecimalFormatSymbols();
    }
  }

  static final class NewSimpleDateFormat {
    static DateFormat get() {
      return new SimpleDateFormat();
    }
  }

  static final class NewSimpleDateFormatOfPattern {
    static DateFormat get() {
      return new SimpleDateFormat("EEE");
    }
  }

  static final class NewSimpleDateFormatOfSymbols {
    static DateFormat get(DateFormatSymbols symbols) {
      return new SimpleDateFormat("EEE", symbols);
    }
  }

  static final class NewDateSymbols {
    static DateFormatSymbols get() {
      return new DateFormatSymbols();
    }
  }

  static final class NewMessageFormat {
    static MessageFormat get() {
      return new MessageFormat("{0}");
    }
  }

  static final class FormatsMessage {
    static String get(int number) {
      return MessageFormat.format("{0}", number);
    }
  }

  static final class LocaleName {
    static String get(Locale locale) {
      return locale.getDisplayName();
    }
  }

  static final class LanguageName {
    static String get(Locale locale) {
      return locale.getDisplayLanguage();
    }
  }

  static final class CurrencySymbol {
    static String get(Currency currency) {
      return currency.getSymbol();
    }
  }

  static final class CurrencyName {
    static String get(Currency currency) {
      return currency.getDisplayName();
    }
  }

  static final class TimeZoneName {
    static String get(TimeZone zone) {
      return zone.getDisplayName();
    }
  }

  static final class TimeZoneNameOfStyle {
    static String get(TimeZone zone) {
      return zone.getDisplayName(false, TimeZone.SHORT);
    }
  }

  static final class DateToLocaleString {
    @SuppressWarnings("deprecation")
    static String get(Date date) {
      return date.toLocaleString();
    }
  }

  static final class CalendarOfDate {
    static GregorianCalendar get() {
      return new GregorianCalendar(2026, 0, 1);
    }
  }

  static final class CharsetName {
    static String get(Charset charset) {
      return charset.displayName();
    }
  }

  static final class ScansText {
    static Scanner get(String text) {
      return new Scanner(text);
    }
  }

  static final class BuildsCalendar {
    static Calendar get(Calendar.Builder builder) {
      return builder.build();
    }
  }

  static final class GetsBundle {
    static ResourceBundle get() {
      return ResourceBundle.getBundle("messages");
    }
  }

  static final class GetsBundleOfLocale {
    static ResourceBundle get() {
      return ResourceBundle.getBundle("messages", Locale.ROOT);
    }
  }
}
