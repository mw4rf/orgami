package orgami.app.model;

import java.util.List;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.write.SelectedEntry;
import orgami.engine.clock.ClockedTime;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.report.DurationStyle;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Trees;

/**
 * The time that was spent on an entry, as its file has it. Immutable.
 *
 * @param lines the clock lines of the entry itself, in text order
 * @param own the minutes of those lines
 * @param withChildren the minutes of the entry and of all those under it
 * @param style how the sums are shown; a line shows what is written
 */
public record ClockLines(List<Line> lines, long own, long withChildren, DurationStyle style) {
  /**
   * One line.
   *
   * @param when its start and its end; may be empty
   * @param duration as written; empty if there is none
   * @param running whether it was started and not stopped
   */
  public record Line(String when, Optional<String> duration, boolean running) {}

  public ClockLines {
    lines = List.copyOf(lines);
  }

  public boolean isEmpty() {
    return lines.isEmpty() && withChildren == 0;
  }

  /** Reads an entry of an outline. */
  static ClockLines of(
      SelectedEntry entry,
      Optional<FileOutline> file,
      DateWords words,
      Messages messages,
      DurationStyle style) {
    EntryInfo info = entry.info();
    SourceText source = info.file().document().source();
    Optional<Section> section = info.entry().section();
    List<Line> lines =
        section.map(text -> Trees.all(text, Clock.class)).orElse(List.of()).stream()
            .map(clock ->
                new Line(
                    clock
                        .timestamp()
                        .map(at -> InspectorModel.when(at.value(), words, messages))
                        .orElse(""),
                    clock.duration().map(source::text),
                    RunningClocks.start(clock, source).isPresent()))
            .toList();
    if (file.isEmpty()) {
      return new ClockLines(lines, 0, 0, style);
    }
    ClockedTime time = ClockedTime.of(file.get());
    int index = entry.index();
    return new ClockLines(lines, time.own(index), time.withChildren(index), style);
  }
}
