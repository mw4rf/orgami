package orgami.engine.operations;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * Gives a property a value (plan/FIDELITY.md, F09), as {@code org-set-property} does: in the drawer
 * directly after the headline and the planning line, which is created if there is none.
 *
 * <p>The value must match the type of the property ({@link PropertyDefinition}); an empty one is
 * always possible. A property that already has the value stays as it is written.
 *
 * <p>An entry must not be designated by the identifier that the change takes away: for the key
 * {@code ID}, use {@code EntryRef.captureByContent}.
 *
 * @param key the name as it is to be written, also if the file has it in another letter case
 *     (oracle {@code property-replace-other-case}); {@code KEY+} is for the first line that adds to
 *     the value
 * @param value the blanks around it are left out
 */
public record SetProperty(PropertyHolder holder, String key, String value) implements Operation {
  public SetProperty {
    Objects.requireNonNull(holder);
    Objects.requireNonNull(key);
    Objects.requireNonNull(value);
  }

  /** Returns whether a name can be that of a property which the user gives a value. */
  public static boolean isSettable(String key) {
    return PropertyRules.refusal(key).isEmpty();
  }

  @Override
  public String name() {
    return "set-property";
  }

  @Override
  public Reach reach() {
    return holder.reach();
  }

  @Override
  public Outcome plan(Situation situation) {
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    PropertyDrawer drawer = holder.drawer(plan, situation);
    int offset = holder.offset(situation);
    PropertyRules.refusal(key).ifPresent(reason -> plan.refuse(reason, offset));
    if (PropertyRules.hasLineBreak(value)) {
      plan.refuse(Refusal.PROPERTY_VALUE_OF_SEVERAL_LINES, offset);
    }
    if (plan.isRefused()) {
      return plan.build();
    }
    String text = PropertyDrawer.trimmed(value);
    FileOutline outline = FileOutline.of(situation.file());
    Optional<EntryInfo> entry =
        holder == PropertyHolder.ENTRY
            ? Optional.of(outline.entries().get(situation.target()))
            : Optional.empty();
    if (has(drawer, outline, entry, text)) {
      return new Outcome.NoChange();
    }
    if (PropertyRules.extendsValue(key) && ownLines(drawer).size() > 1) {
      // Emacs fails there (oracle property-plus-key-several), and one of them would be a guess.
      plan.refuse(Refusal.SEVERAL_PROPERTY_LINES, offset);
    }
    if (!isAllowed(outline, entry, text)) {
      plan.refuse(Refusal.INVALID_PROPERTY_VALUE, offset);
    }
    if (PropertyDrawer.isSameKey(key, Identifiers.KEY)
        && Identifiers.in(situation.file()).contains(text)) {
      plan.refuse(Refusal.ID_ALREADY_USED, offset);
    }
    drawer.set(key, text);
    drawer.write();
    return plan.build();
  }

  /**
   * Compares with the whole value, that of the lines {@code KEY+} included (oracle {@code
   * property-replace-same-with-plus-lines}). An entry always has a category, its own or not (oracle
   * {@code property-category-inherited}). A key {@code KEY+} stands for its line alone (oracle
   * {@code property-plus-key-same}).
   */
  private boolean has(
      PropertyDrawer drawer, FileOutline outline, Optional<EntryInfo> entry, String text) {
    if (PropertyDrawer.isSameKey(key, PropertyRules.CATEGORY)) {
      return entry
          .map(EntryInfo::category)
          .or(() -> outline.inheritedProperty(key))
          .filter(text::equals)
          .isPresent();
    }
    return PropertyRules.extendsValue(key)
        ? ownLines(drawer).equals(List.of(text))
        : drawer.value(key).filter(text::equals).isPresent();
  }

  /** Returns the values of the lines that have exactly this key. */
  private List<String> ownLines(PropertyDrawer drawer) {
    return drawer.properties().stream()
        .filter(property -> PropertyDrawer.isSameKey(property.key(), key))
        .map(Property::value)
        .toList();
  }

  /** Two parts together are a text, whatever each of them is. */
  private boolean isAllowed(FileOutline outline, Optional<EntryInfo> entry, String text) {
    String name = PropertyRules.name(key);
    PropertyDefinition definition =
        entry
            .map(one -> PropertyDefinition.of(one, name))
            .orElseGet(() -> PropertyDefinition.of(outline, name));
    return text.isEmpty()
        || definition.type() == Type.TEXT
        || !PropertyRules.extendsValue(key) && definition.parse(text).isPresent();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "SetProperty[holder=" + holder + ", length=" + value.length() + "]";
  }
}
