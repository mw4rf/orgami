package orgami.engine.operations;

import static java.util.Map.entry;
import static orgami.engine.operations.DateSteps.writes;

import java.util.List;
import java.util.Map;
import orgami.orgcore.tree.PlanningKeyword;

/** F05: {@link SetDate}, {@link RemoveDate} and {@link SetWarning} on the scheduled date. */
final class F05Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F05";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-schedule",
        (step, file, entry) -> DateSteps.planned(PlanningKeyword.SCHEDULED, step, file, entry));
  }

  @Override
  public List<Sample> samples() {
    return DateSteps.samples(PlanningKeyword.SCHEDULED);
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        entry("schedule-change-double-spaces", Deviation.refuses(Refusal.PLANNING_TEXT_LOST)),
        entry("schedule-change-text-between", Deviation.refuses(Refusal.PLANNING_TEXT_LOST)),
        entry("schedule-remove-text-joined", Deviation.refuses(Refusal.PLANNING_TEXT_LOST)),
        // Emacs has a tab in the lines of the record; Logbook writes spaces at any depth. Goes away
        // as soon as Logbook uses Metadata.margin.
        entry(
            "schedule-log-indented-deep",
            writes(
                """
                ********* TODO Walk
                          SCHEDULED: <2024-03-05 Tue>
                          - Rescheduled from "[2024-03-01 Fri]" on [2024-02-29 Thu 14:05]
                Text
                """,
                """
                ********* TODO Walk
                          SCHEDULED: <2024-03-05 Tue>
                          :LOGBOOK:
                          - Rescheduled from "[2024-03-01 Fri]" on [2024-02-29 Thu 14:05]
                          :END:
                Text
                """)),
        entry(
            "schedule-remove-body",
            writes(
                """
                * TODO Walk
                Text
                SCHEDULED: <2024-03-02 Sat>
                Text SCHEDULED: <2024-03-03 Sun> more
                #+begin_example
                SCHEDULED: <2024-03-04 Mon>
                #+end_example
                ** Child
                SCHEDULED: <2024-03-04 Mon>
                """,
                """
                * TODO Walk
                Text
                SCHEDULED: <2024-03-02 Sat>
                Text SCHEDULED: <2024-03-03 Sun> more
                #+begin_example
                SCHEDULED: <2024-03-04 Mon>
                #+end_example
                ** Child
                SCHEDULED: <2024-03-04 Mon>
                """)),
        entry(
            "schedule-lower-case-remove-body",
            writes(
                """
                * TODO Walk
                Text scheduled: <2024-02-27 Tue> and SCHEDULED: <2024-02-26 Mon> more.
                """,
                """
                * TODO Walk
                :LOGBOOK:
                - Not scheduled, was "[2024-02-28 Wed]" on [2024-02-29 Thu 14:05]
                :END:
                Text scheduled: <2024-02-27 Tue> and SCHEDULED: <2024-02-26 Mon> more.
                """)));
  }
}
