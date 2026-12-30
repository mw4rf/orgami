package orgami.engine.preferences;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Section {@code attach}: the files that {@code attachment:} links name.
 *
 * @param directory as {@code org-attach-id-dir}: the folder that has those of the entries with an
 *     identifier; a relative one starts from the folder of each file
 * @param openExtensions extensions, beside those of {@link #DOCUMENTS}, of the files that the
 *     system may open
 */
public record AttachPreferences(String directory, List<String> openExtensions) {
  public static final AttachPreferences DEFAULTS = new AttachPreferences("data", List.of());

  /** The extensions of files that every system shows and that run nothing by themselves. */
  public static final Set<String> DOCUMENTS =
      Set.of(
          "pdf", "txt", "md", "csv", "tsv", "log", "rtf", "png", "jpg", "jpeg", "gif", "bmp", "tif",
          "tiff", "webp", "heic", "odt", "ods", "odp", "docx", "xlsx", "pptx", "epub", "mp3", "m4a",
          "wav", "flac", "ogg", "mp4", "m4v", "mov", "mkv", "webm", "ics", "vcf", "eml");

  /**
   * Extensions of programs, of scripts and of what leads to them. This list is never complete, and
   * nothing is opened for not being in it: it only keeps the user from allowing one of them.
   */
  public static final Set<String> PROGRAMS =
      Set.of(
          "action",
          "apk",
          "app",
          "appimage",
          "application",
          "applescript",
          "appref-ms",
          "bash",
          "bat",
          "chm",
          "class",
          "cmd",
          "com",
          "command",
          "cpl",
          "csh",
          "deb",
          "desktop",
          "diagcab",
          "dmg",
          "docm",
          "dotm",
          "exe",
          "fileloc",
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
          "library-ms",
          "lnk",
          "mobileconfig",
          "mpkg",
          "msc",
          "msi",
          "msix",
          "msp",
          "msu",
          "osax",
          "php",
          "pif",
          "pkg",
          "pl",
          "potm",
          "ppam",
          "ppsm",
          "pptm",
          "prefpane",
          "ps1",
          "ps1xml",
          "psm1",
          "py",
          "pyw",
          "rb",
          "reg",
          "rpm",
          "run",
          "scf",
          "scpt",
          "scptd",
          "scr",
          "sct",
          "search-ms",
          "service",
          "sh",
          "shortcut",
          "terminal",
          "tool",
          "url",
          "vb",
          "vbe",
          "vbs",
          "webloc",
          "wflow",
          "workflow",
          "ws",
          "wsc",
          "wsf",
          "wsh",
          "xbap",
          "xlam",
          "xlsb",
          "xlsm",
          "xltm",
          "zsh");

  private static final Pattern EXTENSION = Pattern.compile("[a-z0-9_+-]{1,16}");

  public AttachPreferences {
    openExtensions = List.copyOf(openExtensions);
  }

  /** Whether a text can be an extension: in lower case and without its dot. */
  public static boolean isExtension(String text) {
    return EXTENSION.matcher(text).matches();
  }

  /** Whether the system may open the files with an extension, which is in lower case. */
  public boolean opens(String extension) {
    return !PROGRAMS.contains(extension)
        && (DOCUMENTS.contains(extension) || openExtensions.contains(extension));
  }
}
