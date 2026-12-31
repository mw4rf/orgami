package orgami.app.note;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.application.Platform;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import orgami.app.editor.EditorControl;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.note.CompletionSource.Search;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Offers what a link may lead to while it is typed: after two brackets that nothing closes, a list
 * is open under the caret, and has the keys that go through it. Whatever is typed goes in the text
 * as ever. Used on the JavaFX Application Thread.
 */
final class Completer {
  private static final Log LOG = Log.of(Completer.class);

  private static final String OPENING = "[[";
  private static final String CLOSING = "]]";

  /** How many suggestions a source may give. */
  private static final int LIMIT = 50;

  /** What the editor says of its text, and does with it. */
  interface Text {
    /** Returns what is open, if a character that is typed goes in it. */
    Optional<Passage> written();

    /** Writes what a suggestion is for in a part of the text. */
    void take(Selection typed, Suggestion chosen);

    /** Has a screen reader say something of the text; empty for nothing in particular. */
    void say(String words);
  }

  /**
   * A link that is not finished.
   *
   * @param range from the brackets to the caret, with those that were typed by themselves after it
   * @param text what is between the brackets and the caret
   */
  private record Unfinished(Selection range, String text) {}

  private final Messages messages;
  private final EditorControl control;
  private final OrgMode mode;
  private final StackPane overlay;
  private final Background.Slot searching;
  private final List<CompletionSource> sources;
  private final Text text;

  /** Null while there is no list. */
  private CompletionList list;

  /** Where the link that the caret is in begins; null if it is in none. */
  private TextPoint visited;

  /** Where the last link that was seen without a word began, or null: it was not one yet. */
  private TextPoint begun;

  /** Whether a list may be open for it: no more once the user has closed it. */
  private boolean offered;

  /** Whether the list is not the one of what is typed yet. */
  private boolean behind;

  /** Whether a suggestion was asked for before the list was the one of what is typed. */
  private boolean takes;

  private boolean waiting;

  /** After a key of the list: the character that it types must not go in the text. */
  private boolean swallowTyped;

  Completer(
      Messages messages,
      EditorControl control,
      OrgMode mode,
      StackPane overlay,
      Background.Slot searching,
      List<CompletionSource> sources,
      Text text) {
    this.messages = messages;
    this.control = control;
    this.mode = mode;
    this.overlay = overlay;
    this.searching = searching;
    this.sources = List.copyOf(sources);
    this.text = text;
    control.selectionProperty().addListener((_, _, _) -> moved());
    control
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (!focused) {
            close();
          }
        });
  }

  /**
   * The caret has moved, with a key that was typed or by itself. This runs for every key: it looks
   * at the line of the caret only, and nothing more is done unless a link begins there.
   */
  void moved() {
    Optional<Unfinished> link = unfinished();
    link.filter(one -> one.text().isEmpty() && !isClosedLater(one))
        .ifPresent(one -> begun = one.range().start());
    if (visited != null || link.isPresent()) {
      // The marks and the styles of the text may not have followed the change yet.
      if (!waiting) {
        waiting = true;
        Platform.runLater(this::follow);
      }
    }
  }

  private Optional<Unfinished> unfinished() {
    Selection selection = control.selection();
    TextPoint caret = selection.caret();
    if (!selection.isEmpty() || caret.line() >= control.document().lineCount()) {
      return Optional.empty();
    }
    String line = control.document().line(caret.line());
    int end = Math.min(caret.column(), line.length());
    int start = line.lastIndexOf(OPENING, end - OPENING.length());
    if (end < OPENING.length() || start < 0) {
      return Optional.empty();
    }
    String typed = line.substring(start + OPENING.length(), end);
    if (typed.indexOf('[') >= 0 || typed.indexOf(']') >= 0) {
      return Optional.empty();
    }
    int after = line.startsWith(CLOSING, end) ? end + CLOSING.length() : end;
    return Optional.of(
        new Unfinished(
            new Selection(new TextPoint(caret.line(), start), new TextPoint(caret.line(), after)),
            typed));
  }

  /** Whether the brackets are those of a link that is there, which the caret has come to. */
  private boolean isClosedLater(Unfinished link) {
    TextPoint after = link.range().end();
    return control.document().line(after.line()).indexOf(CLOSING, after.column()) >= 0;
  }

  private void follow() {
    waiting = false;
    Optional<Unfinished> link = unfinished();
    Optional<Passage> passage = text.written();
    if (link.isEmpty() || passage.isEmpty()) {
      visited = null;
      begun = null;
      close();
      return;
    }
    TextPoint start = link.get().range().start();
    if (!start.equals(visited)) {
      visited = start;
      offered =
          (start.equals(begun) || mode.linkAt(control.selection().caret()).isEmpty())
              && mode.takesLink(start, link.get().range().end());
    }
    if (offered) {
      search(passage.get(), link.get());
    } else {
      close();
    }
  }

  private void search(Passage passage, Unfinished link) {
    List<Search> searches =
        sources.stream().map(source -> source.search(passage, link.text())).toList();
    behind = true;
    takes = false;
    searching.submit(
        () -> {
          List<Suggestion> found = new ArrayList<>();
          searches.forEach(one -> found.addAll(one.find(LIMIT)));
          return found;
        },
        this::show,
        failure -> {
          // The message of an exception may hold a text of a file.
          LOG.error("The suggestions could not be found: {0}", LogValue.type(failure));
          close();
        });
  }

  private void show(List<Suggestion> found) {
    behind = false;
    if (found.isEmpty()) {
      close();
      return;
    }
    if (list == null) {
      list =
          new CompletionList(
              overlay,
              control,
              control.caretPlace(),
              messages.text("editor.completion"),
              this::take);
    }
    list.show(found);
    tell();
    if (takes) {
      take(list.selected());
    }
  }

  private void tell() {
    text.say(messages.text("editor.completion.row", list.selected().spoken()));
  }

  boolean isOpen() {
    return list != null;
  }

  /** Closes the list. It opens again with the next key in the same link. */
  void close() {
    searching.cancel();
    behind = false;
    if (list != null) {
      list.close();
      list = null;
      text.say("");
    }
  }

  /** Closes the list for good, as far as the link at the caret is concerned. */
  void dismiss() {
    visited = unfinished().map(link -> link.range().start()).orElse(null);
    offered = false;
    close();
  }

  private void take(Suggestion chosen) {
    Optional<Unfinished> link = unfinished();
    dismiss();
    link.ifPresent(typed -> text.take(typed.range(), chosen));
  }

  // --- The keys of the list, before those of the text --------------------------

  void pressed(KeyEvent event) {
    swallowTyped = false;
    if (!isOpen()
        || control.isComposing()
        || event.isShiftDown()
        || event.isControlDown()
        || event.isAltDown()
        || event.isMetaDown()) {
      return;
    }
    switch (event.getCode()) {
      case UP -> go(-1);
      case DOWN -> go(1);
      case ENTER, TAB -> {
        if (behind) {
          takes = true;
        } else {
          take(list.selected());
        }
      }
      case ESCAPE -> dismiss();
      default -> {
        return;
      }
    }
    event.consume();
    swallowTyped = true;
  }

  void typed(KeyEvent event) {
    if (swallowTyped) {
      event.consume();
    }
  }

  private void go(int lines) {
    list.move(lines);
    tell();
  }
}
