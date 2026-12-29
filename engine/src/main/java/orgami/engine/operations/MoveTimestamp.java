package orgami.engine.operations;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Trees;

/**
 * Moves or resizes a timestamp where it is (plan/FIDELITY.md, F07), as {@code org-timestamp-change}
 * does: the date gets its day name in the language of the preferences, the times two digits, the
 * cookies stay as they are written, nothing else in the entry changes and nothing is recorded.
 *
 * <p>This is what a drag in a calendar does to a timestamp of the title or the body. For a
 * scheduled date or a deadline a drag is {@link SetDate}, which records the change; this operation
 * accepts them too, as {@code S-right} on the planning line does (oracle {@code
 * move-day-scheduled}).
 *
 * @param at where the timestamp starts, in UTF-16 units from the start of the entry
 * @param written the timestamp as it was displayed, brackets included, against a file that has
 *     changed. The two dates of a range across days, joined by {@code --}, move together; one of
 *     them alone moves alone (oracle {@code move-day-range-start}, {@code move-day-range-end})
 */
public record MoveTimestamp(int at, String written, DateMove move) implements Operation {
  public MoveTimestamp {
    Objects.requireNonNull(written);
    Objects.requireNonNull(move);
  }

  @Override
  public String name() {
    return "move-timestamp";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    SourceText source = plan.document().source();
    Entry entry = plan.document().allEntries().get(target);
    int entryStart = entry.span().start();
    long start = (long) entryStart + at;
    if (at < 0
        || written.isEmpty()
        || start + written.length() > entry.ownSpan().end()
        || !source.text().startsWith(written, (int) start)) {
      return new Outcome.Refused(Refusal.TIMESTAMP_NOT_FOUND, entryStart);
    }
    Span place = new Span((int) start, (int) start + written.length());
    Stamps stamps = new Stamps(situation.preferences().format());
    if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, place.start());
    }
    Optional<String> moved = moved(plan, place.start(), stamps);
    if (moved.isPresent() && !plan.isRefused()) {
      write(situation, plan, entry, place, moved.get());
    }
    return plan.build();
  }

  /** Returns the new text, or nothing after a refusal. */
  private Optional<String> moved(PlanBuilder plan, int offset, Stamps stamps) {
    List<String> texts = new ArrayList<>();
    List<StampText> parts = new ArrayList<>();
    for (String text : written.split("(?<=[>\\]])--(?=[<\\[])", -1)) {
      Optional<StampText> part =
          StampText.isFoundByEmacs(text) ? StampText.of(text) : Optional.empty();
      if (part.isEmpty()) {
        plan.refuse(Refusal.UNUSUAL_TIMESTAMP, offset);
        return Optional.empty();
      }
      parts.add(part.get());
    }
    boolean one = move instanceof DateMove.ByDays || move instanceof DateMove.ByMinutes;
    if (parts.size() > (one ? 2 : 1)) {
      plan.refuse(Refusal.UNUSUAL_TIMESTAMP, offset);
      return Optional.empty();
    }
    for (StampText part : parts) {
      Optional<StampText> changed = changed(plan, offset, part);
      if (changed.isEmpty()) {
        return Optional.empty();
      }
      LocalDate date = changed.get().date();
      if (date.getYear() < 0 || date.getYear() > 9999) {
        plan.refuse(Refusal.INVALID_DATE, offset);
        return Optional.empty();
      }
      texts.add(changed.get().write(stamps));
    }
    return Optional.of(String.join("--", texts));
  }

  private Optional<StampText> changed(PlanBuilder plan, int offset, StampText old) {
    Optional<Refusal> defect =
        switch (move) {
          case DateMove.ByDays _ -> Optional.empty();
          case DateMove.ByMinutes _ -> missing(old.start());
          case DateMove.Until(ClockTime end) ->
              missing(old.end())
                  .or(() ->
                      When.isEnd(old.start().orElseThrow(), end)
                          ? Optional.empty()
                          : Optional.of(Refusal.INVALID_TIME));
          case DateMove.To(When when) ->
              when.defect()
                  .or(() ->
                      old.hasSingleSpaces()
                          ? Optional.empty()
                          : Optional.of(Refusal.UNUSUAL_TIMESTAMP));
        };
    if (defect.isPresent()) {
      plan.refuse(defect.get(), offset);
      return Optional.empty();
    }
    return Optional.of(
        switch (move) {
          case DateMove.ByDays(int days) -> old.on(old.date().plusDays(days));
          case DateMove.ByMinutes(int minutes) -> old.later(minutes);
          case DateMove.Until(ClockTime end) -> old.at(old.date(), old.start(), Optional.of(end));
          case DateMove.To(When when) ->
              old.retyped().at(when.date().toLocalDate().orElseThrow(), when.start(), when.end());
        });
  }

  private static Optional<Refusal> missing(Optional<ClockTime> time) {
    return time.isPresent() ? Optional.empty() : Optional.of(Refusal.TIME_MISSING);
  }

  private static void write(
      Situation situation, PlanBuilder plan, Entry entry, Span place, String text) {
    int target = situation.target();
    SourceText source = plan.document().source();
    if (place.start() < entry.headline().span().end()) {
      Headline line = Headline.of(source, entry, situation.file().settings().syntax());
      int start = Headline.place(source, entry).start();
      Span inLine = new Span(place.start() - start, place.end() - start);
      if (line.line().title().filter(title -> contains(title, inLine)).isEmpty()) {
        plan.refuse(Refusal.TIMESTAMP_NOT_MOVABLE, place.start());
        return;
      }
      // Oracle move-day-title: the tags are not aligned again.
      Span title = line.line().title().get();
      String old = line.title();
      String changed =
          old.substring(0, inLine.start() - title.start())
              + text
              + old.substring(inLine.end() - title.start());
      plan.outline(target, outline -> outline.withTitle(changed));
      plan.headline(target, line.changed(inLine.start(), inLine.end(), text));
      return;
    }
    if (entry.planning().filter(line -> contains(line.span(), place)).isPresent()) {
      restamp(situation, plan, entry, place, text);
      return;
    }
    List<Node> path =
        entry.section().map(section -> Trees.path(section, place.start())).orElse(List.of());
    boolean movable =
        !path.isEmpty()
            && path.stream()
                .noneMatch(node -> node instanceof KeywordLine || node instanceof PropertyDrawer)
            && !isClockLine(source, place.start())
            && !plan.isLoneDelimiter(Part.of(plan.document(), target), place.start());
    if (!movable) {
      plan.refuse(Refusal.TIMESTAMP_NOT_MOVABLE, place.start());
      return;
    }
    plan.withinLine(target, place, text);
  }

  private static void restamp(
      Situation situation, PlanBuilder plan, Entry entry, Span place, String text) {
    List<PlanningPair> pairs = entry.planning().orElseThrow().pairs();
    for (int i = 0; i < pairs.size(); i++) {
      Optional<Span> stamp = pairs.get(i).timestamp().map(node -> node.span());
      if (stamp.filter(span -> contains(span, place)).isPresent()) {
        Metadata metadata =
            Metadata.forDates(
                plan, situation.target(), situation.preferences().format().adaptIndentation());
        String old = plan.document().source().text(stamp.get());
        int start = place.start() - stamp.get().start();
        metadata.restamp(i, old.substring(0, start) + text + old.substring(start + place.length()));
        metadata.write();
        return;
      }
    }
    plan.refuse(Refusal.TIMESTAMP_NOT_MOVABLE, place.start());
  }

  /** Emacs writes the duration of a clock line again when one of its times changes (F16). */
  private static boolean isClockLine(SourceText source, int offset) {
    int start = source.lineStart(source.positionAt(offset).line());
    return source.text(new Span(start, offset)).strip().regionMatches(true, 0, "CLOCK:", 0, 6);
  }

  private static boolean contains(Span outer, Span inner) {
    return outer.start() <= inner.start() && inner.end() <= outer.end();
  }

  /** Does not print the text of the file. */
  @Override
  public String toString() {
    return "MoveTimestamp[at=" + at + ", move=" + move + "]";
  }
}
