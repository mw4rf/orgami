package orgami.engine.report;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.ReportPreferences;
import orgami.engine.preferences.ReportPreferences.Separator;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.GroupKey;
import orgami.engine.query.Grouping;

/** The text and the CSV of a report. */
class ReportExportTest {
  private static final ReportLabels LABELS =
      new ReportLabels("Group", "Time", "Minutes", "Entries", "Invalid", "Total", "No value");

  private static final EntryInfo ENTRY =
      FileOutline.of(Files.file("a.org", "", "* +[[https://example.org][plan]] [1/2]\n"))
          .entries()
          .getFirst();

  // --- Whole reports -------------------------------------------------------------

  private static Report reading(Grouping grouping, String property, Type type) {
    FileOutline file =
        FileOutline.of(
            Files.file(
                "reading.org",
                Files.resource("/synthetic/reading-log.toml"),
                Files.resource("/synthetic/reading-log.org")));
    return Report.of(List.of(file), entry -> true, grouping, property, type);
  }

  @Test
  void durationsAreShownAndCountedInMinutes() {
    Report report =
        new Report(
            List.of(
                line(new GroupKey.Named("essays"), duration(75 * 60, 2, 0)),
                line(new GroupKey.Named("novels"), duration(100 * 3600 + 75, 14, 1)),
                line(new GroupKey.Missing(), duration(0, 1, 0))),
            duration(100 * 3600 + 76 * 60 + 15, 17, 1));

    assertEquals(
        """
        Group          Time  Entries  Invalid
        essays         1:15        2        0
        novels    100:01:15       14        1
        No value       0:00        1        0
        Total     101:16:15       17        1
        """,
        ReportText.of(report, LABELS, DurationStyle.HOURS));
    assertEquals(
        """
        Group,Time,Minutes,Entries,Invalid
        essays,1:15,75,2,0
        novels,100:01:15,6001.25,14,1
        No value,0:00,0,1,0
        Total,101:16:15,6076.25,17,1
        """
            .replace("\n", "\r\n"),
        ReportCsv.text(report, LABELS, Separator.COMMA, DurationStyle.HOURS));
  }

  @Test
  void numbersHaveNoMinutesAndNoSeparator() {
    Report report =
        new Report(
            List.of(line(new GroupKey.Named("a"), number("1234567.5", 3))),
            number("-1234567.50", 3));

    assertEquals(
        "Group,Time,Entries,Invalid\r\na,1234567.5,3,0\r\nTotal,-1234567.5,3,0\r\n",
        ReportCsv.text(report, LABELS, Separator.COMMA, DurationStyle.HOURS));
    assertEquals(
        """
        Group        Time  Entries  Invalid
        a       1234567.5        3        0
        Total  -1234567.5        3        0
        """,
        ReportText.of(report, LABELS, DurationStyle.HOURS));
  }

  @Test
  void aReportWithoutGroupingHasTheTotalOnly() {
    Report report = reading(Grouping.NONE, "Time", Type.DURATION);

    assertEquals(1, report.lines().size());
    List<List<String>> records =
        read(ReportCsv.text(report, LABELS, Separator.COMMA, DurationStyle.HOURS));
    assertEquals(2, records.size());
    assertEquals(List.of("Total", report.total().format()), records.getLast().subList(0, 2));
    assertEquals(2, ReportText.of(report, LABELS, DurationStyle.HOURS).lines().count());
  }

  @Test
  void aFileOfTheFixturesIsExported() {
    Report report = reading(Grouping.CATEGORY, "Time", Type.DURATION);

    List<List<String>> records =
        read(ReportCsv.text(report, LABELS, Separator.COMMA, DurationStyle.HOURS));

    assertEquals(List.of("Group", "Time", "Minutes", "Entries", "Invalid"), records.getFirst());
    assertEquals(report.lines().size() + 2, records.size());
    for (int i = 0; i < report.lines().size(); i++) {
      Report.Line line = report.lines().get(i);
      assertEquals(((GroupKey.Named) line.key()).name(), records.get(i + 1).get(0));
      assertEquals(line.total().format(), records.get(i + 1).get(1));
    }
    // 6:15 of what is read and 0:45 of the rest: ReportTest.
    assertEquals("420", records.getLast().get(2));
  }

  // --- Names of groups -------------------------------------------------------------

  @Test
  void theNamesDoNotDependOnTheLanguage() {
    assertEquals("2026-12-02", name(new GroupKey.Day(LocalDate.of(2026, 12, 2))));
    assertEquals("2026-12", name(new GroupKey.Month(YearMonth.of(2026, 12))));
    assertEquals("1:30", name(new GroupKey.Value(new TypedValue.Duration(5400))));
    assertEquals("a.org", name(new GroupKey.InFile(Path.of("/work/a.org").toAbsolutePath())));
    assertEquals("No value", name(new GroupKey.Missing()));
    assertEquals("'+plan", name(new GroupKey.Under(ENTRY)));
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '"',
      ignoreLeadingAndTrailingWhitespace = false,
      value = {"=1+1,'=1+1", "+x,'+x", "-x,'-x", "@x,'@x", "x=1,x=1", "'=1,'=1", " =1, =1"})
  void aNameIsNeverAFormula(String text, String expected) {
    assertEquals(expected, name(new GroupKey.Named(text)));
    assertEquals(expected, name(new GroupKey.Value(new TypedValue.Text(text))));
    assertEquals(expected, name(new GroupKey.Value(new TypedValue.Choice(text))));
    assertEquals(expected, name(new GroupKey.InFile(Path.of("/work", text).toAbsolutePath())));
  }

  @Test
  void aNumberKeepsItsSign() {
    assertEquals("-5", name(new GroupKey.Value(new TypedValue.Whole(-5))));
    assertEquals("-0.5", name(new GroupKey.Value(new TypedValue.Decimal(new BigDecimal("-.5")))));
    // The same characters in a property that is no number are a text.
    assertEquals("'-5", name(new GroupKey.Named("-5")));
  }

  /** The apostrophe is inside the quotes. */
  @Test
  void aFormulaWithQuotesIsHarmlessToo() {
    assertEquals(
        "\"'=HYPERLINK(\"\"x\"\",1)\"", rawName(new GroupKey.Named("=HYPERLINK(\"x\",1)")));
  }

  private static String name(GroupKey key) {
    return read(ReportCsv.text(oneGroup(key), LABELS, Separator.COMMA, DurationStyle.HOURS))
        .get(1)
        .getFirst();
  }

  private static String rawName(GroupKey key) {
    String text = ReportCsv.text(oneGroup(key), LABELS, Separator.COMMA, DurationStyle.HOURS);
    int start = text.indexOf("\r\n") + 2;
    return text.substring(start, text.indexOf(",7,3,0\r\n", start));
  }

  private static Report oneGroup(GroupKey key) {
    return new Report(List.of(line(key, number("7", 3))), number("7", 3));
  }

  // --- Escaping ----------------------------------------------------------------------

  @Test
  void onlySpecialCharactersAreQuoted() {
    assertEquals("\"a,b\"", rawName(new GroupKey.Named("a,b")));
    assertEquals("\"a\"\"b\"", rawName(new GroupKey.Named("a\"b")));
    assertEquals("\"\"\"\"", rawName(new GroupKey.Named("\"")));
    assertEquals("\"a\rb\"", rawName(new GroupKey.Named("a\rb")));
    assertEquals("\"a\nb\"", rawName(new GroupKey.Named("a\nb")));
    assertEquals("", rawName(new GroupKey.Named("")));
    assertEquals("   ", rawName(new GroupKey.Named("   ")));
    assertEquals("a;b\tc'd", rawName(new GroupKey.Named("a;b\tc'd")));
    assertEquals("été 日本 😀", rawName(new GroupKey.Named("été 日本 😀")));
  }

  @Test
  void theLabelsAreQuotedAndNeverPrefixed() {
    ReportLabels labels = new ReportLabels("a,b", "\"", "-m", "=e", "i", "+t", "@m");
    Report report =
        new Report(List.of(line(new GroupKey.Missing(), duration(0, 1, 0))), duration(0, 1, 0));

    assertEquals(
        "\"a,b\",\"\"\"\",-m,=e,i\r\n@m,0:00,0,1,0\r\n+t,0:00,0,1,0\r\n",
        ReportCsv.text(report, labels, Separator.COMMA, DurationStyle.HOURS));
  }

  @Test
  void theBytesAreUtf8WithoutMark() {
    Report report = oneGroup(new GroupKey.Named("é😀"));
    byte[] bytes = ReportCsv.bytes(report, LABELS, ReportPreferences.DEFAULTS, DurationStyle.HOURS);

    assertEquals('G', bytes[0]);
    assertArrayEquals(
        ReportCsv.text(report, LABELS, Separator.COMMA, DurationStyle.HOURS)
            .getBytes(StandardCharsets.UTF_8),
        bytes);
  }

  @Test
  void whatIsWrittenIsReadBack() {
    List<String> pieces =
        List.of(
            ",", "\"", "\"\"", "\r", "\n", "\r\n", " ", "a", "é", "e\u0301", "😀", "=", "-", ";",
            "'");
    for (long seed = 0; seed < 500; seed++) {
      Random random = new Random(seed);
      List<Report.Line> lines = new ArrayList<>();
      List<List<String>> expected = new ArrayList<>();
      expected.add(List.of("Group", "Time", "Minutes", "Entries", "Invalid"));
      for (int i = random.nextInt(5); i > 0; i--) {
        StringBuilder name = new StringBuilder();
        for (int j = random.nextInt(6); j > 0; j--) {
          name.append(pieces.get(random.nextInt(pieces.size())));
        }
        int minutes = random.nextInt(10_000);
        lines.add(line(new GroupKey.Named(name.toString()), duration(minutes * 60L, i, 0)));
        String shown = name.toString();
        expected.add(
            List.of(
                shown.startsWith("=") || shown.startsWith("-") ? "'" + shown : shown,
                minutes / 60 + ":" + (minutes % 60 < 10 ? "0" : "") + minutes % 60,
                Integer.toString(minutes),
                Integer.toString(i),
                "0"));
      }
      expected.add(List.of("Total", "0:01", "1", "9", "0"));

      String text =
          ReportCsv.text(
              new Report(lines, duration(60, 9, 0)), LABELS, Separator.COMMA, DurationStyle.HOURS);

      assertEquals(expected, read(text), "seed " + seed);
    }
  }

  /** Reads RFC 4180 strictly: what it does not allow is an error. */
  private static List<List<String>> read(String text) {
    List<List<String>> records = new ArrayList<>();
    List<String> fields = new ArrayList<>();
    int at = 0;
    while (at < text.length()) {
      StringBuilder field = new StringBuilder();
      if (text.charAt(at) == '"') {
        at++;
        while (text.charAt(at) != '"' || text.startsWith("\"\"", at)) {
          field.append(text.charAt(at));
          at += text.charAt(at) == '"' ? 2 : 1;
        }
        at++;
      } else {
        while (",\r\n\"".indexOf(text.charAt(at)) < 0) {
          field.append(text.charAt(at++));
        }
      }
      fields.add(field.toString());
      if (text.charAt(at) == ',') {
        at++;
      } else {
        assertTrue(text.startsWith("\r\n", at), "a field ends with a comma or CR LF");
        at += 2;
        records.add(fields);
        fields = new ArrayList<>();
      }
    }
    assertEquals(List.of(), fields, "the last record has its CR LF");
    return records;
  }

  // --- Alignment -----------------------------------------------------------------------

  /** A width is a number of code points, whatever a screen does with them. */
  @Test
  void theColumnsAreAlignedByCodePoints() {
    Report report =
        new Report(
            List.of(
                line(new GroupKey.Named("日本"), number("1", 1)),
                line(new GroupKey.Named("e\u0301e\u0301e\u0301e\u0301"), number("22", 1)),
                line(new GroupKey.Named("😀"), number("333", 1)),
                line(new GroupKey.Named(""), number("4", 1)),
                line(new GroupKey.Named("a\tb\r\nc\u2028d"), number("5", 1))),
            number("365", 5));

    String text = ReportText.of(report, LABELS, DurationStyle.HOURS);

    assertEquals(
        """
        Group     Time  Entries  Invalid
        日本           1        1        0
        e\u0301e\u0301e\u0301e\u0301    22        1        0
        😀          333        1        0
                     4        1        0
        a b  c d     5        1        0
        Total      365        5        0
        """,
        text);
    assertEquals(
        1, text.lines().map(line -> line.codePointCount(0, line.length())).distinct().count());
  }

  // --- Helpers ---------------------------------------------------------------------------

  private static Report.Line line(GroupKey key, Total total) {
    return new Report.Line(key, total);
  }

  private static Total duration(long seconds, int entries, int invalid) {
    return new Total(
        Type.DURATION,
        entries,
        entries - invalid,
        BigDecimal.valueOf(seconds),
        List.of(ENTRY).subList(0, invalid));
  }

  private static Total number(String sum, int entries) {
    return new Total(Type.DECIMAL, entries, entries, new BigDecimal(sum), List.of());
  }

  // --- What the preferences choose -----------------------------------------------

  private static final Report TIMES =
      new Report(
          List.of(line(new GroupKey.Named("a;b,c\td"), duration(26 * 3600 + 5 * 60, 1, 0))),
          duration(26 * 3600 + 5 * 60, 1, 0));

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "comma | Group,Time | `\"a;b,c\td\",26:05,1565,1,0`",
        "semicolon | Group;Time | `\"a;b,c\td\";26:05;1565;1;0`",
        "tab | `Group\tTime` | `\"a;b,c\td\"\t26:05\t1565\t1\t0`",
      })
  void theSeparatorIsThatOfThePreferences(String word, String header, String record) {
    ReportPreferences wanted =
        Files.preferences("report.csv_separator = \"" + word + "\"\n").report();

    String text = ReportCsv.text(TIMES, LABELS, wanted.csvSeparator(), DurationStyle.HOURS);

    assertTrue(text.startsWith(header), text);
    assertEquals(record, text.lines().toList().get(1));
  }

  /** Only the separator that is in use asks for quotes. */
  @Test
  void anotherSeparatorNeedsNoQuotes() {
    Report report =
        new Report(
            List.of(line(new GroupKey.Named("a,b"), duration(60, 1, 0))), duration(60, 1, 0));

    assertTrue(
        ReportCsv.text(report, LABELS, Separator.SEMICOLON, DurationStyle.HOURS)
            .contains("\r\na,b;0:01;"));
  }

  @Test
  void theByteOrderMarkIsWrittenOnlyIfItIsWanted() {
    byte[] plain = ReportCsv.bytes(TIMES, LABELS, ReportPreferences.DEFAULTS, DurationStyle.HOURS);
    byte[] marked =
        ReportCsv.bytes(
            TIMES,
            LABELS,
            Files.preferences("report.csv_byte_order_mark = true\n").report(),
            DurationStyle.HOURS);

    assertEquals('G', plain[0]);
    assertArrayEquals(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, Arrays.copyOf(marked, 3));
    assertArrayEquals(plain, Arrays.copyOfRange(marked, 3, marked.length));
  }

  @ParameterizedTest
  @CsvSource({"h:mm, 26:05", "d h:mm, 1d 2:05", "decimal, 26.08h"})
  void aTotalHasTheFormOfThePreferences(String word, String expected) {
    DurationStyle style =
        DurationStyle.of(Files.preferences("format.duration_display = \"" + word + "\"\n"));

    assertTrue(
        ReportText.of(TIMES, LABELS, style).lines().anyMatch(line -> line.contains(expected)));
    // The minutes are for a program: they never change.
    assertTrue(
        ReportCsv.text(TIMES, LABELS, Separator.COMMA, style)
            .endsWith("Total," + expected + ",1565,1,0\r\n"));
  }
}
