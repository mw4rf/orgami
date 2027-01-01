package orgami.app.shell;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import orgami.app.session.Keeper;
import orgami.engine.preferences.PreferencePath;

/** The two files in which the window is found again, for an export and an import of settings. */
record WindowKeeper(StateFile state, PlacesFile places) implements Keeper {
  @Override
  public void pinned(List<String> pinned) throws IOException {
    places.keepPinnedTexts(pinned);
    require(places.flush());
  }

  @Override
  public void arrangement(Map<PreferencePath, Object> values) throws IOException {
    state.keep(values);
    require(state.flush());
  }

  @Override
  public void writeWhatWaits() {
    state.flush();
    places.flush();
  }

  private static void require(boolean written) throws IOException {
    if (!written) {
      throw new IOException("not written");
    }
  }
}
