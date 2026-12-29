package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.tree.Document;

/**
 * Adds the tag {@code ARCHIVE} after the tags of an entry, or removes it (plan/FIDELITY.md, F14),
 * as {@code org-toggle-archive-tag} does. One that is inherited does not count (oracle {@code
 * archive-tag-inherited}).
 */
public record ToggleArchiveTag() implements Operation {
  @Override
  public String name() {
    return "toggle-archive-tag";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    Document document = situation.file().document();
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(target);
    List<String> tags = new ArrayList<>(entry.ownTags());
    if (!tags.removeIf(EntryInfo.ARCHIVE_TAG::equals)) {
      tags.add(EntryInfo.ARCHIVE_TAG);
    }
    Headline line =
        Headline.of(document.source(), entry.entry(), situation.file().settings().syntax())
            .withTags(tags)
            .aligned(situation.preferences().tags().column());
    PlanBuilder plan = new PlanBuilder(document);
    plan.outline(target, outline -> outline.withTags(tags));
    plan.headline(target, line);
    return plan.build();
  }
}
