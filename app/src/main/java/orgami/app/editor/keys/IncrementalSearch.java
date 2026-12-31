package orgami.app.editor.keys;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import orgami.app.editor.keys.Search.Match;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.engine.preferences.EditorPreferences.SearchCase;

/** A search that follows what is typed. It only reads the document, and moves no caret. */
final class IncrementalSearch {
  /** What each key changed, so that Backspace can go back to it. */
  private record Step(
      String text,
      boolean forward,
      TextPoint start,
      TextPoint end,
      boolean failed,
      boolean wrapped) {}

  private final TextDocument document;
  private final TextPoint origin;
  private final String before;
  private final SearchCase letters;
  private final Deque<Step> steps = new ArrayDeque<>();

  /**
   * Begins with nothing to search.
   *
   * @param before the text of the search before, which a second key takes again
   * @param letters whether their case counts
   */
  IncrementalSearch(
      TextDocument document, TextPoint origin, boolean forward, String before, SearchCase letters) {
    this.document = document;
    this.origin = origin;
    this.before = before;
    this.letters = letters;
    steps.push(new Step("", forward, origin, origin, false, false));
  }

  private Step now() {
    return steps.getFirst();
  }

  TextPoint origin() {
    return origin;
  }

  String text() {
    return now().text();
  }

  boolean isForward() {
    return now().forward();
  }

  /** Whether the last key found nothing: the match before it stays. */
  boolean failed() {
    return now().failed();
  }

  boolean wrapped() {
    return now().wrapped();
  }

  boolean found() {
    return !now().start().equals(now().end());
  }

  /** The end of the match where the caret goes, that to which the search goes. */
  TextPoint point() {
    return now().forward() ? now().end() : now().start();
  }

  TextPoint otherEnd() {
    return now().forward() ? now().start() : now().end();
  }

  /** Makes the text longer: the match grows where it is, or another one is searched. */
  void type(String more) {
    if (more.isEmpty()) {
      return;
    }
    Step now = now();
    String text = now.text() + more;
    if (now.failed()) {
      fail(text, now.forward());
    } else if (found() && Search.isAt(document, text, now.start(), letters)) {
      push(text, now.forward(), new Match(now.start(), now.start().after(text), false));
    } else {
      find(text, now.forward(), now.start(), false);
    }
  }

  /** Goes to the next match in a direction; after a failure, from the other end of the text. */
  void again(boolean forward) {
    Step now = now();
    if (now.text().isEmpty()) {
      if (before.isEmpty()) {
        steps.push(new Step("", forward, origin, origin, false, false));
      } else {
        find(before, forward, origin, false);
      }
    } else {
      boolean wrap = now.failed() && now.forward() == forward;
      find(now.text(), forward, forward && found() ? now.end() : now.start(), wrap);
    }
  }

  private void find(String text, boolean forward, TextPoint from, boolean wrap) {
    Optional<Match> match =
        forward
            ? Search.forward(document, text, from, letters)
            : Search.back(document, text, from, letters);
    if (match.isPresent() && (wrap || !match.get().wrapped())) {
      push(text, forward, match.get());
    } else {
      fail(text, forward);
    }
  }

  private void push(String text, boolean forward, Match match) {
    boolean wrapped = now().wrapped() || match.wrapped();
    steps.push(new Step(text, forward, match.start(), match.end(), false, wrapped));
  }

  private void fail(String text, boolean forward) {
    Step now = now();
    steps.push(new Step(text, forward, now.start(), now.end(), true, now.wrapped()));
  }

  /** Forgets what the last key did. */
  void shorten() {
    if (steps.size() > 1) {
      steps.pop();
    }
  }

  /** Goes back to where the search began. */
  void giveUp() {
    while (steps.size() > 1) {
      steps.pop();
    }
  }
}
