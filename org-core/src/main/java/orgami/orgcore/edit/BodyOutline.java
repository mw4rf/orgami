package orgami.orgcore.edit;

import java.util.List;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * The structure of a text without its child entries: that of {@link StructureDigest.Body} without
 * the hash, and what the digest does not see.
 *
 * @param properties the properties of the property drawer
 * @param drawers names of the other drawers, in text order
 * @param blocks names of the blocks, in text order, as written
 * @param keywords the lines {@code #+KEY: value}, in text order
 * @param unbalanced the lines that open or close a drawer or a block without the other half, blanks
 *     around them left out
 */
public record BodyOutline(
    List<Property> properties,
    List<String> drawers,
    List<String> blocks,
    List<Property> keywords,
    List<String> unbalanced) {
  public BodyOutline {
    properties = List.copyOf(properties);
    drawers = List.copyOf(drawers);
    blocks = List.copyOf(blocks);
    keywords = List.copyOf(keywords);
    unbalanced = List.copyOf(unbalanced);
  }

  public BodyOutline withProperties(List<Property> newProperties) {
    return new BodyOutline(newProperties, drawers, blocks, keywords, unbalanced);
  }

  public BodyOutline withDrawers(List<String> newDrawers) {
    return new BodyOutline(properties, newDrawers, blocks, keywords, unbalanced);
  }

  public BodyOutline withKeywords(List<Property> newKeywords) {
    return new BodyOutline(properties, drawers, blocks, newKeywords, unbalanced);
  }

  public BodyOutline withUnbalanced(List<String> newUnbalanced) {
    return new BodyOutline(properties, drawers, blocks, keywords, newUnbalanced);
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "BodyOutline[properties="
        + properties.size()
        + ", drawers="
        + drawers.size()
        + ", blocks="
        + blocks.size()
        + ", keywords="
        + keywords.size()
        + ", unbalanced="
        + unbalanced.size()
        + "]";
  }
}
