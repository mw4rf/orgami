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
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Density;
import orgami.engine.preferences.InterfacePreferences.Language;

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
    for (String name : List.of("calendar.css", "capture.css", "dates.css", "sync.css")) {
      assertFalse(COLOR.matcher(stylesheet(name)).find(), name + " has a colour without a token");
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
              2,
              true,
              Optional.empty()));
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
      assertEquals(Theme.PATHS.size(), scene.getStylesheets().size());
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
    return stylesheet("orgami.css");
  }

  private static String stylesheet(String name) {
    try (InputStream stream = Theme.class.getResourceAsStream("/orgami/app/theme/" + name)) {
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
