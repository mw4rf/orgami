package orgami.app.editor.org;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyTable;
import orgami.app.editor.LineStyler;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.keys.KeyLayer;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.StartupPreferences.Folding;
import orgami.engine.settings.Settings;
import orgami.orgcore.timestamp.OrgTimestamp;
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
  private EditorPreferences preferences = EditorPreferences.DEFAULTS;

  /** Whether the text looks as on a page to read. */
  private boolean page;

  private OrgMode(EditorControl editor, Function<Document, Settings> settings) {
    this.editor = editor;
    this.text = new OrgText(editor.document(), settings);
    this.folds = new OrgFolds(editor, text);
  }

  /**
   * Installs it for the life of an editor without a key layer, once. The drawers of the text are
   * folded now and each time a text is loaded, unless {@link #setPreferences} says otherwise.
   *
   * @param settings gives the settings in force, of which the task keywords and the abbreviations
   *     of links count, from a document that has the lines of the text that declare them and
   *     nothing else. For a whole file it is {@code SettingsReader::settings}; for a part of a file
   *     it gives the settings of the file, as the text may not have these lines.
   */
  public static OrgMode install(EditorControl editor, Function<Document, Settings> settings) {
    OrgMode mode = new OrgMode(editor, settings);
    editor.setKeys(mode.keys(editor.keys()));
    mode.start();
    return mode;
  }

  /**
   * Installs it for the life of an editor that has a key layer, once: the one call that the
   * application needs after making the layer. Tab folds in every profile and mode, whichever the
   * layer takes later, and does what the profile does elsewhere.
   *
   * @param settings as in {@link #install(EditorControl, Function)}
   */
  public static OrgMode install(KeyLayer layer, Function<Document, Settings> settings) {
    OrgMode mode = new OrgMode(layer.editor(), settings);
    // In the visual modes of Vim there is always something selected, and Tab replaces nothing.
    layer.bind(
        TAB, new OrgFolds.Cycle(mode.folds, Optional.empty(), () -> layer.mode().isVisual()));
    mode.start();
    return mode;
  }

  private void start() {
    editor.document().addListener(this::follow);
    editor.setStyler(text);
    foldAtLoad();
  }

  /** On a page it is as on the page to read: that leaves the drawers out and has every block. */
  private void foldAtLoad() {
    folds.foldAtLoad(page || preferences.foldDrawers(), !page && preferences.foldBlocks());
  }

  /** Takes what the preferences say of the styles, at once, and of the folds, for the next text. */
  public void setPreferences(EditorPreferences wanted) {
    preferences = wanted;
    text.setPreferences(wanted);
    editor.restyle();
  }

  /** Takes the settings from elsewhere: other preferences, or a part of another file. */
  public void setSettings(Function<Document, Settings> settings) {
    text.setSettings(settings);
    editor.restyle();
  }

  /** Folds what lines have below them again, after a change that the user has not typed. */
  public void foldAgain(List<Integer> headers) {
    folds.again(headers);
  }

  /**
   * After a command: folds the lines again that hid others, if they have the same lines below them
   * as before. The others open, so that no change goes unseen.
   *
   * @param hidden what each of them hid, by their numbers now
   */
  public void foldUnchanged(Map<Integer, List<String>> hidden) {
    folds.again(hidden);
  }

  /**
   * Folds a text that was just loaded as the file asks for with {@code #+STARTUP}, or else the
   * preferences. What {@link #setPreferences} says of drawers and blocks holds whatever it asks
   * for.
   */
  public void foldAtStart(Folding folding) {
    switch (folding) {
      case FOLD -> folds.overview(1);
      case TWO_LEVELS -> folds.overview(2);
      case THREE_LEVELS -> folds.overview(3);
      case FOUR_LEVELS -> folds.overview(4);
      case FIVE_LEVELS -> folds.overview(5);
      case CONTENT -> folds.overview(Integer.MAX_VALUE);
      case NO_FOLD, SHOW_EVERYTHING -> {}
    }
  }

  /** Has the text look as on a page to read, or as a text. */
  public void setPage(boolean value) {
    page = value;
    text.setPage(value);
    editor.restyle();
  }

  /** Has the lines of a paragraph of a page end where they do in the text, or flow as one. */
  public void setKeepsLineBreaks(boolean value) {
    text.setKeepsLineBreaks(value);
    editor.restyle();
  }

  /** Has the titles of a page that have a state show the mark of a task, or not. */
  public void setMarksTasks(boolean value) {
    text.setMarksTasks(value);
    editor.restyle();
  }

  /** Whether a line is one of the text to read: no headline, and nothing that a page leaves out. */
  public boolean isOfPage(int line) {
    LineStyle style = text.style(editor.document(), line, LineStyler.Touch.NONE);
    return style.frame().filter(frame -> !frame.away()).isPresent()
        && Stream.of("page-heading", "page-note", "page-fixed")
            .noneMatch(style.classes()::contains);
  }

  /** Whether a line is a headline. */
  public boolean isHeadline(int line) {
    return text.isHeadline(line);
  }

  /** Folds all that is below a headline, or opens it. */
  public void toggleFold(int line) {
    if (editor.document().foldOf(line).isPresent()) {
      editor.unfold(line);
    } else {
      folds.again(List.of(line));
    }
  }

  /** The headlines whose lines are folded. */
  public List<Integer> foldedHeadlines() {
    return editor.document().foldHeaders().stream().filter(text::isHeadline).toList();
  }

  /** Returns the link that a place of the text is in, or at the end of. */
  public Optional<LinkText> linkAt(TextPoint point) {
    return text.linkAt(point);
  }

  /**
   * Returns the day of the timestamp that a place of the text is in, or at the end of; the first
   * one of a range.
   */
  public Optional<LocalDate> dayAt(TextPoint point) {
    return text.timestampAt(point).flatMap(OrgTimestamp::firstDay);
  }

  /** Returns the links that end on a line and are shown as images, in order. */
  public List<LineImage> images(int line) {
    return text.images(line);
  }

  /** Whether a place of the text is in a row of a table. */
  public boolean isInTable(TextPoint point) {
    return text.isInTable(point);
  }

  /**
   * Whether a link would be one for Org if it were in the place of a part of the text: it is none
   * in a block of code, and one with a bar ends with its cell in a table.
   */
  public boolean wouldRead(TextPoint start, TextPoint end, String link) {
    return text.wouldRead(start, end, link);
  }

  /**
   * Whether a link is for the reader in the place of a part of the text: where {@link #wouldRead}
   * says so, but not in a comment nor in a drawer of properties.
   */
  public boolean takesLink(TextPoint start, TextPoint end) {
    return text.takesLink(start, end);
  }

  /**
   * Returns a key map in which Tab opens and folds on a headline and on the first line of a drawer
   * or a block, and does what it did elsewhere. For an editor without a key layer: whoever gives it
   * other keys passes them through this first.
   */
  public KeyTable keys(KeyTable table) {
    return table.with(TAB, new OrgFolds.Cycle(folds, table.action(TAB), () -> false));
  }

  private void follow(TextChange change) {
    OrgText.Update update = text.follow(change);
    if (isLoad(change)) {
      foldAtLoad();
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
