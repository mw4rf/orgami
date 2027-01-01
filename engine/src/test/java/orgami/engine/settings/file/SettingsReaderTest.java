package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Palette;
import orgami.engine.settings.file.SettingsFile.Stylesheet;
import orgami.engine.settings.file.SettingsReader.Read;
import orgami.engine.settings.file.SettingsReader.Reason;
import orgami.engine.settings.file.SettingsReader.Refused;
import orgami.engine.settings.file.SettingsReader.Result;

class SettingsReaderTest {
  private static final String HEAD = "[orgami_settings]\nformat = 1\n";

  /** In no file that is written for the user, and in no word of orgami. */
  private static final String MARK = "zqxmark";

  private static final Set<PreferencePath> KNOWN =
      Set.of(
          PreferencePath.of("window", "width"),
          PreferencePath.of("sidebar", "shown"),
          PreferencePath.of("sidebar", "groups"));

  // --- Refusals ----------------------------------------------------------------

  private static void assertRefused(Reason reason, String phrase, String text) {
    Refused refused = Samples.refused(text, KNOWN);

    assertEquals(reason, refused.reason());
    assertEquals(phrase, refused.phrase().english());
  }

  @Test
  void tooLarge() {
    byte[] largest = Arrays.copyOf(Samples.bytes(HEAD + "#"), SettingsReader.LARGEST);
    Arrays.fill(largest, HEAD.length() + 1, largest.length, (byte) 'a');
    assertInstanceOf(Read.class, SettingsReader.read(largest, KNOWN));

    Refused refused =
        assertInstanceOf(
            Refused.class, SettingsReader.read(Arrays.copyOf(largest, largest.length + 1), KNOWN));
    assertEquals(Reason.TOO_LARGE, refused.reason());
    assertEquals("the file is larger than 8 MiB", refused.phrase().english());
  }

  @Test
  void notUtf8() {
    byte[] content = Samples.bytes(HEAD + "# ab");
    content[content.length - 1] = (byte) 0xe9;

    Refused refused = assertInstanceOf(Refused.class, SettingsReader.read(content, KNOWN));
    assertEquals(Reason.NOT_UTF_8, refused.reason());
    assertEquals("line 3, column 4: not valid UTF-8", refused.phrase().english());
  }

  @Test
  void notToml() {
    assertRefused(Reason.NOT_TOML, "line 3, column 5: not valid TOML", HEAD + "a = ?\n");
  }

  @Test
  void preferencesGivenByMistake() {
    String phrase = "this is a preferences file, not a settings file";

    assertRefused(
        Reason.PREFERENCES_FILE, phrase, Samples.repositoryFile("plan/examples/preferences.toml"));
    assertRefused(Reason.PREFERENCES_FILE, phrase, "[workspace]\nroots = 3\nother = 1\n");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "# nothing\n", "[other]\na = 1\n", "orgami_settings = 1\n", "a.workspace = 1"})
  void withoutTheMark(String text) {
    assertRefused(
        Reason.NO_HEAD, "this is not a settings file: it has no table [orgami_settings]", text);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "format = \"1\"", "format = 1.0", "format = 0", "format = -1"})
  void withoutFormat(String line) {
    Refused refused = Samples.refused("[orgami_settings]\n" + line + "\n", KNOWN);

    assertEquals(Reason.NO_FORMAT, refused.reason());
    assertEquals(
        "the format of the settings file is missing, or is not a whole number from 1 on",
        refused.what().english());
    assertEquals(line.isEmpty() ? 1 : 2, refused.place().orElseThrow().line());
  }

  /** Nothing else of it is judged: a later format may have other parts. */
  @Test
  void ofANewerOrgami() {
    assertRefused(
        Reason.NEWER_FORMAT,
        "line 2, column 1: the settings file was made by a newer orgami",
        "[orgami_settings]\nformat = 2\n[preferences]\ntext = 3\n");
  }

  @Test
  void aPartOfAnotherType() {
    assertWrongType("line 1, column 1: for preferences, expected a table", "preferences = 1");
    assertWrongType("line 1, column 1: for stylesheet, expected a table", "stylesheet = []");
    assertWrongType("line 1, column 1: for places, expected a table", "places = 1");
    assertWrongType("line 1, column 1: for arrangement, expected a table", "arrangement = 1");
    assertWrongType("line 1, column 1: for palette, expected an array", "palette = {}");
    assertWrongType("line 1, column 12: for palette, expected a table", "palette = [1]");
  }

  @Test
  void aValueOfAnotherType() {
    assertWrongType(
        "line 1, column 1: for preferences.text, expected a text", "preferences.text = 1");
    assertWrongType("for preferences.text, expected a text", "preferences = {}");
    assertWrongType(
        "for stylesheet.text, expected a text", "stylesheet = {name = \"a.css\", text = 1}");
    assertWrongType("for stylesheet.name, expected a text", "stylesheet = {text = \"\"}");
    assertWrongType("for palette.name, expected a text", "palette = [{text = \"\"}]");
    assertWrongType("for palette.text, expected a text", "palette = [{name = \"a\"}]");
    assertWrongType("for places.pinned, expected an array", "places.pinned = \"a\"");
    assertWrongType("for arrangement.window, expected a table", "arrangement.window = 1");
    String value = ", expected a text, a number, true, false or a list of texts";
    assertWrongType(
        "for arrangement.window.width" + value, "arrangement.window.width = 2027-01-01");
    assertWrongType("for arrangement.sidebar.groups" + value, "arrangement.sidebar.groups = [1]");
    assertWrongType("for arrangement.sidebar.shown" + value, "arrangement.sidebar.shown = {}");
  }

  private static void assertWrongType(String phrase, String line) {
    Refused refused = Samples.refused(line + "\n" + HEAD, KNOWN);

    assertEquals(Reason.WRONG_TYPE, refused.reason());
    assertTrue(refused.phrase().english().endsWith(phrase), refused.phrase().english());
    assertEquals(1, refused.place().orElseThrow().line());
  }

  @Test
  void tooManyPalettes() {
    StringBuilder text = new StringBuilder(HEAD);
    for (int i = 0; i < 100; i++) {
      text.append("[[palette]]\nname = \"p").append(i).append("\"\ntext = \"\"\n");
    }
    assertEquals(100, read(text.toString()).file().palettes().size());

    assertRefused(
        Reason.TOO_MANY_PALETTES,
        "line 303, column 1: the settings file has more than 100 palettes",
        text + "[[palette]]\nname = \"more\"\ntext = \"\"\n");
  }

  /** The size is that of the file, in bytes, and not the number of characters. */
  @Test
  void aSheetThatIsTooLarge() {
    String largest = "\u00e9".repeat(SettingsFile.LARGEST_SHEET / 2);
    for (String part : List.of("[[palette]]\nname = \"a\"\n", "[stylesheet]\nname = \"a.css\"\n")) {
      assertEquals(0, read(HEAD + part + "text = '" + largest + "'\n").unknown());
      assertRefused(
          Reason.SHEET_TOO_LARGE,
          "line 5, column 1: a palette or a stylesheet is larger than 1 MiB",
          HEAD + part + "text = '" + largest + "a'\n");
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        ".",
        "..",
        "../mine",
        "a/b",
        "a\\\\b",
        "C:mine",
        ".hidden",
        "a\\nb",
        "a\\u0000",
        "a\\u0085b",
        "con",
        "Lpt1.x",
        "a*",
        "a?",
        "end.",
        "end "
      })
  void aNameThatIsNoPlainFileName(String name) {
    String phrase =
        "line 4, column 1: the name of a palette or of a stylesheet is not a file name that every"
            + " system takes";

    assertRefused(
        Reason.WRONG_NAME, phrase, HEAD + "[[palette]]\nname = \"" + name + "\"\ntext = \"\"\n");
    for (String ending : List.of("", ".css")) {
      // What ends with a dot or a blank does not when more follows.
      if (!name.startsWith("end") || ending.isEmpty()) {
        assertRefused(
            Reason.WRONG_NAME,
            phrase,
            HEAD + "[stylesheet]\nname = \"" + name + ending + "\"\ntext = \"\"\n");
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"Mine", "MINE", "mine"})
  void thePaletteTwice(String name) {
    assertRefused(
        Reason.PALETTE_TWICE,
        "line 7, column 1: two palettes have the same name, whatever the letter case",
        HEAD
            + "[[palette]]\nname = \"mine\"\ntext = \"\"\n[[palette]]\nname = \""
            + name
            + "\"\ntext = \"\"\n");
  }

  @Test
  void aPinnedPlaceThatIsNoText() {
    assertRefused(
        Reason.PINNED_NOT_TEXT,
        "line 4, column 16: a pinned file is not a text",
        HEAD + "[places]\npinned = [\"a\", 1]\n");
  }

  // --- What is taken -------------------------------------------------------------

  private static Read read(String text) {
    return assertInstanceOf(Read.class, SettingsReader.read(Samples.bytes(text), KNOWN));
  }

  @Test
  void whatIsUnknownIsLeftOutAndCounted() {
    Read read =
        read(
            """
            one = 1
            [orgami_settings]
            format = 1
            two = 2
            [three]
            a = 1
            b = 2
            [preferences]
            text = ""
            four = 4
            [[palette]]
            name = "a"
            text = ""
            five = 5
            [stylesheet]
            name = "a.css"
            text = ""
            six = 6
            [places]
            pinned = []
            seven = 7
            [arrangement]
            eight = 8
            [arrangement.window]
            width = 2.5
            nine = 9
            [arrangement.ten]
            a = 1
            b = 2
            """);

    assertEquals(10, read.unknown());
    assertEquals(Map.of(PreferencePath.of("window", "width"), 2.5), read.file().arrangement());
    assertEquals(Optional.of(""), read.file().preferences());
    assertEquals(Optional.of(List.of()), read.file().pinned());
  }

  @Test
  void aHeadThatSaysNothingIsTaken() {
    assertEquals(
        new Head(Optional.empty(), Optional.empty(), Optional.empty()), read(HEAD).file().head());

    Read odd = read(HEAD + "orgami = 2\nexported = \"today\"\nsystem = \"plan9\"\n");
    assertEquals(read(HEAD).file(), odd.file());
    assertEquals(3, odd.unknown());
  }

  @Test
  void thePreferencesAreNotJudged() {
    assertEquals(
        Optional.of("no toml\n"),
        read(HEAD + "[preferences]\ntext = '''\nno toml\n'''\n").file().preferences());
  }

  /** As some editors of Windows save it. */
  @Test
  void aByteOrderMarkAndCrLfAreTaken() {
    String text = SettingsWriter.write(Samples.documented());

    assertEquals(
        new Read(Samples.documented(), 0),
        SettingsReader.read(Samples.bytes("\ufeff" + text.replace("\n", "\r\n")), KNOWN));
  }

  // --- Damage ----------------------------------------------------------------------

  private static List<byte[]> files(Random random) {
    List<byte[]> files = new ArrayList<>();
    files.add(Samples.written(Samples.documented()));
    for (int i = 0; i < 20; i++) {
      files.add(Samples.written(Samples.everywhere(Samples.text(random))));
    }
    return files;
  }

  private static final Set<PreferencePath> ALL_KNOWN =
      Set.of(
          PreferencePath.of("window", "width"),
          PreferencePath.of("sidebar", "shown"),
          PreferencePath.of("top"),
          PreferencePath.of("a", "text"),
          PreferencePath.of("a", "b", "texts"));

  /** What is read is whole: it can be written, and is the same when it is read again. */
  private static boolean isRead(byte[] content, String message) {
    Result result = SettingsReader.read(content, ALL_KNOWN);
    if (result instanceof Read(SettingsFile file, _)) {
      Samples.assertReadBack(file, message);
      return true;
    }
    assertFalse(((Refused) result).phrase().english().isEmpty());
    return false;
  }

  @Test
  void fiveThousandDamagedFiles() {
    long seed = 17_02;
    Random random = new Random(seed);
    List<byte[]> files = files(random);
    for (int i = 0; i < 5_000; i++) {
      byte[] content;
      if (i % 2 == 0) {
        content = new byte[random.nextInt(400)];
        random.nextBytes(content);
      } else {
        // Cut, or one part of a file over another.
        byte[] file = files.get(random.nextInt(files.size()));
        content = Arrays.copyOf(file, 1 + random.nextInt(file.length));
        int length = random.nextInt(content.length);
        System.arraycopy(
            file,
            random.nextInt(file.length - length),
            content,
            random.nextInt(content.length - length + 1),
            length);
      }
      isRead(content, "seed " + seed + ", file " + i);
    }
  }

  @Test
  void fiveThousandFilesWithOneByteChanged() {
    long seed = 17_03;
    Random random = new Random(seed);
    List<byte[]> files = files(random);
    int read = 0;
    for (int i = 0; i < 5_000; i++) {
      byte[] content = files.get(random.nextInt(files.size())).clone();
      content[random.nextInt(content.length)] =
          (byte) (random.nextBoolean() ? random.nextInt(256) : 32 + random.nextInt(95));
      read += isRead(content, "seed " + seed + ", file " + i) ? 1 : 0;
    }
    assertTrue(read > 500 && read < 4_500, "read: " + read);
  }

  /** A file may come from anyone. */
  @Test
  void aFileMadeToBreakTheReaderIsRefusedOrRead() {
    int depth = 200_000;
    for (String text :
        List.of(
            "a = " + "[".repeat(depth) + "]".repeat(depth),
            "a = " + "{a=".repeat(depth) + "1" + "}".repeat(depth),
            "a" + ".a".repeat(depth) + " = 1",
            "[a" + ".a".repeat(depth) + "]",
            "arrangement.window" + ".a".repeat(depth) + " = 1",
            "arrangement.window.width" + ".a".repeat(depth) + " = 1")) {
      Result result = SettingsReader.read(Samples.bytes(text + "\n" + HEAD), KNOWN);
      assertFalse(result.toString().isEmpty());
    }
  }

  // --- What is not told ------------------------------------------------------------

  @Test
  void noDescriptionHoldsATextOfTheFile() {
    SettingsFile file =
        new SettingsFile(
            new Head(Optional.of(MARK), Samples.HEAD.exported(), Samples.HEAD.system()),
            Optional.of(MARK),
            List.of(new Palette(MARK, MARK)),
            Optional.of(new Stylesheet(MARK + ".css", MARK)),
            Optional.of(List.of(MARK)),
            Map.of(PreferencePath.of(MARK, MARK), MARK));
    for (Object value :
        List.of(
            file,
            file.head(),
            file.palettes(),
            file.stylesheet(),
            SettingsReader.read(Samples.written(file), file.arrangement().keySet()))) {
      assertFalse(value.toString().contains(MARK), value.getClass().getName());
    }
    assertEquals(
        "SettingsFile[preferences=Optional[7], palettes=1, stylesheet=Optional[7],"
            + " pinned=Optional[1], arrangement=1]",
        file.toString());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "zqxmark ? ",
        "zqxmark = 1\nzqxmark = 2\n",
        "[zqxmark]\nzqxmark = 1\n",
        HEAD + "[[palette]]\nname = \"zqxmark/\"\ntext = \"zqxmark\"\n",
        HEAD + "[[palette]]\nname = \"zqxmark\"\nzqxmark = 1\n",
        HEAD + "[places]\npinned = [[\"zqxmark\"]]\n",
        HEAD + "[arrangement.window]\nwidth = [1, \"zqxmark\"]\n",
      })
  void noRefusalQuotesTheFile(String text) {
    Refused refused = Samples.refused(text, KNOWN);

    assertFalse(refused.toString().contains(MARK));
    assertFalse(refused.phrase().english().contains(MARK), refused.phrase().english());
  }

  /** What a reader would refuse cannot be made, and the exception does not say what it was. */
  @Test
  void aFileThatWouldBeRefusedCannotBeMade() {
    String large = MARK + "a".repeat(SettingsFile.LARGEST_SHEET);
    assertNotMade(() -> new Palette(MARK + "/", ""));
    assertNotMade(() -> new Palette("a", large));
    assertNotMade(() -> new Stylesheet(MARK, ""));
    assertNotMade(() -> new Stylesheet("a.css", large));
    assertNotMade(() -> new Stylesheet("a.css", MARK + '\ud800'));
    assertNotMade(() -> with(List.of(new Palette(MARK, ""), new Palette("ZqxMark", "")), Map.of()));
    assertNotMade(() -> with(List.of(), Map.of(PreferencePath.of(MARK), 1)));
    assertNotMade(() -> with(List.of(), Map.of(PreferencePath.of(MARK), List.of(1L))));
    assertNotMade(() -> with(List.of(), Map.of(PreferencePath.of(MARK).item(0), 1L)));
    assertNotMade(() ->
        with(List.of(), Map.of(PreferencePath.of(MARK), 1L, PreferencePath.of(MARK, "a"), 1L)));
  }

  private static SettingsFile with(List<Palette> palettes, Map<PreferencePath, Object> values) {
    return new SettingsFile(
        Samples.HEAD, Optional.empty(), palettes, Optional.empty(), Optional.empty(), values);
  }

  private static void assertNotMade(org.junit.jupiter.api.function.Executable making) {
    assertFalse(assertThrows(IllegalArgumentException.class, making).getMessage().contains(MARK));
  }
}
