package orgami.app.views.preferences;

import java.util.stream.Stream;
import javafx.scene.Node;

/** What stands on a page, which shows some keys of the file and changes them. */
interface Section {
  Node node();

  /** Shows what the file says now, except where the user is writing. */
  void refresh();

  /** Takes note that the section is about to leave the window: fields lose the focus then. */
  void close();

  /** Returns this section and those in it. */
  default Stream<Section> all() {
    return Stream.of(this);
  }
}
