package orgami.app.links;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import orgami.engine.index.FileIndex;

/**
 * Says whether any file of a workspace may have a link to an entry or to a file: if none has, there
 * is nothing to index. It may say yes in vain, never no. Immutable; a file is looked at once.
 */
final class InnerLinks {
  private static final Pattern ABBREVIATION =
      Pattern.compile("#\\+link:", Pattern.CASE_INSENSITIVE);

  static final InnerLinks NONE = new InnerLinks(Map.of());

  /** By the index of the file, which has no equality but identity. */
  private final Map<FileIndex, Boolean> files;

  private InnerLinks(Map<FileIndex, Boolean> files) {
    this.files = files;
  }

  InnerLinks update(Collection<FileIndex> all) {
    Map<FileIndex, Boolean> now = new IdentityHashMap<>();
    for (FileIndex file : all) {
      Boolean known = files.get(file);
      now.put(
          file,
          known != null ? known : mayHaveOne(file.outline().file().document().source().text()));
    }
    return new InnerLinks(now);
  }

  boolean any() {
    return files.containsValue(true);
  }

  /** Looks for two brackets, unless an address of the web follows, and for the types of Org. */
  static boolean mayHaveOne(String text) {
    for (int at = text.indexOf("[["); at >= 0; at = text.indexOf("[[", at + 2)) {
      if (!text.startsWith("https://", at + 2) && !text.startsWith("http://", at + 2)) {
        return true;
      }
    }
    if (ABBREVIATION.matcher(text).find()) {
      // Any word may lead anywhere.
      return true;
    }
    for (int at = text.indexOf(':'); at >= 0; at = text.indexOf(':', at + 1)) {
      if (at + 1 < text.length()
          && !Character.isWhitespace(text.charAt(at + 1))
          && (endsWith(text, at, "id") || endsWith(text, at, "file") || isFileType(text, at))) {
        return true;
      }
    }
    return false;
  }

  private static boolean endsWith(String text, int end, String type) {
    return text.regionMatches(true, end - type.length(), type, 0, type.length());
  }

  /** The types that name a program too, such as {@code file+emacs}. */
  private static boolean isFileType(String text, int end) {
    int start = end;
    while (start > 0 && Character.isLetter(text.charAt(start - 1))) {
      start--;
    }
    return start > 0 && text.charAt(start - 1) == '+' && endsWith(text, start - 1, "file");
  }
}
