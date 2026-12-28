package orgami.app.spike.timegrid;

import java.util.HashMap;
import java.util.Map;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

/**
 * Text cut with an ellipsis for a canvas, which can only squeeze or overflow. JavaFX has no public
 * font metrics, so the width is measured on a {@link Text} outside the scene, once per text and
 * width.
 */
final class TextFitter {
  private static final int CACHE_LIMIT = 10_000;

  private record Key(String text, int width) {}

  private final Font font;
  private final Text ruler = new Text();
  private final Map<Key, String> cache = new HashMap<>();

  TextFitter(double size) {
    font = Font.font(size);
    ruler.setFont(font);
  }

  void fill(GraphicsContext graphics, String text, double x, double y, double width) {
    graphics.setFont(font);
    graphics.setTextBaseline(VPos.TOP);
    graphics.fillText(fit(text, width), x, y);
  }

  String fit(String text, double width) {
    if (cache.size() > CACHE_LIMIT) {
      cache.clear();
    }
    return cache.computeIfAbsent(new Key(text, (int) width), key -> cut(key.text(), key.width()));
  }

  private String cut(String text, int width) {
    if (measure(text) <= width) {
      return text;
    }
    for (int length = text.length() - 1; length >= 0; length--) {
      String candidate = text.substring(0, length) + "…";
      if (measure(candidate) <= width) {
        return candidate;
      }
    }
    return "";
  }

  private double measure(String text) {
    ruler.setText(text);
    return ruler.getLayoutBounds().getWidth();
  }
}
