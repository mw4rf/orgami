package orgami.checks.samples;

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
import java.util.Currency;
import java.util.Formatter;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.BiFunction;

/**
 * The neighbours of {@link DefaultLocaleSamples}, allowed everywhere: a locale is given, or none is
 * used. The {@code DateFormat} factories still read the default time zone, which A5 does not see.
 * Never executed: the tests read the class file.
 */
final class ExplicitLocaleSample {
  static final BiFunction<String, Locale, String> FOLD = String::toLowerCase;

  private ExplicitLocaleSample() {}

  static List<Object> withLocale(String text, StringBuilder out, Currency currency, TimeZone zone) {
    return List.of(
        text.toLowerCase(Locale.ROOT),
        text.toUpperCase(Locale.ROOT),
        String.format(Locale.ROOT, "%s", text),
        new Formatter(Locale.ROOT),
        new Formatter(out, Locale.ROOT).format("%s", text),
        DateTimeFormatter.ofPattern("EEE", Locale.ROOT),
        new DateTimeFormatterBuilder().appendPattern("EEE").toFormatter(Locale.ROOT),
        DecimalStyle.of(Locale.ROOT),
        NumberFormat.getInstance(Locale.ROOT),
        NumberFormat.getNumberInstance(Locale.ROOT),
        NumberFormat.getIntegerInstance(Locale.ROOT),
        NumberFormat.getCurrencyInstance(Locale.ROOT),
        NumberFormat.getPercentInstance(Locale.ROOT),
        NumberFormat.getCompactNumberInstance(Locale.ROOT, NumberFormat.Style.SHORT),
        DateFormat.getDateInstance(DateFormat.SHORT, Locale.ROOT),
        DateFormat.getTimeInstance(DateFormat.SHORT, Locale.ROOT),
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.ROOT),
        Collator.getInstance(Locale.ROOT),
        BreakIterator.getCharacterInstance(Locale.ROOT),
        BreakIterator.getWordInstance(Locale.ROOT),
        BreakIterator.getLineInstance(Locale.ROOT),
        BreakIterator.getSentenceInstance(Locale.ROOT),
        new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(Locale.ROOT)),
        new DecimalFormatSymbols(Locale.ROOT),
        new SimpleDateFormat("EEE", Locale.ROOT),
        new DateFormatSymbols(Locale.ROOT),
        new MessageFormat("{0}", Locale.ROOT).format(new Object[] {text}),
        Locale.ROOT.getDisplayName(Locale.ROOT),
        Locale.ROOT.getDisplayLanguage(Locale.ROOT),
        currency.getSymbol(Locale.ROOT),
        currency.getDisplayName(Locale.ROOT),
        zone.getDisplayName(Locale.ROOT),
        zone.getDisplayName(false, TimeZone.SHORT, Locale.ROOT));
  }

  static List<Object> withoutLocale(String text, char letter) {
    return List.of(
        text.equalsIgnoreCase("TODO"),
        text.compareToIgnoreCase("TODO"),
        text.regionMatches(true, 0, "TODO", 0, 4),
        String.CASE_INSENSITIVE_ORDER,
        Character.toLowerCase(letter),
        Character.toUpperCase(letter),
        Character.isLetter(letter),
        DateTimeFormatter.ISO_LOCAL_DATE);
  }
}
