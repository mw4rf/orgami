package orgami.app.journal;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.Label;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockWords;
import orgami.app.model.SignWords;
import orgami.engine.journal.DayJournal.Summary;

/**
 * What was done of a day, in words: the tasks and the time clocked.
 *
 * @param text empty if there is nothing to say
 * @param said for a screen reader
 */
record DaySummary(String text, String said) {
  static final DaySummary NONE = new DaySummary("", "");

  static DaySummary of(Summary value, SignWords words, Messages messages) {
    List<String> shown = new ArrayList<>();
    List<String> said = new ArrayList<>();
    if (value.tasks() > 0) {
      String done =
          messages.text(
              "journal.summary.done", messages.whole(value.done()), messages.whole(value.tasks()));
      shown.add(done);
      said.add(done);
    }
    if (value.clockedMinutes() > 0) {
      shown.add(messages.text("journal.summary.clocked", words.duration(value.clockedMinutes())));
      said.add(
          messages.text(
              "journal.summary.clocked", ClockWords.spoken(messages, value.clockedMinutes())));
    }
    return new DaySummary(String.join(" · ", shown), String.join(", ", said));
  }

  /** Shows it, or takes the label away. */
  void showIn(Label label) {
    label.setText(text);
    label.setAccessibleText(said);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }
}
