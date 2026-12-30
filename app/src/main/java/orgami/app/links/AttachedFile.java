package orgami.app.links;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Says which files a link may have the system open. A document is shown; a program would run, and
 * orgami never runs code from a link.
 */
public final class AttachedFile {
  /** What a system runs, or runs something for, when it is asked to open it. */
  private static final Set<String> PROGRAMS =
      Set.of(
          "action",
          "app",
          "appimage",
          "application",
          "applescript",
          "appref-ms",
          "bat",
          "chm",
          "cmd",
          "com",
          "command",
          "cpl",
          "csh",
          "desktop",
          "dmg",
          "exe",
          "fish",
          "gadget",
          "hta",
          "inetloc",
          "inf",
          "iso",
          "jar",
          "jnlp",
          "js",
          "jse",
          "ksh",
          "lnk",
          "mobileconfig",
          "mpkg",
          "msc",
          "msi",
          "msix",
          "msp",
          "pif",
          "pkg",
          "ps1",
          "psm1",
          "py",
          "pyw",
          "rb",
          "reg",
          "run",
          "scf",
          "scpt",
          "scptd",
          "scr",
          "settingcontent-ms",
          "sh",
          "shortcut",
          "terminal",
          "tool",
          "url",
          "vb",
          "vbe",
          "vbs",
          "webloc",
          "workflow",
          "ws",
          "wsf",
          "wsh",
          "zsh");

  private AttachedFile() {}

  /**
   * Whether a file is one that the system shows: a regular one that has an extension, and not that
   * of a program. Without an extension nobody knows what the system does with it.
   */
  public static boolean isDocument(Path file) {
    // Windows leaves out the dots and the blanks at the end of a name.
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot > 0
        && dot < name.length() - 1
        && name.strip().equals(name)
        && !PROGRAMS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))
        && Files.isRegularFile(file);
  }
}
