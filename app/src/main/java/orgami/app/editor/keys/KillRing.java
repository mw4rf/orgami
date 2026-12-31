package orgami.app.editor.keys;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.app.editor.TextClipboard;

/**
 * The texts that were killed or copied by keys, the last one first; the first of them is the
 * register of Vim. They have {@code \n} for line breaks, and are never told to anyone but the
 * editor and the clipboard.
 *
 * <p>With the clipboard, each text also goes there, and a text that another command or application
 * put there since is taken as the last one.
 */
final class KillRing {
  static final int SIZE = 60;

  /**
   * A text.
   *
   * @param lines whether it is made of whole lines; it then ends with a line break
   */
  record Clip(String text, boolean lines) {
    Clip {
      text = text.replace("\r\n", "\n");
    }

    /** Without the text, which never goes to a log. */
    @Override
    public String toString() {
      return "Clip[length=" + text.length() + "]";
    }
  }

  private boolean onClipboard;
  private final List<Clip> clips = new ArrayList<>();

  /** The one that a yank takes. */
  private int at;

  /** What the clipboard held when this looked at it last. */
  private String seen;

  KillRing(boolean onClipboard) {
    this.onClipboard = onClipboard;
  }

  /** Texts go to the clipboard and come from it from now on, or no longer. */
  void setOnClipboard(boolean wanted) {
    if (wanted && !onClipboard) {
      // What is there now came while nobody looked: it is not newer than what was killed.
      seen = TextClipboard.text().orElse(null);
    }
    onClipboard = wanted;
  }

  void add(Clip clip) {
    push(clip);
    put(clip.text());
  }

  private void push(Clip clip) {
    clips.addFirst(clip);
    if (clips.size() > SIZE) {
      clips.removeLast();
    }
    at = 0;
  }

  /** Adds to the last text, before or after it. */
  void join(String text, boolean before) {
    if (clips.isEmpty()) {
      add(new Clip(text, false));
      return;
    }
    Clip last = clips.getFirst();
    Clip joined = new Clip(before ? text + last.text() : last.text() + text, false);
    clips.set(0, joined);
    at = 0;
    put(joined.text());
  }

  /** The text to yank. */
  Optional<Clip> current() {
    if (onClipboard) {
      String there = TextClipboard.text().orElse(seen);
      if (there != null && !there.equals(seen)) {
        seen = there;
        String text = TextClipboard.lines(there);
        push(new Clip(text, text.endsWith("\n")));
      }
    }
    return clips.isEmpty() ? Optional.empty() : Optional.of(clips.get(at));
  }

  /** The text before the one that was yanked, and the last one after the first. */
  Optional<Clip> older() {
    if (clips.isEmpty()) {
      return Optional.empty();
    }
    at = (at + 1) % clips.size();
    return Optional.of(clips.get(at));
  }

  private void put(String text) {
    if (onClipboard) {
      TextClipboard.put(text);
      // Whatever is there now is older than the text, also when it was refused.
      seen = TextClipboard.text().orElse(null);
    }
  }
}
