package orgami.app.views;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import orgami.engine.preferences.InspectorPreferences.Section;

/**
 * The parts of a form of the inspector that the user wants, in their order. A part that is left out
 * is not in the window at all, so that neither the keyboard nor a screen reader comes to it.
 *
 * <p>A command that needs such a part, as Set State does, has it back until another entry is shown.
 */
final class InspectorSections {
  private final Pane content;

  /** What is above the parts, whatever is wanted. */
  private final List<Node> head;

  private final Map<Section, List<Node>> parts;

  private List<Section> wanted = List.of(Section.values());

  /** Those that a command has brought back. */
  private final Set<Section> opened = EnumSet.noneOf(Section.class);

  /**
   * @param parts those that the form has; the others are never there
   */
  InspectorSections(Pane content, List<Node> head, Map<Section, List<Node>> parts) {
    this.content = content;
    this.head = head;
    this.parts = parts;
    arrange();
  }

  /** Shows what the preferences want. */
  void show(List<Section> sections) {
    wanted = sections;
    arrange();
  }

  boolean isShown(Section section) {
    return wanted.contains(section) || opened.contains(section);
  }

  /** Shows a part that something is done in. */
  void open(Section section) {
    if (!isShown(section)) {
      opened.add(section);
      arrange();
      if (content.getScene() != null) {
        // What has no place yet can open no menu.
        content.getScene().getRoot().applyCss();
        content.getScene().getRoot().layout();
      }
    }
  }

  /** Takes away again what a command has brought back, with the next {@link #show}. */
  void forgetOpened() {
    opened.clear();
  }

  private void arrange() {
    List<Node> nodes = new ArrayList<>(head);
    // First, where the user looks for it.
    opened.stream()
        .filter(section -> !wanted.contains(section))
        .forEach(section -> nodes.addAll(parts.getOrDefault(section, List.of())));
    wanted.forEach(section -> nodes.addAll(parts.getOrDefault(section, List.of())));
    if (!content.getChildren().equals(nodes)) {
      content.getChildren().setAll(nodes);
    }
  }
}
