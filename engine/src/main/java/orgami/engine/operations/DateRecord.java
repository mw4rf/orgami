package orgami.engine.operations;

import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogMode;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The record of a date that was changed or removed, for {@link SetDate} and {@link RemoveDate}: the
 * texts of {@code org-log-note-headings}, and what is asked of the user.
 */
final class DateRecord {
  private DateRecord() {}

  /** Returns what the settings of the file say about a change of this date. */
  static LogMode mode(LogRules rules, PlanningKeyword which) {
    return which == PlanningKeyword.DEADLINE ? rules.redeadline() : rules.reschedule();
  }

  static String changed(PlanningKeyword which, String old, DateStamp now) {
    String what = which == PlanningKeyword.DEADLINE ? "New deadline from " : "Rescheduled from ";
    return heading(what, old, now);
  }

  static String removed(PlanningKeyword which, String old, DateStamp now) {
    String what =
        which == PlanningKeyword.DEADLINE ? "Removed deadline, was " : "Not scheduled, was ";
    return heading(what, old, now);
  }

  /** The old timestamp is copied whole, as an inactive one. */
  private static String heading(String what, String old, DateStamp now) {
    return what + "\"[" + old.substring(1, old.length() - 1) + "]\" on " + now.format();
  }

  /**
   * Checks the kind of date that an operation is asked to change.
   *
   * @throws IllegalArgumentException for {@code CLOSED}, which a change of state writes
   */
  static void requireDate(PlanningKeyword which) {
    if (which == PlanningKeyword.CLOSED) {
      throw new IllegalArgumentException("not a date that is set");
    }
  }

  /**
   * Writes the planning line and the record, and returns the outcome.
   *
   * @param mode what is recorded; {@code NONE} if there is nothing to record
   */
  static Outcome finish(
      Situation situation,
      PlanBuilder plan,
      Metadata metadata,
      PlanningKeyword which,
      LogMode mode,
      String heading,
      NoteInput note) {
    metadata.write();
    if (mode != LogMode.NOTE && note instanceof NoteInput.Text) {
      int target = situation.target();
      plan.refuse(
          Refusal.NOTE_NOT_EXPECTED, plan.document().allEntries().get(target).span().start());
    }
    if (plan.isRefused()) {
      return plan.build();
    }
    if (mode == LogMode.NOTE && note instanceof NoteInput.Unasked) {
      return new Outcome.NeedsInput(
          which == PlanningKeyword.DEADLINE
              ? Outcome.Question.DEADLINE_NOTE
              : Outcome.Question.SCHEDULE_NOTE);
    }
    // Oracle schedule-log-note-cancelled: the date changes all the same.
    if (mode != LogMode.NONE && !(note instanceof NoteInput.Cancelled)) {
      new Logbook(plan, situation.target(), metadata)
          .add(
              LogText.lines(heading, note instanceof NoteInput.Text(String text) ? text : ""),
              rules(situation));
    }
    return plan.build();
  }

  static LogRules rules(Situation situation) {
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(situation.target());
    return LogRules.of(entry);
  }
}
