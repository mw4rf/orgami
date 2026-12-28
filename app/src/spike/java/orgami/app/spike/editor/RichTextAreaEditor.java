package orgami.app.spike.editor;

import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.Region;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.SyntaxDecorator;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.BasicTextModel;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import orgami.app.spike.editor.text.OrgDocument;
import orgami.app.spike.editor.text.OrgDocument.Edit;
import orgami.app.spike.editor.text.OrgToken;
import orgami.app.spike.editor.text.OrgTokenizer;
import orgami.app.spike.editor.text.TextPoint;

/**
 * Editor on the incubating {@code CodeArea}. The control has no folding, so its model shows the
 * rows of an {@link OrgDocument}. The undo history of the control records places in rows, which a
 * fold changes; it is off and that of the document is used.
 */
final class RichTextAreaEditor implements OrgEditor {
  private static final String BLOCK_CARET = "block-caret";

  private final OrgDocument document = new OrgDocument();
  private final CodeArea area = new CodeArea();
  private boolean blockCaret;

  RichTextAreaEditor() {
    area.getStyleClass().add("org-editor");
    area.setWrapText(true);
    area.setModel(newModel());
    area.getInputMap().registerFunction(RichTextArea.Tag.UNDO, this::undo);
    area.getInputMap().registerFunction(RichTextArea.Tag.REDO, this::redo);
    // The control copies its rows, without the text of the folds between them.
    area.getInputMap().registerFunction(RichTextArea.Tag.COPY, this::copy);
    area.getInputMap()
        .registerFunction(
            RichTextArea.Tag.CUT,
            () -> {
              copy();
              area.replaceText(selectionStart(), selectionEnd(), "");
            });
    area.caretPositionProperty()
        .subscribe((before, after) -> {
          if (blockCaret) {
            refreshRow(before);
            refreshRow(after);
            showBarAtLineEnd();
          }
        });
  }

  @Override
  public Region view() {
    return area;
  }

  @Override
  public Node keyTarget() {
    return area;
  }

  @Override
  public void load(String text) {
    document.load(text);
    area.setModel(newModel());
    area.select(TextPos.ZERO);
  }

  @Override
  public String text() {
    return document.text();
  }

  @Override
  public int lineCount() {
    return document.lineCount();
  }

  @Override
  public String line(int index) {
    return document.line(index);
  }

  @Override
  public TextPoint anchor() {
    return toDocument(area.getAnchorPosition());
  }

  @Override
  public TextPoint caret() {
    return toDocument(area.getCaretPosition());
  }

  @Override
  public void select(TextPoint anchor, TextPoint caret) {
    TextPoint from = document.clamp(anchor);
    TextPoint to = document.clamp(caret);
    reveal(from.line());
    reveal(to.line());
    area.select(toRows(from), toRows(to));
  }

  @Override
  public void replace(TextPoint start, TextPoint end, String text) {
    reveal(start.line());
    reveal(end.line());
    area.select(area.replaceText(toRows(start), toRows(end), text));
  }

  @Override
  public void undo() {
    replay(document.nextUndo(), true);
  }

  @Override
  public void redo() {
    replay(document.nextRedo(), false);
  }

  private void replay(Edit edit, boolean undo) {
    if (edit == null) {
      return;
    }
    TextPoint end = edit.start().after(edit.removed());
    reveal(edit.start().line());
    reveal(end.line());
    TextPos from = toRows(edit.start());
    TextPos to = toRows(end);
    document.replay(undo, () -> area.select(area.replaceText(from, to, edit.inserted())));
  }

  @Override
  public void fold(int header, int last) {
    int rowsBefore = document.rowCount();
    TextPoint caret = caret();
    TextPoint anchor = anchor();
    document.fold(header, last);
    int row = document.rowOfLine(header);
    int hidden = rowsBefore - document.rowCount();
    TextPos start = TextPos.ofLeading(row, document.line(header).length());
    TextPos end = TextPos.ofLeading(row + hidden, document.line(last).length());
    area.getModel().fireChangeEvent(start, end, 0, 0, 0);
    TextPoint shown = new TextPoint(header, document.line(header).length());
    area.select(
        toRows(document.isHidden(anchor.line()) ? shown : anchor),
        toRows(document.isHidden(caret.line()) ? shown : caret));
  }

  @Override
  public void unfold(int header) {
    int shown = document.unfold(header);
    if (shown > 0) {
      int row = document.rowOfLine(header);
      TextPos at = TextPos.ofLeading(row, document.line(header).length());
      area.getModel().fireChangeEvent(at, at, 0, shown, document.line(header + shown).length());
    }
  }

  @Override
  public boolean isHidden(int line) {
    return document.isHidden(line);
  }

  @Override
  public void setBlockCaret(boolean block) {
    blockCaret = block;
    refreshRow(area.getCaretPosition());
    showBarAtLineEnd();
  }

  /** There is no public way to change the shape of the caret; a highlight stands for the block. */
  private void showBarAtLineEnd() {
    TextPos caret = area.getCaretPosition();
    boolean atLineEnd =
        caret != null && caret.offset() >= area.getModel().getParagraphLength(caret.index());
    area.setDisplayCaret(!blockCaret || atLineEnd);
  }

  private void refreshRow(TextPos place) {
    if (place != null && place.index() < document.rowCount()) {
      TextPos start = TextPos.ofLeading(place.index(), 0);
      area.getModel().fireStyleChangeEvent(start, start);
    }
  }

  private void reveal(int line) {
    document.headerHiding(line).ifPresent(this::unfold);
  }

  private void copy() {
    if (area.hasNonEmptySelection()) {
      ClipboardContent content = new ClipboardContent();
      content.putString(document.text(toDocument(selectionStart()), toDocument(selectionEnd())));
      Clipboard.getSystemClipboard().setContent(content);
    }
  }

  private TextPos selectionStart() {
    return area.getSelection().getMin();
  }

  private TextPos selectionEnd() {
    return area.getSelection().getMax();
  }

  private TextPos toRows(TextPoint point) {
    return TextPos.ofLeading(document.rowOfLine(point.line()), point.column());
  }

  private TextPoint toDocument(TextPos place) {
    return place == null
        ? TextPoint.START
        : new TextPoint(document.lineOfRow(place.index()), place.offset());
  }

  private CodeTextModel newModel() {
    CodeTextModel model =
        new CodeTextModel(new Rows()) {
          @Override
          public void fireChangeEvent(TextPos start, TextPos end, int top, int lines, int bottom) {
            // The last call of a replacement, whatever the number of its steps.
            document.seal();
            super.fireChangeEvent(start, end, top, lines, bottom);
          }
        };
    model.setUndoRedoEnabled(false);
    model.setDecorator(new Decorator());
    return model;
  }

  private final class Rows implements BasicTextModel.Content {
    @Override
    public int size() {
      return document.rowCount();
    }

    @Override
    public String getText(int row) {
      // The control may ask for rows that no longer exist: after a removal above the first visible
      // row, it moves that row down instead of up (VFlow.computeNewOrigin, JavaFX 27.0.1.1).
      return row < document.rowCount() ? document.line(document.lineOfRow(row)) : "";
    }

    @Override
    public int insertTextSegment(int row, int offset, String text, StyleAttributeMap attributes) {
      insert(row, offset, text);
      return text.length();
    }

    @Override
    public void insertLineBreak(int row, int offset) {
      insert(row, offset, "\n");
    }

    private void insert(int row, int offset, String text) {
      TextPoint at = new TextPoint(document.lineOfRow(row), offset);
      document.replace(at, at, text);
    }

    @Override
    public void removeRange(TextPos start, TextPos end) {
      document.replace(toDocument(start), toDocument(end), "");
    }

    @Override
    public boolean isWritable() {
      return true;
    }
  }

  private final class Decorator implements SyntaxDecorator {
    @Override
    public RichParagraph createRichParagraph(CodeTextModel model, int row) {
      String text = model.getPlainText(row);
      RichParagraph.Builder paragraph = RichParagraph.builder();
      int column = 0;
      for (OrgToken token : OrgTokenizer.tokenize(text)) {
        if (token.start() > column) {
          paragraph.addSegment(text.substring(column, token.start()));
        }
        paragraph.addWithStyleNames(
            text.substring(token.start(), token.end()), token.kind().styleClass());
        column = token.end();
      }
      if (column < text.length()) {
        paragraph.addSegment(text.substring(column));
      }
      TextPos caret = area.getCaretPosition();
      if (blockCaret && caret != null && caret.index() == row && caret.offset() < text.length()) {
        paragraph.addHighlight(caret.offset(), 1, BLOCK_CARET);
      }
      return paragraph.build();
    }

    @Override
    public void handleChange(
        CodeTextModel model, TextPos start, TextPos end, int top, int lines, int bottom) {
      // The style of a line depends on that line only.
    }
  }
}
