package orgami.engine.operations;

import java.util.Objects;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.FormatPreferences;

/**
 * Adds a note to an entry (plan/FIDELITY.md, F15), as {@code org-add-note} does: a record with the
 * time in the logbook, which is made if there is none, or in the body if the settings name no
 * drawer.
 *
 * @param note what the user wrote; an empty text gives a record without text (oracle {@code
 *     note-empty}), a cancelled note nothing ({@code note-cancelled})
 */
public record AddNote(NoteInput note) implements Operation {
  public AddNote {
    Objects.requireNonNull(note);
  }

  @Override
  public String name() {
    return "add-note";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    return switch (note) {
      case NoteInput.Unasked _ -> new Outcome.NeedsInput(Outcome.Question.NOTE);
      case NoteInput.Cancelled _ -> new Outcome.NoChange();
      case NoteInput.Text(String text) -> plan(situation, target, text);
    };
  }

  private static Outcome plan(Situation situation, int target, String text) {
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(target);
    FormatPreferences format = situation.preferences().format();
    Stamps stamps = new Stamps(format);
    if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, entry.entry().span().start());
      return plan.build();
    }
    String heading = LogText.note(stamps.inactive(situation.now()));
    new Logbook(plan, target, new Metadata(plan, target, format.adaptIndentation()))
        .add(LogText.lines(heading, text), LogRules.of(entry));
    return plan.build();
  }
}
