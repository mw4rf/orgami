package orgami.engine.operations;

import java.util.List;
import java.util.Map;

/** F17: {@link UpdateCookies}, and {@link SetState} on the entries above. */
final class F17Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F17";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of("org-update-statistics-cookies", (step, _, _) -> new UpdateCookies(step.has(0)));
  }

  @Override
  public List<Sample> samples() {
    return List.of((random, _, _) -> new UpdateCookies(random.nextInt(4) == 0));
  }
}
