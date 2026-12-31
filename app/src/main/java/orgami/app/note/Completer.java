package orgami.app.note;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javafx.application.Platform;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import orgami.app.editor.EditorControl;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.text.Mark;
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

    /**
     * Has what a suggestion is for written in a part of the text, which may be typed after at once.
     *
     * @return what gets the suggestion, now or later; empty if there is none after all
     */
    Consumer<Optional<Suggestion>> take(Selection typed);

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
  private final Background background;
  private final Background.Slot searching;
  private final List<CompletionSource> sources;
  private final Text text;

  /** Null while there is no list. */
  private CompletionList list;

  /** Where the link that the caret is in begins; null if it is in none. It follows the text. */
  private Mark visited;

  /** Where the last link that was seen without a word began, or null: it was not one yet. */
  private Mark begun;

  /** What the list is for, or will be; null if there is none. */
  private String asked;

  /** Whether a list may be open for it: no more once the user has closed it. */
  private boolean offered;

  /** Whether the list is not the one of what is typed yet. */
  private boolean behind;

  /** Whether what is typed is still to be looked at. */
  private boolean waiting;

  /** Whether the text is being replaced, with the caret anywhere meanwhile. */
  private boolean crossing;

  /** After a key of the list: the character that it types must not go in the text. */
  private boolean swallowTyped;

  Completer(
      Messages messages,
      EditorControl control,
      OrgMode mode,
      StackPane overlay,
      Background background,
      List<CompletionSource> sources,
      Text text) {
    this.messages = messages;
    this.control = control;
    this.mode = mode;
    this.overlay = overlay;
    this.background = background;
    this.searching = background.slot();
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
    Optional<Unfinished> link = crossing ? Optional.empty() : unfinished();
    link.filter(one -> one.text().isEmpty() && !isClosedLater(one))
        .ifPresent(one -> begun = marked(begun, one.range().start()));
    if (visited != null || link.isPresent()) {
      // The marks and the styles of the text may not have followed the change yet.
      if (!waiting) {
        waiting = true;
        Platform.runLater(this::follow);
      }
    }
    if (link.isEmpty() && !crossing) {
      // Now: the next link may begin at the same place before anything else runs.
      leave();
    }
  }

  /** The caret is in no link. */
  private void leave() {
    visited = marked(visited, null);
    begun = marked(begun, null);
    close();
  }

  /** Returns a mark for a place, or null for none, instead of an earlier one. */
  private Mark marked(Mark earlier, TextPoint place) {
    if (earlier != null) {
      control.document().release(earlier);
    }
    // What is written just before the link moves it.
    return place == null ? null : control.document().mark(place, true);
  }

  private Optional<TextPoint> placeOf(Mark mark) {
    return Optional.ofNullable(mark).map(control.document()::pointOf);
  }

  /** Another text is opened: nothing that is known of the links is about it. */
  void forget() {
    leave();
  }

  /**
   * Has the text replaced by one that has what is typed too. The list stays, and so does what is
   * known of the link at the caret.
   *
   * @param moved gives the place in the new text for one in the old text
   */
  void across(Runnable replacement, UnaryOperator<TextPoint> moved) {
    Optional<TextPoint> link = placeOf(visited);
    Optional<TextPoint> first = placeOf(begun);
    crossing = true;
    try {
      replacement.run();
    } finally {
      crossing = false;
    }
    visited = marked(visited, link.map(moved).orElse(null));
    begun = marked(begun, first.map(moved).orElse(null));
    moved();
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
    String line = control.document().line(after.line());
    int closing = line.indexOf(CLOSING, after.column());
    int next = line.indexOf(OPENING, after.column());
    // Those after other opening brackets are of another link.
    return closing >= 0 && (next < 0 || closing < next);
  }

  private void follow() {
    waiting = false;
    Optional<Unfinished> link = unfinished();
    Optional<Passage> passage = text.written();
    if (link.isEmpty() || passage.isEmpty()) {
      leave();
      return;
    }
    TextPoint start = link.get().range().start();
    if (!placeOf(visited).equals(Optional.of(start))) {
      visited = marked(visited, start);
      asked = null;
      offered =
          (placeOf(begun).equals(Optional.of(start))
                  || mode.linkAt(control.selection().caret()).isEmpty())
              && mode.takesLink(start, link.get().range().end());
    }
    if (!offered) {
      close();
    } else if (!link.get().text().equals(asked)) {
      search(passage.get(), link.get().text());
    }
  }

  private void search(Passage passage, String typed) {
    asked = typed;
    behind = true;
    find(searching, passage, typed, this::show);
  }

  /**
   * @param then gets nothing if the suggestions could not be found
   */
  private void find(
      Background.Slot slot, Passage passage, String typed, Consumer<List<Suggestion>> then) {
    List<Search> searches = sources.stream().map(source -> source.search(passage, typed)).toList();
    slot.submit(
        () -> {
          List<Suggestion> found = new ArrayList<>();
          searches.forEach(one -> found.addAll(one.find(LIMIT)));
          return found;
        },
        then,
        failure -> {
          // The message of an exception may hold a text of a file.
          LOG.error("The suggestions could not be found: {0}", LogValue.type(failure));
          then.accept(List.of());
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
    asked = null;
    behind = false;
    if (list != null) {
      list.close();
      list = null;
      text.say("");
    }
  }

  /** Closes the list for good, as far as the link at the caret is concerned. */
  void dismiss() {
    visited = marked(visited, unfinished().map(link -> link.range().start()).orElse(null));
    offered = false;
    close();
  }

  /** Does the same for a link that begins at a place, if the caret is in this one. */
  void dismiss(TextPoint start) {
    if (unfinished().filter(link -> link.range().start().equals(start)).isPresent()) {
      dismiss();
    }
  }

  private void take(Suggestion chosen) {
    Optional<Unfinished> link = unfinished();
    dismiss();
    link.ifPresent(typed -> text.take(typed.range()).accept(Optional.of(chosen)));
  }

  /** Takes the first suggestion for what is typed, whose list is not there yet. */
  private void takeFirst() {
    Optional<Unfinished> link = unfinished();
    Optional<Passage> passage = text.written();
    dismiss();
    if (link.isEmpty() || passage.isEmpty()) {
      return;
    }
    Consumer<Optional<Suggestion>> place = text.take(link.get().range());
    // In a slot of its own: the list of the next link must not be the end of it.
    find(
        background.slot(),
        passage.get(),
        link.get().text(),
        found -> place.accept(found.stream().findFirst()));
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
        if (behind || waiting) {
          takeFirst();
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
