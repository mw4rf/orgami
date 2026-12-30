package orgami.engine.operations;

import orgami.engine.index.FileOutline;

/**
 * Says that the entries directly below an entry are to be done one after the other, or no longer
 * (plan/FIDELITY.md, F09): the property {@code ORDERED}, as {@code org-toggle-ordered-property}
 * writes it at Org's defaults, without a tag. One that is inherited does not count, nor does the
 * value {@code nil} (oracle {@code ordered-*}).
 */
public record ToggleOrdered() implements Operation {
  private static final String ORDERED = "ORDERED";

  @Override
  public String name() {
    return "toggle-ordered";
  }

  @Override
  public Outcome plan(Situation situation) {
    boolean ordered =
        FileOutline.of(situation.file())
            .entries()
            .get(situation.target())
            .ownProperty(ORDERED)
            .isPresent();
    Operation change =
        ordered
            ? new DeleteProperty(PropertyHolder.ENTRY, ORDERED)
            : new SetProperty(PropertyHolder.ENTRY, ORDERED, "t");
    return change.plan(situation);
  }
}
