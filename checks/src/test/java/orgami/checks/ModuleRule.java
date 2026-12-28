package orgami.checks;

import java.lang.module.ModuleDescriptor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A rule on the module descriptors.
 *
 * <p>Guarantee: each module bears its expected name, requires nothing but what the table lists, is
 * not open, opens no package, and neither uses nor provides a service.
 *
 * @param id short identifier, stable across versions of the rule
 * @param reason why, with the plan reference; part of every message
 * @param allowedRequires for each module, the module names it may require; a final star stands for
 *     any end of name
 * @param forbiddenRequires module names that no module may require, even if {@code allowedRequires}
 *     matches them
 */
record ModuleRule(
    String id,
    String reason,
    Map<ProductionModule, Set<String>> allowedRequires,
    Set<String> forbiddenRequires) {

  /** Returns the breaches of this rule by the descriptor of one module. */
  List<Violation> check(ProductionModule module, ModuleDescriptor descriptor) {
    List<String> offences = new ArrayList<>();
    if (!descriptor.name().equals(module.moduleName)) {
      offences.add("module name " + descriptor.name());
    }
    if (descriptor.isOpen()) {
      offences.add("open module");
    }
    Set<String> allowed = allowedRequires.getOrDefault(module, Set.of());
    for (ModuleDescriptor.Requires requires : descriptor.requires()) {
      if (forbiddenRequires.contains(requires.name())
          || allowed.stream().noneMatch(p -> ReferencePattern.matchesType(p, requires.name()))) {
        offences.add("requires " + requires.name());
      }
    }
    descriptor.opens().forEach(opens -> offences.add("opens " + opens.source()));
    descriptor.uses().forEach(service -> offences.add("uses " + service));
    descriptor.provides().forEach(provides -> offences.add("provides " + provides.service()));
    return offences.stream()
        .map(offence -> new Violation(id, module.project, "module-info", offence, reason))
        .toList();
  }
}
