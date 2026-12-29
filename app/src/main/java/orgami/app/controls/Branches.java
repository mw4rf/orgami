package orgami.app.controls;

import orgami.app.model.ListItem.EntryRow;

/** What a list whose rows are a tree does when the user folds one. */
interface Branches {
  /**
   * @param subtree whether everything in the entry follows
   */
  void unfold(EntryRow row, boolean open, boolean subtree);
}
