package orgami.checks;

/**
 * One breach of an architecture rule. It names program elements only, never file content.
 *
 * @param rule identifier of the rule
 * @param module Gradle name of the module at fault
 * @param className binary name of the class at fault, or {@code module-info}
 * @param offence the forbidden reference or directive
 * @param reason why it is forbidden, with the plan reference
 */
record Violation(String rule, String module, String className, String offence, String reason) {
  @Override
  public String toString() {
    return "[%s] %s: %s: %s (%s)".formatted(rule, module, className, offence, reason);
  }
}
