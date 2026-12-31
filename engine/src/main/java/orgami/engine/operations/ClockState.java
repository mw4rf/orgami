package orgami.engine.operations;

import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;

/** The state that an entry gets when its clock starts or stops. */
final class ClockState {
  private ClockState() {}

  /**
   * Returns the state to give, nothing if the entry has it already. Emacs also gives none to an
   * entry whose title begins with that word in any letters (oracle {@code
   * clock-in-switch-state-title}); that is no state, and here it does not count.
   */
  static Optional<String> of(Situation situation, Optional<String> wanted) {
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(situation.target());
    return wanted.filter(state -> !entry.keyword().equals(Optional.of(state)));
  }

  static boolean wantsNote(String state, Situation situation) {
    return SetState.besideClock(state, new NoteInput.Unasked(), situation)
        instanceof Outcome.NeedsInput;
  }
}
