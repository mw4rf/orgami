package orgami.engine.operations;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.ArchivePreferences;
import orgami.engine.preferences.ArchivePreferences.Context;
import orgami.engine.preferences.ArchivePreferences.InheritedTags;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Archives an entry under a sibling called {@code Archive} with the tag {@code ARCHIVE}
 * (plan/FIDELITY.md, F14), as {@code org-archive-to-archive-sibling} does. Without one, it is made
 * after the last sibling, at the end of the file for an entry of the first level. The entry becomes
 * its last child and gets {@code ARCHIVE_TIME} only.
 */
public record ArchiveToSibling() implements Operation {
  private static final String TITLE = "Archive";
  private static final Pattern SIBLING =
      Pattern.compile("\\*+ [ \\t]*archive[ \\t]*:archive:.*", Pattern.CASE_INSENSITIVE);

  /** Emacs looks at none of its variables for this. */
  private static final ArchivePreferences RULES =
      new ArchivePreferences("", List.of(Context.TIME), false, InheritedTags.NEVER, false, false);

  @Override
  public String name() {
    return "archive-to-sibling";
  }

  @Override
  public Reach reach() {
    return Reach.SUBTREE;
  }

  @Override
  public Outcome plan(Situation situation) {
    OrgFile file = situation.file();
    Document document = file.document();
    SourceText source = document.source();
    List<Entry> all = document.allEntries();
    int target = situation.target();
    int offset = all.get(target).span().start();
    int level = all.get(target).level();
    PlanBuilder plan = new PlanBuilder(document);
    if (ArchivePlace.hasOddLevels(document)) {
      plan.refuse(Refusal.ODD_LEVELS, offset);
    }

    int first = target;
    while (first > 0 && all.get(first - 1).level() >= level) {
      first--;
    }
    int end = target + 1;
    while (end < all.size() && all.get(end).level() >= level) {
      end++;
    }
    int sibling = -1;
    for (int i = first; i < end && sibling < 0; i++) {
      boolean found =
          all.get(i).level() == level
              && SIBLING.matcher(source.text(Headline.place(source, all.get(i)))).matches();
      sibling = found ? i : -1;
    }
    if (sibling == target) {
      return new Outcome.Refused(Refusal.ARCHIVE_INSIDE_ENTRY, offset);
    }
    int position = sibling < 0 ? end : OutlinePaths.subtreeEnd(document.allEntries(), sibling);

    Optional<ArchivedEntry.Written> written =
        ArchivedEntry.of(file, target, Path.of(""))
            .written(
                plan,
                offset,
                level + 1,
                file.settings().syntax(),
                true,
                RULES,
                situation.preferences(),
                situation.now());
    if (written.isEmpty() || plan.isRefused()) {
      return plan.build();
    }
    List<String> lines = new ArrayList<>();
    List<EntryOutline> outlines = new ArrayList<>();
    if (sibling < 0) {
      lines.add(headline(level, situation));
      outlines.add(
          new EntryOutline(
              level,
              Optional.empty(),
              Optional.empty(),
              false,
              TITLE,
              List.of(EntryInfo.ARCHIVE_TAG),
              List.of(),
              new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of())));
    }
    lines.addAll(written.get().lines());
    outlines.addAll(written.get().entries());
    plan.addEntries(position, lines, outlines);

    PlanSequence steps = new PlanSequence(situation);
    steps.add(plan.build(), offset);
    if (steps.isRefused()) {
      return steps.build();
    }
    int moved = position <= target ? target + outlines.size() : target;
    int size = OutlinePaths.subtreeEnd(document.allEntries(), target) - target;
    steps.add(SubtreeRemoval.plan(steps.document(), moved, moved + size), offset);
    if (steps.isRefused()) {
      return steps.build();
    }
    // Emacs counts from the sibling: what is under it does not count for its parent.
    int archive = sibling < 0 ? position : sibling;
    Situation after = steps.at(target < archive ? archive - size : archive);
    PlanBuilder cookies = new PlanBuilder(steps.document());
    SetState.updateAbove(
        after,
        cookies,
        new Statistics(FileOutline.of(after.file())).above(after.entry().getAsInt()));
    steps.add(cookies.build(), offset);
    return steps.build();
  }

  private static String headline(int level, Situation situation) {
    SourceText line = SourceText.of("*".repeat(level) + " " + TITLE + "\n");
    Document read =
        orgami.orgcore.parser.OrgParser.parse(line, situation.file().settings().syntax());
    return Headline.of(line, read.allEntries().getFirst(), situation.file().settings().syntax())
        .withTags(List.of(EntryInfo.ARCHIVE_TAG))
        .aligned(situation.preferences().tags().column())
        .text();
  }
}
