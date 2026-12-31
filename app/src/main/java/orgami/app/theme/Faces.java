package orgami.app.theme;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextBoundsType;
import orgami.engine.preferences.FontPreferences;

/**
 * The families of fonts that this system has. JavaFX has {@code System}, {@code Serif}, {@code
 * SansSerif} and {@code Monospaced} everywhere. May be used on any thread.
 */
public final class Faces {
  private static final double SIZE = 13;

  /** Measuring one takes a moment. */
  private static final Map<String, Boolean> USABLE = new ConcurrentHashMap<>();

  private Faces() {}

  /** Returns the names of the families, in the order of the alphabet. */
  public static List<String> families() {
    return Font.getFamilies().stream()
        .filter(Faces::isNameable)
        .distinct()
        .sorted(String.CASE_INSENSITIVE_ORDER)
        .toList();
  }

  /** A stylesheet cannot have the others, as it is written here. */
  private static boolean isNameable(String family) {
    return family.chars().noneMatch(one -> one == '"' || one == '\\' || one < ' ');
  }

  /**
   * Returns a family as the system calls it; nothing if there is none of that name, whose case does
   * not matter, or if JavaFX cannot use it.
   */
  static Optional<String> find(String wanted) {
    return Font.getFamilies().stream()
        .filter(wanted::equalsIgnoreCase)
        .filter(Faces::isNameable)
        .filter(Faces::isUsable)
        .findFirst();
  }

  /**
   * Whether a face that the preferences ask for is there.
   *
   * @param wanted an empty text for the built-in one
   */
  public static boolean has(String wanted) {
    return wanted.isEmpty() || find(wanted).isPresent();
  }

  /** The same for the face of the window, which has words of its own. */
  public static boolean hasForText(String wanted) {
    return wanted.equals(FontPreferences.SYSTEM)
        || wanted.equals(FontPreferences.SERIF)
        || has(wanted);
  }

  /**
   * JavaFX gives some faces of a collection the metrics of something else: the line of a label in
   * Charter is eleven times as high as its letters (JavaFX 27, macOS 27). A text has these metrics
   * with the bounds that a label asks for, and not with its own.
   */
  static boolean isUsable(String family) {
    return USABLE.computeIfAbsent(
        family,
        name -> {
          Text line = new Text("Ag");
          line.setBoundsType(TextBoundsType.LOGICAL_VERTICAL_CENTER);
          line.setFont(Font.font(name, SIZE));
          return line.getLayoutBounds().getHeight() < 2 * SIZE;
        });
  }

  /** Returns the first of some families that there is. */
  static Optional<String> first(List<String> families) {
    List<String> all = Font.getFamilies();
    return families.stream().filter(all::contains).filter(Faces::isUsable).findFirst();
  }

  /** Returns the declaration of a face in a stylesheet. */
  static String declaration(String family) {
    return "-fx-font-family: \"" + family + "\";";
  }
}
