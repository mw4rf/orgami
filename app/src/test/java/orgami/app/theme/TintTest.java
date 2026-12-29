package orgami.app.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Optional;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.controls.TagPill;
import orgami.app.model.ListItem.TagMark;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.InterfacePreferences;

@ExtendWith(HeadlessFx.class)
class TintTest {
  @ParameterizedTest
  @CsvSource({"red, tint-red", "Gold, tint-yellow", "' grey ', tint-gray", "violet, tint-purple"})
  void namesOfHuesFollowTheAppearance(String word, String styleClass) {
    assertEquals(new Tint(styleClass, ""), Tint.of(Optional.of(word), Tint.OPEN));
  }

  @Test
  void otherColoursOfCssAreTakenAsTheyAre() {
    assertEquals(
        new Tint("tint-custom", "-og-tint: #336699ff"), Tint.of(Optional.of("#369"), Tint.OPEN));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "no colour", "red; -fx-opacity: 0", "url(x)"})
  void anythingElseIsTheFallback(String text) {
    assertEquals(Tint.DONE, Tint.of(Optional.of(text), Tint.DONE));
    assertEquals(Tint.DONE, Tint.of(Optional.empty(), Tint.DONE));
  }

  /** A hue without a class in the stylesheet would leave the colour of the tint undefined. */
  @Test
  void theStylesheetColoursEveryHue() {
    HeadlessFx.run(() -> {
      TagPill pill = new TagPill();
      Scene scene = new Scene(new StackPane(pill));
      Theme.apply(scene, InterfacePreferences.DEFAULTS);
      for (String hue : Tint.hues()) {
        pill.show(new TagMark("tag", Tint.of(Optional.of(hue), Tint.OPEN)));
        scene.getRoot().applyCss();
        assertNotNull(background(pill), hue);
      }
      pill.show(new TagMark("tag", Tint.of(Optional.of("#336699"), Tint.OPEN)));
      scene.getRoot().applyCss();
      assertEquals(Color.web("#336699"), background(pill));
    });
  }

  private static javafx.scene.paint.Paint background(TagPill pill) {
    var region = (javafx.scene.layout.Region) pill.lookup(".pill-background");
    return region.getBackground() == null
        ? null
        : region.getBackground().getFills().getFirst().getFill();
  }
}
