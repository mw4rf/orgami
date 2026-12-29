package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;

/** Operations that exist for the tests of the framework only: two right ones and three wrong. */
final class SampleOperations {
  private SampleOperations() {}

  /** Adds a letter before the title. */
  record Tick() implements Operation {
    @Override
    public String name() {
      return "sample-tick";
    }

    @Override
    public Outcome plan(Situation situation) {
      int target = situation.target();
      PlanBuilder plan = new PlanBuilder(situation.file().document());
      Entry entry = plan.document().allEntries().get(target);
      Headline line =
          Headline.of(plan.document().source(), entry, situation.file().settings().syntax());
      Optional<Span> title = line.line().title();
      if (title.isEmpty()) {
        return new Outcome.NoChange();
      }
      plan.outline(target, outline -> outline.withTitle("z" + outline.title()));
      plan.headline(target, line.changed(title.get().start(), title.get().start(), "z"));
      return plan.build();
    }
  }

  /** Puts a deadline on the planning line. */
  record Date() implements Operation {
    @Override
    public String name() {
      return "sample-date";
    }

    @Override
    public Outcome plan(Situation situation) {
      PlanBuilder plan = new PlanBuilder(situation.file().document());
      Metadata metadata = new Metadata(plan, situation.target(), false);
      metadata.add(
          PlanningKeyword.DEADLINE,
          new Stamps(situation.preferences().format())
              .stamp(
                  true,
                  situation.now().toLocalDate(),
                  Optional.empty(),
                  Optional.empty(),
                  Optional.empty(),
                  Optional.empty()));
      metadata.write();
      return plan.build();
    }
  }

  /** What a wrong operation does wrong when it adds a line under a headline. */
  enum Fault {
    NONE,
    /** The region is the line below. */
    ELSEWHERE,
    /** A tag is said to be added. */
    DELTA,
    /** The end of the file is left as it is. */
    FINAL_NEWLINE
  }

  /** Writes its plan by hand, as no operation should. */
  record Wrong(Fault fault) implements Operation {
    @Override
    public String name() {
      return "sample-wrong";
    }

    @Override
    public Outcome plan(Situation situation) {
      Document document = situation.file().document();
      int target = situation.target();
      int at = document.allEntries().get(target).headline().span().end();
      int length = document.source().length();
      boolean complete = document.text().endsWith("\n");
      int region = fault == Fault.ELSEWHERE ? at + 1 : at;
      UnaryOperator<EntryOutline> change =
          fault == Fault.DELTA ? outline -> outline.withTags(List.of("t")) : outline -> outline;
      EntryChange modified =
          new EntryChange.Modified(
              target, change.apply(DocumentOutline.of(document).entries().get(target)));
      TextEdit line = TextEdit.insert(at, "text\n");
      Region place = Region.lines(target, new Span(region, region));
      return new Outcome.Planned(
          complete || fault == Fault.FINAL_NEWLINE
              ? new EditPlan(
                  List.of(line), List.of(place), StructuralDelta.of(FinalNewline.KEPT, modified))
              : new EditPlan(
                  List.of(line, TextEdit.insert(length, "\n")),
                  List.of(place, Region.endOfFile(length)),
                  StructuralDelta.of(FinalNewline.ADDED, modified)));
    }
  }
}
