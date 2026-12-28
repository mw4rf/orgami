package orgami.app.spike.editor;

import javafx.scene.Node;
import javafx.scene.layout.Region;
import orgami.app.spike.editor.text.TextPoint;

/**
 * What the prototype asks of an editor component. Places are always places of the document, folded
 * or not. To be used on the JavaFX Application Thread.
 */
public interface OrgEditor {
  Region view();

  /** The node that takes the focus and receives the keys and the input method events. */
  Node keyTarget();

  void load(String text);

  String text();

  int lineCount();

  String line(int index);

  TextPoint anchor();

  TextPoint caret();

  /** Selects a range and shows the caret, opening the fold that hides one of its ends. */
  void select(TextPoint anchor, TextPoint caret);

  default void moveTo(TextPoint point) {
    select(point, point);
  }

  /** Replaces a range as one step of the undo history, opening the folds that hide its ends. */
  void replace(TextPoint start, TextPoint end, String text);

  void undo();

  void redo();

  /** Hides the lines after {@code header} up to {@code last}. */
  void fold(int header, int last);

  void unfold(int header);

  boolean isHidden(int line);

  /** Shows the caret as a block over the next character instead of a bar. */
  void setBlockCaret(boolean block);
}
