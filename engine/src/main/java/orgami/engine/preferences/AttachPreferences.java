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
          // Windows: programs, their parts, scripts and settings.
          "appref-ms",
          "application",
          "ax",
          "bas",
          "bat",
          "cmd",
          "com",
          "cpl",
          "diagcab",
          "diagcfg",
          "diagpkg",
          "dll",
          "drv",
          "exe",
          "gadget",
          "hta",
          "inf",
          "ins",
          "isp",
          "job",
          "js",
          "jse",
          "cjs",
          "mjs",
          "msc",
          "ocx",
          "pif",
          "ppkg",
          "ps1",
          "ps1xml",
          "psc1",
          "psd1",
          "psm1",
          "pssc",
          "cdxml",
          "msh",
          "msh1",
          "msh2",
          "reg",
          "scr",
          "sct",
          "shb",
          "shs",
          "sys",
          "theme",
          "themepack",
          "deskthemepack",
          "vb",
          "vbe",
          "vbs",
          "ws",
          "wsb",
          "wsc",
          "wsf",
          "wsh",
          "xbap",
          "ahk",
          "au3",
          // Installers and packages.
          "apk",
          "appinstaller",
          "appx",
          "appxbundle",
          "crx",
          "deb",
          "flatpak",
          "flatpakref",
          "flatpakrepo",
          "ipa",
          "mpkg",
          "msi",
          "msix",
          "msixbundle",
          "msp",
          "mst",
          "msu",
          "oxt",
          "pkg",
          "rpm",
          "snap",
          "udeb",
          "vsix",
          "xip",
          "xpi",
          // Disk images.
          "dmg",
          "img",
          "iso",
          "sparsebundle",
          "sparseimage",
          "toast",
          "vhd",
          "vhdx",
          // MacOS: programs, their parts, scripts and settings.
          "action",
          "app",
          "appex",
          "applescript",
          "bundle",
          "caction",
          "command",
          "component",
          "configprofile",
          "dylib",
          "fileloc",
          "framework",
          "kext",
          "mdimporter",
          "mobileconfig",
          "osax",
          "plugin",
          "prefpane",
          "qlgenerator",
          "saver",
          "scpt",
          "scptd",
          "service",
          "shortcut",
          "term",
          "terminal",
          "tool",
          "wflow",
          "workflow",
          "xpc",
          // Linux, and the scripts of every system.
          "appimage",
          "bash",
          "bin",
          "csh",
          "desktop",
          "elf",
          "fish",
          "kdelnk",
          "ksh",
          "lua",
          "out",
          "phar",
          "php",
          "phtml",
          "pl",
          "pm",
          "py",
          "pyc",
          "pyd",
          "pyo",
          "pyw",
          "pyz",
          "pyzw",
          "rb",
          "run",
          "sh",
          "so",
          "tcl",
          "tcsh",
          "tk",
          "zsh",
          // Links to something else.
          "afploc",
          "ftploc",
          "glk",
          "ica",
          "inetloc",
          "library-ms",
          "lnk",
          "mapimail",
          "rdp",
          "scf",
          "search-ms",
          "smbloc",
          "url",
          "vncloc",
          "webloc",
          "website",
          // Java.
          "class",
          "ear",
          "jar",
          "jmod",
          "jnlp",
          "war",
          // Office: macros, add-ins and queries.
          "accda",
          "accdb",
          "accde",
          "ade",
          "adp",
          "docm",
          "dotm",
          "dqy",
          "iqy",
          "mda",
          "mdb",
          "mde",
          "mdw",
          "odc",
          "oqy",
          "potm",
          "ppa",
          "ppam",
          "ppsm",
          "pptm",
          "rqy",
          "sldm",
          "slk",
          "vsdm",
          "vssm",
          "vstm",
          "wiz",
          "wll",
          "xla",
          "xlam",
          "xll",
          "xlm",
          "xlsb",
          "xlsm",
          "xltm",
          // Help and saved pages.
          "chm",
          "hlp",
          "mht",
          "mhtml");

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
