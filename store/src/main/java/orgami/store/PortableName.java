package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rule for the name of a file that orgami makes. The files of a workspace go from one machine
 * to another, so that a new one has a name that Windows, macOS and Linux all take, whatever the
 * system at hand. It is for new files only: one that is there keeps its name.
 */
public final class PortableName {
  /** The longest name, in bytes of UTF-8, which is how Linux counts. */
  public static final int LONGEST = 255;

  /** What is wrong with a name. */
  public enum Reason {
    CHARACTER,
    CONTROL_CHARACTER,
    /** Windows gives it to a device, with any extension and in any letter case. */
    RESERVED,
    /** Windows drops the dots and blanks at the end. */
    END,
    TOO_LONG
  }

  /**
   * The first thing that is wrong.
   *
   * @param what the character or the reserved word, as the name has it; else empty
   */
  public record Problem(Reason reason, String what) {
    public Problem {
      Objects.requireNonNull(reason);
      Objects.requireNonNull(what);
    }

    /** Leaves out what may come from a title. */
    @Override
    public String toString() {
      return "Problem[" + reason + "]";
    }
  }

  private static final Pattern DEVICE =
      Pattern.compile(
          "(CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|(?:COM|LPT)[0-9\u00b9\u00b2\u00b3])( *(?:[.:].*)?)",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  /** The colon is among them: behind it is the name of a hidden stream of the file. */
  private static final Pattern CHARACTER = Pattern.compile("[<>:\"/\\\\|?*]");

  private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x1f\\x7f]");

  private PortableName() {}

  /** Returns what is wrong with the name of a file, without its folders; nothing if all take it. */
  public static Optional<Problem> problem(String name) {
    Matcher character = CHARACTER.matcher(name);
    if (character.find()) {
      return Optional.of(new Problem(Reason.CHARACTER, character.group()));
    }
    if (CONTROL.matcher(name).find()) {
      return Optional.of(new Problem(Reason.CONTROL_CHARACTER, ""));
    }
    Matcher device = DEVICE.matcher(name);
    if (device.matches()) {
      return Optional.of(new Problem(Reason.RESERVED, device.group(1)));
    }
    if (name.endsWith(".") || name.endsWith(" ")) {
      return Optional.of(new Problem(Reason.END, ""));
    }
    return name.getBytes(StandardCharsets.UTF_8).length > LONGEST
        ? Optional.of(new Problem(Reason.TOO_LONG, ""))
        : Optional.empty();
  }

  /**
   * Tells whether two paths are of one directory, with names that some file system takes for the
   * same: they differ at most by the letter case, or by how an accent is written.
   */
  public static boolean alike(Path one, Path other) {
    return FileNames.alike(one, other);
  }

  /**
   * Returns a name made of a title with {@code _} after the word that Windows reserves, always the
   * same: {@code con_.org} for {@code con.org}. Any other name stays as it is.
   */
  public static String withoutDevice(String name) {
    Matcher device = DEVICE.matcher(name);
    return device.matches() ? device.group(1) + "_" + device.group(2) : name;
  }
}
