package orgami.engine.operations;

import java.util.Map;
import orgami.engine.operations.FeatureCases.Deviation;

/**
 * The deviations of plan/FIDELITY.md whose operation is not written yet. Whoever writes it moves
 * them to its {@link FeatureCases}, with the result of orgami.
 */
final class PendingCases {
  private PendingCases() {}

  /**
   * The operations have all their own. These are commands of the editor ({@code
   * orgami.engine.editing.structure}), which are no operations: Emacs moves the caret or writes a
   * part, then fails, and orgami refuses. Their own tests show what is done instead.
   */
  static final Map<String, Deviation> DEVIATIONS =
      Map.of(
          "edit-structure-drawer-region-headline", Deviation.later(),
          "edit-structure-move-subtree-down-last", Deviation.later(),
          "edit-structure-move-subtree-up-first", Deviation.later(),
          "edit-structure-promote-region-top-level", Deviation.later());
}
