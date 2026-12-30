package orgami.app.editor.org;

import orgami.engine.links.ImageLink;

/**
 * A link of the text that is shown as an image.
 *
 * @param properties what says where the attachments of its entry are: an Org text with a headline
 *     for the entry and for each one that contains it, all without their titles, and the property
 *     drawer of each. Empty for the link of a file
 */
public record LineImage(ImageLink link, String properties) {
  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LineImage[" + link + "]";
  }
}
