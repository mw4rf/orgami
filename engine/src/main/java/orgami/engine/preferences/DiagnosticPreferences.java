package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code diagnostics}.
 *
 * @param notKeywords words in capitals that start headlines and are no task keywords: they are not
 *     reported as probable ones
 */
public record DiagnosticPreferences(List<String> notKeywords) {
  public static final DiagnosticPreferences DEFAULTS = new DiagnosticPreferences(List.of());

  public DiagnosticPreferences {
    notKeywords = List.copyOf(notKeywords);
  }
}
