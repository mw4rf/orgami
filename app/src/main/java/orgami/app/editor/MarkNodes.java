package orgami.app.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import orgami.app.editor.LineMarks.Former;
import orgami.app.editor.LineMarks.Kind;
import orgami.app.editor.LineMarks.Piece;
import orgami.app.editor.LineMarks.Removed;

/** The nodes that display {@link LineMarks}. None of them is a part of a row of text. */
final class MarkNodes {
  /** The classes of what is gone and of what stood around it. */
  static final String STRUCK = "change-removed";

  private static final String AROUND = "change-context";

  /** What a screen reader is told of a text at once. */
  private static final int SPOKEN = 160;

  /** Of a longer line only so much is displayed: no line of a text is so long. */
  private static final int LONGEST = 20_000;

  /** How many more lines are displayed at each press. */
  private static final int MORE = 200;

  /** The labels that a line has before "+n". */
  static final int LABELS = 3;

  private static final double LABEL_GAP = 4;

  private MarkNodes() {}

  /** What the control says and does for them. */
  interface Words {
    String text(String key, Object... arguments);

    String count(String key, long number);
  }

  /** As much of a text as is told at once, on one line. */
  static String spoken(String text) {
    String line = text.strip().replaceAll("\\s+", " ");
    return line.length() <= SPOKEN ? line : line.substring(0, SPOKEN).stripTrailing() + "…";
  }

  /** A node that something can be done with, by a click or by a screen reader. */
  interface Pressed {
    void press();
  }

  /**
   * What stands before a line of the text: what was removed there, and the words for lines without
   * change that are hidden there.
   */
  static final class Between extends VBox {
    private final Runnable stale;
    private final List<Node> parts = new ArrayList<>();

    /** Whether it has words for hidden lines: they go when the lines are shown. */
    final boolean gap;

    private boolean busy;
    private double measuredFor = Double.NaN;

    /**
     * @param opened how many lines a passage displays
     * @param hidden the words for the hidden lines, or null
     */
    Between(
        List<Removed> removed,
        Opened opened,
        String hidden,
        Runnable show,
        Words words,
        Runnable stale) {
      this.stale = stale;
      gap = hidden != null;
      setManaged(false);
      getStyleClass().add("change-between");
      if (hidden != null) {
        parts.add(new GapLine(hidden, show));
      }
      for (Removed one : removed) {
        parts.add(new Block(one, opened, words));
      }
      getChildren().addAll(parts);
    }

    List<Node> parts() {
      return parts;
    }

    void measure(double width) {
      if (width == measuredFor) {
        return;
      }
      busy = true;
      try {
        applyCss();
        resize(width, Math.ceil(prefHeight(width)));
        layout();
      } finally {
        busy = false;
      }
      measuredFor = width;
    }

    @Override
    public void requestLayout() {
      super.requestLayout();
      if (stale != null && !busy) {
        measuredFor = Double.NaN;
        stale.run();
      }
    }
  }

  /** Which passages are open. */
  interface Opened {
    /** How many of its lines a passage displays. */
    int lines(Removed removed);

    void show(Removed removed, int lines);
  }

  /** The words in the place of lines without change. */
  private static final class GapLine extends Label implements Pressed {
    private final Runnable show;

    GapLine(String words, Runnable show) {
      super(words);
      this.show = show;
      getStyleClass().add("change-gap");
      setMaxWidth(Double.MAX_VALUE);
      setCursor(Cursor.HAND);
      setAccessibleRole(AccessibleRole.BUTTON);
    }

    @Override
    public void press() {
      show.run();
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        press();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  /** One passage that was removed. */
  static final class Block extends VBox implements Pressed {
    private final Removed removed;
    private final Opened opened;

    Block(Removed removed, Opened opened, Words words) {
      this.removed = removed;
      this.opened = opened;
      getStyleClass().add("change-removed-block");
      int lines = opened.lines(removed);
      for (int i = 0; i < lines; i++) {
        TextFlow flow = line(removed.lines().get(i));
        if (i == 0) {
          removed
              .word()
              .ifPresent(word ->
                  flow.getChildren()
                      .add(
                          text(
                              "  " + word + (removed.opens() ? lines > 1 ? " ▾" : " ▸" : ""),
                              "change-word")));
        }
        getChildren().add(flow);
      }
      int rest = removed.lines().size() - lines;
      // An entry that is closed says it by its sign.
      if (rest > 0 && (removed.word().isEmpty() || lines > 1)) {
        Label more = new Label(words.count("editor.marks.more", rest));
        more.getStyleClass().add("change-more");
        getChildren().add(more);
      }
      setAccessibleRole(removed.opens() ? AccessibleRole.BUTTON : AccessibleRole.TEXT);
      String said =
          removed.lines().stream()
              .limit(lines)
              .map(line ->
                  line.pieces().stream()
                      .filter(Piece::struck)
                      .map(Piece::text)
                      .collect(Collectors.joining(" … ")))
              .collect(Collectors.joining(" "));
      setAccessibleText(
          removed
              .word()
              .map(word -> words.text("editor.marks.entry", word, spoken(said)))
              .orElseGet(() -> words.text("editor.marks.removed", spoken(said))));
      if (removed.opens()) {
        setCursor(Cursor.HAND);
      }
    }

    private static TextFlow line(Former former) {
      TextFlow flow = new TextFlow();
      flow.getStyleClass().add("change-line");
      flow.getChildren().add(text(Former.PREFIX, "change-prefix"));
      int left = LONGEST;
      for (Piece piece : former.pieces()) {
        String shown = piece.text();
        if (shown.length() > left) {
          shown = shown.substring(0, left) + "…";
        }
        left = Math.max(0, left - shown.length());
        flow.getChildren().add(text(DisplayText.of(shown), piece.struck() ? STRUCK : AROUND));
      }
      return flow;
    }

    private static Text text(String content, String styleClass) {
      Text text = new Text(content);
      text.getStyleClass().addAll("text", styleClass);
      return text;
    }

    Removed removed() {
      return removed;
    }

    @Override
    public void press() {
      int lines = opened.lines(removed);
      boolean closes = lines == removed.lines().size();
      opened.show(
          removed, closes ? removed.first() : Math.min(removed.lines().size(), lines + MORE));
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return attribute == AccessibleAttribute.EXPANDED
          ? opened.lines(removed) > removed.first()
          : super.queryAccessibleAttribute(attribute, parameters);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE && removed.opens()) {
        press();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  /** The labels at the end of a line: the first ones, and how many others there are. */
  static final class Labels extends Pane {
    private final List<Label> labels = new ArrayList<>();
    private final Words words;
    private final More more = new More();
    private boolean all;

    /** Runs when the others are asked for. */
    private final Runnable changed;

    /** The number of labels that are displayed. */
    private int shown;

    private final class More extends Label implements Pressed {
      More() {
        getStyleClass().addAll("change-label", "change-label-more");
        setAccessibleRole(AccessibleRole.BUTTON);
        setCursor(Cursor.HAND);
      }

      @Override
      public void press() {
        all = true;
        changed.run();
      }

      @Override
      public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
        if (action == AccessibleAction.FIRE) {
          press();
        } else {
          super.executeAccessibleAction(action, parameters);
        }
      }
    }

    Labels(List<LineMarks.Label> texts, Words words, Runnable changed) {
      this.words = words;
      this.changed = changed;
      setManaged(false);
      setPickOnBounds(false);
      getStyleClass().add("change-labels");
      for (LineMarks.Label text : texts) {
        Label label = new Label(text.text());
        label.getStyleClass().add("change-label");
        label.setAccessibleText(text.spoken());
        labels.add(label);
      }
      getChildren().addAll(labels);
      getChildren().add(more);
    }

    private static double width(Label label) {
      return Math.ceil(label.prefWidth(-1));
    }

    private void say(int count) {
      shown = count;
      int rest = labels.size() - count;
      for (int i = 0; i < labels.size(); i++) {
        labels.get(i).setVisible(i < count);
      }
      more.setVisible(rest > 0);
      more.setText("+" + rest);
      more.setAccessibleText(
          words.text(
              "editor.marks.labels",
              rest,
              labels.stream()
                  .skip(count)
                  .map(Label::getAccessibleText)
                  .collect(Collectors.joining(", "))));
    }

    private double widthOfShown() {
      double width = 0;
      for (Label label : visible()) {
        width += width(label) + LABEL_GAP;
      }
      return Math.max(0, width - LABEL_GAP);
    }

    private List<Label> visible() {
      List<Label> visible = new ArrayList<>(labels.subList(0, shown));
      if (more.isVisible()) {
        visible.add(more);
      }
      return visible;
    }

    /**
     * Places them on one line if they fit.
     *
     * @return false if they need more
     */
    boolean fit(double room) {
      applyCss();
      say(all ? labels.size() : Math.min(LABELS, labels.size()));
      if (widthOfShown() > room) {
        return false;
      }
      place(Double.MAX_VALUE);
      return true;
    }

    /** Has as many as there is room for on one line, perhaps none at all. */
    void squeeze(double room) {
      while (!fits(room) && shown > 0) {
        say(shown - 1);
      }
      if (!fits(room)) {
        more.setVisible(false);
      }
      place(Double.MAX_VALUE);
    }

    private boolean fits(double room) {
      return widthOfShown() <= room;
    }

    /** Places them on as many lines as they need. */
    void wrap(double width) {
      place(width);
    }

    private void place(double width) {
      double x = 0;
      double y = 0;
      double widest = 0;
      double high = 0;
      for (Label label : visible()) {
        double own = Math.min(width, width(label));
        if (x > 0 && x + own > width) {
          x = 0;
          y += high + 2;
        }
        high = Math.ceil(label.prefHeight(-1));
        label.resizeRelocate(x, y, own, high);
        x += own + LABEL_GAP;
        widest = Math.max(widest, x - LABEL_GAP);
      }
      resize(widest, y + high);
    }

    /** For a screen reader. */
    List<Node> nodes() {
      return List.copyOf(visible());
    }
  }

  /** The sign in the margin beside a line: its shape says what the line became, as its colour. */
  static final class Beside extends Region {
    static final PseudoClass ADDED = PseudoClass.getPseudoClass("added");
    static final PseudoClass CHANGED = PseudoClass.getPseudoClass("changed");
    static final PseudoClass REMOVED = PseudoClass.getPseudoClass("removed");
    static final double WIDTH = 5;

    Beside() {
      getStyleClass().add("change-mark");
      setManaged(false);
      setMouseTransparent(true);
      setAccessibleRole(AccessibleRole.TEXT);
    }

    /**
     * @param kind of the line; null for a place where something was removed
     */
    void show(Kind kind, String said) {
      pseudoClassStateChanged(ADDED, kind == Kind.ADDED);
      pseudoClassStateChanged(CHANGED, kind == Kind.CHANGED);
      pseudoClassStateChanged(REMOVED, kind == null);
      setAccessibleText(said);
    }
  }
}
