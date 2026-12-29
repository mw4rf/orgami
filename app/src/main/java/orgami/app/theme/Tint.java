package orgami.app.theme;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import javafx.scene.Node;
import javafx.scene.paint.Color;

/**
 * The colour of a keyword, a tag or a category. It is either one of the hues of the stylesheet,
 * which differ between the light and the dark appearance, or a colour of the user's own, which does
 * not. It is given to a node as the looked-up colour {@code -og-tint}; the stylesheet decides what
 * to paint with it.
 *
 * @param styleClass the class that sets the colour, such as {@code tint-red}
 * @param style the inline style that sets it, empty for a hue of the stylesheet
 */
public record Tint(String styleClass, String style) {
  /** For a keyword of an open task without a colour. */
  public static final Tint OPEN = new Tint("tint-open", "");

  /** For a keyword of a finished task without a colour. */
  public static final Tint DONE = new Tint("tint-done", "");

  /** For a tag without a colour. */
  public static final Tint NEUTRAL = new Tint("tint-neutral", "");

  /** The hues that the preferences can name; each has a class in the stylesheet. */
  static final Set<String> HUES =
      Set.of("red", "orange", "yellow", "green", "teal", "blue", "purple", "pink", "brown", "gray");

  /** Other words for the same hues. */
  private static final Map<String, String> SYNONYMS =
      Map.of(
          "grey", "gray",
          "gold", "yellow",
          "amber", "yellow",
          "cyan", "teal",
          "turquoise", "teal",
          "violet", "purple",
          "magenta", "pink");

  private static final String CUSTOM = "tint-custom";

  /**
   * Returns the tint for a colour of the preferences: the name of a hue, or a colour as CSS writes
   * it, such as a hexadecimal number.
   *
   * @param fallback for a missing colour and for a text that is none
   */
  public static Tint of(Optional<String> color, Tint fallback) {
    if (color.isEmpty()) {
      return fallback;
    }
    String word = color.get().strip().toLowerCase(Locale.ROOT);
    String hue = SYNONYMS.getOrDefault(word, word);
    if (HUES.contains(hue)) {
      return new Tint("tint-" + hue, "");
    }
    try {
      // Written again from its value, so that no text of the preferences reaches the stylesheet.
      return new Tint(CUSTOM, "-og-tint: " + Color.web(word).toString().replace("0x", "#"));
    } catch (IllegalArgumentException e) {
      return fallback;
    }
  }

  /** Returns the names of the hues in alphabetical order, for whoever offers a choice. */
  public static Set<String> hues() {
    return new TreeSet<>(HUES);
  }

  /** Gives this tint to a node, in place of the one it has. */
  public void apply(Node node) {
    if (!node.getStyleClass().contains(styleClass)) {
      node.getStyleClass().removeIf(name -> name.startsWith("tint-"));
      node.getStyleClass().add(styleClass);
    }
    if (!node.getStyle().equals(style)) {
      node.setStyle(style);
    }
  }
}
