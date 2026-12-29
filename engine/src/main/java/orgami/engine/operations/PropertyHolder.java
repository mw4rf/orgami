package orgami.engine.operations;

/** What has the property that an operation is about. */
public enum PropertyHolder {
  /** The entry of the situation. */
  ENTRY,
  /** The file: its drawer is before the first headline. The entry of the situation is ignored. */
  FILE;

  Operation.Reach reach() {
    return this == ENTRY ? Operation.Reach.ENTRY : Operation.Reach.WHOLE_FILE;
  }

  PropertyDrawer drawer(PlanBuilder plan, Situation situation) {
    return this == ENTRY
        ? entryDrawer(plan, situation, situation.target())
        : PropertyDrawer.ofFile(plan, situation.preferences().format());
  }

  /** Returns the drawer of an entry whose planning line does not change. */
  static PropertyDrawer entryDrawer(PlanBuilder plan, Situation situation, int entry) {
    var format = situation.preferences().format();
    return PropertyDrawer.ofEntry(
        plan, entry, new Metadata(plan, entry, format.adaptIndentation()), format);
  }

  /** Returns where a refusal points when no text is at fault. */
  int offset(Situation situation) {
    return this == ENTRY
        ? situation.file().document().allEntries().get(situation.target()).span().start()
        : 0;
  }
}
