package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Node;

/** What stands on a page, which shows some keys of the file and changes them. */
interface Section {
  Node node();

  /** Shows what the file says now, except where the user is writing. */
  void refresh();

  /** Takes note that the section is about to leave the window: fields lose the focus then. */
  void close();

  /**
   * Shows only what the file sets, or everything again; to be called after each {@link #refresh}.
   *
   * @return whether something is left to see
   */
  default boolean filter(boolean changedOnly) {
    show(node(), !changedOnly);
    return !changedOnly;
  }

  /**
   * Returns where a setting is edited here; for one of an item of an empty list, where an item is
   * added.
   */
  default Optional<Spot> spot(Setting setting) {
    return Optional.empty();
  }

  /**
   * A place that a search leads to.
   *
   * @param node what is scrolled to
   * @param control what has the focus then
   */
  record Spot(Node node, Node control) {}

  /** Shows a node, or takes it out of the page with its room. */
  static void show(Node node, boolean shown) {
    node.setVisible(shown);
    if (!node.managedProperty().isBound()) {
      node.setManaged(shown);
    }
  }

  /** Filters several sections; returns whether one of them has something left. */
  static boolean filter(List<Section> sections, boolean changedOnly) {
    boolean any = false;
    for (Section section : sections) {
      any |= section.filter(changedOnly);
    }
    return any;
  }

  /** Returns this section and those in it. */
  default Stream<Section> all() {
    return Stream.of(this);
  }
}
