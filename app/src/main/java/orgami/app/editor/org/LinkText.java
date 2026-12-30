package orgami.app.editor.org;

import orgami.app.editor.text.TextPoint;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;

/**
 * A link of the text of an editor.
 *
 * @param source the part of the text that it was read from, which the link counts its places in
 * @param properties what says where the attachments of its entry are: see {@link LineImage}
 * @param start where it begins in the whole text
 */
public record LinkText(
    SourceText source, Link link, String properties, TextPoint start, TextPoint end) {
  /** Describes the kind only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkText[" + link.kind() + "]";
  }
}
