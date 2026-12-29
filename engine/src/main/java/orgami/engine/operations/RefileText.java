package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogMode;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Entry;

/**
 * What a subtree becomes where it goes, as {@code org-refile} leaves it: its level and those below
 * it, its tags and theirs, and the record of the move. Nothing else changes; no cookie is brought
 * up to date (oracle {@code refile-last-child}, {@code refile-cookies}).
 *
 * <p>The text is changed apart from both files, in the form of a file of its own that is read with
 * the settings of the file it goes to (oracle {@code refile-file-other-keywords}).
 */
final class RefileText {
  private static final String INTO_DRAWER = "LOG_INTO_DRAWER";

  /** Either why there is no text, or the text. */
  sealed interface Result {
    record Obstacle(Outcome outcome) implements Result {}

    /**
     * @param outlines the structure of the lines, from the old text and what was to change
     */
    record Text(List<String> lines, List<EntryOutline> outlines) implements Result {}
  }

  private final Situation situation;
  private final OrgFile file;
  private final Optional<Integer> parent;
  private final LogMode log;
  private final NoteInput note;

  /**
   * @param situation has the file that the subtree goes to
   * @param parent the entry it goes under; empty for the first level
   * @param log what is recorded if the file does not say it
   */
  RefileText(Situation situation, Optional<Integer> parent, LogMode log, NoteInput note) {
    this.situation = situation;
    this.file = situation.file();
    this.parent = parent;
    this.log = log;
    this.note = note;
  }

  Result of(MovedSubtree moved) {
    StructureOptions options = StructureOptions.of(file.document());
    LogMode recorded = options.refileLog().orElse(log);
    if (note instanceof NoteInput.Text && recorded != LogMode.NOTE) {
      return refused(Refusal.NOTE_NOT_EXPECTED);
    }
    if (note instanceof NoteInput.Unasked && recorded == LogMode.NOTE) {
      return new Result.Obstacle(new Outcome.NeedsInput(Outcome.Question.REFILE_NOTE));
    }

    // The empty line keeps the carriage returns of a file with mixed line endings what they are.
    OrgFile text = read("\n" + String.join("\n", moved.lines()) + "\n");
    PlanBuilder shift = new PlanBuilder(text.document());
    LevelShift levels = new LevelShift(shift, file.settings().syntax(), situation.preferences());
    List<Entry> entries = text.document().allEntries();
    int level = parent.map(entry -> options.below(all().get(entry).level())).orElse(1);
    int difference = level - entries.getFirst().level();
    if (difference == 0) {
      // Only then are the tags below not looked at (oracle refile-same-level-tags).
      levels.align(0);
    } else {
      for (int i = 0; i < entries.size(); i++) {
        levels.by(i, difference);
      }
    }
    List<EntryOutline> outlines = new ArrayList<>();
    for (int i = 0; i < entries.size(); i++) {
      outlines.add(shift.outline(i));
    }

    switch (applied(shift.build(), text)) {
      case Result.Obstacle obstacle -> {
        return obstacle;
      }
      case Result.Text(List<String> lines, var _) -> text = read(String.join("\n", lines) + "\n");
    }
    if (!DocumentOutline.of(text.document()).entries().equals(outlines)) {
      return refused(Refusal.HEADLINE_READ_DIFFERENTLY);
    }
    if (recorded == LogMode.NONE || note instanceof NoteInput.Cancelled) {
      return new Result.Text(withoutFirstLine(text), outlines);
    }
    return withRecord(text, outlines);
  }

  private Result withRecord(OrgFile text, List<EntryOutline> outlines) {
    Stamps stamps = new Stamps(situation.preferences().format());
    if (!stamps.canWriteDayNames()) {
      return refused(Refusal.DAY_NAMES_MISSING);
    }
    DateStamp now = stamps.inactive(situation.now());
    PlanBuilder plan = new PlanBuilder(text.document());
    Metadata metadata = new Metadata(plan, 0, situation.preferences().format().adaptIndentation());
    metadata.write();
    new Logbook(plan, 0, metadata)
        .add(
            LogText.lines(
                "Refiled on " + now.format(),
                note instanceof NoteInput.Text(String own) ? own : ""),
            rules(text));
    outlines.set(0, plan.outline(0));
    return switch (applied(plan.build(), text)) {
      case Result.Obstacle obstacle -> obstacle;
      case Result.Text(List<String> lines, var _) ->
          new Result.Text(lines.subList(1, lines.size()), outlines);
    };
  }

  /**
   * The drawer is that of the entry in its new place: its own property, else that of the new parent
   * (oracle {@code refile-log-time-drawer-inherited}, {@code refile-log-time-drawer-own}).
   */
  private LogRules rules(OrgFile text) {
    EntryInfo own = FileOutline.of(text).entries().getFirst();
    return LogRules.of(
        parent.isEmpty() || own.propertyPlace(INTO_DRAWER).isPresent()
            ? own
            : FileOutline.of(file).entries().get(parent.get()));
  }

  private List<Entry> all() {
    return file.document().allEntries();
  }

  private OrgFile read(String text) {
    return new OrgFile(
        file.path(),
        OrgParser.parse(SourceText.of(text), file.settings().syntax()),
        file.settings());
  }

  /** Returns the lines after a change; a refusal is about the entry, not about a place in it. */
  private Result applied(Outcome outcome, OrgFile text) {
    return switch (outcome) {
      case Outcome.Planned(EditPlan plan) ->
          new Result.Text(lines(plan.apply(text.document().source()).text()), List.of());
      case Outcome.NoChange _ -> new Result.Text(lines(text.document().source()), List.of());
      case Outcome.Refused(Refusal reason, int _) -> refused(reason);
      case Outcome.NeedsInput _ -> new Result.Obstacle(outcome);
    };
  }

  private static List<String> withoutFirstLine(OrgFile text) {
    List<String> lines = lines(text.document().source());
    return lines.subList(1, lines.size());
  }

  private static List<String> lines(SourceText source) {
    String text = source.text();
    return List.of(text.substring(0, text.length() - 1).split("\n", -1));
  }

  private Result refused(Refusal reason) {
    int offset = situation.entry().isPresent() ? all().get(situation.target()).span().start() : 0;
    return new Result.Obstacle(new Outcome.Refused(reason, offset));
  }
}
