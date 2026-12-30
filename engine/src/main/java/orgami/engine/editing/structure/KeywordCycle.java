package orgami.engine.editing.structure;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import orgami.engine.notes.DayNotes;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetState;
import orgami.engine.operations.When;
import orgami.engine.preferences.TodoPreferences.SequenceType;
import orgami.engine.settings.KeywordSequence;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Gives an entry its next state with the operation {@link SetState}, and a date with {@link
 * SetDate} if it is to have one, and follows the caret.
 */
final class KeywordCycle {
  private final Frame frame;
  private final Lines lines;
  private final SourceText source;

  KeywordCycle(Frame frame) {
    this.frame = frame;
    this.lines = frame.lines();
    this.source = frame.document().source();
  }

  KeywordResult result(
      boolean again, LocalDateTime now, NoteInput note, Repetition repetition, EntryDays days) {
    int entry = frame.entryOf(frame.caret());
    if (entry < 0) {
      return new KeywordResult.Answered(new EditResult.NothingToDo());
    }
    Optional<String> current = frame.entries().get(entry).headline().keyword().map(source::text);
    Optional<String> next = next(frame.editor().settings().keywords(), current, again);
    if (next.equals(current)) {
      return new KeywordResult.Answered(new EditResult.NothingToDo());
    }
    Outcome outcome = frame.run(new SetState(next, note, repetition), entry, now);
    if (current.isEmpty()
        && next.filter(word -> !frame.editor().settings().keywords().isDone(word)).isPresent()
        && !DayNotes.isPlanned(frame.entries().get(entry))) {
      Optional<LocalDate> day = days.of(frame.document(), entry);
      if (day.isPresent()) {
        outcome = scheduled(outcome, entry, day.get(), now);
      }
    }
    return switch (outcome) {
      case Outcome.NeedsInput(Outcome.Question question) -> new KeywordResult.Asks(question);
      case Outcome.Planned(EditPlan plan) -> {
        List<TextEdit> edits = frame.edits(plan);
        int caret = moved(entry, edits, frame.after(edits));
        int count = frame.entries().size();
        yield new KeywordResult.Answered(
            frame.edits(edits, caret, file -> file.allEntries().size() == count));
      }
      case Outcome.NoChange _, Outcome.Refused _ ->
          new KeywordResult.Answered(frame.without(outcome));
    };
  }

  /** Adds the scheduled date to a change of state, or refuses both. */
  private Outcome scheduled(Outcome outcome, int entry, LocalDate day, LocalDateTime now) {
    if (!(outcome instanceof Outcome.Planned(EditPlan state))) {
      return outcome;
    }
    SetDate date =
        new SetDate(
            PlanningKeyword.SCHEDULED,
            When.day(OrgDate.of(day)),
            Optional.empty(),
            Optional.empty(),
            new NoteInput.Unasked());
    return switch (frame.runAfter(state, date, entry, now)) {
      case Outcome.Planned(EditPlan dated) ->
          new Outcome.Planned(state.then(frame.document(), dated));
      case Outcome.Refused(var reason, _) ->
          new Outcome.Refused(reason, frame.entries().get(entry).span().start());
      // Neither is possible for an entry that has no such date.
      case Outcome.NoChange _, Outcome.NeedsInput _ -> outcome;
    };
  }

  /**
   * In a set of types the command goes to the done state, but to the next type when it is repeated
   * (oracle {@code edit-structure-todo-type-again}).
   */
  private static Optional<String> next(
      TodoKeywords keywords, Optional<String> current, boolean again) {
    if (again && current.isPresent()) {
      Optional<KeywordSequence> types =
          keywords.sequences().stream()
              .filter(sequence -> sequence.words().contains(current.get()))
              .findFirst()
              .filter(sequence -> sequence.type() == SequenceType.TYPE);
      if (types.isPresent()) {
        List<String> words = types.get().words();
        int at = words.indexOf(current.get()) + 1;
        return at < words.size() ? Optional.of(words.get(at)) : Optional.empty();
      }
    }
    return keywords.next(current);
  }

  private int moved(int index, List<TextEdit> edits, Document after) {
    int caret = frame.caret();
    Entry old = frame.entries().get(index);
    Entry now = after.allEntries().get(index);
    Lines nowLines = new Lines(after.source());
    if (caret <= lines.contentEnd(old.headline().span().start())) {
      return onHeadline(old, now, after, nowLines);
    }
    if (old.planning().isPresent()) {
      Span line = lines.content(old.planning().get().span().start());
      if (line.start() <= caret && caret <= line.end()) {
        return now.planning().isEmpty()
            // Oracle edit-structure-todo-reopen-caret-planning.
            ? nowLines.contentEnd(now.headline().span().start())
            : onPlanning(
                line, nowLines.content(now.planning().get().span().start()), after.source());
      }
    }
    if (lines.isStart(caret)) {
      // The new lines above come before the caret, the records do not (oracle
      // edit-structure-todo-log-caret-bodystart, edit-structure-todo-repeat-caret-bodystart).
      if (caret == Frame.bodyStart(old)) {
        return Frame.bodyStart(now);
      }
      if (caret == Frame.propertiesStart(old)) {
        return Frame.propertiesStart(now);
      }
    }
    Span line = lines.content(caret);
    for (TextEdit edit : edits) {
      boolean inLine = line.start() < edit.end() && edit.start() < line.end();
      if (inLine && old.propertyDrawer().filter(it -> it.span().contains(caret)).isPresent()) {
        // Oracle edit-structure-todo-repeat-caret-lastrepeat.
        return shifted(line.start(), edits);
      }
    }
    Matcher stamp = HeadlineParts.STAMP.matcher(source.text(line));
    while (stamp.find()) {
      int start = line.start() + stamp.start();
      int end = line.start() + stamp.end();
      if (start < caret
          && caret < end
          && edits.stream().anyMatch(edit -> edit.start() < end && start < edit.end())) {
        return shifted(end, edits);
      }
    }
    return shifted(caret, edits);
  }

  /** Before what is inserted at the place, and where a text was that is no longer there. */
  private static int shifted(int offset, List<TextEdit> edits) {
    int shift = 0;
    for (TextEdit edit : edits) {
      if (edit.start() >= offset) {
        break;
      }
      if (edit.end() > offset) {
        return edit.start() + shift;
      }
      shift += edit.growth();
    }
    return offset + shift;
  }

  private int onHeadline(Entry old, Entry now, Document after, Lines nowLines) {
    int caret = frame.caret();
    HeadlineParts parts = HeadlineParts.of(old, source, lines);
    HeadlineParts nowParts = HeadlineParts.of(now, after.source(), nowLines);
    if (caret < parts.starsEnd()) {
      return nowParts.start() + caret - parts.start();
    }
    if (caret <= parts.afterKeyword()) {
      return Math.min(nowParts.afterKeyword(), nowParts.tagsStart());
    }
    // Emacs takes the word away and writes it again (oracle
    // edit-structure-todo-commented-caret-title).
    if (parts.comment().isPresent()
        && parts.comment().get().start() <= caret
        && caret <= parts.comment().get().end()
        && nowParts.comment().isPresent()) {
      return nowParts.comment().get().start();
    }
    return parts.moved(caret, nowParts, source.text(), after.text());
  }

  private int onPlanning(Span old, Span now, SourceText after) {
    String before = source.text(old);
    String line = after.text(now);
    int offset = frame.caret() - old.start();
    if (HeadlineParts.STAMP.matcher(before).results().count()
        == HeadlineParts.STAMP.matcher(line).results().count()) {
      return now.start() + HeadlineParts.movedInText(before, line, offset);
    }
    int limit = Math.min(before.length(), line.length());
    int same = 0;
    while (same < limit && before.charAt(same) == line.charAt(same)) {
      same++;
    }
    int tail = 0;
    while (tail < limit - same
        && before.charAt(before.length() - 1 - tail) == line.charAt(line.length() - 1 - tail)) {
      tail++;
    }
    if (offset <= same) {
      return now.start() + offset;
    }
    int fromEnd = before.length() - offset;
    return fromEnd <= tail ? now.end() - fromEnd : now.start() + same;
  }
}
