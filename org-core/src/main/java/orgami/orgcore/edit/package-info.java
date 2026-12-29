/**
 * Changes to a text as data: what is replaced, where the replacements are allowed to be, and what
 * the change does to the structure (plan/SAFETY.md S3 to S5). An operation returns an {@link
 * orgami.orgcore.edit.EditPlan}; the gate of the store checks it.
 *
 * <p>Everything here is immutable, and no {@code toString} shows text of a file.
 */
package orgami.orgcore.edit;
