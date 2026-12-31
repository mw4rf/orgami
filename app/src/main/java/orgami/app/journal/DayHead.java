package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockWords;
import orgami.app.model.DateWords;
import orgami.app.model.SignWords;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.engine.journal.DayJournal.Summary;

/**
 * The head of a day among others in a {@link DayStream}: its date in words, what is done of its
 * tasks and the time that was clocked, the pencil, and the title of its note if that says more than
 * the date. It is made for its day and does not change.
 */
final class DayHead extends Region {
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final PseudoClass FIRST = PseudoClass.getPseudoClass("first");
  private static final double GAP = 12;

  private final Label date = new Label();
  private final Label count = new Label();
  private final Label title = new Label();
  private final StackPane pencil;
  private final List<String> names = new ArrayList<>();
  private final Runnable write;

  /**
   * @param title of the note; empty if there is nothing to say
   * @param open goes to the page of the day
   * @param write goes there to write
   */
  DayHead(
      Messages messages,
      SessionState state,
      LocalDate day,
      String title,
      Optional<Summary> summary,
      boolean first,
      boolean writable,
      Runnable open,
      Runnable write) {
    this.write = write;
    getStyleClass().add("stream-day");
    pseudoClassStateChanged(TODAY, day.equals(state.today()));
    pseudoClassStateChanged(FIRST, first);
    DateWords words = new DateWords(messages, state.today());
    names.add(words.title(day));
    names.addAll(words.shorterTitles(day));
    date.setText(names.getFirst());
    date.getStyleClass().add("stream-day-date");
    date.setWrapText(true);
    setOnMouseClicked(event -> {
      if (event.getButton() == MouseButton.PRIMARY
          && event.isStillSincePress()
          && date.getBoundsInParent().contains(event.getX(), event.getY())) {
        event.consume();
        open.run();
      }
    });
    this.title.setText(title);
    this.title.getStyleClass().add("stream-day-title");
    this.title.setWrapText(true);
    this.title.setVisible(!title.isEmpty());
    List<String> shown = new ArrayList<>();
    List<String> said = new ArrayList<>();
    summary.ifPresent(value -> count(messages, state, value, shown, said));
    count.setText(String.join(" · ", shown));
    count.setAccessibleText(String.join(", ", said));
    count.getStyleClass().add("stream-day-count");
    count.setVisible(!shown.isEmpty());
    getChildren().addAll(date, count, this.title);
    if (writable) {
      pencil = new StackPane(Icon.PENCIL.node());
      pencil.getStyleClass().add("page-pencil");
      pencil.setPickOnBounds(true);
      pencil.setAccessibleRole(AccessibleRole.BUTTON);
      pencil.setAccessibleText(messages.text("journal.days.write", words.full(day)));
      pencil.setOnMouseClicked(event -> {
        event.consume();
        write.run();
      });
      getChildren().add(pencil);
    } else {
      pencil = null;
    }
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    setAccessibleText(
        Stream.concat(Stream.of(names.getFirst(), title), said.stream())
            .filter(one -> !one.isEmpty())
            .collect(Collectors.joining(", ")));
  }

  /** As the head of the column of a day says it. */
  private static void count(
      Messages messages, SessionState state, Summary value, List<String> shown, List<String> said) {
    if (value.tasks() > 0) {
      String done =
          messages.text(
              "journal.summary.done", messages.whole(value.done()), messages.whole(value.tasks()));
      shown.add(done);
      said.add(done);
    }
    if (value.clockedMinutes() > 0) {
      long minutes = value.clockedMinutes();
      SignWords words = new SignWords(messages, state.preferences(), state.today());
      shown.add(messages.text("journal.summary.clocked", words.duration(minutes)));
      said.add(messages.text("journal.summary.clocked", ClockWords.spoken(messages, minutes)));
    }
  }

  /** What the keyboard goes to: the date. Enter there is the pencil. */
  PagePart part() {
    return new PagePart(PagePart.Kind.TITLE, this, date, write);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    if (action == AccessibleAction.FIRE) {
      write.run();
    } else {
      super.executeAccessibleAction(action, parameters);
    }
  }

  // --- Layout --------------------------------------------------------------------------------

  /**
   * Places all in a width, or only measures: the count is at the right of the date, and under it
   * where there is no room for both.
   */
  private double place(double width, boolean really) {
    double left = snappedLeftInset();
    double room = width - left - snappedRightInset();
    double sign = pencil == null ? 0 : Math.ceil(pencil.prefWidth(-1));
    double words = room - (sign > 0 ? sign + GAP : 0);
    double counted = count.isVisible() ? Math.ceil(count.prefWidth(-1)) + GAP : 0;
    String name = names.getLast();
    for (String one : names) {
      date.setText(one);
      if (Math.ceil(date.prefWidth(-1)) <= words) {
        name = one;
        break;
      }
    }
    date.setText(name);
    double wide = Math.min(words, Math.ceil(date.prefWidth(-1)));
    double y = snappedTopInset();
    double high = Math.ceil(date.prefHeight(wide));
    boolean beside = wide + counted <= words;
    if (really) {
      date.resizeRelocate(left, y, wide, high);
      if (pencil != null) {
        double size = Math.ceil(pencil.prefHeight(-1));
        pencil.resizeRelocate(left + room - sign, y + Math.round((high - size) / 2), sign, size);
      }
    }
    if (count.isVisible() && beside) {
      if (really) {
        double size = Math.ceil(count.prefHeight(-1));
        // On the line of the date.
        double base = date.getBaselineOffset() - count.getBaselineOffset();
        count.resizeRelocate(
            left + words - counted + GAP, y + Math.round(base), counted - GAP, size);
      }
    }
    y += high;
    if (title.isVisible()) {
      y += line(title, left, y, words, really);
    }
    if (count.isVisible() && !beside) {
      y += line(count, left, y, words, really);
    }
    return y + snappedBottomInset();
  }

  private static double line(Label label, double x, double y, double width, boolean really) {
    double wide = Math.min(width, Math.ceil(label.prefWidth(-1)));
    double high = Math.ceil(label.prefHeight(wide));
    if (really) {
      label.resizeRelocate(x, y, wide, high);
    }
    return high;
  }

  @Override
  protected void layoutChildren() {
    place(getWidth(), true);
  }

  @Override
  protected double computePrefHeight(double width) {
    return place(width, false);
  }
}
