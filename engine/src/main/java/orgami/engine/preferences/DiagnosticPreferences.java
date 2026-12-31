package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code diagnostics}.
 *
 * @param notKeywords words in capitals that start headlines and are no task keywords: they are not
 *     reported as probable ones
 * @param off the names of the kinds of findings that are not listed, as {@link
 *     orgami.engine.diagnostics.Diagnostic.Kind#word} gives them; other names mean nothing
 */
public record DiagnosticPreferences(List<String> notKeywords, List<String> off) {
  public static final DiagnosticPreferences DEFAULTS =
      new DiagnosticPreferences(List.of(), List.of());

  public DiagnosticPreferences {
    notKeywords = List.copyOf(notKeywords);
    off = List.copyOf(off);
  }
}
