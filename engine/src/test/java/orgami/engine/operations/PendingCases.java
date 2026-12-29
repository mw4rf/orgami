package orgami.engine.operations;

import java.util.Map;
import orgami.engine.operations.FeatureCases.Deviation;

/**
 * The deviations of plan/FIDELITY.md whose operation is not written yet. Whoever writes it moves
 * them to its {@link FeatureCases}, with the result of orgami.
 */
final class PendingCases {
  private PendingCases() {}

  /** Empty: every feature whose cases are recorded has its operation. */
  static final Map<String, Deviation> DEVIATIONS = Map.of();
}
