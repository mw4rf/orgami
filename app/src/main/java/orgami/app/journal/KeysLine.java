package orgami.app.journal;

import java.util.List;
import java.util.stream.Stream;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.text.Font;

/**
 * The line that names the keys of the search page, with what was found at its end. Where there is
 * no room for all of it the words go, the first one first; the keys stay, and no word is cut.
 */
final class KeysLine extends HBox {
  /**
   * A key or two with what they do.
   *
   * @param word may have another text later
   */
  record Key(List<Label> caps, Label word) {}

  /** What the line was last fitted to. */
  private record Fitted(double width, List<String> texts, Font font) {}

  private final List<Key> all;
  private List<Key> keys;
  private final Label end;
  private Fitted fitted;

  /**
   * @param keys in the order in which their words go
   */
  KeysLine(List<Key> keys, Label end) {
    this.all = List.copyOf(keys);
    this.keys = all;
    this.end = end;
    getStyleClass().add("found-keys");
    for (Key key : keys) {
      key.word().getStyleClass().add("found-key-word");
      for (Label cap : key.caps()) {
        cap.getStyleClass().add("found-key");
        cap.setMinWidth(USE_PREF_SIZE);
      }
      getChildren().addAll(key.caps());
      getChildren().add(key.word());
    }
    end.getStyleClass().add("found-count");
    end.setMinWidth(0);
    end.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(end, Priority.ALWAYS);
    getChildren().add(end);
    setMinWidth(0);
  }

  /** Leaves a key out, which does nothing now, or names it again. */
  void setInUse(Key key, boolean value) {
    if (keys.contains(key) != value) {
      keys = all.stream().filter(one -> one.equals(key) ? value : keys.contains(one)).toList();
      Stream.concat(key.caps().stream(), Stream.of(key.word()))
          .forEach(part -> {
            part.setVisible(value);
            part.setManaged(value);
          });
      fitted = null;
      requestLayout();
    }
  }

  @Override
  protected void layoutChildren() {
    List<Label> words = keys.stream().map(Key::word).toList();
    List<String> texts = Stream.concat(words.stream(), Stream.of(end)).map(Label::getText).toList();
    Fitted now = new Fitted(getWidth(), texts, end.getFont());
    if (!now.equals(fitted)) {
      fitted = now;
      fit(words);
    }
    super.layoutChildren();
  }

  private void fit(List<Label> words) {
    double room = getWidth() - snappedLeftInset() - snappedRightInset() - widthOf(end);
    for (Key key : keys) {
      room -= key.caps().stream().mapToDouble(cap -> widthOf(cap) + getSpacing()).sum();
    }
    double wanted = words.stream().mapToDouble(word -> widthOf(word) + getSpacing()).sum();
    for (Label word : words) {
      double width = widthOf(word) + getSpacing();
      boolean shown = wanted <= room;
      if (word.isManaged() != shown) {
        word.setVisible(shown);
        word.setManaged(shown);
      }
      if (!shown) {
        wanted -= width;
      }
    }
  }

  /** What is not in sight may have no style yet, and another width. */
  private static double widthOf(Region part) {
    boolean visible = part.isVisible();
    if (!visible) {
      part.setVisible(true);
      part.applyCss();
    }
    double width = Math.ceil(part.prefWidth(-1));
    part.setVisible(visible);
    return width;
  }
}
