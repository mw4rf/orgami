package orgami.store;

import java.nio.file.Path;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;

/**
 * Computes the settings a file is parsed with, from its path and its decoded text. Called on the
 * loading threads, several at a time.
 */
@FunctionalInterface
public interface SyntaxResolver {
  /** Org's own defaults for every file. */
  SyntaxResolver DEFAULTS = (file, text) -> SyntaxSettings.DEFAULTS;

  SyntaxSettings settingsOf(Path file, SourceText text);
}
