package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.Map;
import orgami.engine.operations.FeatureCases.Deviation;

/**
 * The deviations of plan/FIDELITY.md whose operation is not written yet. Whoever writes it moves
 * them to its {@link FeatureCases}, with the result of orgami.
 */
final class PendingCases {
  private PendingCases() {}

  static final Map<String, Deviation> DEVIATIONS =
      Map.ofEntries(
          // F02
          entry("repeat-hour-without-time", Deviation.later()),
          entry("repeat-many-steps-refused", Deviation.later()),
          // F05
          entry("schedule-change-text-between", Deviation.later()),
          entry("schedule-remove-body", Deviation.later()),
          // F06
          entry("deadline-remove-body", Deviation.later()),
          // F13
          entry("demote-subtree-empty-headline", Deviation.later()),
          // F15
          entry("note-drawer-like-line", Deviation.later()));
}
