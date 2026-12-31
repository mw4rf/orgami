package orgami.app.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Density;
import orgami.engine.preferences.PreferencesReader;

@ExtendWith(HeadlessFx.class)
class ThemeTest {
  private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{3,8}\\b|\\brgba?\\(");
  private static final Pattern TOKEN = Pattern.compile("(-og-[a-z-]+)\\s*:");

  @Test
  void colorsAreWrittenInTheTokensOnly() {
    String css = stylesheet();
    int end = css.indexOf("/* ---- Window");

    assertTrue(end > 0);
    assertFalse(COLOR.matcher(css.substring(end)).find(), "a colour after the tokens");
    for (String path : Theme.PATHS.subList(1, Theme.PATHS.size())) {
      assertFalse(COLOR.matcher(stylesheet(path)).find(), path);
    }
  }

  /**
   * A palette has all the colours of both appearances: one that it left out would be that of
   * another palette. It has nothing else.
   */
  @Test
  void aPaletteLeavesNoTokenOut() {
    String css = stylesheet();
    int dark = css.indexOf("@media");
    String tokens = css.substring(css.indexOf(".root"), css.indexOf("/* ---- Window"));
    TreeSet<String> all = tokens(css.substring(css.indexOf(".root"), dark));
    assertTrue(all.size() > 40, all.toString());
    assertTrue(all.containsAll(tokens(tokens)));

    for (String path : Theme.PALETTES.values()) {
      String palette = stylesheet(path).replaceAll("(?s)/\\*.*?\\*/", "");
      List<String> parts = List.of(palette.split("@media \\(prefers-color-scheme: dark\\)"));
      assertEquals(2, parts.size(), path);
      for (String part : parts) {
        assertEquals(all, tokens(part), path);
        assertEquals(literalTokens(parts.getFirst()), literalTokens(part), path);
        String rest = part.replaceAll("-og-[a-z-]+:\\s*[^;]+;", "").replaceAll("[\\s{}]", "");
        assertEquals(".root", rest, path);
      }
    }
  }

  private static TreeSet<String> tokens(String css) {
    return TOKEN
        .matcher(css)
        .results()
        .map(match -> match.group(1))
        .collect(Collectors.toCollection(TreeSet::new));
  }

  /** The least contrasts of WCAG 2.2, on every surface that a text may be on. */
  @Test
  void theTextOfAPaletteIsReadable() {
    for (String path : Theme.PALETTES.values()) {
      assertEquals(List.of(), weak(stylesheet(path)), path);
    }
  }

  /** What is too faint in a palette, in one appearance or in the other. */
  static List<String> weak(String palette) {
    Map<String, String> tokens = new HashMap<>();
    List<String> weak = new ArrayList<>();
    for (String part : palette.split("@media")) {
      Pattern.compile("(-og-[a-z-]+): ([#a-z0-9-]+);")
          .matcher(part)
          .results()
          .forEach(token -> tokens.put(token.group(1), token.group(2)));
      for (String surface : List.of("window", "surface", "inspector", "hover", "control")) {
        for (String ink :
            List.of(
                "text",
                "text-secondary",
                "text-faint",
                "accent-text",
                "red",
                "orange",
                "yellow",
                "green",
                "teal",
                "blue",
                "purple",
                "pink",
                "brown",
                "gray")) {
          weak.addAll(weaker(tokens, ink, surface, 4.5));
        }
        weak.addAll(weaker(tokens, "focus", surface, 3));
      }
      for (String surface : List.of("selected", "selected-inactive", "chip")) {
        weak.addAll(weaker(tokens, "text", surface, 4.5));
        weak.addAll(weaker(tokens, "text-secondary", surface, 4.5));
        weak.addAll(weaker(tokens, "accent-text", surface, 4.5));
      }
      weak.addAll(weaker(tokens, "text-on-accent", "accent", 4.5));
      weak.addAll(weaker(tokens, "text-on-accent", "accent-pressed", 4.5));
      weak.addAll(weaker(tokens, "focus-on-accent", "accent", 3));
      for (String stage : List.of("clear", "ready", "alert", "overdue")) {
        for (String surface : List.of("surface", "hover", "selected", "selected-inactive")) {
          weak.addAll(weaker(tokens, "habit-" + stage, surface, 3));
          weak.addAll(weaker(tokens, "habit-" + stage + "-pale", surface, 3));
        }
      }
    }
    return weak;
  }

  private static List<String> weaker(
      Map<String, String> tokens, String ink, String surface, double least) {
    double found = contrast(color(tokens, "-og-" + ink), color(tokens, "-og-" + surface));
    return found < least ? List.of(ink + " on " + surface + ": " + found) : List.of();
  }

  @Test
  void theLayoutHasAPaletteUnlessThePreferencesNameOne() {
    InterfacePreferences journal = InterfacePreferences.DEFAULTS;
    String garnet = Theme.PALETTES.get("garnet");
    assertEquals(Optional.of(garnet), Theme.palette(journal));
    assertEquals(Optional.empty(), Theme.palette(TestWorkspace.PANES));
    assertEquals(
        Optional.of(garnet), Theme.palette(TestWorkspace.inPalette("garnet", TestWorkspace.PANES)));
    assertEquals(Optional.empty(), Theme.palette(TestWorkspace.inPalette("slate", journal)));
    assertEquals(
        Optional.of(garnet), Theme.palette(TestWorkspace.inPalette("no such palette", journal)));
    assertEquals(
        Optional.empty(),
        Theme.palette(TestWorkspace.inPalette("no such palette", TestWorkspace.PANES)));
  }

  @Test
  void everyPaletteThatIsOfferedIsThere() {
    TreeSet<String> all = new TreeSet<>(Theme.PALETTES.keySet());
    all.add("slate");
    assertEquals(all, new TreeSet<>(Theme.palettes()));
    assertEquals(all.size(), Theme.palettes().size());
  }

  /** The palette and the face come before the stylesheet of the user, which has the last word. */
  @Test
  void theJournalHasAFaceOfItsOwnThatTheUserMayChange() {
    Label label = HeadlessFx.call(() -> new Label("text"));
    Scene scene = HeadlessFx.call(() -> new Scene(new StackPane(label)));
    HeadlessFx.run(() -> {
      Theme.apply(scene, InterfacePreferences.DEFAULTS);
      scene.getRoot().applyCss();
      assertEquals(Theme.SERIF_SIZE, label.getFont().getSize(), 0.01);
      if (OperatingSystem.current() == OperatingSystem.MACOS) {
        assertTrue(
            Theme.SERIFS.contains(label.getFont().getFamily()), "one of the faces with serifs");
      }
      assertTrue(label.prefHeight(-1) < 2 * Theme.SERIF_SIZE, "a face with a line of its size");
      Theme.apply(scene, Typeface.WIDE.in(InterfacePreferences.DEFAULTS));
      scene.getRoot().applyCss();
      if (OperatingSystem.current() == OperatingSystem.MACOS) {
        assertEquals("Verdana", label.getFont().getFamily());
      }
      assertTrue(scene.getStylesheets().getLast().endsWith("wide-font.css"));
    });
  }

  /** What is no text, but says something, has a contrast of 3 to 1 (WCAG 1.4.11). */
  @Test
  void theDaysOfAHabitStandOutFromEveryRow() {
    String css = stylesheet();
    int dark = css.indexOf("@media");
    Map<String, String> tokens = new HashMap<>();
    for (String part : List.of(css.substring(0, dark), css.substring(dark))) {
      Pattern.compile("(-og-[a-z-]+): ([#a-z0-9-]+);")
          .matcher(part.split("/\\* ---- Window")[0])
          .results()
          .forEach(token -> tokens.put(token.group(1), token.group(2)));
      List<String> weak = new ArrayList<>();
      for (String stage : List.of("clear", "ready", "alert", "overdue")) {
        for (String tone : List.of("", "-pale")) {
          String day = "-og-habit-" + stage + tone;
          for (String surface : List.of("surface", "hover", "selected", "selected-inactive")) {
            if (contrast(color(tokens, day), color(tokens, "-og-" + surface)) < 3) {
              weak.add(day + " on " + surface);
            }
          }
        }
      }
      assertEquals(List.of(), weak);
    }
  }

  private static Color color(Map<String, String> tokens, String name) {
    String value = tokens.get(name);
    return value.startsWith("#") ? Color.web(value) : color(tokens, value);
  }

  private static double contrast(Color one, Color other) {
    double first = luminance(one);
    double second = luminance(other);
    return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
  }

  private static double luminance(Color color) {
    return 0.2126 * linear(color.getRed())
        + 0.7152 * linear(color.getGreen())
        + 0.0722 * linear(color.getBlue());
  }

  private static double linear(double value) {
    return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
  }

  /** A font that a system does not have would give the text of the interface instead. */
  @Test
  void theFontsAreThoseThatEverySystemHas() {
    Set<String> sheets = new HashSet<>(Theme.PATHS);
    sheets.add("/orgami/app/editor/editor.css");
    for (String path : sheets) {
      List<String> fonts =
          Pattern.compile("-fx-font-family:\\s*([^;]+);")
              .matcher(stylesheet(path))
              .results()
              .map(found -> found.group(1))
              .filter(font -> !Set.of("\"Monospaced\"", "\"System\"").contains(font))
              .toList();
      assertEquals(List.of(), fonts, path);
    }
    assertEquals(Theme.PATHS, Theme.paths(OperatingSystem.LINUX));
    assertEquals(Theme.PATHS, Theme.paths(OperatingSystem.WINDOWS));
    assertEquals(Theme.MACOS_PATH, Theme.paths(OperatingSystem.MACOS).getLast());
  }

  /** The font of the editor on this system, where it is one that has it. */
  @Test
  void aStylesheetNamesItsFontInAWayThatJavafxFinds() {
    for (OperatingSystem system : OperatingSystem.values()) {
      Label label =
          HeadlessFx.call(() -> {
            Label text = new Label("text");
            text.getStyleClass().add("source-text");
            Scene scene = new Scene(new StackPane(text));
            Theme.apply(scene, TestWorkspace.PANES);
            if (system != OperatingSystem.MACOS) {
              scene.getStylesheets().removeIf(sheet -> sheet.endsWith("/macos.css"));
            }
            scene.getRoot().applyCss();
            return text;
          });
      String family = HeadlessFx.call(() -> label.getFont().getFamily());
      if (system != OperatingSystem.MACOS) {
        assertEquals("Monospaced", family);
      } else if (OperatingSystem.current() == OperatingSystem.MACOS) {
        assertEquals("Menlo", family);
      }
    }
  }

  /** A colour of the light appearance that the dark one forgets would be unreadable there. */
  @Test
  void bothAppearancesDefineTheSameTokens() {
    String css = stylesheet();
    int dark = css.indexOf("@media (prefers-color-scheme: dark)");
    String light = css.substring(css.indexOf(".root"), dark);

    // Tokens made of another token follow it.
    assertEquals(
        literalTokens(light), literalTokens(css.substring(dark, css.indexOf("/* ---- Window"))));
  }

  @Test
  void javaCodeContainsNoColor() throws IOException {
    try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
      List<Path> offenders =
          files
              .filter(file -> file.toString().endsWith(".java"))
              .filter(file -> {
                String code = read(file);
                return COLOR.matcher(code).find() || code.contains("Color.rgb");
              })
              .toList();
      assertEquals(List.of(), offenders);
    }
  }

  @Test
  void preferencesChooseAppearanceSizeDensityAndOwnStylesheet(@TempDir Path directory)
      throws IOException {
    Path own = Files.writeString(directory.resolve("own.css"), ".label { -fx-opacity: 0.5; }");
    Label label = HeadlessFx.call(() -> new Label("text"));
    Scene scene = HeadlessFx.call(() -> new Scene(new StackPane(label)));

    HeadlessFx.run(() -> {
      Theme.apply(
          scene,
          InterfacePreferences.DEFAULTS
              .with(InterfacePreferences.Theme.DARK)
              .withUserStylesheet(Optional.of(own.toString()))
              .with(Density.COMPACT)
              .with(InterfacePreferences.Layout.PANES)
              .withFontScale(2));
      scene.getRoot().applyCss();
    });

    HeadlessFx.run(() -> {
      assertEquals(ColorScheme.DARK, scene.getPreferences().getColorScheme());
      assertEquals(2 * Theme.FONT_SIZE, label.getFont().getSize(), 0.01);
      assertEquals(0.5, label.getOpacity());
      assertTrue(scene.getRoot().getStyleClass().contains("compact"));

      Theme.apply(scene, TestWorkspace.PANES);
      scene.getRoot().applyCss();
      assertEquals(ColorScheme.LIGHT, scene.getPreferences().getColorScheme());
      assertEquals(Theme.paths(OperatingSystem.current()).size(), scene.getStylesheets().size());
      assertFalse(scene.getRoot().getStyleClass().contains("compact"));
    });
  }

  private static TreeSet<String> literalTokens(String css) {
    return css.lines()
        .filter(line -> COLOR.matcher(line).find())
        .flatMap(line -> TOKEN.matcher(line).results())
        .map(match -> match.group(1))
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private static String stylesheet() {
    return stylesheet(Theme.PATHS.getFirst());
  }

  private static String stylesheet(String path) {
    try (InputStream stream = Theme.class.getResourceAsStream(path)) {
      assertNotNull(stream);
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- Fonts -----------------------------------------------------------------

  private static InterfacePreferences fonts(String keys) {
    return new PreferencesReader().read(keys).preferences().ui();
  }

  /** Returns a text with a class, inside of others that the stylesheets ask for. */
  private static Label label(String... classes) {
    Label label = new Label("text");
    label.getStyleClass().addAll(classes);
    return label;
  }

  /** With the families that JavaFX has everywhere. */
  @Test
  void theFaceOfTheWindowIsTheOneAskedFor() {
    HeadlessFx.run(() -> {
      Label label = new Label("text");
      Scene scene = new Scene(new StackPane(label));
      show(scene, "ui.fonts.interface = \"SansSerif\"");
      assertEquals("SansSerif", label.getFont().getFamily());
      assertEquals(Theme.FONT_SIZE, label.getFont().getSize(), 0.01);
      show(scene, "ui.fonts.interface = \"serif\"\nui.layout = \"panes\"");
      assertEquals(Theme.SERIF_SIZE, label.getFont().getSize(), 0.01);
      show(scene, "ui.fonts.interface = \"system\"");
      assertEquals("System", label.getFont().getFamily());
      assertEquals(Theme.FONT_SIZE, label.getFont().getSize(), 0.01);
      // The case of the name does not matter.
      show(scene, "ui.fonts.interface = \"monospaced\"");
      assertEquals("Monospaced", label.getFont().getFamily());
      show(scene, "ui.fonts.interface = \"No such font\"\nui.layout = \"panes\"");
      assertEquals("System", label.getFont().getFamily());
      // The stylesheet of the user has the last word.
      InterfacePreferences wide = Typeface.WIDE.in(fonts("ui.fonts.interface = \"SansSerif\""));
      Theme.apply(scene, wide);
      assertTrue(scene.getStylesheets().getLast().endsWith("wide-font.css"));
    });
  }

  @Test
  void theFaceOfCodeIsTheOneAskedForAndThatOfTheEditorIsItsOwn() {
    HeadlessFx.run(() -> {
      Label code = label("source-text");
      Label message = label("sync-message");
      Label table = label("page-fixed");
      Label text = label();
      Scene scene = new Scene(new StackPane(code, message, table, text));
      show(scene, "ui.fonts.monospace = \"Serif\"\nui.fonts.interface = \"SansSerif\"");
      for (Label one : List.of(code, message, table)) {
        assertEquals("Serif", one.getFont().getFamily(), one.getStyleClass().toString());
      }
      assertEquals("SansSerif", text.getFont().getFamily());
      show(scene, "ui.fonts.editor = \"Serif\"\nui.fonts.interface = \"SansSerif\"");
      assertTrue(!code.getFont().getFamily().equals("Serif"));
      show(scene, "ui.fonts.monospace = \"No such font\"");
      String builtIn = code.getFont().getFamily();
      show(scene, "");
      assertEquals(builtIn, code.getFont().getFamily());
    });
  }

  /** The rules for code are those of the stylesheets: none of them is forgotten. */
  @Test
  void everyMonospacedFaceOfTheStylesheetsCanBeChanged() {
    String css = stylesheet(Theme.MACOS_PATH).replaceAll("(?s)/\\*.*?\\*/", "");
    List<String> named =
        Pattern.compile("([^{}]+)\\{[^}]*\"Menlo\"[^}]*}")
            .matcher(css)
            .results()
            .flatMap(rule -> Stream.of(rule.group(1).split(",")))
            .map(String::strip)
            .filter(selector -> !selector.equals(".org-editor:fixed-width"))
            .sorted()
            .toList();
    assertEquals(Theme.MONOSPACED.stream().sorted().toList(), named);
  }

  @Test
  void theLinesOfAPageAreAsFarAsAskedFor() {
    HeadlessFx.run(() -> {
      TextFlow flow = new TextFlow(new Text("text"));
      flow.getStyleClass().add("page-flow");
      Scene scene = new Scene(new StackPane(flow));
      show(scene, "ui.fonts.interface = \"system\"");
      double standard = flow.getLineSpacing();
      assertEquals(0.25 * Theme.FONT_SIZE, standard, 0.06);
      show(scene, "ui.fonts.interface = \"system\"\nui.fonts.page_line_spacing = 1");
      assertEquals(Theme.FONT_SIZE, flow.getLineSpacing(), 0.01);
      show(scene, "ui.fonts.interface = \"system\"\nui.fonts.page_line_spacing = 0");
      assertEquals(0, flow.getLineSpacing(), 0.01);
    });
  }

  private static void show(Scene scene, String keys) {
    Theme.apply(scene, fonts(keys));
    scene.getRoot().applyCss();
  }
}
