package orgami.engine.operations;

import java.util.List;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * Gives an entry its tags (plan/FIDELITY.md, F04), as {@code org-set-tags} does: the group at the
 * end of the headline is replaced, or removed, and placed in the column of the preferences.
 *
 * @param tags all the tags of the headline, in the order in which they are written, without the
 *     inherited ones; a tag that is there twice is written twice (oracle {@code tags-duplicate})
 */
public record SetTags(List<String> tags) implements Operation {
  public SetTags {
    tags = List.copyOf(tags);
  }

  /**
   * Returns whether a text can be a tag: letters, digits, {@code _}, {@code @}, {@code #} and
   * {@code %} (plan/ORG-FORMAT.md §2).
   */
  public static boolean isTag(String text) {
    // The parser decides, so that what is written is what is read.
    SourceText line = SourceText.of("* a :" + text + ":");
    return OrgParser.parse(line, SyntaxSettings.DEFAULTS)
        .allEntries()
        .getFirst()
        .headline()
        .tagNamesWithEmpty(line)
        .equals(List.of(text));
  }

  @Override
  public String name() {
    return "set-tags";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    Document document = situation.file().document();
    PlanBuilder plan = new PlanBuilder(document);
    if (!tags.stream().allMatch(SetTags::isTag)) {
      plan.refuse(Refusal.INVALID_TAG, document.allEntries().get(target).span().start());
      return plan.build();
    }
    Headline line =
        Headline.of(
            document.source(),
            document.allEntries().get(target),
            situation.file().settings().syntax());
    plan.outline(target, outline -> outline.withTags(tags));
    plan.headline(target, line.withTags(tags).aligned(situation.preferences().tags().column()));
    return plan.build();
  }

  /** Describes the number of tags only: they never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "SetTags[tags=" + tags.size() + "]";
  }
}
