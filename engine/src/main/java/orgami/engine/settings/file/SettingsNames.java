package orgami.engine.settings.file;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import orgami.store.PortableName;

/**
 * The rule for the names that a settings file gives to files. Such a file may come from anyone, so
 * that a name of it never leads out of a directory and is one that Windows, macOS and Linux take.
 */
public final class SettingsNames {
  /** The ending of the file of a palette, which its name leaves out, and of a stylesheet. */
  public static final String ENDING = ".css";

  /** The longest name, in characters (code points). */
  public static final int LONGEST = 100;

  private SettingsNames() {}

  /** Tells whether a palette may have this name, which is that of its file without the ending. */
  public static boolean isPalette(String name) {
    return isPlain(name) && PortableName.problem(name + ENDING).isEmpty();
  }

  /** Tells whether the file of a stylesheet may have this name, which has the ending. */
  public static boolean isStylesheet(String name) {
    return isPlain(name) && name.endsWith(ENDING);
  }

  /**
   * Tells whether two palettes would be one file on some system: their names differ at most by the
   * letter case, or by how an accent is written.
   */
  public static boolean alike(String one, String other) {
    return folded(one).equals(folded(other));
  }

  /**
   * As {@link PortableName#alike}, which takes paths: a system whose locale is not UTF-8 makes none
   * of some names. The upper case first: some letters have the same one and not the same lower
   * case.
   */
  private static String folded(String name) {
    return Normalizer.normalize(
        name.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
  }

  private static boolean isPlain(String name) {
    return !name.isEmpty()
        && name.codePointCount(0, name.length()) <= LONGEST
        && !name.startsWith(".")
        && name.chars().noneMatch(Character::isISOControl)
        && isUnicode(name)
        && PortableName.problem(name).isEmpty();
  }

  /** Tells whether UTF-8 can express a text: it has no half of a surrogate pair. */
  static boolean isUnicode(String text) {
    return StandardCharsets.UTF_8.newEncoder().canEncode(text);
  }
}
