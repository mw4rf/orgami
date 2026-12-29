package orgami.engine.operations;

import java.util.List;
import java.util.regex.Pattern;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.StructureDigest.Planning;

/**
 * Says how many days before a deadline its warning starts, or by how many days a scheduled entry is
 * delayed (plan/FIDELITY.md, F06), as {@code org-deadline} and {@code org-schedule} do with two
 * prefix arguments: the cookie {@code -3d} becomes the last part of the timestamp, which stays
 * where it is. Nothing is recorded (oracle {@code schedule-delay-prompt}, {@code
 * schedule-delay-prompt-replaces}).
 *
 * @param which {@code SCHEDULED} or {@code DEADLINE}
 */
public record SetWarning(PlanningKeyword which, int days) implements Operation {
  /** The cookies that go: Org does not see one written {@code --3d}. */
  private static final Pattern OLD = Pattern.compile(" -\\d+[hdwmy]");

  /**
   * @throws IllegalArgumentException if {@code which} is {@code CLOSED}, or if the number is
   *     negative or has more than nine digits
   */
  public SetWarning {
    DateRecord.requireDate(which);
    new Interval(days, Interval.Unit.DAY);
  }

  @Override
  public String name() {
    return "set-warning";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    FormatPreferences format = situation.preferences().format();
    Metadata metadata = Metadata.forDates(plan, target, format.adaptIndentation());
    List<PlanningKeyword> kinds = metadata.items().stream().map(Planning::keyword).toList();
    int item = kinds.indexOf(which);
    if (item < 0) {
      plan.refuse(Refusal.DATE_MISSING, plan.document().allEntries().get(target).span().start());
      return plan.build();
    }
    String old = metadata.items().get(item).timestamp();
    boolean usual =
        OrgTimestamp.parse(old)
            .filter(value ->
                value instanceof DateStamp stamp
                    && stamp.active()
                    && old.endsWith(">")
                    && stamp.rest().isEmpty()
                    && stamp.delay().filter(delay -> delay.firstOnly()).isEmpty())
            .isPresent();
    if (!usual) {
      plan.refuse(Refusal.UNUSUAL_TIMESTAMP, metadata.lineStart());
      return plan.build();
    }
    metadata.rewrite(
        item, StampText.withCookies(OLD.matcher(old).replaceAll(""), " -" + days + "d"));
    metadata.write();
    return plan.build();
  }
}
