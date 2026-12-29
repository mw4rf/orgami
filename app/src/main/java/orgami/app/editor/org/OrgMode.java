package orgami.app.editor.org;

import java.util.function.Function;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyTable;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.engine.settings.Settings;
import orgami.orgcore.tree.Document;

/**
 * What makes an {@link EditorControl} an editor of Org text: the styles, and the folding of
 * drawers, blocks and subtrees. It only reads the text: nothing here changes it, and the code of a
 * source block is never executed (DEC-034). To be used on the JavaFX Application Thread.
 */
public final class OrgMode {
  private static final KeyStroke TAB = KeyStroke.of(KeyCode.TAB);

  private final EditorControl editor;
  private final OrgText text;
  private final OrgFolds folds;

  private OrgMode(EditorControl editor, Function<Document, Settings> settings) {
    this.editor = editor;
    this.text = new OrgText(editor.document(), settings);
    this.folds = new OrgFolds(editor, text);
  }

  /**
   * Installs it for the life of an editor, once. The drawers of the text are folded now and each
   * time a text is loaded.
   *
   * @param settings gives the settings in force, of which the task keywords count, from a document
   *     that has the lines of the text that declare keywords and nothing else. For a whole file it
   *     is {@code SettingsReader::settings}; for a part of a file it gives the settings of the
   *     file, as the text may not have these lines.
   */
  public static OrgMode install(EditorControl editor, Function<Document, Settings> settings) {
    OrgMode mode = new OrgMode(editor, settings);
    editor.document().addListener(mode::follow);
    editor.setStyler(mode.text);
    editor.setKeys(mode.keys(editor.keys()));
    mode.folds.foldDrawers();
    return mode;
  }

  /** Takes the settings from elsewhere: other preferences, or a part of another file. */
  public void setSettings(Function<Document, Settings> settings) {
    text.setSettings(settings);
    editor.restyle();
  }

  /**
   * Returns a key map in which Tab opens and folds on a headline and on the first line of a drawer
   * or a block, and does what it did elsewhere. Whoever gives the editor other keys passes them
   * through this first.
   */
  public KeyTable keys(KeyTable table) {
    return table.with(TAB, new OrgFolds.Cycle(folds, table.action(TAB)));
  }

  private void follow(TextChange change) {
    OrgText.Update update = text.follow(change);
    if (isLoad(change)) {
      folds.foldDrawers();
    } else {
      folds.follow(update);
    }
  }

  /** Only {@link TextDocument#load} replaces everything and leaves nothing to undo or to redo. */
  private boolean isLoad(TextChange change) {
    TextDocument document = editor.document();
    return change.start().equals(TextPoint.START)
        && change.newEnd().equals(document.end())
        && !document.canUndo()
        && !document.canRedo();
  }
}
