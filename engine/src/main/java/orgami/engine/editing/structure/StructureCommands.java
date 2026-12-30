package orgami.engine.editing.structure;

import java.time.LocalDateTime;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.When;

/**
 * The commands. Each is a pure function, and any text and any selection inside it are accepted. A
 * command that Emacs has for the lines of a selection acts on them, the others on the caret.
 */
public final class StructureCommands {
  private StructureCommands() {}

  /**
   * Makes a headline of a line of text or of a list item, a child of the entry it is in, and a line
   * of text of a headline ({@code org-toggle-heading}); with a selection, all its lines that are
   * like the first one.
   */
  public static EditResult toggleHeading(EditorText text, Selection selection) {
    return new ToggleHeading(Frame.of(text, selection)).result();
  }

  /**
   * Gives the entry of the caret its next state, with the dates and the records that the settings
   * want ({@code org-todo}).
   *
   * @param again whether the command before was this one too: in a set of types it then goes to the
   *     next type instead of the done state
   * @param note what the user has said if the command has asked for a note
   * @param repetition what becomes of the repeaters
   */
  public static KeywordResult cycleKeyword(
      EditorText text,
      Selection selection,
      boolean again,
      LocalDateTime now,
      NoteInput note,
      Repetition repetition) {
    return cycleKeyword(text, selection, again, now, note, repetition, EntryDays.NONE);
  }

  /**
   * Does the same, and schedules an entry that had no keyword and becomes an open task, as {@code
   * org-schedule} does when it is called next (oracle {@code edit-structure-todo-schedule-*}). An
   * entry that is scheduled or has a deadline stays as it is.
   *
   * @param days the day for which it is scheduled, if there is one
   */
  public static KeywordResult cycleKeyword(
      EditorText text,
      Selection selection,
      boolean again,
      LocalDateTime now,
      NoteInput note,
      Repetition repetition,
      EntryDays days) {
    return new KeywordCycle(Frame.of(text, selection)).result(again, now, note, repetition, days);
  }

  /**
   * Writes a timestamp at the caret, or in place of the one that it touches, whose repeater stays
   * ({@code org-timestamp}, {@code org-timestamp-inactive}).
   */
  public static EditResult timestamp(
      EditorText text, Selection selection, boolean active, When when) {
    return new InsertedTimestamp(Frame.of(text, selection)).result(active, when);
  }

  /** Moves the headline of the caret, or those selected, one level up ({@code org-do-promote}). */
  public static EditResult promote(EditorText text, Selection selection) {
    return new Levels(Frame.of(text, selection)).headlines(true);
  }

  /** Moves the headline of the caret, or those selected, one level down ({@code org-do-demote}). */
  public static EditResult demote(EditorText text, Selection selection) {
    return new Levels(Frame.of(text, selection)).headlines(false);
  }

  /** Moves the entry of the caret with those it contains up ({@code org-promote-subtree}). */
  public static EditResult promoteSubtree(EditorText text, Selection selection) {
    return new Levels(Frame.of(text, selection)).subtree(true);
  }

  /** Moves the entry of the caret with those it contains down ({@code org-demote-subtree}). */
  public static EditResult demoteSubtree(EditorText text, Selection selection) {
    return new Levels(Frame.of(text, selection)).subtree(false);
  }

  /**
   * Moves up what the caret is on: the entry on its headline, elsewhere the paragraph, the block or
   * another element; or the entries or lines that are selected ({@code org-metaup}). Lists and
   * tables have commands of their own: there is nothing to do here.
   */
  public static EditResult moveUp(EditorText text, Selection selection) {
    return new Moves(Frame.of(text, selection), true).result();
  }

  /** The reverse of {@link #moveUp} ({@code org-metadown}). */
  public static EditResult moveDown(EditorText text, Selection selection) {
    return new Moves(Frame.of(text, selection), false).result();
  }

  /** Puts a drawer at the caret, or around the lines selected ({@code org-insert-drawer}). */
  public static EditResult insertDrawer(EditorText text, Selection selection, String name) {
    return new Drawers(Frame.of(text, selection)).named(name);
  }

  /**
   * Gives an empty property drawer to the entry of the caret, or to the file before the first
   * headline, unless there is one ({@code org-insert-property-drawer}).
   */
  public static EditResult insertPropertyDrawer(EditorText text, Selection selection) {
    return new Drawers(Frame.of(text, selection)).properties();
  }
}
