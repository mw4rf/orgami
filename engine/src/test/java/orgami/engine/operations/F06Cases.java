package orgami.engine.operations;

import static java.util.Map.entry;
import static orgami.engine.operations.DateSteps.writes;

import java.util.List;
import java.util.Map;
import orgami.orgcore.tree.PlanningKeyword;

/** F06: {@link SetDate}, {@link RemoveDate} and {@link SetWarning} on the deadline. */
final class F06Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F06";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-deadline",
        (step, file, entry) -> DateSteps.planned(PlanningKeyword.DEADLINE, step, file, entry));
  }

  @Override
  public List<Sample> samples() {
    return DateSteps.samples(PlanningKeyword.DEADLINE);
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        entry(
            "deadline-remove-body",
            writes(
                """
                * TODO Walk
                - Removed deadline, was "[2024-03-01 Fri]" on [2024-02-29 Thu 14:05]
                Text
                DEADLINE: <2024-03-02 Sat>
                Text
                """,
                """
                * TODO Walk
                :LOGBOOK:
                - Removed deadline, was "[2024-03-01 Fri]" on [2024-02-29 Thu 14:05]
                :END:
                Text
                DEADLINE: <2024-03-02 Sat>
                Text
                """)),
        entry(
            "deadline-lower-case-remove-body",
            writes(
                """
                * TODO Walk
                Text deadline: <2024-02-27 Tue> and DEADLINE: <2024-02-26 Mon> more.
                """,
                """
                * TODO Walk
                :LOGBOOK:
                - Removed deadline, was "[2024-02-28 Wed]" on [2024-02-29 Thu 14:05]
                :END:
                Text deadline: <2024-02-27 Tue> and DEADLINE: <2024-02-26 Mon> more.
                """)));
  }
}
