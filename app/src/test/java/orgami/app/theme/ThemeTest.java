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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Density;
import orgami.engine.preferences.InterfacePreferences.Language;
import orgami.engine.preferences.SidebarPreferences;
import orgami.engine.preferences.StripPreferences;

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
            Theme.apply(scene, InterfacePreferences.DEFAULTS);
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
          new InterfacePreferences(
              InterfacePreferences.Theme.DARK,
              Optional.of(own.toString()),
              Language.SYSTEM,
              Density.COMPACT,
              InterfacePreferences.Layout.PANES,
              2,
              true,
              true,
              Optional.empty(),
              SidebarPreferences.DEFAULTS,
              StripPreferences.DEFAULTS));
      scene.getRoot().applyCss();
    });

    HeadlessFx.run(() -> {
      assertEquals(ColorScheme.DARK, scene.getPreferences().getColorScheme());
      assertEquals(2 * Theme.FONT_SIZE, label.getFont().getSize(), 0.01);
      assertEquals(0.5, label.getOpacity());
      assertTrue(scene.getRoot().getStyleClass().contains("compact"));

      Theme.apply(scene, InterfacePreferences.DEFAULTS);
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
}
