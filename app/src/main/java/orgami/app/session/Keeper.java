package orgami.app.session;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import orgami.engine.preferences.PreferencePath;

/**
 * What keeps the pinned files and the arrangement of the window, which a window that runs has in
 * memory too: an import of settings gives them to it, as the window would write over the files.
 * What it is given applies when orgami is opened again. Called on the thread of the session, never
 * on the JavaFX Application Thread.
 */
public interface Keeper {
  /**
   * Replaces the pinned files for the next start, whatever the window pins until then.
   *
   * @param places each how it is opened, a space and a path of this computer, without {@code ~/}
   * @throws IOException if they are not written. They may still be later, with what the window has
   *     to write.
   */
  void pinned(List<String> places) throws IOException;

  /**
   * Replaces the arrangement as a whole for the next start, whatever the window wants until then: a
   * key of {@link orgami.engine.settings.file.Arrangement} without a value returns to its default.
   *
   * @throws IOException as for {@link #pinned}
   */
  void arrangement(Map<PreferencePath, Object> values) throws IOException;

  /**
   * Writes now what the window would write soon, before it returns. What cannot be written is
   * logged, and the files stay as they are.
   */
  void writeWhatWaits();
}
