package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.PriorityRange;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.HeadlineLine;

/**
 * Gives an entry a priority, or none (plan/FIDELITY.md, F03), as {@code org-priority} does: the
 * first cookie of the headline changes where it is, a new one goes before the title, and the tags
 * go back to their column. The range and the default are those of the file.
 */
public record SetPriority(Choice choice) implements Operation {
  public SetPriority {
    Objects.requireNonNull(choice);
  }

  /** The priority that is asked for. */
  public sealed interface Choice {
    /**
     * A given priority; refused if it is not in the range.
     *
     * @param value a number of Org, as in {@link PriorityRange}
     */
    record Value(int value) implements Choice {}

    /** No cookie; refused if there is none (oracle {@code priority-remove-absent}). */
    record None() implements Choice {}

    /**
     * The next priority. From a cookie, one step that leaves the range removes it (oracle {@code
     * priority-cycle-outside-range}).
     *
     * @param up towards the highest priority
     * @param again whether the user has just made the same gesture: an entry without cookie then
     *     gets the priority at the other end of the range, and else the default (oracle {@code
     *     priority-up-from-highest}, {@code priority-down-from-none})
     */
    record Step(boolean up, boolean again) implements Choice {}
  }

  @Override
  public String name() {
    return "set-priority";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    Document document = situation.file().document();
    PlanBuilder plan = new PlanBuilder(document);
    int start = document.allEntries().get(target).span().start();
    Optional<Integer> old = FileOutline.of(situation.file()).entries().get(target).priority();
    PriorityRange range = situation.file().settings().priorities();

    Optional<Integer> wanted = wanted(old, range);
    if (wanted.isPresent() && !isIn(range, wanted.get())) {
      if (old.isEmpty() || choice instanceof Choice.Value) {
        plan.refuse(Refusal.PRIORITY_OUT_OF_RANGE, start);
        return plan.build();
      }
      wanted = Optional.empty();
    }
    if (old.isEmpty() && wanted.isEmpty()) {
      plan.refuse(Refusal.NO_PRIORITY, start);
      return plan.build();
    }

    Headline line =
        Headline.of(
            document.source(),
            document.allEntries().get(target),
            situation.file().settings().syntax());
    if (old.isEmpty() && line.hasTabBeforeKeyword()) {
      plan.refuse(Refusal.TAB_BEFORE_KEYWORD, start);
      return plan.build();
    }
    if (old.isEmpty() && isKeywordBeforeTab(line, situation.file().settings().keywords())) {
      plan.refuse(Refusal.HEADLINE_READ_DIFFERENTLY, start);
      return plan.build();
    }
    Optional<String> text = wanted.map(SetPriority::written);
    plan.outline(target, outline -> outlineWith(outline, line, text));
    plan.headline(target, line.withPriority(text).aligned(situation.preferences().tags().column()));
    return plan.build();
  }

  /** Returns the priority before the range is looked at. */
  private Optional<Integer> wanted(Optional<Integer> old, PriorityRange range) {
    return switch (choice) {
      case Choice.Value(int value) -> Optional.of(value);
      case Choice.None() -> Optional.empty();
      case Choice.Step(boolean up, boolean again) -> {
        int first = again ? up ? range.lowest() : range.highest() : range.standard();
        yield Optional.of(old.map(value -> up ? value - 1 : value + 1).orElse(first));
      }
    };
  }

  /** A file can declare a range that holds more than priorities. */
  private static boolean isIn(PriorityRange range, int value) {
    return (value >= 0 && value <= 64 || value >= 'A' && value <= 'Z')
        && value >= range.highest()
        && value <= range.lowest();
  }

  private static String written(int value) {
    return value >= 'A' ? Character.toString(value) : Integer.toString(value);
  }

  /**
   * Returns whether the line is a keyword and a tab. It is a title for the parser of Org, and a
   * keyword for {@code org-priority}, which would put the cookie after it.
   */
  private static boolean isKeywordBeforeTab(Headline line, TodoKeywords keywords) {
    return line.line().keyword().isEmpty() && keywords.contains(line.title());
  }

  /** A cookie that is not in first position is part of the title too. */
  private static EntryOutline outlineWith(
      EntryOutline outline, Headline line, Optional<String> priority) {
    Optional<String> cookie = priority.map(value -> "[#" + value + "]");
    HeadlineLine parts = line.line();
    if (parts.priority().isEmpty() || parts.priorityIsFirst()) {
      return outline.withPriority(cookie);
    }
    Span old = parts.priority().get();
    int title = parts.title().orElseThrow().start();
    String before = line.title().substring(0, old.start() - title);
    String after = line.title().substring(old.end() - title);
    if (cookie.isEmpty() && after.startsWith(" ")) {
      after = after.substring(1);
    }
    String changed = before + cookie.orElse("") + after;
    int end = changed.length();
    while (end > 0 && OrgCharacters.isBlank(changed.charAt(end - 1))) {
      end--;
    }
    return outline.withPriority(cookie).withTitle(changed.substring(0, end));
  }
}
