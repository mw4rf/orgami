package orgami.app.editor.text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** The steps that can be undone and redone. */
final class UndoHistory {
  /** From this length on, the next word typed begins a step of its own. */
  static final int TYPED_RUN = 20;

  static final int DELETED_RUN = 1_000;

  /** What a step costs besides its text, in characters. */
  private static final int STEP_COST = 64;

  /** A replacement at {@code start}: {@code removed} was there, {@code inserted} is there now. */
  static final class Edit {
    final TextPoint start;
    final String removed;
    final String inserted;

    Edit(TextPoint start, String removed, String inserted) {
      this.start = start;
      this.removed = removed;
      this.inserted = inserted;
    }

    private int cost() {
      return removed.length() + inserted.length() + STEP_COST;
    }
  }

  /** Edits that are undone together, and the selection before the first one. */
  static final class Step {
    final List<Edit> edits = new ArrayList<>(1);
    final Selection before;

    /** Whether some of it came from elsewhere than this editor: see {@link #reload}. */
    boolean reload;

    private final EditKind kind;

    private Step(EditKind kind, Selection before) {
      this.kind = kind;
      this.before = before;
    }
  }

  private final long limit;
  private final Deque<Step> undoable = new ArrayDeque<>();
  private final Deque<Step> redoable = new ArrayDeque<>();
  private long cost;

  /** Whether the next edit may join the last step. */
  private boolean open;

  private boolean reloading;
  private int groupDepth;
  private Step group;

  /**
   * Makes an empty history.
   *
   * @param limit characters it keeps; the last step is kept whatever its size
   */
  UndoHistory(long limit) {
    this.limit = limit;
  }

  void clear() {
    undoable.clear();
    redoable.clear();
    cost = 0;
    open = false;
    group = null;
  }

  void seal() {
    open = false;
  }

  void group(Runnable edits) {
    beginGroup();
    try {
      edits.run();
    } finally {
      endGroup();
    }
  }

  /** Groups edits that take a text from elsewhere, and marks the step that they are in. */
  void reload(Runnable edits) {
    reloading = true;
    try {
      group(edits);
    } finally {
      reloading = false;
    }
  }

  void beginGroup() {
    groupDepth++;
  }

  void endGroup() {
    if (--groupDepth == 0) {
      group = null;
      open = false;
    }
  }

  void record(Edit edit, EditKind kind, Selection before) {
    redoable.forEach(step -> cost -= cost(step));
    redoable.clear();
    if (groupDepth > 0) {
      if (group == null) {
        group = push(new Step(EditKind.OTHER, before));
      }
      add(group, edit);
    } else {
      Step last = undoable.peek();
      Edit joined =
          open && last != null && last.kind == kind ? join(last.edits.getLast(), edit, kind) : null;
      if (joined != null) {
        cost += joined.cost() - last.edits.getLast().cost();
        last.edits.set(last.edits.size() - 1, joined);
      } else {
        add(push(new Step(kind, before)), edit);
      }
      open = kind != EditKind.OTHER;
    }
    undoable.peek().reload |= reloading;
    while (cost > limit && undoable.size() > 1) {
      cost -= cost(undoable.removeLast());
    }
  }

  private Step push(Step step) {
    undoable.push(step);
    return step;
  }

  private void add(Step step, Edit edit) {
    step.edits.add(edit);
    cost += edit.cost();
  }

  private static long cost(Step step) {
    return step.edits.stream().mapToLong(Edit::cost).sum();
  }

  /** Returns one edit for two that follow each other, or null if they belong to two steps. */
  private static Edit join(Edit last, Edit next, EditKind kind) {
    return switch (kind) {
      case TYPING ->
          next.removed.isEmpty()
                  && last.start.after(last.inserted).equals(next.start)
                  && !(last.inserted.length() >= TYPED_RUN && beginsWord(last, next))
              ? new Edit(last.start, last.removed, last.inserted + next.inserted)
              : null;
      case ERASING_BACK ->
          last.removed.length() < DELETED_RUN && next.start.after(next.removed).equals(last.start)
              ? new Edit(next.start, next.removed + last.removed, "")
              : null;
      case ERASING_FORWARD ->
          last.removed.length() < DELETED_RUN && next.start.equals(last.start)
              ? new Edit(last.start, last.removed + next.removed, "")
              : null;
      case OTHER -> null;
    };
  }

  private static boolean beginsWord(Edit last, Edit next) {
    return Character.isWhitespace(last.inserted.charAt(last.inserted.length() - 1))
        && !next.inserted.isEmpty()
        && !Character.isWhitespace(next.inserted.charAt(0));
  }

  boolean canUndo() {
    return !undoable.isEmpty();
  }

  boolean canRedo() {
    return !redoable.isEmpty();
  }

  /** Moves the last step to those that can be redone. */
  Step undo() {
    open = false;
    group = null;
    Step step = undoable.pop();
    redoable.push(step);
    return step;
  }

  Step redo() {
    open = false;
    group = null;
    Step step = redoable.pop();
    undoable.push(step);
    return step;
  }

  int steps() {
    return undoable.size();
  }
}
