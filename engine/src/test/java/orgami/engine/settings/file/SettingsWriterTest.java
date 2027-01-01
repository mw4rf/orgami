package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.SettingsFile.Palette;

class SettingsWriterTest {
  private static final Pattern EXAMPLE = Pattern.compile("(?ms)^## 20\\. .*?^```toml\\n(.*?)^```$");

  @Test
  void theDocumentedExampleIsWhatIsWritten() {
    Matcher example = EXAMPLE.matcher(Samples.repositoryFile("plan/CONFIG.md"));
    assertTrue(example.find());
    // The remarks beside the values are for the reader of the plan.
    String expected = example.group(1).replaceAll("(?m) {2,}# .*$", "");

    assertEquals(expected, SettingsWriter.write(Samples.documented()));
    Samples.assertReadBack(Samples.documented(), "the example");
  }

  @Test
  void theSamplePreferencesAreWrittenAsTheyAre() {
    String preferences = Samples.repositoryFile("plan/examples/preferences.toml");
    SettingsFile file =
        new SettingsFile(
            Samples.HEAD,
            Optional.of(preferences),
            List.of(),
            Optional.empty(),
            Optional.empty(),
            Map.of());

    assertEquals(
        """
        # orgami settings file. Write it with File > Export Settings, read it with File > Import Settings.

        [orgami_settings]
        format = 1
        orgami = "1.1.0"
        exported = "2027-01-01T10:15:00Z"
        system = "macos"

        [preferences]
        text = '''
        """
            + preferences
            + "'''\n",
        SettingsWriter.write(file));
    Samples.assertReadBack(file, "the sample preferences");
  }

  static List<Arguments> texts() {
    return List.of(
        Arguments.of("empty", "", true),
        Arguments.of("ordinary", "a = 1\nb = 2\n", true),
        Arguments.of("no final line break", "a = 1\nb = 2", true),
        Arguments.of("blank lines at the start", "\n\n\na = 1\n", true),
        Arguments.of("line breaks alone", "\n\n", true),
        Arguments.of("tabs", "\ta\t=\t1\t\n", true),
        Arguments.of("blanks at the ends of lines", "a  \n  \n ", true),
        Arguments.of("two quotes inside", "a = ''\n", true),
        Arguments.of("quotes at the start", "''a", true),
        Arguments.of("a quote at the end", "a = 'b'", true),
        Arguments.of("two quotes at the end", "a = ''", true),
        Arguments.of("what looks like an escape", "a\\u0041\\\n  \\n\"\"\"", true),
        Arguments.of("a byte order mark at the start", "\ufeffa = 1\n", true),
        Arguments.of("a byte order mark inside", "a\ufeffb", true),
        Arguments.of("outside the BMP", "\ud83d\ude00 \udbff\udfff\n", true),
        Arguments.of("other line separators", "a\u2028b\u2029c", true),
        Arguments.of("three quotes inside", "a = '''\nb\n'''\n", false),
        Arguments.of("five quotes at the end", "a'''''", false),
        Arguments.of("CR LF", "a = 1\r\nb = 2\r\n", false),
        Arguments.of("CR LF at the start", "\r\na", false),
        Arguments.of("CR LF and LF", "a\r\nb\nc", false),
        Arguments.of("lone CR", "a\rb", false),
        Arguments.of("lone CR at the end", "a\n\r", false),
        Arguments.of(
            "control characters", "\0\1\7\b\f\u001b\u001f\u007f\u0080\u0085\u009f", false));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("texts")
  void aTextIsReadBackExactly(String name, String text, boolean literal) {
    Samples.assertReadBack(Samples.everywhere(text), name);
    String written =
        SettingsWriter.write(
            new SettingsFile(
                Samples.HEAD,
                Optional.of(text),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Map.of()));
    assertEquals(literal, written.contains("text = '''\n" + text + "'''\n"));
  }

  static List<Arguments> lines() {
    return List.of(
        Arguments.of("CR LF", "[ui]\r\ntheme = \"dark\"\r\n", "[ui]\\r\ntheme = \"dark\"\\r\n"),
        Arguments.of("CR LF alone", "\r\n", "\\r\n"),
        Arguments.of("line breaks at the start", "\n\r\na\n", "\n\\r\na\n"),
        Arguments.of("blanks around line breaks", " \t\r\n \t\n", " \t\\r\n \t\n"),
        Arguments.of("a backslash at the end of a line", "a\\\n  b\\\r\n", "a\\\\\n  b\\\\\\r\n"),
        Arguments.of("two at the end of a line", "a\\\\\n b\r\n", "a\\\\\\\\\n b\\r\n"),
        Arguments.of("a backslash at the end of the text", "a\r\nb\\", "a\\r\nb\\\\"),
        Arguments.of("what looks like an escape", "C:\\new\\u0041\r\n", "C:\\\\new\\\\u0041\\r\n"),
        Arguments.of(
            "three quotes inside", "a = \"\"\"\r\nb\"\"\"\r\n", "a = \"\"\\\"\\r\nb\"\"\\\"\\r\n"),
        Arguments.of("seven quotes", "\"\"\"\"\"\"\"\r\n", "\"\"\\\"\"\"\\\"\"\\r\n"),
        Arguments.of("a quote at the end", "a\r\n\"", "a\\r\n\\\""),
        Arguments.of("two quotes at the end", "a\r\n\"\"", "a\\r\n\"\\\""),
        Arguments.of("three quotes at the end", "a\r\n\"\"\"", "a\\r\n\"\"\\\""),
        Arguments.of("four quotes at the end", "a\r\n\"\"\"\"", "a\\r\n\"\"\\\"\\\""),
        Arguments.of("three single quotes inside", "a = '''\nb\n'''\n", "a = '''\nb\n'''\n"),
        Arguments.of(
            "control characters",
            "\0\u001b\u007f\n\u0085\u009f\n",
            "\\u0000\\u001b\\u007f\n\\u0085\\u009f\n"),
        Arguments.of("a lone CR", "a\rb\n\r", "a\\rb\n\\r"));
  }

  /** So that it can be mended by hand, whatever keeps it from being written as it is. */
  @ParameterizedTest(name = "{0}")
  @MethodSource("lines")
  void aTextOfSeveralLinesStaysOnSeveralLines(String name, String text, String between) {
    SettingsFile file = Samples.everywhere(text);

    Samples.assertReadBack(file, name);
    assertTrue(
        SettingsWriter.write(file)
            .contains("[preferences]\ntext = \"\"\"\n" + between + "\"\"\"\n"),
        name);
  }

  @Test
  void theSamplePreferencesWithLineEndsOfWindowsKeepTheirLines() {
    String preferences = Samples.repositoryFile("plan/examples/preferences.toml");
    SettingsFile file = Samples.everywhere(preferences.replace("\n", "\r\n"));
    String written = SettingsWriter.write(file);

    Samples.assertReadBack(file, "the sample preferences");
    assertTrue(
        written.lines().filter(line -> line.endsWith("\\r")).count()
            >= 4 * preferences.lines().count());
  }

  @Test
  void twentyThousandTextsAreReadBackExactly() {
    long seed = 17_01;
    Random random = new Random(seed);
    for (int i = 0; i < 20_000; i++) {
      Samples.assertReadBack(
          Samples.everywhere(Samples.text(random)), "seed " + seed + ", text " + i);
    }
  }

  @Test
  void everyCharacterOfTheBasicPlaneIsReadBack() {
    StringBuilder all = new StringBuilder();
    for (char c = 0; c < Character.MAX_VALUE; c++) {
      if (!Character.isSurrogate(c)) {
        all.append(c);
      }
    }
    Samples.assertReadBack(Samples.everywhere(all.toString()), "all at once");
    Samples.assertReadBack(
        Samples.everywhere(all.toString().replaceAll("[\\p{Cntrl}]", "")), "as a literal");
  }

  @Test
  void everyKindOfValueOfTheArrangementIsReadBack() {
    Map<PreferencePath, Object> values =
        Map.ofEntries(
            Map.entry(PreferencePath.of("whole"), Long.MIN_VALUE),
            Map.entry(PreferencePath.of("t", "small"), Double.MIN_VALUE),
            Map.entry(PreferencePath.of("t", "large"), -Double.MAX_VALUE),
            Map.entry(PreferencePath.of("t", "zero"), -0.0),
            Map.entry(PreferencePath.of("t", "nan"), Double.NaN),
            Map.entry(PreferencePath.of("t", "inf"), Double.POSITIVE_INFINITY),
            Map.entry(PreferencePath.of("t", "minus"), Double.NEGATIVE_INFINITY),
            Map.entry(PreferencePath.of("t", "no"), false),
            Map.entry(PreferencePath.of("t", "none"), List.of()),
            Map.entry(PreferencePath.of("t", "u", "v", "deep"), 1L),
            Map.entry(PreferencePath.of("", "a.b", "\"\\\n\u00e9"), "odd keys"));
    Samples.assertReadBack(
        new SettingsFile(
            Samples.HEAD,
            Optional.empty(),
            List.of(),
            Optional.empty(),
            Optional.of(List.of()),
            values),
        "values");
  }

  @Test
  void aFileWithoutPartsIsItsHead() {
    Samples.assertReadBack(Samples.EMPTY, "no part");
  }

  @Test
  void thePalettesAreInTheOrderOfTheirNames() {
    SettingsFile file =
        new SettingsFile(
            Samples.HEAD,
            Optional.empty(),
            List.of(new Palette("b", ""), new Palette("a", "")),
            Optional.empty(),
            Optional.empty(),
            Map.of());

    assertEquals(List.of("a", "b"), file.palettes().stream().map(Palette::name).toList());
  }
}
