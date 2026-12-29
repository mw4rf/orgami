package orgami.engine.operations;

import java.util.List;
import java.util.Map;

/** F07: {@link MoveTimestamp}, and {@link SetDate} for what a calendar shows of F05 and F06. */
final class F07Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F07";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-timestamp-up-day",
        DateSteps::byDays,
        "org-timestamp-up",
        (step, file, entry) -> DateSteps.byPart(1, step, file, entry),
        "org-timestamp-down",
        (step, file, entry) -> DateSteps.byPart(-1, step, file, entry),
        "org-timestamp",
        DateSteps::replaced);
  }

  @Override
  public Map<String, Deviation> deviations() {
    // Emacs does not find the timestamp and inserts the new one inside it.
    return Map.of("move-new-date-long-cookies", Deviation.refuses(Refusal.UNUSUAL_TIMESTAMP));
  }

  @Override
  public List<Sample> samples() {
    return List.of(DateSteps::anyMove);
  }
}
