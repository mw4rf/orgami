package orgami.app.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.PreferencesEditor;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.store.ApplicationFile;

/** The file {@code preferences.toml} of the application directory. For one thread. */
final class PreferencesFile {
  private static final PreferencePath ROOTS = PreferencePath.of("workspace", "roots");

  private final ApplicationFile file;
  private final PreferencesReader reader = new PreferencesReader();

  PreferencesFile(Path dataDirectory) {
    file = new ApplicationFile(dataDirectory.resolve("preferences.toml"));
  }

  /**
   * What the file says.
   *
   * @param roots the folders that the file itself names. The default of the engine is no folder
   *     that the user has chosen, so it is never opened.
   */
  record Loaded(PreferencesResult result, Optional<List<String>> roots) {}

  Loaded read() throws IOException {
    Optional<byte[]> content = file.read();
    if (content.isEmpty()) {
      return new Loaded(new PreferencesResult(Preferences.DEFAULTS, List.of()), Optional.empty());
    }
    return loaded(reader.read(content.get()), text(content.get()));
  }

  private Loaded loaded(PreferencesResult result, String text) {
    return new Loaded(
        result,
        !result.hasErrors() && reader.isSet(text, ROOTS)
            ? Optional.of(result.preferences().workspace().roots())
            : Optional.empty());
  }

  /**
   * Replaces the folders and nothing else in the file as it is now.
   *
   * @throws IOException if nothing was written; the message says why and holds no content
   */
  Loaded saveRoots(List<Path> roots) throws IOException {
    Optional<byte[]> before = file.read();
    if (before.isPresent() && reader.read(before.get()).hasErrors()) {
      throw new IOException(file.path() + " has errors");
    }
    List<String> written = roots.stream().map(Path::toString).toList();
    return switch (new PreferencesEditor().set(before.map(this::text).orElse(""), ROOTS, written)) {
      case PreferencesEdit.Done(String text, PreferencesResult result) -> {
        file.write(text.getBytes(StandardCharsets.UTF_8), before);
        yield loaded(result, text);
      }
      case PreferencesEdit.Refused(String reason, _) -> throw new IOException(reason);
    };
  }

  private String text(byte[] content) {
    return new String(content, StandardCharsets.UTF_8);
  }
}
