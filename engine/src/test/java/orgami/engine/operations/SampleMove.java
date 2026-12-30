package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import orgami.engine.index.WrittenPath;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * A feature with two files, for the tests of the framework: {@code sample-move} puts a subtree at
 * the end of another file, which it creates if need be, and {@code sample-archive} is allowed to do
 * so in an archive.
 */
final class SampleMove implements FeatureCases {
  @Override
  public String feature() {
    return "S01";
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "sample-move", (step, files) -> move(files, step.file(), step.text(0), false),
        "sample-archive", (step, files) -> move(files, step.file(), step.text(0), true),
        "sample-path", (step, files) -> List.of(FileChange.onFile(step.text(0), new AddPath())));
  }

  private static List<FileChange> move(CaseFiles files, String from, String to, boolean archive) {
    OrgFile file = files.file();
    int entry = files.entry();
    String text = subtree(file, entry);
    List<EntryOutline> all = DocumentOutline.of(file.document()).entries();
    List<EntryOutline> moved = all.subList(entry, end(file, entry));
    return List.of(
        FileChange.onFile(to, new Add(text.lines().toList(), moved, archive)),
        FileChange.onEntry(from, entry, new Remove(text)));
  }

  static String subtree(OrgFile file, int entry) {
    SourceText source = file.document().source();
    return source.text(file.document().allEntries().get(entry).span());
  }

  /** Returns the place after the last entry of a subtree. */
  static int end(OrgFile file, int entry) {
    List<Entry> all = file.document().allEntries();
    int after = all.get(entry).span().end();
    return (int) all.stream().filter(other -> other.span().start() < after).count();
  }

  record Add(List<String> lines, List<EntryOutline> entries, boolean writesArchives)
      implements Operation {
    @Override
    public String name() {
      return "sample-add";
    }

    @Override
    public Reach reach() {
      return Reach.WHOLE_FILE;
    }

    @Override
    public Outcome plan(Situation situation) {
      PlanBuilder plan = new PlanBuilder(situation.file().document());
      plan.addEntries(plan.document().allEntries().size(), lines, entries);
      return plan.build();
    }
  }

  /** Adds an entry whose title is the path of the file. */
  record AddPath() implements Operation {
    @Override
    public String name() {
      return "sample-add-path";
    }

    @Override
    public Reach reach() {
      return Reach.WHOLE_FILE;
    }

    @Override
    public Outcome plan(Situation situation) {
      OrgFile file = situation.file();
      String line = "* " + WrittenPath.of(file.path());
      PlanBuilder plan = new PlanBuilder(file.document());
      plan.addEntries(
          plan.document().allEntries().size(),
          List.of(line),
          DocumentOutline.of(Harness.file(situation.preferences(), line + "\n").document())
              .entries());
      return plan.build();
    }
  }

  /**
   * @param text what the other change adds: if the entry holds anything else, it would be lost
   */
  record Remove(String text) implements Operation {
    @Override
    public String name() {
      return "sample-remove";
    }

    @Override
    public Reach reach() {
      return Reach.SUBTREE;
    }

    @Override
    public Outcome plan(Situation situation) {
      OrgFile file = situation.file();
      int target = situation.target();
      Span span = file.document().allEntries().get(target).span();
      if (!subtree(file, target).equals(text)) {
        return new Outcome.Refused(Refusal.HEADLINE_READ_DIFFERENTLY, span.start());
      }
      PlanBuilder plan = new PlanBuilder(file.document());
      IntStream.range(target, end(file, target))
          .forEach(entry -> {
            plan.entries(new EntryChange.Removed(entry));
            plan.deleteLines(entry, file.document().allEntries().get(entry).ownSpan());
          });
      return plan.build();
    }
  }
}
