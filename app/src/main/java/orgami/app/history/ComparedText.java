package orgami.app.history;

import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import orgami.app.editor.EditorAction.Command;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.LineFrame;
import orgami.app.editor.LineMarks;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.org.OrgMode;
import orgami.app.i18n.Messages;

/**
 * The text of one side of a merge with what changed in it, to be read and copied: nothing changes
 * it. It is as high as its text, up to a limit; the wheel moves what it is in when the text has no
 * more to show, and Tab leaves it.
 */
final class ComparedText extends Region {
  /** A longer text is scrolled in its place. */
  private static final double MOST = 340;

  /** What is no Org text has the margin of a page, where the marks are, and nothing else. */
  private static final LineStyle UNSTYLED =
      new LineStyle(
          List.of(),
          List.of(),
          Optional.of(
              new LineFrame(1, 0, 0, LineFrame.NONE, 0, false, false, false, false, false)));

  private final EditorControl control;

  /**
   * @param spoken what a screen reader says of the text besides itself
   */
  ComparedText(MergeQuestions.Sight.Text shown, Messages messages, String spoken) {
    getStyleClass().add("conflict-text");
    control = new EditorControl(messages);
    control.editableProperty().set(false);
    shown
        .settings()
        .ifPresentOrElse(
            settings -> OrgMode.install(control, _ -> settings).setPage(true),
            () -> control.setStyler((_, _) -> UNSTYLED));
    control.setKeys(
        control
            .keys()
            .with(KeyStroke.of(KeyCode.TAB), Command.FOCUS_NEXT)
            .with(KeyStroke.of(KeyCode.TAB, Modifier.SHIFT), Command.FOCUS_PREVIOUS));
    control.setPage(true, null);
    control.load(shown.text());
    // Whatever a note folds, what is chosen between is in sight.
    List.copyOf(control.document().foldHeaders()).forEach(control::unfold);
    LineMarks marks = shown.marks();
    control.setMarks(marks);
    if (!marks.isEmpty()) {
      NavigableMap<Integer, Integer> stretches =
          MarkBuilder.unchanged(marks, control.document().lineCount());
      control.foldUnchanged(stretches, lines -> messages.count("history.marks.unchanged", lines));
    }
    control.setAccessibleText(spoken);
    control.setAccessibleHelp(messages.text("conflict.text.help"));
    getChildren().add(control);
    addEventFilter(ScrollEvent.SCROLL, this::scrolled);
  }

  EditorControl control() {
    return control;
  }

  private void scrolled(ScrollEvent event) {
    if (hasMore(event.getDeltaY() < 0)) {
      return;
    }
    event.consume();
    if (getParent() != null) {
      Event.fireEvent(getParent(), event.copyFor(getParent(), getParent()));
    }
  }

  /** Whether the text goes on out of sight. */
  private boolean hasMore(boolean below) {
    return control.lookupAll(".scroll-bar").stream()
        .map(ScrollBar.class::cast)
        .filter(bar -> bar.getOrientation() == Orientation.VERTICAL && bar.isVisible())
        .anyMatch(bar -> below ? bar.getValue() < bar.getMax() : bar.getValue() > bar.getMin());
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double width) {
    return prefHeight(width);
  }

  @Override
  protected double computePrefHeight(double width) {
    double sides = snappedLeftInset() + snappedRightInset();
    double inner = (width < 0 ? prefWidth(-1) : width) - sides;
    return snappedTopInset()
        + snappedBottomInset()
        + Math.min(MOST, control.prefHeight(Math.max(1, inner)));
  }

  @Override
  protected void layoutChildren() {
    control.resizeRelocate(
        snappedLeftInset(),
        snappedTopInset(),
        Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset()),
        Math.max(0, getHeight() - snappedTopInset() - snappedBottomInset()));
  }
}
