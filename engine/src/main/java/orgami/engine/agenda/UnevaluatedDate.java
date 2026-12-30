package orgami.engine.agenda;

import orgami.engine.index.EntryInfo;
import orgami.orgcore.text.Span;

/**
 * A date given by an expression of the Emacs diary, {@code %%(…)}, that is not one of the closed
 * list that orgami reads ({@link orgami.orgcore.diary.DiaryExpression}). Emacs evaluates it for
 * each day; orgami does not (plan/PLAN.md §4) and reports it, so that the text can be shown.
 *
 * @param span the timestamp with its brackets, or the whole line for {@link Place#LINE}
 */
public record UnevaluatedDate(EntryInfo entry, Place place, Span span) {
  /** Where the expression is. */
  public enum Place {
    SCHEDULED,
    DEADLINE,
    /** A timestamp of the title or the body. */
    TIMESTAMP,
    /** A line that starts with the expression, followed by the text of the event. */
    LINE
  }
}
