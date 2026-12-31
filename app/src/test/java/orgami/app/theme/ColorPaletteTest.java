package orgami.app.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javafx.application.ColorScheme;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.ColorPalette.Lack;
import orgami.engine.preferences.InterfacePreferences;

/** A palette of the user, and what {@code docs/configuration.md} says of it. */
@ExtendWith(HeadlessFx.class)
class ColorPaletteTest {
  private static final Path PAGE = Path.of("../docs/configuration.md");

  /** All tokens in one colour, but for one of them. */
  private static String css(String light, String dark) {
    return ".root {"
        + rest("black")
        + light
        + "}\n@media (prefers-color-scheme: dark) { .root {"
        + rest("white")
        + dark
        + "} }";
  }

  private static String rest(String color) {
    return ColorPalette.tokens().stream()
        .map(token -> token + ": " + color + ";\n")
        .collect(Collectors.joining());
  }

  private static String text(ColorPalette palette) {
    String sheet = palette.sheet();
    return new String(
        Base64.getDecoder().decode(sheet.substring(sheet.indexOf(',') + 1)),
        StandardCharsets.UTF_8);
  }

  @Test
  void thePalettesOfOrgamiAreReadToo() throws IOException {
    for (String path : Theme.PALETTES.values()) {
      ColorPalette palette =
          ColorPalette.read(Files.readString(Path.of("src/main/resources" + path)));
      assertEquals(Optional.empty(), palette.lack(), path);
      assertEquals(palette.sheet(), ColorPalette.read(text(palette)).sheet(), path);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "#abc",
        "#A1B2C3",
        "#a1b2c3d4",
        "teal",
        "rgb(1, 2, 3)",
        "rgba(1,2,3,0.5)",
        "-og-red"
      })
  void aColourIsWrittenInOneOfTheseWays(String value) {
    ColorPalette palette = ColorPalette.read(css("-og-line: " + value, ""));
    assertEquals(Optional.empty(), palette.lack());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "#ab",
        "abc",
        "0xffffff",
        "nocolour",
        "derive(red, 10%)",
        "red !important",
        "-og-line",
        "-og-nothing",
        "-fx-base",
        "url(\"a\")"
      })
  void anythingElseIsNoColour(String value) {
    assertEquals(
        Optional.of(new Lack("-og-text-faint", false)),
        ColorPalette.read(css("-og-text-faint: -og-line; -og-line: " + value, "")).lack());
    assertEquals(
        Optional.of(new Lack("-og-line", true)),
        ColorPalette.read(css("", "-og-line: " + value)).lack());
  }

  @Test
  void tokensThatNameEachOtherHaveNoColour() {
    assertEquals(
        Optional.of(new Lack("-og-line", false)),
        ColorPalette.read(css("-og-line: -og-gray; -og-gray: -og-line;", "")).lack());
  }

  @Test
  void theLackOfTheLightAppearanceIsSaidFirst() {
    assertEquals(
        Optional.of(new Lack(ColorPalette.tokens().getFirst(), false)),
        ColorPalette.read("").lack());
    // A file that is cut off, as while it is written.
    String css = css("", "");
    assertTrue(ColorPalette.read(css.substring(0, css.length() - 40)).lack().orElseThrow().dark());
    assertThrows(IllegalStateException.class, () -> ColorPalette.read("").sheet());
  }

  /** A palette changes colours and nothing else. */
  @Test
  void whateverIsNoTokenIsLeftOut() {
    String plain = ColorPalette.read(css("", "")).sheet();
    assertEquals(
        plain,
        ColorPalette.read(
                "@charset \"UTF-8\"; @import url(\"other.css\");\n/* -og-text: red; } */\n"
                    + css("-fx-font-size: 40px; -og-of-later: red;", "-fx-padding: 9px;")
                    + ".label { -fx-opacity: 0; -og-text: red; }")
            .sheet());
    assertFalse(text(ColorPalette.read(css("-fx-font-size: 40px;", ""))).contains("-fx-"));
  }

  @Test
  void itsColoursAreThoseOfTheWindowUnlessTheStylesheetOfTheUserHasOthers(@TempDir Path directory)
      throws IOException {
    String sheet =
        ColorPalette.read(css("-og-red: lime; -og-window: -og-red;", "-og-window: navy;")).sheet();
    Path own = Files.writeString(directory.resolve("own.css"), ".root { -og-red: orange; }");
    InterfacePreferences plain = TestWorkspace.inPalette(sheet, TestWorkspace.PANES);
    InterfacePreferences changed =
        new InterfacePreferences(
            plain.theme(),
            Optional.of(own.toString()),
            plain.language(),
            plain.density(),
            plain.palette(),
            plain.layout(),
            plain.fontScale(),
            plain.menuBarItem(),
            plain.notifications(),
            plain.globalCaptureShortcut(),
            plain.sidebar(),
            plain.strip());
    HeadlessFx.run(() -> {
      Scene scene = new Scene(new Pane());
      Theme.apply(scene, plain);
      scene.getPreferences().setColorScheme(ColorScheme.LIGHT);
      assertEquals(Color.LIME, background(scene));
      scene.getPreferences().setColorScheme(ColorScheme.DARK);
      assertEquals(Color.NAVY, background(scene));
      Theme.apply(scene, changed);
      scene.getPreferences().setColorScheme(ColorScheme.LIGHT);
      assertEquals(Color.ORANGE, background(scene));
    });
  }

  private static Object background(Scene scene) {
    scene.getRoot().applyCss();
    return ((Pane) scene.getRoot()).getBackground().getFills().getFirst().getFill();
  }

  // --- The page for the user ---------------------------------------------------

  @Test
  void thePageListsEveryToken() throws IOException {
    assertEquals(
        ColorPalette.tokens(),
        Pattern.compile("(?m)^\\| `(-og-[a-z-]+)` \\|.*$")
            .matcher(Files.readString(PAGE))
            .results()
            .map(row -> row.group(1))
            .toList());
  }

  @Test
  void theExampleOfThePageIsAPaletteThatCanBeRead() throws IOException {
    Matcher example = Pattern.compile("(?ms)^```css\\n(.*?)^```$").matcher(Files.readString(PAGE));
    assertTrue(example.find());
    assertEquals(Optional.empty(), ColorPalette.read(example.group(1)).lack());
    assertEquals(List.of(), ThemeTest.weak(example.group(1).replace(": white;", ": #ffffff;")));
    assertFalse(example.find(), "one example");
  }
}
