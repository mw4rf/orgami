package orgami.app.journal;

import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Skin;
import javafx.scene.control.skin.ButtonSkin;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.model.DateMark;

/**
 * A line of a day of the month that is open: its time, its mark and its title, with the date of a
 * deadline under it. The titles start at the same place, after a time or without one.
 */
final class BandLine extends Button {
  private final HBox parts;
  private final String time;
  private final String description;

  /**
   * @param time empty if it has none
   * @param mark as among the lines of the Journal
   */
  BandLine(
      String time, Region mark, String title, String description, Optional<DateMark> deadline) {
    // Shown by the parts.
    super(title);
    this.time = time;
    this.description = description;
    Label at = new Time(time);
    at.getStyleClass().add(time.isEmpty() ? "band-no-time" : "band-time");
    at.setMinWidth(USE_PREF_SIZE);
    VBox texts = new VBox(DayColumn.words(title, "journal-row-title"));
    texts.setMinWidth(0);
    deadline.map(DayMark::deadline).ifPresent(texts.getChildren()::add);
    HBox.setHgrow(texts, Priority.ALWAYS);
    // The whole line is what is clicked.
    mark.setMouseTransparent(true);
    parts = new HBox(at, mark, texts);
    parts.getStyleClass().add("band-line-parts");
    getStyleClass().add("band-line");
    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    setGraphic(parts);
    setMnemonicParsing(false);
    // Its height goes by its width.
    setWrapText(true);
    setMinWidth(0);
    setMaxWidth(Double.MAX_VALUE);
    say("");
  }

  /**
   * Says what the line has.
   *
   * @param state what is said after the time; may be empty
   */
  void say(String state) {
    setAccessibleText(
        Stream.of(time, state, description)
            .filter(text -> !text.isEmpty())
            .distinct()
            .reduce((one, other) -> one + ", " + other)
            .orElse(""));
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new LineSkin(this, parts);
  }

  /** The time of a line, or the room for one. */
  private static final class Time extends Label {
    /** What most times take with the margins of the label, in sizes of its text. */
    private static final double WIDTH = 3.9;

    Time(String text) {
      super(text);
    }

    @Override
    protected double computePrefWidth(double height) {
      return Math.max(super.computePrefWidth(height), Math.ceil(WIDTH * getFont().getSize()));
    }
  }

  /** Gives the parts the width of the line: a graphic has the width that it prefers else. */
  private static final class LineSkin extends ButtonSkin {
    private final Node parts;

    LineSkin(Button line, Node parts) {
      super(line);
      this.parts = parts;
    }

    @Override
    protected double computePrefHeight(
        double width, double top, double right, double bottom, double left) {
      return top + Math.ceil(parts.prefHeight(width < 0 ? -1 : width - left - right)) + bottom;
    }

    @Override
    protected double computeMinHeight(
        double width, double top, double right, double bottom, double left) {
      return computePrefHeight(width, top, right, bottom, left);
    }

    @Override
    protected void layoutChildren(double x, double y, double width, double height) {
      parts.resizeRelocate(x, y, width, height);
    }
  }
}
