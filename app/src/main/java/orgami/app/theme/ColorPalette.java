package orgami.app.theme;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;

/**
 * The colours that a file of the user gives to the tokens of orgami.css, for the light and for the
 * dark appearance. Only the tokens are read; whatever else the file has is left out, since a
 * palette changes nothing but colours. Immutable.
 */
public final class ColorPalette {
  private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
  private static final String PREFIX = "-og-";
  private static final String ROOT = ".root";
  private static final String LIGHT = "@media(prefers-color-scheme:light)";
  private static final String DARK = "@media(prefers-color-scheme:dark)";

  /** A colour with its number sign, a name, or a function; {@link Color#web} takes others too. */
  private static final Pattern WRITTEN =
      Pattern.compile("#[0-9a-f]+|(?![0-9a-f]+$)[a-z]+|[a-z]+\\([^()]*\\)");

  /**
   * The first rule of orgami.css has them; what is after the second appearance is none of them.
   * They do not change while the application runs.
   */
  private static final class Tokens {
    static final List<String> NAMES = names(Theme.tokens());

    private static List<String> names(String css) {
      return List.copyOf(read(css.substring(0, css.indexOf("@media"))).light.keySet());
    }
  }

  /**
   * A token that has no colour.
   *
   * @param dark in which appearance
   */
  public record Lack(String token, boolean dark) {}

  private final Map<String, String> light;
  private final Map<String, String> dark;

  private ColorPalette(Map<String, String> light, Map<String, String> dark) {
    this.light = light;
    this.dark = dark;
  }

  /** Returns the names of the tokens, in the order of orgami.css. */
  public static List<String> tokens() {
    return Tokens.NAMES;
  }

  /** Reads the text of a file. Total: what is missing is in {@link #lack}. */
  public static ColorPalette read(String css) {
    Map<String, String> light = new LinkedHashMap<>();
    Map<String, String> dark = new LinkedHashMap<>();
    rules(
        COMMENT.matcher(css).replaceAll(" "),
        (head, body) -> {
          switch (head) {
            case ROOT -> declarations(body, light);
            case LIGHT -> rules(body, (inner, tokens) -> root(inner, tokens, light));
            case DARK -> rules(body, (inner, tokens) -> root(inner, tokens, dark));
            default -> {}
          }
        });
    return new ColorPalette(light, dark);
  }

  /** Gives the head of each rule, without its spaces, and what is between its braces. */
  private static void rules(String css, BiConsumer<String, String> found) {
    int start = 0;
    int open = css.indexOf('{');
    while (open >= 0) {
      int end = open + 1;
      for (int depth = 1; end < css.length() && depth > 0; end++) {
        depth += css.charAt(end) == '{' ? 1 : css.charAt(end) == '}' ? -1 : 0;
      }
      String head = css.substring(start, open);
      // A line such as @charset ends with a semicolon.
      head = head.substring(head.lastIndexOf(';') + 1);
      found.accept(
          head.replaceAll("\\s", "").toLowerCase(Locale.ROOT), css.substring(open + 1, end));
      start = end;
      open = css.indexOf('{', start);
    }
  }

  private static void root(String head, String body, Map<String, String> tokens) {
    if (head.equals(ROOT)) {
      declarations(body, tokens);
    }
  }

  private static void declarations(String body, Map<String, String> tokens) {
    for (String declaration : body.replace("}", "").split(";")) {
      int colon = declaration.indexOf(':');
      if (colon > 0) {
        String name = declaration.substring(0, colon).strip();
        if (name.startsWith(PREFIX)) {
          tokens.put(name, declaration.substring(colon + 1).strip().toLowerCase(Locale.ROOT));
        }
      }
    }
  }

  /** Returns the first token without a colour, the light appearance first; none if all have one. */
  public Optional<Lack> lack() {
    return lack(light, false).or(() -> lack(dark, true));
  }

  private static Optional<Lack> lack(Map<String, String> tokens, boolean dark) {
    return tokens().stream()
        .filter(token -> color(tokens, token).isEmpty())
        .findFirst()
        .map(token -> new Lack(token, dark));
  }

  /** Follows a token that has the colour of another one, but in no circle. */
  private static Optional<Color> color(Map<String, String> tokens, String token) {
    Map<String, String> left = new HashMap<>(tokens);
    String value = left.remove(token);
    while (value != null && value.startsWith(PREFIX)) {
      value = tokens().contains(value) ? left.remove(value) : null;
    }
    if (value == null || !WRITTEN.matcher(value).matches()) {
      return Optional.empty();
    }
    try {
      return Optional.of(Color.web(value));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /**
   * Returns the address of a stylesheet that has these colours and nothing else: it is written
   * again from them, so that no other text of the file reaches the window.
   *
   * @throws IllegalStateException if there is a {@link #lack}
   */
  public String sheet() {
    lack()
        .ifPresent(lack -> {
          throw new IllegalStateException("No colour for " + lack);
        });
    return Theme.address(
        (rule(light) + "@media (prefers-color-scheme: dark) {\n" + rule(dark) + "}\n")
            .getBytes(StandardCharsets.UTF_8));
  }

  private static String rule(Map<String, String> tokens) {
    StringBuilder rule = new StringBuilder(ROOT + " {\n");
    for (String token : tokens()) {
      String value = tokens.get(token);
      rule.append(token)
          .append(": ")
          // What follows another token still does if the stylesheet of the user changes that one.
          .append(
              value.startsWith(PREFIX)
                  ? value
                  : color(tokens, token).orElseThrow().toString().replace("0x", "#"))
          .append(";\n");
    }
    return rule.append("}\n").toString();
  }
}
