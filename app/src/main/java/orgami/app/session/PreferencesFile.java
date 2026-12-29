package orgami.app.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.PreferencesEditor;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.preferences.ViewPreferences;
import orgami.store.ApplicationFile;

/** The file {@code preferences.toml} of the application directory. For one thread. */
final class PreferencesFile {
  private static final PreferencePath ROOTS = PreferencePath.of("workspace", "roots");

  private final ApplicationFile file;
  private final PreferencesReader reader = new PreferencesReader();

  /** The content that was last read or written here, by which a change of others is known. */
  private Optional<byte[]> known = Optional.empty();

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

  /** Returns the content as it is now, without taking note of it. */
  Optional<byte[]> peek() throws IOException {
    return file.read();
  }

  /** Whether a content is the one that was last read or written here. */
  boolean isKnown(Optional<byte[]> content) {
    return same(content, known);
  }

  static boolean same(Optional<byte[]> a, Optional<byte[]> b) {
    return Arrays.equals(a.orElse(null), b.orElse(null));
  }

  Loaded read() throws IOException {
    Optional<byte[]> content = file.read();
    known = content;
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
        byte[] after = text.getBytes(StandardCharsets.UTF_8);
        file.write(after, before);
        known = Optional.of(after);
        yield loaded(result, text);
      }
      case PreferencesEdit.Refused(String reason, _) -> throw new IOException(reason);
    };
  }

  /**
   * Adds a view at the end of the file as it is now, and changes nothing else.
   *
   * @throws IOException if nothing was written; the message says why and holds no content
   */
  Loaded addView(ViewPreferences view) throws IOException {
    Optional<byte[]> before = file.read();
    PreferencesResult former =
        before
            .map(reader::read)
            .orElseGet(() -> new PreferencesResult(Preferences.DEFAULTS, List.of()));
    if (former.hasErrors()) {
      throw new IOException(file.path() + " has errors");
    }
    List<ViewPreferences> wanted = new ArrayList<>(former.preferences().views());
    wanted.add(view);
    String text = ViewText.appended(before.map(this::text).orElse(""), view);
    PreferencesResult result = reader.read(text);
    if (result.hasErrors() || !result.preferences().views().equals(wanted)) {
      throw new IOException("the views of " + file.path() + " are written in another way");
    }
    byte[] after = text.getBytes(StandardCharsets.UTF_8);
    file.write(after, before);
    known = Optional.of(after);
    return loaded(result, text);
  }

  private String text(byte[] content) {
    return new String(content, StandardCharsets.UTF_8);
  }
}
