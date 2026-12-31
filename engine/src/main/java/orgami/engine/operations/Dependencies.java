package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.TodoPreferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * What an entry has to wait for before it can be done (plan/FIDELITY.md, F01), as {@code
 * org-block-todo-from-checkboxes} and {@code org-block-todo-from-children-or-siblings-or-parent}
 * say: nothing, unless the preferences ask for one of the two (oracle {@code
 * tasks/dependencies.org.*.blocked}, {@code tasks/checkboxes.org.*.blocked}). Immutable.
 */
public final class Dependencies {
  private static final String ORDERED = "ORDERED";
  private static final String NO_BLOCKING = "NOBLOCKING";

  /** The start of an item whose box is not checked. */
  private static final Pattern OPEN_BOX =
      Pattern.compile(
          "^(?:[ \\t]*(?:[-+]|[0-9]+[.)])|[ \\t]+\\*)[ \\t]+"
              + "(?:\\[@(?:start:)?(?:[0-9]+|[A-Za-z])\\][ \\t]*)?\\[[- ]\\]",
          Pattern.MULTILINE | Pattern.UNIX_LINES);

  private final boolean forEntries;
  private final boolean forCheckboxes;

  public Dependencies(TodoPreferences preferences) {
    this.forEntries = preferences.enforceDependencies();
    this.forCheckboxes = preferences.enforceCheckboxDependencies();
  }

  /** Whether a change of state is refused because the entry has to wait. */
  static boolean isCause(Refusal reason) {
    return Stream.of(Cause.values()).anyMatch(cause -> cause.refusal() == reason);
  }

  /** What there is to do first. */
  public enum Cause {
    /** A box of the entry is not checked. */
    CHECKBOX(Refusal.BLOCKED_BY_CHECKBOX),
    /** An entry below it is open. */
    CHILD(Refusal.BLOCKED_BY_CHILD),
    /** An entry before it, or before one that contains it, is open, and they are ordered. */
    EARLIER(Refusal.BLOCKED_BY_EARLIER);

    private final Refusal refusal;

    Cause(Refusal refusal) {
      this.refusal = refusal;
    }

    Refusal refusal() {
      return refusal;
    }
  }

  /**
   * The first thing to do.
   *
   * @param offset the start of its line in the file
   */
  public record Blocker(Cause cause, int offset) {}

  /** Returns what an open task waits for; nothing for an entry that is no open task. */
  public Optional<Blocker> ofTask(EntryInfo entry) {
    return (forEntries || forCheckboxes)
            && entry.state().filter(EntryInfo.State.ACTIVE::equals).isPresent()
        ? of(entry)
        : Optional.empty();
  }

  /**
   * Returns what keeps an entry that is not done from a state that is, a task or not. Another entry
   * comes before a box if there are both (oracle {@code tasks/checkboxes.org.both-hide.blocked}).
   */
  Optional<Blocker> of(EntryInfo entry) {
    if (!forEntries && !forCheckboxes || entry.ownProperty(NO_BLOCKING).isPresent()) {
      return Optional.empty();
    }
    Optional<Blocker> other = forEntries ? openEntry(entry) : Optional.empty();
    return other.isPresent() || !forCheckboxes ? other : openBox(entry);
  }

  private static Optional<Blocker> openEntry(EntryInfo entry) {
    return openBefore(entry, entry.entry().entries(), Integer.MAX_VALUE)
        .map(child -> new Blocker(Cause.CHILD, child.span().start()))
        .or(() -> earlier(entry).map(one -> new Blocker(Cause.EARLIER, one.span().start())));
  }

  private static Optional<Blocker> openBox(EntryInfo info) {
    SourceText source = info.file().document().source();
    Span own = info.entry().ownSpan();
    Matcher box = OPEN_BOX.matcher(source.text()).region(own.start(), own.end());
    EmacsList lists = null;
    while (box.find()) {
      if (lists == null) {
        lists = new EmacsList(Part.of(info.file().document(), info.entry()));
      }
      if (lists.isItem(source.positionAt(box.start()).line())) {
        return Optional.of(new Blocker(Cause.CHECKBOX, box.start()));
      }
    }
    return Optional.empty();
  }

  /**
   * Returns an open entry that comes first where a parent has {@code ORDERED}. The parent itself
   * need not be a task; those above it count as long as each one in between is an open task.
   */
  private static Optional<Entry> earlier(EntryInfo entry) {
    EntryInfo at = entry;
    while (at.parent().isPresent()) {
      EntryInfo parent = at.parent().get();
      if (parent.ownProperty(ORDERED).isPresent()) {
        Optional<Entry> open =
            openBefore(entry, parent.entry().entries(), at.entry().span().start());
        if (open.isPresent()) {
          return open;
        }
      }
      if (!isOpen(entry, parent.entry())) {
        return Optional.empty();
      }
      at = parent;
    }
    return Optional.empty();
  }

  /** Returns the first open task among entries and those they contain, up to a place. */
  private static Optional<Entry> openBefore(EntryInfo info, List<Entry> entries, int end) {
    for (Entry one : entries) {
      if (one.span().start() >= end) {
        return Optional.empty();
      }
      Optional<Entry> open =
          isOpen(info, one) ? Optional.of(one) : openBefore(info, one.entries(), end);
      if (open.isPresent()) {
        return open;
      }
    }
    return Optional.empty();
  }

  /** Here Org sees a keyword only after spaces: with a tab before it there is none. */
  private static boolean isOpen(EntryInfo info, Entry entry) {
    SourceText source = info.file().document().source();
    return entry
        .headline()
        .keyword()
        .filter(word -> !info.file().settings().keywords().isDone(source.text(word)))
        .filter(
            word -> source.text().substring(entry.span().start(), word.start()).indexOf('\t') < 0)
        .isPresent();
  }
}
