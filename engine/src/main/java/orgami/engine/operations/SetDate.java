package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.LogMode;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Schedules an entry or gives it a deadline (plan/FIDELITY.md, F05 and F06), as {@code
 * org-schedule} and {@code org-deadline} do with a date: the item goes to the start of the planning
 * line, {@code CLOSED} goes away, and the change of an older date may be recorded. A scheduled
 * entry or a deadline that is dragged in a calendar is this too (F07).
 *
 * <p>The old times go. The old cookies stay, unless one is given here: then both are replaced
 * (oracle {@code schedule-change-repeater}, {@code schedule-change-delay}). To remove a repeater
 * and leave the date, Org has no command, and there is none here.
 *
 * <p>The same date again changes nothing; but if it repeats and changes are recorded, Emacs writes
 * a record, and so does this (oracle {@code schedule-same-date-repeater}).
 *
 * @param which {@code SCHEDULED} or {@code DEADLINE}
 * @param warning the cookie of a deadline, or the delay of a scheduled date
 * @param note for a record that wants one
 */
public record SetDate(
    PlanningKeyword which,
    When when,
    Optional<Repeater> repeater,
    Optional<Delay> warning,
    NoteInput note)
    implements Operation {
  /**
   * @throws IllegalArgumentException if {@code which} is {@code CLOSED}
   */
  public SetDate {
    DateRecord.requireDate(which);
    Objects.requireNonNull(when);
    Objects.requireNonNull(repeater);
    Objects.requireNonNull(warning);
    Objects.requireNonNull(note);
  }

  @Override
  public String name() {
    return "set-planning-date";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    int offset = plan.document().allEntries().get(target).span().start();
    FormatPreferences format = situation.preferences().format();
    Stamps stamps = new Stamps(format);
    when.defect().ifPresent(reason -> plan.refuse(reason, offset));
    if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, offset);
    }
    if (plan.isRefused()) {
      return plan.build();
    }

    Metadata metadata = Metadata.forDates(plan, target, format.adaptIndentation());
    Optional<String> old = metadata.stamp(which);
    if (old.filter(Predicate.not(SetDate::isRead)).isPresent()) {
      plan.refuse(Refusal.UNUSUAL_TIMESTAMP, metadata.lineStart());
      return plan.build();
    }
    String plain =
        stamps
            .stamp(
                true,
                when.date().toLocalDate().orElseThrow(),
                when.start(),
                when.end(),
                Optional.empty(),
                Optional.empty())
            .format();
    String cookies = newCookies().or(() -> old.flatMap(StampText::keptCookies)).orElse("");
    metadata.add(
        which,
        cookies.isEmpty() ? plain : StampText.withCookies(plain, " " + cookies),
        PlanningKeyword.CLOSED);

    // Emacs compares before it puts the cookies back.
    boolean changes = old.isPresent() && !old.get().equals(plain);
    LogMode mode = changes ? DateRecord.mode(DateRecord.rules(situation), which) : LogMode.NONE;
    String heading =
        changes ? DateRecord.changed(which, old.get(), stamps.inactive(situation.now())) : "";
    return DateRecord.finish(situation, plan, metadata, which, mode, heading, note);
  }

  /**
   * Returns whether the repeater and the delay of a timestamp both stay when another date is set
   * without cookies. Org keeps those that it reads together only.
   */
  public static boolean keepsCookies(String old) {
    return OrgTimestamp.parse(old)
        .filter(DateStamp.class::isInstance)
        .map(DateStamp.class::cast)
        .flatMap(stamp ->
            OrgTimestamp.parse("<2000-01-01 " + StampText.keptCookies(old).orElse("") + ">")
                .filter(DateStamp.class::isInstance)
                .map(DateStamp.class::cast)
                .map(kept ->
                    kept.repeater().equals(stamp.repeater()) && kept.delay().equals(stamp.delay())))
        .orElse(true);
  }

  /** Returns whether orgami and Org read every part of a timestamp; other text would be lost. */
  private static boolean isRead(String stamp) {
    return OrgTimestamp.parse(stamp)
        .filter(value -> !(value instanceof DateStamp date) || date.rest().isEmpty())
        .isPresent();
  }

  private Optional<String> newCookies() {
    if (repeater.isEmpty() && warning.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(Stamps.cookies(repeater, warning));
  }
}
