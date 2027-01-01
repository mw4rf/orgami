package orgami.checks;

import java.util.List;
import java.util.Set;

/**
 * A rule on what the classes of some modules may refer to.
 *
 * <p>Guarantee: no class of {@code modules} among {@code only}, apart from the {@code exempt} ones,
 * holds a reference that matches {@code forbidden} without matching {@code allowed}.
 *
 * <p>Limits: the rule sees the static type of a receiver, not the class that declares the member,
 * and it does not see what a JDK method or a child process does on behalf of the class.
 *
 * @param id short identifier, stable across versions of the rule
 * @param reason why, with the plan reference; part of every message
 * @param modules where the rule applies
 * @param exempt classes to which it does not apply, written {@code module-name/class.Name} with the
 *     Java module name. The entry covers the nested, local and anonymous classes too. A final star
 *     covers a package and its subpackages.
 * @param only the classes to which it applies, in the syntax of {@code exempt}; empty for all
 * @param forbidden patterns, in the syntax of {@link ReferencePattern}
 * @param allowed exceptions to {@code forbidden}, in the same syntax
 */
record ClassRule(
    String id,
    String reason,
    Set<ProductionModule> modules,
    Set<String> exempt,
    Set<String> only,
    List<String> forbidden,
    List<String> allowed) {

  /** A rule on all the classes of some modules. */
  ClassRule(
      String id,
      String reason,
      Set<ProductionModule> modules,
      Set<String> exempt,
      List<String> forbidden,
      List<String> allowed) {
    this(id, reason, modules, exempt, Set.of(), forbidden, allowed);
  }

  /** Returns the breaches of this rule by one class, one per distinct reference. */
  List<Violation> check(ProductionModule module, ClassReferences type) {
    String qualifiedName = module.moduleName + "/" + type.className();
    if (!modules.contains(module)
        || covers(exempt, qualifiedName)
        || !only.isEmpty() && !covers(only, qualifiedName)) {
      return List.of();
    }
    List<ReferencePattern> denied = forbidden.stream().map(ReferencePattern::of).toList();
    List<ReferencePattern> excepted = allowed.stream().map(ReferencePattern::of).toList();
    return type.references().stream()
        .filter(reference -> denied.stream().anyMatch(p -> p.matches(reference)))
        .filter(reference -> excepted.stream().noneMatch(p -> p.matches(reference)))
        .map(reference ->
            new Violation(id, module.project, type.className(), reference.toString(), reason))
        .toList();
  }

  private static boolean covers(Set<String> classes, String qualifiedName) {
    return classes.stream().anyMatch(p -> ReferencePattern.matchesType(p, qualifiedName));
  }
}
