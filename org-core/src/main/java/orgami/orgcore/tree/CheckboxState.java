package orgami.orgcore.tree;

/** What the checkbox of a list item says. */
public enum CheckboxState {
  /** {@code [ ]}. */
  EMPTY,
  /** {@code [X]}. */
  CHECKED,
  /** {@code [-]}: some of the items below are checked. */
  PARTIAL
}
