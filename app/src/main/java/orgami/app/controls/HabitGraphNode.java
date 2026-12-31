package orgami.app.controls;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javafx.css.PseudoClass;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import orgami.app.model.HabitMark;
import orgami.engine.agenda.HabitGraph;
import orgami.engine.agenda.HabitGraph.Stage;

/**
 * The graph of a habit, as Org draws it: a column for each day, in the colour that says whether it
 * was too early, time, the last day or too late to do it. A dot is a day on which it was done, and
 * today is underlined. The row says it in words, and so does the tooltip.
 */
public final class HabitGraphNode extends Region {
  /** The width of a day, in sizes of the text. */
  private static final double DAY = 0.5;

  private static final PseudoClass PALE = PseudoClass.getPseudoClass("pale");
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final Map<Stage, PseudoClass> STAGES =
      new EnumMap<>(
          Map.of(
              Stage.CLEAR, PseudoClass.getPseudoClass("clear"),
              Stage.READY, PseudoClass.getPseudoClass("ready"),
              Stage.ALERT, PseudoClass.getPseudoClass("alert"),
              Stage.OVERDUE, PseudoClass.getPseudoClass("overdue")));

  private final List<Region> days = new ArrayList<>();
  private final Tooltip words = new Tooltip();
  private int shown;

  public HabitGraphNode() {
    getStyleClass().add("habit-graph");
    Tooltip.install(this, words);
  }

  /** Returns how wide a graph is: whole pixels for each day, so that all look the same. */
  public static double width(int days, double em) {
    return days * Math.max(3, Math.floor(DAY * em));
  }

  public void show(HabitMark mark) {
    HabitGraph graph = mark.graph();
    words.setText(mark.description());
    shown = graph.days().size();
    while (days.size() < shown) {
      Region day = new Region();
      day.getStyleClass().add("habit-day");
      days.add(day);
      getChildren().add(day);
    }
    for (int i = 0; i < days.size(); i++) {
      Region node = days.get(i);
      node.setVisible(i < shown);
      if (i < shown) {
        HabitGraph.Day day = graph.days().get(i);
        STAGES.forEach((stage, style) -> node.pseudoClassStateChanged(style, stage == day.stage()));
        node.pseudoClassStateChanged(PALE, day.pale());
        node.pseudoClassStateChanged(DONE, day.done());
        node.pseudoClassStateChanged(TODAY, day.date().equals(graph.today()));
      }
    }
    requestLayout();
  }

  @Override
  protected void layoutChildren() {
    double width = shown == 0 ? 0 : getWidth() / shown;
    for (int i = 0; i < shown; i++) {
      days.get(i).resizeRelocate(i * width, 0, width, getHeight());
    }
  }
}
