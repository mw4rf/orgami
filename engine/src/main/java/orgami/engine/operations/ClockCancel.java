package orgami.engine.operations;

import java.util.Optional;
import orgami.engine.clock.RunningClock;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;

/**
 * Removes the line of the clock that runs on an entry (plan/FIDELITY.md, F16), as {@code
 * org-clock-cancel} does, and the drawer around it if only blank lines are left there.
 */
public record ClockCancel() implements Operation {
  @Override
  public String name() {
    return "clock-cancel";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(target);
    Optional<RunningClock> clock = ClockOut.running(plan, entry, target);
    if (clock.isPresent()) {
      boolean adapts = situation.preferences().format().adaptIndentation();
      new Logbook(plan, target, new Metadata(plan, target, adapts))
          .removeClock(clock.get().stamp().start(), _ -> true);
    }
    return plan.build();
  }
}
