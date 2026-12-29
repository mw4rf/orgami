package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogMode;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Gives an entry a state, or none (plan/FIDELITY.md, F01), as {@code org-todo} does: the keyword,
 * the {@code CLOSED} item, the record of the change, the place of the tags, and the statistics
 * cookies above the entry (F17).
 *
 * <p>A task that repeats cannot be completed here yet: that is F02.
 *
 * @param state the new keyword; empty to remove the one there is
 * @param note for a change that wants one
 */
public record SetState(Optional<String> state, NoteInput note) implements Operation {
  /** The repeater that {@code org-auto-repeat-maybe} looks for, anywhere in the entry. */
  private static final Pattern REPEATS =
      Pattern.compile("<\\d{4}-\\d\\d-\\d\\d[^>\\n]*?\\+0*[1-9][0-9]*[hdwmy]");

  public SetState {
    Objects.requireNonNull(state);
    Objects.requireNonNull(note);
  }

  @Override
  public String name() {
    return "set-state";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    Document document = situation.file().document();
    SourceText source = document.source();
    TodoKeywords keywords = situation.file().settings().keywords();
    FileOutline outline = FileOutline.of(situation.file());
    EntryInfo entry = outline.entries().get(target);

    Optional<String> old = entry.keyword();
    boolean wasDone = old.filter(keywords::isDone).isPresent();
    boolean isDone = state.filter(keywords::isDone).isPresent();
    boolean completes = isDone && !wasDone;

    PlanBuilder plan = new PlanBuilder(document);
    if (state.isPresent() && !keywords.contains(state.get())) {
      plan.refuse(Refusal.UNKNOWN_STATE, entry.entry().span().start());
    }
    if (completes && REPEATS.matcher(source.text(entry.entry().ownSpan())).find()) {
      plan.refuse(Refusal.REPEATING_ENTRY, entry.entry().span().start());
    }
    if (plan.isRefused()) {
      return plan.build();
    }

    rewriteHeadline(situation, plan);

    LogRules rules = LogRules.of(entry);
    Stamps stamps = new Stamps(situation.preferences().format());
    DateStamp now = stamps.inactive(situation.now());
    Metadata metadata =
        new Metadata(plan, target, situation.preferences().format().adaptIndentation());
    LogMode recorded = LogMode.NONE;
    String heading = "";
    if (rules.followsStates()) {
      boolean opens = state.isPresent() && !isDone && (old.isEmpty() || wasDone);
      if (state.isEmpty() || opens) {
        metadata.remove(PlanningKeyword.CLOSED);
      }
      if (completes && rules.done() != LogMode.NONE) {
        metadata.add(PlanningKeyword.CLOSED, now);
      }
      LogMode change = rules.ofChange(old, state);
      if (state.isPresent() && change != LogMode.NONE) {
        recorded = change;
        heading = LogText.state(old, state, now);
      } else if (completes && rules.done() == LogMode.NOTE) {
        recorded = LogMode.NOTE;
        heading = LogText.closing(now);
      }
      boolean writesDate = recorded != LogMode.NONE || completes && rules.done() != LogMode.NONE;
      if (writesDate && !stamps.canWriteDayNames()) {
        plan.refuse(Refusal.DAY_NAMES_MISSING, entry.entry().span().start());
      }
      metadata.write();
    }

    if (recorded != LogMode.NOTE && note instanceof NoteInput.Text) {
      plan.refuse(Refusal.NOTE_NOT_EXPECTED, entry.entry().span().start());
    }
    if (!plan.isRefused() && recorded == LogMode.NOTE && note instanceof NoteInput.Unasked) {
      return new Outcome.NeedsInput(
          rules.ofChange(old, state) == LogMode.NOTE
              ? Outcome.Question.STATE_NOTE
              : Outcome.Question.CLOSING_NOTE);
    }
    boolean cancelled = recorded == LogMode.NOTE && note instanceof NoteInput.Cancelled;
    if (recorded != LogMode.NONE && !cancelled) {
      List<String> record =
          LogText.lines(heading, note instanceof NoteInput.Text(String text) ? text : "");
      new Logbook(plan, target, metadata).add(record, rules);
    }

    if (!plan.changes(target)) {
      // Emacs also corrects the cookies above then; the gate wants a change of the entry itself.
      return plan.isRefused() ? plan.build() : new Outcome.NoChange();
    }
    Statistics statistics = new Statistics(outline);
    statistics.setState(target, state);
    updateAbove(situation, plan, statistics.above(target));
    return plan.build();
  }

  /** The word {@code COMMENT} is not there while the tags are placed (oracle todo-commented). */
  private void rewriteHeadline(Situation situation, PlanBuilder plan) {
    int target = situation.target();
    Document document = situation.file().document();
    SyntaxSettings syntax = situation.file().settings().syntax();
    Headline line = Headline.of(document.source(), document.allEntries().get(target), syntax);
    if (line.hasTabBeforeKeyword()) {
      plan.refuse(Refusal.TAB_BEFORE_KEYWORD, document.allEntries().get(target).span().start());
      return;
    }
    Headline changed =
        line.withoutComment().withKeyword(state).aligned(situation.preferences().tags().column());
    plan.outline(target, outline -> outline.withKeyword(state));
    plan.headline(target, line.line().commented() ? changed.withComment() : changed);
  }

  /** Fills the cookies above; the tags of a headline move only if a cookie changes. */
  static void updateAbove(
      Situation situation, PlanBuilder plan, Map<Integer, Statistics.Count> counts) {
    Document document = situation.file().document();
    counts.forEach((ancestor, count) -> {
      Headline line =
          Headline.of(
              document.source(),
              document.allEntries().get(ancestor),
              situation.file().settings().syntax());
      Headline filled = filled(line, count, situation);
      if (filled != line) {
        plan.outline(ancestor, outline -> outline.withTitle(filled.title()));
        plan.headline(ancestor, filled);
      }
    });
  }

  /** Returns the line itself if its cookies already are right. */
  static Headline filled(Headline line, Statistics.Count count, Situation situation) {
    Headline filled = line.withCookies(count::fill);
    return filled.text().equals(line.text())
        ? line
        : filled.aligned(situation.preferences().tags().column());
  }
}
