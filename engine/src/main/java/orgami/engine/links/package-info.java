/**
 * Where links lead (plan/ORG-FORMAT.md §8). {@link orgami.engine.links.LinkResolver} answers for
 * one link, from a {@link orgami.engine.links.LinkIndex} made of the index of the workspace; {@link
 * orgami.engine.links.FoundLink} lists the links of a file. Nothing here reads the disk, opens
 * anything or changes a file.
 *
 * <p>The rules are those of Emacs, shown by the links family of the oracle ({@code
 * oracle/cases/links}); {@code LinksDumpTest} names the links for which orgami differs.
 */
package orgami.engine.links;
