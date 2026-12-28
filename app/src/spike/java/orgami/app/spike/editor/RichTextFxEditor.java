package orgami.app.spike.editor;

import java.util.Collection;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.Caret.CaretVisibility;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.SelectionImpl;
import org.fxmisc.richtext.model.PlainTextChange;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;
import org.fxmisc.richtext.model.TwoDimensional.Bias;
import org.fxmisc.richtext.model.TwoDimensional.Position;
import orgami.app.spike.editor.text.OrgToken;
import orgami.app.spike.editor.text.OrgTokenizer;
import orgami.app.spike.editor.text.TextPoint;

/** Editor on the {@code CodeArea} of RichTextFX, with its own folding and undo history. */
final class RichTextFxEditor implements OrgEditor {
  private final CodeArea area = new ComposingCodeArea();
  private final VirtualizedScrollPane<CodeArea> view = new VirtualizedScrollPane<>(area);
  private final SelectionImpl<Collection<String>, String, Collection<String>> block =
      new SelectionImpl<>("block-caret", area, path -> path.getStyleClass().add("block-caret"));
  private boolean blockCaret;

  /**
   * The control handles input method events only where JavaFX says it supports input methods, which
   * the headless platform does not. This class calls the same code there, for the tests.
   */
  private static final class ComposingCodeArea extends CodeArea {
    ComposingCodeArea() {
      if (getOnInputMethodTextChanged() == null) {
        setOnInputMethodTextChanged(this::handleInputMethodEvent);
      }
    }
  }

  RichTextFxEditor() {
    area.getStyleClass().add("org-editor");
    area.setWrapText(true);
    area.addSelection(block);
    area.multiPlainChanges().subscribe(changes -> changes.forEach(this::restyle));
    area.caretPositionProperty().addListener((property, before, after) -> placeBlock());
  }

  @Override
  public Region view() {
    return view;
  }

  @Override
  public Node keyTarget() {
    return area;
  }

  @Override
  public void load(String text) {
    area.replaceText(text);
    area.getUndoManager().forgetHistory();
    moveTo(TextPoint.START);
  }

  @Override
  public String text() {
    return area.getText();
  }

  @Override
  public int lineCount() {
    return area.getParagraphs().size();
  }

  @Override
  public String line(int index) {
    return area.getText(index);
  }

  @Override
  public TextPoint anchor() {
    Position position = area.offsetToPosition(area.getAnchor(), Bias.Forward);
    return new TextPoint(position.getMajor(), position.getMinor());
  }

  @Override
  public TextPoint caret() {
    return new TextPoint(area.getCurrentParagraph(), area.getCaretColumn());
  }

  @Override
  public void select(TextPoint anchor, TextPoint caret) {
    reveal(anchor.line());
    reveal(caret.line());
    area.selectRange(anchor.line(), anchor.column(), caret.line(), caret.column());
    area.requestFollowCaret();
  }

  @Override
  public void replace(TextPoint start, TextPoint end, String text) {
    reveal(start.line());
    reveal(end.line());
    area.getUndoManager().preventMerge();
    area.replaceText(start.line(), start.column(), end.line(), end.column(), text);
    area.getUndoManager().preventMerge();
  }

  @Override
  public void undo() {
    area.undo();
  }

  @Override
  public void redo() {
    area.redo();
  }

  @Override
  public void fold(int header, int last) {
    TextPoint caret = caret();
    area.foldParagraphs(header, last);
    // The control moves the caret to the start of the fold, wherever it was.
    if (!isHidden(caret.line())) {
      moveTo(caret);
    }
  }

  @Override
  public void unfold(int header) {
    if (header + 1 < lineCount() && isHidden(header + 1)) {
      area.unfoldParagraphs(header);
    }
  }

  @Override
  public boolean isHidden(int line) {
    return area.isFolded(line);
  }

  @Override
  public void setBlockCaret(boolean shown) {
    blockCaret = shown;
    placeBlock();
  }

  private void reveal(int line) {
    int header = line;
    while (header >= 0 && isHidden(header)) {
      header--;
    }
    if (header < line) {
      unfold(header);
    }
  }

  /**
   * The shape of the caret is private; a second selection of one character stands for the block.
   */
  private void placeBlock() {
    int caret = area.getCaretPosition();
    boolean atLineEnd =
        area.getCaretColumn() >= area.getParagraphLength(area.getCurrentParagraph());
    boolean shown = blockCaret && !atLineEnd;
    area.setShowCaret(shown ? CaretVisibility.OFF : CaretVisibility.AUTO);
    if (shown) {
      block.selectRange(caret, caret + 1);
    } else {
      block.deselect();
    }
  }

  private void restyle(PlainTextChange change) {
    int first = area.offsetToPosition(change.getPosition(), Bias.Forward).getMajor();
    int last = area.offsetToPosition(change.getInsertionEnd(), Bias.Forward).getMajor();
    StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
    for (int line = first; line <= last; line++) {
      addStyles(spans, line, line < last ? 1 : 0);
    }
    StyleSpans<Collection<String>> styles = spans.create();
    if (styles.length() > 0) {
      area.setStyleSpans(first, 0, styles);
    }
  }

  private void addStyles(StyleSpansBuilder<Collection<String>> spans, int line, int lineBreak) {
    String text = line(line);
    int column = 0;
    for (OrgToken token : OrgTokenizer.tokenize(text)) {
      spans.add(List.of(), token.start() - column);
      spans.add(List.of(token.kind().styleClass()), token.end() - token.start());
      column = token.end();
    }
    spans.add(List.of(), text.length() - column + lineBreak);
  }
}
