package orgami.app.platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The messages that some headers of Objective-C declare. It reads text and no more.
 *
 * <p><b>Understood:</b> the interfaces of classes, their categories and the class that they inherit
 * from, with parameters in angle brackets; in them, methods of the class and of an instance,
 * properties of both, a getter of another name, and marks of availability at the end. Both sides of
 * an {@code #if} count.
 *
 * <p><b>Not understood, hence not declared:</b> what only a protocol declares, a property that is a
 * block, the second of two properties in one declaration, and the setter of a property. A message
 * is then missing here that is there; none is here that no header has.
 */
final class AppleHeaders {
  private static final String PARENTHESES = "\\((?:[^()]|\\((?:[^()]|\\([^()]*\\))*\\))*\\)";

  private static final Pattern COMMENT_OR_TEXT =
      Pattern.compile("//[^\\n]*|/\\*.*?\\*/|\"(?:\\\\.|[^\"\\\\\\n])*\"", Pattern.DOTALL);
  private static final Pattern DIRECTIVE =
      Pattern.compile("^[ \\t]*#(?:\\\\\\r?\\n|[^\\n])*", Pattern.MULTILINE);
  private static final Pattern INTERFACE =
      Pattern.compile(
          "@interface\\s+(\\w+)\\s*(?:<[^>]*>)?\\s*(?::\\s*(\\w+))?(.*?)@end", Pattern.DOTALL);
  private static final Pattern METHOD =
      Pattern.compile("^\\s*([-+])\\s*" + PARENTHESES + "([^;{]*)[;{]", Pattern.MULTILINE);
  private static final Pattern PART =
      Pattern.compile("\\s*(\\w*)\\s*:\\s*(?:" + PARENTHESES + ")?\\s*\\w+");
  private static final Pattern PROPERTY =
      Pattern.compile("@property\\s*(" + PARENTHESES + ")?([^;]*);");
  private static final Pattern GETTER = Pattern.compile("\\bgetter\\s*=\\s*(\\w+)");
  private static final Pattern OF_CLASS = Pattern.compile("\\bclass\\b");

  /** A mark of availability: a word with an underscore, which no property here has. */
  private static final Pattern MARK =
      Pattern.compile("\\b[A-Za-z]*_\\w+\\s*(?:" + PARENTHESES + ")?\\s*$");

  private static final Pattern NAME = Pattern.compile("^.*\\W(\\w+)\\s*$", Pattern.DOTALL);

  private final Map<String, String> parents = new HashMap<>();
  private final Map<String, Set<String>> messages = new HashMap<>();

  /** Reads the headers that are in some directories, not below them. */
  static AppleHeaders in(List<Path> directories) throws IOException {
    AppleHeaders headers = new AppleHeaders();
    for (Path directory : directories) {
      List<Path> files;
      try (Stream<Path> all = Files.list(directory)) {
        files = all.filter(file -> file.toString().endsWith(".h")).toList();
      }
      for (Path file : files) {
        headers.read(Files.readString(file, StandardCharsets.ISO_8859_1));
      }
    }
    return headers;
  }

  void read(String header) {
    String text =
        COMMENT_OR_TEXT
            .matcher(header)
            .replaceAll(found -> found.group().startsWith("\"") ? "\"\"" : " ");
    Matcher type = INTERFACE.matcher(DIRECTIVE.matcher(text).replaceAll(""));
    while (type.find()) {
      if (type.group(2) != null) {
        parents.put(type.group(1), type.group(2));
      }
      Set<String> own = messages.computeIfAbsent(type.group(1), _ -> new HashSet<>());
      METHOD.matcher(type.group(3)).results().forEach(found -> own.add(method(found)));
      PROPERTY.matcher(type.group(3)).results().forEach(found -> property(found, own));
    }
  }

  private static String method(MatchResult found) {
    String rest = found.group(2);
    Matcher part = PART.matcher(rest);
    StringBuilder selector = new StringBuilder();
    while (part.lookingAt()) {
      selector.append(part.group(1)).append(':');
      part.region(part.end(), rest.length());
    }
    if (selector.isEmpty()) {
      selector.append(rest.strip().split("\\W", 2)[0]);
    }
    return found.group(1) + selector;
  }

  private static void property(MatchResult found, Set<String> messages) {
    String attributes = found.group(1) == null ? "" : found.group(1);
    String kind = OF_CLASS.matcher(attributes).find() ? "+" : "-";
    Matcher getter = GETTER.matcher(attributes);
    if (getter.find()) {
      messages.add(kind + getter.group(1));
      return;
    }
    String rest = found.group(2);
    for (Matcher mark = MARK.matcher(rest); mark.find(); mark = MARK.matcher(rest)) {
      rest = rest.substring(0, mark.start());
    }
    Matcher name = NAME.matcher(rest);
    if (name.matches()) {
      messages.add(kind + name.group(1));
    }
  }

  /** Whether a class, or one that it inherits from, declares a message. */
  boolean declares(String type, String selector, boolean ofClass) {
    String message = (ofClass ? "+" : "-") + selector;
    for (String next = type; next != null; next = parents.get(next)) {
      if (messages.getOrDefault(next, Set.of()).contains(message)) {
        return true;
      }
    }
    return false;
  }
}
